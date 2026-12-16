package dev.jellyremote.ui

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import androidx.test.core.app.ApplicationProvider
import org.jellyfin.sdk.createJellyfin
import org.jellyfin.sdk.model.ClientInfo
import org.jellyfin.sdk.api.client.extensions.authenticateUserByName
import org.jellyfin.sdk.api.client.extensions.authenticationApi
import org.jellyfin.sdk.api.client.extensions.sessionApi
import org.jellyfin.sdk.model.DeviceInfo
import org.jellyfin.sdk.model.api.ClientCapabilitiesDto
import org.jellyfin.sdk.model.api.GeneralCommand
import org.jellyfin.sdk.model.api.GeneralCommandMessage
import org.jellyfin.sdk.model.api.GeneralCommandType
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.PlayCommand
import org.jellyfin.sdk.model.api.PlayMessage
import org.jellyfin.sdk.model.api.PlayMethod
import org.jellyfin.sdk.model.api.PlayRequest
import org.jellyfin.sdk.model.api.PlaybackOrder
import org.jellyfin.sdk.model.api.PlaybackProgressInfo
import org.jellyfin.sdk.model.api.PlaybackStartInfo
import org.jellyfin.sdk.model.api.PlaybackStopInfo
import org.jellyfin.sdk.model.api.PlaystateCommand
import org.jellyfin.sdk.model.api.PlaystateMessage
import org.jellyfin.sdk.model.api.PlaystateRequest
import org.jellyfin.sdk.model.api.QueueItem
import org.jellyfin.sdk.model.api.RepeatMode
import java.io.Closeable
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A pretend Jellyfin TV client, signed in as the test user. Jellyfin only lets remotes control clients
 * with a live WebSocket, so this keeps one open. It records every command it receives and behaves like
 * a simple player: it "plays" what it's told to, pauses, seeks, changes volume, and reports each change
 * back to the server, so the app sees it as it would a real TV.
 */
