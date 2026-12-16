package dev.jellyremote.data.remote

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.jellyremote.R
import dev.jellyremote.data.api.AuthenticatedApi
import dev.jellyremote.data.auth.LoginStore
import dev.jellyremote.data.emby.EmbyClient
import dev.jellyremote.data.emby.EmbyItem
import dev.jellyremote.data.emby.EmbyMediaStream
import dev.jellyremote.data.emby.EmbySession
import dev.jellyremote.data.emby.EmbySocketMessage
import dev.jellyremote.data.emby.toLocalDateTime
import dev.jellyremote.data.library.PlayableMediaType
import dev.jellyremote.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlinx.serialization.serializer
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.IOException
import java.time.LocalDateTime
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class EmbyRemoteControlRepository @Inject constructor(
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
            if (login == null) emit(emptyList()) else emitAll(liveSessions())
        }
        .distinctUntilChanged()
        .shareIn(scope, SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000), replay = 1)

    private fun liveSessions(): Flow<List<RemoteSession>> = flow {
        // Show something straight away; the socket's first message can take a second.
        getControllableSessions().onSuccess { emit(it) }
        // This app's own session would otherwise be offered to other remotes as a place to play.
        api.call {
            post("Sessions/Capabilities", mapOf("SupportsMediaControl" to false, "PlayableMediaTypes" to "", "SupportedCommands" to ""))
        }
        emitAll(
            socketSessions().map { sessions ->
                sessions.toControllable(api.client).withProgramsOnAir().sortedForDisplay()
            },
        )
    }
        .flowOn(Dispatchers.IO)
        .retryWhen { cause, _ ->
            Log.w(TAG, "Session updates failed; retrying", cause)
            delay(RETRY_DELAY_MS)
            true
        }

    /**
     * Emby's WebSocket, asked for session updates every [SESSIONS_INTERVAL_MS]. Completes with an error
     * when the socket closes, so the caller reconnects.
     */
    private fun socketSessions(): Flow<List<EmbySession>> = callbackFlow {
        val client = api.client
        val sessionsSerializer = ListSerializer(serializer<EmbySession>())
        val socket = client.openWebSocket(object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(message("SessionsStart", "0,$SESSIONS_INTERVAL_MS"))
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val message = runCatching { client.decode(serializer<EmbySocketMessage>(), text) }.getOrNull() ?: return
                if (message.messageType == "Sessions" && message.data != null) {
                    runCatching { EmbyClient.json.decodeFromJsonElement(sessionsSerializer, message.data) }
                        .onSuccess { trySend(it) }
                        .onFailure { Log.w(TAG, "Unreadable sessions message", it) }
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                close(IOException("Socket closed: $code $reason"))
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                close(t)
            }
        })
        // Emby drops sockets that stay quiet; say we're still here.
        val keepAlive = launch {
            while (true) {
                delay(KEEP_ALIVE_MS)
                socket.send(message("KeepAlive", null))
            }
        }
        awaitClose {
            keepAlive.cancel()
            socket.send(message("SessionsStop", null))
            socket.close(NORMAL_CLOSURE, null)
        }
    }

    private fun message(type: String, data: String?): String = buildJsonObject {
        put("MessageType", type)
        if (data != null) put("Data", data)
    }.toString()

    override fun observeSession(deviceId: String): Flow<RemoteSession?> =
        sessions.map { list -> list.firstOrNull { it.deviceId == deviceId } }.distinctUntilChanged()

    override suspend fun getControllableSessions(): Result<List<RemoteSession>> = api.call { login ->
        fetchSessions(login.userId, deviceId = null)
    }.map { it.withProgramsOnAir().sortedForDisplay() }

    override suspend fun getSession(deviceId: String): Result<RemoteSession?> = api.call { login ->
        fetchSessions(login.userId, deviceId = deviceId).firstOrNull()
    }.map { session -> session?.let { listOf(it).withProgramsOnAir().first() } }

    private fun EmbyClient.fetchSessions(userId: String, deviceId: String?): List<RemoteSession> =
        // No ActiveWithinSeconds: an app left idle on a TV only sends keep-alives, which Emby doesn't
        // count as activity, so the TV dropped out after 16 minutes though its app was open.
        get<List<EmbySession>>(
            "Sessions",
            mapOf("ControllableByUserId" to userId, "DeviceId" to deviceId),
        ).toControllable(this)

    /** What the guide has on a channel, and until when that answer holds. */
    private data class OnAir(val name: String?, val start: LocalDateTime?, val end: LocalDateTime?, val validUntil: LocalDateTime)

    private val onAirByChannel = ConcurrentHashMap<String, OnAir>()

    /** Channels whose lookup just failed, and when to try again: not on every update, a second apart. */
    private val onAirRetryAt = ConcurrentHashMap<String, LocalDateTime>()

    /** Fills in the program on air for devices watching live TV, from the guide, once per program. */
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
            val program = get<EmbyItem>("LiveTv/Channels/$channelId", mapOf("UserId" to login.userId)).currentProgram
            val end = program?.endDate?.toLocalDateTime()?.takeIf { it.isAfter(now) }
            OnAir(
                name = program?.name.takeIf { end != null },
                start = program?.startDate?.toLocalDateTime().takeIf { end != null },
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

    override suspend fun send(sessionId: String, command: PlaybackCommand): Result<Unit> = api.call {
        fun playstate(name: String, query: Map<String, Any?> = emptyMap()) = post("Sessions/$sessionId/Playing/$name", query)
        fun general(name: String, arguments: Map<String, String> = emptyMap()) = post(
            "Sessions/$sessionId/Command",
            jsonBody = buildJsonObject {
                put("Name", name)
                putJsonObject("Arguments") { arguments.forEach { (key, value) -> put(key, value) } }
            }.toString(),
        )
        when (command) {
            PlaybackCommand.PlayPause -> playstate("PlayPause")
            PlaybackCommand.Play -> playstate("Unpause")
            PlaybackCommand.Pause -> playstate("Pause")
            PlaybackCommand.Stop -> playstate("Stop")
            PlaybackCommand.Next -> playstate("NextTrack")
            PlaybackCommand.Previous -> playstate("PreviousTrack")
            is PlaybackCommand.SeekTo -> playstate("Seek", mapOf("SeekPositionTicks" to command.positionTicks.coerceAtLeast(0L)))
            is PlaybackCommand.SetVolume -> general("SetVolume", mapOf("Volume" to command.volume.coerceIn(0, 100).toString()))
            is PlaybackCommand.SetMuted -> general(if (command.muted) "Mute" else "Unmute")
            is PlaybackCommand.SetAudioTrack -> general("SetAudioStreamIndex", mapOf("Index" to command.index.toString()))
            is PlaybackCommand.SendText -> general("SendString", mapOf("String" to command.text))
            is PlaybackCommand.SetSubtitleTrack -> general("SetSubtitleStreamIndex", mapOf("Index" to command.index.toString()))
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
        post(
            "Sessions/$sessionId/Playing",
            mapOf(
                "PlayCommand" to when (mode) {
                    PlayMode.Now -> "PlayNow"
                    PlayMode.Next -> "PlayNext"
                    PlayMode.Last -> "PlayLast"
                },
                "ItemIds" to itemIds,
                "StartIndex" to startIndex.takeIf { it > 0 },
                "StartPositionTicks" to startPositionTicks?.takeIf { it > 0 },
            ),
        )
    }

    override suspend fun transfer(from: RemoteSession, to: RemoteSession): Result<Unit> {
        val playing = from.nowPlaying
            ?: return Result.failure(TransferException(TransferException.Reason.NothingPlaying, from.deviceName))
        if (!to.canPlay(playing.mediaType)) {
            return Result.failure(TransferException(TransferException.Reason.CantPlay, to.deviceName))
        }
        // Emby doesn't say what else is queued, so only the current item moves.
        val position = if (playing.isLive) null else from.positionTicksAt()
        return play(to.sessionId, listOf(playing.itemId), startIndex = 0, startPositionTicks = position)
            .onSuccess {
                selectDevice(to.deviceId)
                // Started on the new device: stopping the old one is best-effort.
                send(from.sessionId, PlaybackCommand.Stop)
                    .onFailure { Log.w(TAG, "Couldn't stop ${from.deviceName} after moving playback", it) }
            }
    }

    private fun List<EmbySession>.toControllable(client: EmbyClient): List<RemoteSession> =
        filter { it.supportsRemoteControl == true && it.deviceId != client.deviceId }
            .mapNotNull { it.toRemoteSession(client, context) }

    private fun List<RemoteSession>.sortedForDisplay(): List<RemoteSession> = sortedWith(
        compareByDescending<RemoteSession> { it.nowPlaying != null }.thenBy { it.deviceName.lowercase() },
    )

    private companion object {
        const val TAG = "RemoteControl"
        const val RETRY_DELAY_MS = 3_000L
        const val NO_GUIDE_RECHECK_MINUTES = 5L
        const val FAILED_LOOKUP_RETRY_MINUTES = 1L
        const val SESSIONS_INTERVAL_MS = 1_500
        const val KEEP_ALIVE_MS = 30_000L
        const val NORMAL_CLOSURE = 1000
    }
}

private fun EmbySession.toRemoteSession(client: EmbyClient, context: Context): RemoteSession? {
    val sessionId = id ?: return null
    val commands = supportedCommands.orEmpty().toSet()
    val item = nowPlayingItem
    // Emby lists sessions that take commands but can't play anything with no media types.
    val playable = playableMediaTypes.orEmpty().mapNotNullTo(mutableSetOf()) { it.toPlayable() }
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
        playableMediaTypes = playable,
        canSeek = playState?.canSeek ?: false,
        volume = playState?.volumeLevel?.coerceIn(0, 100),
        isMuted = playState?.isMuted ?: false,
        supportsVolume = "SetVolume" in commands,
        supportsMute = "Mute" in commands && "Unmute" in commands,
        queueItemIds = emptyList(),
        queueIndex = if (item != null) playlistIndex ?: -1 else -1,
        queueLength = if (item != null) playlistLength ?: 0 else 0,
        address = remoteEndPoint?.let(::hostOf),
        supportsAudioTracks = "SetAudioStreamIndex" in commands,
        supportsSubtitleTracks = "SetSubtitleStreamIndex" in commands,
        supportsText = "SendString" in commands,
    )
}

