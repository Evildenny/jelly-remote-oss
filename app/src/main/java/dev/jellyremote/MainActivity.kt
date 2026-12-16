package dev.jellyremote

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import dagger.hilt.android.AndroidEntryPoint
import androidx.compose.runtime.CompositionLocalProvider
import dev.jellyremote.edition.Edition
import dev.jellyremote.edition.LocalEdition
import dev.jellyremote.playback.RemotePlaybackService
import dev.jellyremote.ui.navigation.AppRoot
import dev.jellyremote.ui.remote.VolumeKeys
import dev.jellyremote.ui.theme.JellyRemoteTheme
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var edition: Edition

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            JellyRemoteTheme {
                CompositionLocalProvider(LocalEdition provides edition) {
                    AppRoot()
                }
            }
        }
    }

    @OptIn(UnstableApi::class)
    override fun onStart() {
        super.onStart()
        // Puts what the selected device is playing in the notification and on the lock screen. Started
        // while the app is visible, as Android requires; it keeps itself running while something plays.
        startService(Intent(this, RemotePlaybackService::class.java))
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val delta = when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> VolumeKeys.STEP
            KeyEvent.KEYCODE_VOLUME_DOWN -> -VolumeKeys.STEP
            else -> return super.onKeyDown(keyCode, event)
        }
        return VolumeKeys.handler?.invoke(delta) == true || super.onKeyDown(keyCode, event)
    }
}