class FakeTv(
    val name: String = NAME,
    deviceId: String = DEVICE_ID,
    /** False acts like a player that advertises volume commands but never reports its level. */
    private val reportsVolume: Boolean = true,
    /** The app name the server shows for this device. */
    private val client: String = "Fake TV",
    /** False acts like a TV app that can't take typed text (the Jellyfin Android TV app). */
    private val takesText: Boolean = true,
) : Closeable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val api = createJellyfin {
        context = ApplicationProvider.getApplicationContext()
        clientInfo = ClientInfo(name = client, version = "1")
        // The SDK's default reads ANDROID_ID, which Robolectric doesn't have.
        deviceInfo = DeviceInfo(id = deviceId, name = name)
    }.createApi(
        baseUrl = TestServer.baseUrl,
        deviceInfo = DeviceInfo(id = deviceId, name = name),
    )
    private val stateLock = Mutex()

    /** Commands received, oldest first. Safe to read from any thread. */
    /** True acts like Emby for Android TV with live TV: takes play commands but never plays. */
    @Volatile var ignoresPlay: Boolean = false

    val playRequests: MutableList<FakePlay> = CopyOnWriteArrayList()
    val playstateRequests: MutableList<FakePlaystate> = CopyOnWriteArrayList()
    val generalCommands: MutableList<FakeGeneralCommand> = CopyOnWriteArrayList()

    @Volatile var queue: List<UUID> = emptyList()
        private set
    @Volatile var queueIndex: Int = -1
        private set
    @Volatile var positionTicks: Long = 0L
        private set
    @Volatile var isPaused: Boolean = false
        private set
    @Volatile var volume: Int = 60
        private set
    @Volatile var isMuted: Boolean = false
        private set
    @Volatile var audioStreamIndex: Int? = null
        private set
    @Volatile var subtitleStreamIndex: Int? = null
        private set

    val nowPlayingId: String? get() = queue.getOrNull(queueIndex)?.toString()

    fun start() = runBlocking(Dispatchers.IO) {
        val auth = api.authenticationApi.authenticateUserByName(TestServer.user!!, TestServer.password).content
        api.update(accessToken = auth.accessToken)
        scope.launch {
            api.webSocket.subscribeAll().collect { message ->
                runCatching {
                    when (message) {
                        is PlayMessage -> message.data?.let { onPlay(it) }
                        is PlaystateMessage -> message.data?.let { onPlaystate(it) }
                        is GeneralCommandMessage -> message.data?.let { onGeneralCommand(it) }
                        else -> Unit
                    }
                }.onFailure { println("FakeTv($name): ${it.message}") }
            }
        }
        delay(SOCKET_CONNECT_MS) // Let the socket connect before announcing we can be controlled.
        api.sessionApi.postFullCapabilities(
            data = ClientCapabilitiesDto(
                playableMediaTypes = listOf(MediaType.VIDEO, MediaType.AUDIO),
                supportedCommands = listOf(
                    GeneralCommandType.SET_VOLUME,
                    GeneralCommandType.MUTE,
                    GeneralCommandType.UNMUTE,
                    GeneralCommandType.TOGGLE_MUTE,
                    GeneralCommandType.VOLUME_UP,
                    GeneralCommandType.VOLUME_DOWN,
                    GeneralCommandType.SET_AUDIO_STREAM_INDEX,
                    GeneralCommandType.SET_SUBTITLE_STREAM_INDEX,
                ) + if (takesText) listOf(GeneralCommandType.SEND_STRING) else emptyList(),
                supportsMediaControl = true,
                supportsPersistentIdentifier = false,
            ),
        )
    }

    /** As if someone started [itemIds] on the TV itself. */
    fun startPlaying(itemIds: List<String>, startIndex: Int = 0, positionTicks: Long = 0L) = runBlocking(Dispatchers.IO) {
        stateLock.withLock {
            queue = itemIds.map(UUID::fromString)
            queueIndex = startIndex
            this@FakeTv.positionTicks = positionTicks
            isPaused = false
            reportStart()
        }
    }

    private suspend fun onPlay(request: PlayRequest) {
        playRequests.add(
            FakePlay(request.playCommand.serialName, request.itemIds.orEmpty().map { it.toString() }, request.startIndex, request.startPositionTicks),
        )
        if (request.playCommand != PlayCommand.PLAY_NOW) return
        if (ignoresPlay) return
        stateLock.withLock {
            queue = request.itemIds.orEmpty()
            queueIndex = request.startIndex ?: 0
            positionTicks = request.startPositionTicks ?: 0L
            isPaused = false
            reportStart()
        }
    }

    private suspend fun onPlaystate(request: PlaystateRequest) {
        playstateRequests.add(FakePlaystate(request.command.serialName, request.seekPositionTicks))
        stateLock.withLock {
            if (nowPlayingId == null) return
            when (request.command) {
                PlaystateCommand.PAUSE -> isPaused = true
                PlaystateCommand.UNPAUSE -> isPaused = false
                PlaystateCommand.PLAY_PAUSE -> isPaused = !isPaused
                PlaystateCommand.SEEK -> positionTicks = request.seekPositionTicks ?: positionTicks
                PlaystateCommand.NEXT_TRACK -> if (queueIndex < queue.lastIndex) {
                    queueIndex++
                    positionTicks = 0
                    reportStart()
                    return
                }
                PlaystateCommand.PREVIOUS_TRACK -> if (queueIndex > 0) {
                    queueIndex--
                    positionTicks = 0
                    reportStart()
                    return
                }
                PlaystateCommand.STOP -> {
                    val itemId = queue[queueIndex]
                    queue = emptyList()
                    queueIndex = -1
                    api.sessionApi.reportPlaybackStopped(
                        PlaybackStopInfo(itemId = itemId, positionTicks = positionTicks, failed = false),
                    )
                    return
                }
                else -> Unit
            }
            reportProgress()
        }
    }

    private suspend fun onGeneralCommand(command: GeneralCommand) {
        generalCommands.add(FakeGeneralCommand(command.name.serialName, command.arguments))
        stateLock.withLock {
            when (command.name) {
                GeneralCommandType.SET_VOLUME -> command.arguments["Volume"]?.toIntOrNull()?.let { volume = it }
                GeneralCommandType.MUTE -> isMuted = true
                GeneralCommandType.UNMUTE -> isMuted = false
                GeneralCommandType.TOGGLE_MUTE -> isMuted = !isMuted
                GeneralCommandType.SET_AUDIO_STREAM_INDEX -> audioStreamIndex = command.arguments["Index"]?.toIntOrNull()
                GeneralCommandType.SET_SUBTITLE_STREAM_INDEX -> subtitleStreamIndex = command.arguments["Index"]?.toIntOrNull()
                else -> return
            }
            if (nowPlayingId != null) reportProgress()
        }
    }

    private fun queueItems() = queue.mapIndexed { index, id -> QueueItem(id = id, playlistItemId = "playlistItem$index") }

    private suspend fun reportStart() {
        api.sessionApi.reportPlaybackStart(
            PlaybackStartInfo(
                itemId = queue[queueIndex],
                canSeek = true,
                isPaused = isPaused,
                isMuted = isMuted,
                positionTicks = positionTicks,
                volumeLevel = volume.takeIf { reportsVolume },
                audioStreamIndex = audioStreamIndex,
                subtitleStreamIndex = subtitleStreamIndex,
                playMethod = PlayMethod.DIRECT_PLAY,
                repeatMode = RepeatMode.REPEAT_NONE,
                playbackOrder = PlaybackOrder.DEFAULT,
                nowPlayingQueue = queueItems(),
                playlistItemId = "playlistItem$queueIndex",
            ),
        )
    }

    private suspend fun reportProgress() {
        api.sessionApi.reportPlaybackProgress(
            PlaybackProgressInfo(
                itemId = queue[queueIndex],
                canSeek = true,
                isPaused = isPaused,
                isMuted = isMuted,
                positionTicks = positionTicks,
                volumeLevel = volume.takeIf { reportsVolume },
                audioStreamIndex = audioStreamIndex,
                subtitleStreamIndex = subtitleStreamIndex,
                playMethod = PlayMethod.DIRECT_PLAY,
                repeatMode = RepeatMode.REPEAT_NONE,
                playbackOrder = PlaybackOrder.DEFAULT,
                nowPlayingQueue = queueItems(),
                playlistItemId = "playlistItem$queueIndex",
            ),
        )
    }

    override fun close() {
        runBlocking(Dispatchers.IO) {
            queue.getOrNull(queueIndex)?.let { itemId ->
                runCatching {
                    api.sessionApi.reportPlaybackStopped(PlaybackStopInfo(itemId = itemId, failed = false))
                }
            }
            runCatching { api.sessionApi.reportSessionEnded() }
        }
        scope.cancel()
    }

    companion object {
        const val NAME = "Fake TV"
        const val DEVICE_ID = "jellyremote-fake-tv"
        private const val SOCKET_CONNECT_MS = 2_000L
    }
}
