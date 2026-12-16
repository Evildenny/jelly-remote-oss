package dev.jellyremote.edition

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import dev.jellyremote.data.livetv.Channel
import dev.jellyremote.data.livetv.Program
import dev.jellyremote.data.remote.RemoteSession
import dev.jellyremote.ui.livetv.LiveTvUiState

/**
 * What an edition of the app adds to the shared screens.
 *
 * The open-source edition adds nothing ([OpenSourceEdition]). The Google Play edition, whose code
 * isn't in the open-source repository, adds the Pro features here: the TV remote, the Live TV guide
 * grid, the TV keyboard, Live TV recordings, and Watch on phone / Send to.
 */
interface Edition {
    /** Adds the edition's own screens to the app's navigation graph. */
    fun NavGraphBuilder.destinations(navController: NavHostController)

    /**
     * The extras on the remote screen for [deviceId]. [positionTicks] is where playback is now;
     * [showMessage] shows a snackbar.
     */
    @Composable
    fun rememberRemoteExtras(
        deviceId: String,
        deviceName: String,
        session: RemoteSession?,
        positionTicks: () -> Long,
        showMessage: (String) -> Unit,
    ): RemoteExtras

    /** The extras at the end of the device list. [refresh] asks the server for the list again. */
    @Composable
    fun rememberDevicesExtras(
        devices: List<RemoteSession>,
        isLoading: Boolean,
        showMessage: (String) -> Unit,
        refresh: () -> Unit,
    ): DevicesExtras

    /**
     * The extras on the Live TV screen. [isLoading] is true while the screen loads or refreshes;
     * [onGuideChanged] reloads the guide and returns once it has.
     */
    @Composable
    fun rememberLiveTvExtras(
        isLoading: Boolean,
        onGuideChanged: suspend () -> Unit,
        showMessage: (String) -> Unit,
    ): LiveTvExtras
}

/** Extras on the remote screen. Every member has a do-nothing default. */
interface RemoteExtras {
    /** There's something to show for the device while its app is closed (a TV box remote, say). */
    val showsWhileAppClosed: Boolean get() = false

    /** Whether the edition looks after the device's volume, so the screen needn't point to the TV's own remote. */
    val handlesVolume: Boolean get() = false

    /** Whether [OpenAppButton] can bring the closed app up on the TV. */
    val canOpenApp: Boolean get() = false

    /** "This phone" in the Move to dialog, when the phone can take over playback. */
    val moveToPhone: (() -> Unit)? get() = null

    /** Takes the phone's volume keys first; false leaves them to the device's own volume. */
    fun adjustVolume(delta: Int): Boolean = false

    /** Icons at the end of the top bar. */
    @Composable fun TopBarActions() = Unit

    /** At the top of the screen's content. */
    @Composable fun Header() = Unit

    /** Under "the app isn't open", when [canOpenApp]. */
    @Composable fun OpenAppButton() = Unit

    /** Beside the sleep timer and track buttons. */
    @Composable fun PlaybackButtons(enabled: Boolean) = Unit

    /** Under the playback controls. [isTv] says the device looks like a TV. */
    @Composable fun Footer(isTv: Boolean) = Unit
}

/** Extras in the device list. */
interface DevicesExtras {
    /** Whether [items] adds anything, so the list isn't empty. */
    val hasItems: Boolean get() = false

    fun LazyListScope.items() = Unit
}

/** Extras on the Live TV screen. */
interface LiveTvExtras {
    /** Whether the guide grid is showing instead of the channel list. */
    val showsGuide: Boolean get() = false

    /** Icons in the top bar. */
    @Composable fun TopBarActions() = Unit

    /** The guide grid, shown when [showsGuide]. */
    @Composable
    fun Guide(state: LiveTvUiState, onSelect: (Channel, Program?) -> Unit) = Unit

    /** Under a program in its channel's dialog. */
    @Composable fun ProgramActions(program: Program) = Unit
}

/** The open-source edition: the shared app as it is. */
object OpenSourceEdition : Edition {
    private object NoRemoteExtras : RemoteExtras
    private object NoDevicesExtras : DevicesExtras
    private object NoLiveTvExtras : LiveTvExtras

    override fun NavGraphBuilder.destinations(navController: NavHostController) = Unit

    @Composable
    override fun rememberRemoteExtras(
        deviceId: String,
        deviceName: String,
        session: RemoteSession?,
        positionTicks: () -> Long,
        showMessage: (String) -> Unit,
    ): RemoteExtras = NoRemoteExtras

    @Composable
    override fun rememberDevicesExtras(
        devices: List<RemoteSession>,
        isLoading: Boolean,
        showMessage: (String) -> Unit,
        refresh: () -> Unit,
    ): DevicesExtras = NoDevicesExtras

    @Composable
    override fun rememberLiveTvExtras(
        isLoading: Boolean,
        onGuideChanged: suspend () -> Unit,
        showMessage: (String) -> Unit,
    ): LiveTvExtras = NoLiveTvExtras
}

/** The edition the app runs as; the activity provides the one Hilt binds. */
val LocalEdition = staticCompositionLocalOf<Edition> { OpenSourceEdition }

/** The app's navigation, for an edition's extras to open their own screens. Read only by those extras. */
val LocalNavController = staticCompositionLocalOf<NavHostController> { error("No NavHostController provided") }