private fun String.toPlayable(): PlayableMediaType? = when (this) {
    "Video" -> PlayableMediaType.Video
    "Audio" -> PlayableMediaType.Audio
    else -> null
}

private fun EmbyItem.toNowPlaying(client: EmbyClient, context: Context, positionTicks: Long?): NowPlaying {
    val isChannel = type == "TvChannel"
    val title = name ?: context.getString(R.string.unknown_title)
    val subtitle = when (type) {
        "TvChannel" -> context.getString(R.string.live_tv)
        "Episode" -> {
            val episode = if (parentIndexNumber != null && indexNumber != null) "S${parentIndexNumber}E$indexNumber" else null
            listOfNotNull(seriesName, episode).joinToString(" · ")
        }
        "Audio" -> {
            val artist = artists?.takeIf { it.isNotEmpty() }?.joinToString() ?: albumArtist
            listOfNotNull(artist, album).joinToString(" · ")
        }
        else -> productionYear?.toString()
    }

    // The item's own art, else its series poster or album cover.
    val ownTag = primaryImageTag
    val (imageUrl, aspect) = when {
        ownTag != null -> client.imageUrl(id, ownTag, 800) to when (type) {
            "Audio", "MusicAlbum" -> 1f
            "Episode", "TvChannel", "Video" -> 16f / 9f
            else -> primaryImageAspectRatio?.toFloat()?.takeIf { it > 0f } ?: (2f / 3f)
        }
        seriesId != null && seriesPrimaryImageTag != null -> client.imageUrl(seriesId, seriesPrimaryImageTag, 800) to 2f / 3f
        albumId != null && albumPrimaryImageTag != null -> client.imageUrl(albumId, albumPrimaryImageTag, 800) to 1f
        else -> null to 16f / 9f
    }

    return NowPlaying(
        itemId = id,
        title = title,
        subtitle = subtitle?.takeIf { it.isNotBlank() },
        imageUrl = imageUrl,
        imageAspectRatio = aspect,
        mediaType = mediaType?.toPlayable() ?: if (isChannel) PlayableMediaType.Video else null,
        isLive = isChannel,
        channelName = name.takeIf { isChannel },
        positionTicks = positionTicks ?: 0L,
        runtimeTicks = runTimeTicks?.takeIf { !isChannel && it > 0 },
        audioTracks = mediaStreams.orEmpty().tracks("Audio"),
        subtitleTracks = mediaStreams.orEmpty().tracks("Subtitle"),
    )
}

private fun List<EmbyMediaStream>.tracks(type: String): List<MediaTrack> = filter { it.type == type }.map {
    MediaTrack(
        index = it.index,
        title = it.displayTitle ?: it.title ?: it.language ?: it.codec ?: "#${it.index}",
        isDefault = it.isDefault == true,
    )
}
