package dev.jellyremote.data.remote
import android.util.Log
import dev.jellyremote.data.api.AuthenticatedApi
import dev.jellyremote.data.api.userUuid
import dev.jellyremote.data.auth.LoginStore
import dev.jellyremote.data.library.PlayableMediaType
import dev.jellyremote.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.transformLatest
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.imageApi
import org.jellyfin.sdk.api.client.extensions.liveTvApi
import org.jellyfin.sdk.api.client.extensions.sessionApi
import org.jellyfin.sdk.api.sockets.subscribe
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.GeneralCommand
import org.jellyfin.sdk.model.api.GeneralCommandType
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.PlayCommand
import org.jellyfin.sdk.model.api.PlaystateCommand
import org.jellyfin.sdk.model.api.SessionInfoDto
import org.jellyfin.sdk.model.api.SessionsMessage
import java.time.LocalDateTime
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import dev.jellyremote.R
import dagger.hilt.android.qualifiers.ApplicationContext
import android.content.Context

@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class JellyfinRemoteControlRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val api: AuthenticatedApi,
    private val loginStore: LoginStore,
    @ApplicationScope scope: CoroutineScope,
) : RemoteControlRepository {

    override val selectedDeviceId: Flow<String?> = loginStore.selectedDeviceId

    override suspend fun selectDevice(deviceId: String?) = loginStore.setSelectedDeviceId(deviceId)

    /** One WebSocket subscription shared by every screen and the media notification. */
    override val sessions: Flow<List<RemoteSession>> = api.logins
        .transformLatest { login ->
            if (login == null) {
                emit(emptyList())
            } else {
                emitAll(liveSessions())
            }
        }
        .distinctUntilChanged()
        .shareIn(scope, SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000), replay = 1)

    private fun liveSessions(): Flow<List<RemoteSession>> = flow {
        // Show something straight away; the socket's first message can take a second.
        getControllableSessions().onSuccess { emit(it) }
        // This app holds a WebSocket too, which makes the server list it as remote-controllable. Say we
        // can't play anything, so other remotes don't offer this phone as a place to play.
        api.call { sessionApi.postCapabilities(supportsMediaControl = false, supportsPersistentIdentifier = true) }
        val client = api.client
        emitAll(
            client.webSocket.subscribe<SessionsMessage>().map { message ->
                message.data.orEmpty().toControllable(client).withProgramsOnAir().sortedForDisplay()
            },
        )
    }
        .flowOn(Dispatchers.IO)
        .retryWhen { cause, _ ->
            Log.w(TAG, "Session updates failed; retrying", cause)
            delay(RETRY_DELAY_MS)
            true
        }

    override fun observeSession(deviceId: String): Flow<RemoteSession?> =
        sessions.map { list -> list.firstOrNull { it.deviceId == deviceId } }.distinctUntilChanged()

    override suspend fun getControllableSessions(): Result<List<RemoteSession>> = api.call { login ->
        fetchSessions(login.userUuid, deviceId = null)
    }.map { it.withProgramsOnAir().sortedForDisplay() }

    override suspend fun getSession(deviceId: String): Result<RemoteSession?> = api.call { login ->
        fetchSessions(login.userUuid, deviceId = deviceId).firstOrNull()
    }.map { session -> session?.let { listOf(it).withProgramsOnAir().first() } }

    /** What the guide has on a channel, and until when that answer holds. */
    private data class OnAir(val name: String?, val start: LocalDateTime?, val end: LocalDateTime?, val validUntil: LocalDateTime)

    private val onAirByChannel = ConcurrentHashMap<String, OnAir>()

    /** Channels whose lookup just failed, and when to try again: not on every update, a second apart. */
    private val onAirRetryAt = ConcurrentHashMap<String, LocalDateTime>()

    /**
     * Fills in the program on air for devices watching live TV. The server's session keeps the program
     * that was on when the channel was tuned, so it goes stale; ask the guide instead, once per program.
     */
    private suspend fun List<RemoteSession>.withProgramsOnAir(): List<RemoteSession> = map { session ->
        val playing = session.nowPlaying?.takeIf { it.isLive } ?: return@map session
        val onAir = programOnAir(playing.itemId) ?: return@map session
        val channel = playing.channelName ?: playing.title
        session.copy(
            nowPlaying = playing.copy(
                title = onAir.name ?: channel,
                subtitle = if (onAir.name != null) channel else context.getString(R.string.live_tv),
                programStart = onAir.start,
                programEnd = onAir.end,
            ),
        )
    }

    private suspend fun programOnAir(channelId: String): OnAir? {
        val now = LocalDateTime.now()
        onAirByChannel[channelId]?.takeIf { now.isBefore(it.validUntil) }?.let { return it }
        if (onAirRetryAt[channelId]?.let { now.isBefore(it) } == true) return null
        return api.call { login ->
            val program = liveTvApi.getChannel(UUID.fromString(channelId), login.userUuid).content.currentProgram
            val end = program?.endDate?.takeIf { it.isAfter(now) }
            OnAir(
                name = program?.name.takeIf { end != null },
                start = program?.startDate.takeIf { end != null },
                end = end,
                // No guide data: check again in a few minutes rather than on every update.
                validUntil = end ?: now.plusMinutes(NO_GUIDE_RECHECK_MINUTES),
            )
        }
            .onFailure {
                Log.w(TAG, "Couldn't look up what's on $channelId", it)
                onAirRetryAt[channelId] = now.plusMinutes(FAILED_LOOKUP_RETRY_MINUTES)
            }
            .getOrNull()
            ?.also {
                onAirByChannel[channelId] = it
                onAirRetryAt.remove(channelId)
            }
    }

    override suspend fun send(sessionId: String, command: PlaybackCommand): Result<Unit> = api.call { login ->
        when (command) {
            PlaybackCommand.PlayPause -> sessionApi.sendPlaystateCommand(sessionId, PlaystateCommand.PLAY_PAUSE)
            PlaybackCommand.Play -> sessionApi.sendPlaystateCommand(sessionId, PlaystateCommand.UNPAUSE)
            PlaybackCommand.Pause -> sessionApi.sendPlaystateCommand(sessionId, PlaystateCommand.PAUSE)
            PlaybackCommand.Stop -> sessionApi.sendPlaystateCommand(sessionId, PlaystateCommand.STOP)
            PlaybackCommand.Next -> sessionApi.sendPlaystateCommand(sessionId, PlaystateCommand.NEXT_TRACK)
            PlaybackCommand.Previous -> sessionApi.sendPlaystateCommand(sessionId, PlaystateCommand.PREVIOUS_TRACK)
            is PlaybackCommand.SeekTo -> sessionApi.sendPlaystateCommand(
                sessionId,
                PlaystateCommand.SEEK,
                seekPositionTicks = command.positionTicks.coerceAtLeast(0L),
            )
            is PlaybackCommand.SetVolume -> sessionApi.sendFullGeneralCommand(
                sessionId,
                GeneralCommand(
                    name = GeneralCommandType.SET_VOLUME,
                    controllingUserId = login.userUuid,
                    arguments = mapOf("Volume" to command.volume.coerceIn(0, 100).toString()),
                ),
            )
            is PlaybackCommand.SetMuted -> sessionApi.sendGeneralCommand(
                sessionId,
                if (command.muted) GeneralCommandType.MUTE else GeneralCommandType.UNMUTE,
            )
            is PlaybackCommand.SetAudioTrack -> sessionApi.sendFullGeneralCommand(
                sessionId,
                GeneralCommand(
                    name = GeneralCommandType.SET_AUDIO_STREAM_INDEX,
                    controllingUserId = login.userUuid,
                    arguments = mapOf("Index" to command.index.toString()),
                ),
            )
            is PlaybackCommand.SendText -> sessionApi.sendFullGeneralCommand(
                sessionId,
                GeneralCommand(
                    name = GeneralCommandType.SEND_STRING,
                    controllingUserId = login.userUuid,
                    arguments = mapOf("String" to command.text),
                ),
            )
            is PlaybackCommand.SetSubtitleTrack -> sessionApi.sendFullGeneralCommand(
                sessionId,
                GeneralCommand(
                    name = GeneralCommandType.SET_SUBTITLE_STREAM_INDEX,
                    controllingUserId = login.userUuid,
                    arguments = mapOf("Index" to command.index.toString()),
                ),
            )
        }
    }

    override suspend fun play(
        sessionId: String,
        itemIds: List<String>,
        startIndex: Int,
        startPositionTicks: Long?,
        mode: PlayMode,
    ): Result<Unit> = api.call {
        require(itemIds.isNotEmpty()) { "Nothing to play." }
        sessionApi.play(
            sessionId = sessionId,
            playCommand = when (mode) {
                PlayMode.Now -> PlayCommand.PLAY_NOW
                PlayMode.Next -> PlayCommand.PLAY_NEXT
                PlayMode.Last -> PlayCommand.PLAY_LAST
            },
            itemIds = itemIds.map(UUID::fromString),
            startIndex = startIndex.takeIf { it > 0 },
            startPositionTicks = startPositionTicks?.takeIf { it > 0 },
        )
    }

    override suspend fun transfer(from: RemoteSession, to: RemoteSession): Result<Unit> {
        val playing = from.nowPlaying
            ?: return Result.failure(TransferException(TransferException.Reason.NothingPlaying, from.deviceName))
        if (!to.canPlay(playing.mediaType)) {
            return Result.failure(TransferException(TransferException.Reason.CantPlay, to.deviceName))
        }
        // Carry on with the rest of the queue. Capped, because item ids travel in the URL.
        val itemIds = if (from.queueIndex >= 0) {
            from.queueItemIds.drop(from.queueIndex).take(MAX_TRANSFER_ITEMS)
        } else {
            listOf(playing.itemId)
        }
        val position = if (playing.isLive) null else from.positionTicksAt()
        return play(to.sessionId, itemIds, startIndex = 0, startPositionTicks = position)
            .onSuccess {
                selectDevice(to.deviceId)
                // Started on the new device: stopping the old one is best-effort.
                send(from.sessionId, PlaybackCommand.Stop)
                    .onFailure { Log.w(TAG, "Couldn't stop ${from.deviceName} after moving playback", it) }
            }
    }

    private suspend fun ApiClient.fetchSessions(userId: UUID, deviceId: String?): List<RemoteSession> =
        sessionApi
            // No activeWithinSeconds: an app left idle on a TV only sends keep-alives, which don't
            // count as activity, so it would drop out after a while though it's open. Remote
            // control support already means the app's WebSocket is connected right now.
            .getSessions(
                controllableByUserId = userId,
                deviceId = deviceId,
            )
            .content
            .toControllable(this)

    private fun List<SessionInfoDto>.toControllable(client: ApiClient): List<RemoteSession> {
        val ownDeviceId = client.deviceInfo.id
        return filter { it.supportsRemoteControl && it.deviceId != ownDeviceId }
            .mapNotNull { it.toRemoteSession(client, context) }
    }

    private fun List<RemoteSession>.sortedForDisplay(): List<RemoteSession> = sortedWith(
        compareByDescending<RemoteSession> { it.nowPlaying != null }.thenBy { it.deviceName.lowercase() },
    )

    private companion object {
        const val TAG = "RemoteControl"

        const val RETRY_DELAY_MS = 3_000L
        const val MAX_TRANSFER_ITEMS = 100
        const val NO_GUIDE_RECHECK_MINUTES = 5L
        const val FAILED_LOOKUP_RETRY_MINUTES = 1L
    }
}

