package dev.jellyremote.playback

import android.util.Log
import dev.jellyremote.data.remote.PlaybackCommand
import dev.jellyremote.data.remote.RemoteControlRepository
import dev.jellyremote.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import java.time.Duration
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Pauses a device after a while, or when what it's playing ends: falling asleep in front of the TV
 * shouldn't mean it plays all night. One timer at a time, for one device.
 *
 * The timer runs in the app's process. While the device plays, the media notification's service keeps
 * that process alive, so the timer still fires with the phone locked.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class SleepTimer @Inject constructor(
    private val remoteControl: RemoteControlRepository,
    @ApplicationScope private val scope: CoroutineScope,
) {
    sealed interface Mode {
        /** Pauses at [endsAtNanos], in [System.nanoTime] time: the clock [delay] keeps to. */
        data class At(val endsAtNanos: Long) : Mode {
            fun remainingMillis(now: Long = System.nanoTime()): Long = ((endsAtNanos - now) / 1_000_000L).coerceAtLeast(0L)
        }

        /** Pauses when the device moves on from [itemId], so the next episode or song doesn't play on. */
        data class EndOfItem(val itemId: String) : Mode
    }

    data class Active(val deviceId: String, val mode: Mode)

    private val _active = MutableStateFlow<Active?>(null)
    val active: StateFlow<Active?> = _active.asStateFlow()

    private var job: Job? = null

    fun startFor(deviceId: String, duration: Duration) {
        val mode = Mode.At(System.nanoTime() + duration.toNanos())
        start(Active(deviceId, mode)) {
            delay(duration.toMillis())
            pause(deviceId)
        }
    }

    fun startEndOfItem(deviceId: String, itemId: String) {
        start(Active(deviceId, Mode.EndOfItem(itemId))) {
            // Players stop between items for a moment, so stopping only ends the timer once it lasts.
            val movedOn = remoteControl.observeSession(deviceId)
                .transformLatest { session ->
                    val playing = session?.nowPlaying
                    if (playing == null) {
                        delay(STOPPED_GRACE_MS)
                        emit(false)
                    } else if (playing.itemId != itemId) {
                        emit(true)
                    }
                }
                .first()
            if (movedOn) pause(deviceId)
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        _active.value = null
    }

    private fun start(active: Active, block: suspend () -> Unit) {
        job?.cancel()
        _active.value = active
        job = scope.launch {
            try {
                block()
            } finally {
                // Only clear our own timer: a newer one may have replaced it.
                _active.compareAndSet(active, null)
            }
        }
    }

    /** Pauses, trying again a few times: a TV that's just starting the next item may miss the first. */
    private suspend fun pause(deviceId: String) {
        repeat(PAUSE_ATTEMPTS) { attempt ->
            if (attempt > 0) delay(PAUSE_RETRY_MS)
            val session = remoteControl.getSession(deviceId).getOrNull()
            if (session?.nowPlaying == null || session.isPaused) return
            remoteControl.send(session.sessionId, PlaybackCommand.Pause)
                .onFailure { Log.w(TAG, "Sleep timer couldn't pause ${session.deviceName}", it) }
        }
    }

    private companion object {
        const val TAG = "SleepTimer"
        const val STOPPED_GRACE_MS = 60_000L
        const val PAUSE_ATTEMPTS = 3
        const val PAUSE_RETRY_MS = 4_000L
    }
}
