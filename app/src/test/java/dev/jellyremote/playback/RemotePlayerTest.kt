package dev.jellyremote.playback

import android.os.Looper
import androidx.media3.common.DeviceInfo
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.jellyremote.data.library.PlayableMediaType
import dev.jellyremote.data.remote.NowPlaying
import dev.jellyremote.data.remote.PlayMode
import dev.jellyremote.data.remote.PlaybackCommand
import dev.jellyremote.data.remote.RemoteControlRepository
import dev.jellyremote.data.remote.RemoteSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The notification / lock-screen player, against a fake device: what it shows and what it sends. */
@UnstableApi
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class RemotePlayerTest {

    private val device = MutableStateFlow<RemoteSession?>(null)
    private val repository = RecordingRepository(device)
    private lateinit var scope: CoroutineScope
    private lateinit var player: RemotePlayer

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        player = RemotePlayer(repository, scope, target = device)
    }

    @After
    fun tearDown() {
        player.release()
        scope.cancel()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun playing(
        isPaused: Boolean = false,
        queue: List<String> = listOf("a", "b", "c"),
        queueIndex: Int = 1,
        isLive: Boolean = false,
    ) = RemoteSession(
        sessionId = "session1",
        deviceId = "tv",
        deviceName = "Living Room TV",
        client = "Jellyfin Android TV",
        userName = "test",
        nowPlaying = NowPlaying(
            itemId = queue.getOrElse(queueIndex) { "a" },
            title = "Big Buck Bunny",
            subtitle = "2008",
            imageUrl = "http://server/Items/b/Images/Primary",
            imageAspectRatio = 2f / 3f,
            mediaType = PlayableMediaType.Video,
            isLive = isLive,
            positionTicks = 600_000_000L, // 1:00
            runtimeTicks = if (isLive) null else 6_000_000_000L, // 10:00
        ),
        isPaused = isPaused,
        playableMediaTypes = setOf(PlayableMediaType.Video),
        canSeek = !isLive,
        volume = 40,
        isMuted = false,
        supportsVolume = true,
        supportsMute = true,
        queueItemIds = queue,
        queueIndex = queueIndex,
    )

    @Test
    fun idleWhenNothingPlays() {
        idle()
        assertEquals(Player.STATE_IDLE, player.playbackState)
        assertTrue(player.currentTimeline.isEmpty)
    }

    @Test
    fun mirrorsTheDevice() {
        device.value = playing()
        idle()

        assertEquals(Player.STATE_READY, player.playbackState)
        assertTrue(player.isPlaying)
        assertEquals("Big Buck Bunny", player.mediaMetadata.title.toString())
        assertEquals("2008 · on Living Room TV", player.mediaMetadata.artist.toString())
        assertEquals(1, player.currentMediaItemIndex)
        assertEquals(600_000L, player.duration)
        assertTrue(player.currentPosition >= 60_000L)
        assertEquals(DeviceInfo.PLAYBACK_TYPE_REMOTE, player.deviceInfo.playbackType)
        assertEquals(40, player.deviceVolume)
        listOf(
            Player.COMMAND_SEEK_TO_NEXT,
            Player.COMMAND_SEEK_TO_PREVIOUS,
            Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
            Player.COMMAND_SET_DEVICE_VOLUME_WITH_FLAGS,
        ).forEach { assertTrue("command $it", player.isCommandAvailable(it)) }

        device.value = playing(isPaused = true)
        idle()
        assertFalse(player.isPlaying)
    }

    @Test
    fun noVolumeControlWhenTheDeviceDoesNotReportItsLevel() {
        device.value = playing().copy(volume = null)
        idle()
        // Not offered, so the phone's volume buttons keep controlling the phone.
        assertFalse(player.isCommandAvailable(Player.COMMAND_SET_DEVICE_VOLUME_WITH_FLAGS))
        assertFalse(player.isCommandAvailable(Player.COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS))
    }

    @Test
    fun oddEmbyQueueReportsDontCrash() {
        // Emby reports only a position and a length, and while a device switches items they can disagree.
        for ((index, length) in listOf(1 to 1, 0 to 0, 3 to 2, 5 to 0)) {
            device.value = playing(queue = emptyList(), queueIndex = index).copy(queueLength = length)
            idle()
            assertEquals("index $index of $length", Player.STATE_READY, player.playbackState)
            assertEquals("Big Buck Bunny", player.mediaMetadata.title.toString())
        }
        // A sound report afterwards still shows the queue.
        device.value = playing(queue = emptyList(), queueIndex = 1).copy(queueLength = 3)
        idle()
        assertEquals(1, player.currentMediaItemIndex)
        assertTrue(player.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT))
    }

    @Test
    fun liveTvCantSeek() {
        device.value = playing(isLive = true, queue = listOf("channel"), queueIndex = 0)
        idle()
        assertTrue(player.isCurrentMediaItemLive)
        assertFalse(player.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM))
        assertFalse(player.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT))
    }

    @Test
    fun controlsBecomeRemoteCommands() {
        device.value = playing()
        idle()

        player.pause()
        player.seekToNextMediaItem()
        player.seekToPreviousMediaItem()
        player.seekTo(120_000L)
        player.setDeviceVolume(55, 0)
        player.setDeviceMuted(true, 0)
        player.stop()
        idle()

        assertEquals(
            listOf(
                PlaybackCommand.Pause,
                PlaybackCommand.Next,
                PlaybackCommand.Previous,
                PlaybackCommand.SeekTo(1_200_000_000L),
                PlaybackCommand.SetVolume(55),
                PlaybackCommand.SetMuted(true),
                PlaybackCommand.Stop,
            ),
            repository.sent.map { it.second },
        )
        assertTrue(repository.sent.all { it.first == "session1" })
    }
}

/** Records commands instead of sending them. */
private class RecordingRepository(private val device: Flow<RemoteSession?>) : RemoteControlRepository {
    val sent = mutableListOf<Pair<String, PlaybackCommand>>()

    override val selectedDeviceId: Flow<String?> = flowOf("tv")
    override suspend fun selectDevice(deviceId: String?) = Unit
    override val sessions: Flow<List<RemoteSession>> = device.map { listOfNotNull(it) }
    override fun observeSession(deviceId: String): Flow<RemoteSession?> = device
    override suspend fun getControllableSessions(): Result<List<RemoteSession>> = Result.success(emptyList())
    override suspend fun getSession(deviceId: String): Result<RemoteSession?> = Result.success(null)

    override suspend fun send(sessionId: String, command: PlaybackCommand): Result<Unit> {
        sent += sessionId to command
        return Result.success(Unit)
    }

    override suspend fun play(
        sessionId: String,
        itemIds: List<String>,
        startIndex: Int,
        startPositionTicks: Long?,
        mode: PlayMode,
    ): Result<Unit> = Result.success(Unit)

    override suspend fun transfer(from: RemoteSession, to: RemoteSession): Result<Unit> = Result.success(Unit)
}