private fun SessionInfoDto.toRemoteSession(client: ApiClient, context: Context): RemoteSession? {
    val sessionId = id ?: return null
    val commands = supportedCommands.toSet()
    val item = nowPlayingItem
    val queue = nowPlayingQueue.orEmpty().map { it.id.toString() }
    return RemoteSession(
        sessionId = sessionId,
        deviceId = deviceId ?: sessionId,
        deviceName = deviceName ?: this.client ?: context.getString(R.string.unknown_device),
        client = this.client,
        userName = userName,
        nowPlaying = item?.toNowPlaying(client, context, positionTicks = playState?.positionTicks)?.copy(
            audioTrackIndex = playState?.audioStreamIndex,
            subtitleTrackIndex = playState?.subtitleStreamIndex,
        ),
        isPaused = playState?.isPaused ?: false,
        playableMediaTypes = if (supportsMediaControl) {
            playableMediaTypes.mapNotNullTo(mutableSetOf()) { it.toPlayable() }
        } else {
            emptySet()
        },
        canSeek = playState?.canSeek ?: false,
        volume = playState?.volumeLevel?.coerceIn(0, 100),
        isMuted = playState?.isMuted ?: false,
        supportsVolume = GeneralCommandType.SET_VOLUME in commands,
        supportsMute = GeneralCommandType.MUTE in commands && GeneralCommandType.UNMUTE in commands,
        queueItemIds = queue,
        queueIndex = item?.let { queue.indexOf(it.id.toString()) } ?: -1,
        address = remoteEndPoint?.let(::hostOf),
        supportsAudioTracks = GeneralCommandType.SET_AUDIO_STREAM_INDEX in commands,
        supportsSubtitleTracks = GeneralCommandType.SET_SUBTITLE_STREAM_INDEX in commands,
        supportsText = GeneralCommandType.SEND_STRING in commands,
    )
}

