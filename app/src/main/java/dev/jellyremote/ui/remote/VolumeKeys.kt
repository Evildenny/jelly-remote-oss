package dev.jellyremote.ui.remote

/**
 * Lets the open remote screen take the phone's volume buttons. [MainActivity][dev.jellyremote.MainActivity]
 * offers key presses here first; the handler gets +/- a step and returns false to leave the press to Android.
 */
object VolumeKeys {
    const val STEP = 5

    @Volatile
    var handler: ((delta: Int) -> Boolean)? = null
}