private fun MediaType.toPlayable(): PlayableMediaType? = when (this) {
    MediaType.VIDEO -> PlayableMediaType.Video
    MediaType.AUDIO -> PlayableMediaType.Audio
    else -> null
}

private fun BaseItemDto.toNowPlaying(client: ApiClient, context: Context, positionTicks: Long?): NowPlaying {
    val isChannel = type == BaseItemKind.TV_CHANNEL
    // For a channel, the program on air is filled in later from the guide (see withProgramsOnAir).
    val title = name ?: context.getString(R.string.unknown_title)
    val subtitle = when (type) {
        BaseItemKind.TV_CHANNEL -> context.getString(R.string.live_tv)
        BaseItemKind.EPISODE -> {
            val episode = if (parentIndexNumber != null && indexNumber != null) {
                "S${parentIndexNumber}E$indexNumber"
            } else {
                null
            }
            listOfNotNull(seriesName, episode).joinToString(" · ")
        }
        BaseItemKind.AUDIO -> {
            val artist = artists?.takeIf { it.isNotEmpty() }?.joinToString() ?: albumArtist
            listOfNotNull(artist, album).joinToString(" · ")
        }
        else -> productionYear?.toString()
    }

    // The item's own art, else its series poster or album cover.
    fun url(id: UUID, tag: String) =
        client.imageApi.getItemImageUrl(itemId = id, imageType = ImageType.PRIMARY, maxWidth = 800, tag = tag)
    val ownTag = imageTags?.get(ImageType.PRIMARY)
    val (imageUrl, aspect) = when {
        ownTag != null -> url(id, ownTag) to when (type) {
            BaseItemKind.AUDIO, BaseItemKind.MUSIC_ALBUM -> 1f
            BaseItemKind.EPISODE, BaseItemKind.TV_CHANNEL, BaseItemKind.VIDEO -> 16f / 9f
            else -> primaryImageAspectRatio?.toFloat()?.takeIf { it > 0f } ?: (2f / 3f)
        }
        seriesId != null && seriesPrimaryImageTag != null -> url(seriesId!!, seriesPrimaryImageTag!!) to 2f / 3f
        albumId != null && albumPrimaryImageTag != null -> url(albumId!!, albumPrimaryImageTag!!) to 1f
        else -> null to 16f / 9f
    }

    return NowPlaying(
        itemId = id.toString(),
        title = title,
        subtitle = subtitle?.takeIf { it.isNotBlank() },
        imageUrl = imageUrl,
        imageAspectRatio = aspect,
        mediaType = mediaType.toPlayable() ?: if (isChannel) PlayableMediaType.Video else null,
        isLive = isChannel,
        channelName = name.takeIf { isChannel },
        positionTicks = positionTicks ?: 0L,
        runtimeTicks = runTimeTicks?.takeIf { !isChannel && it > 0 },
        audioTracks = mediaStreams.orEmpty().tracks(MediaStreamType.AUDIO),
        subtitleTracks = mediaStreams.orEmpty().tracks(MediaStreamType.SUBTITLE),
    )
}

private fun List<MediaStream>.tracks(type: MediaStreamType): List<MediaTrack> = filter { it.type == type }.map {
    MediaTrack(
        index = it.index,
        title = it.displayTitle ?: it.title ?: it.language ?: it.codec ?: "#${it.index}",
        isDefault = it.isDefault,
    )
}
