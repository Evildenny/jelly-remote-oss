package dev.jellyremote.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import dev.jellyremote.edition.LocalEdition
import dev.jellyremote.edition.LocalNavController
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import dev.jellyremote.data.auth.AuthState
import dev.jellyremote.ui.common.FullScreenLoading
import dev.jellyremote.data.library.LibraryType
import dev.jellyremote.data.library.MediaItem
import dev.jellyremote.data.remote.RemoteSession
import dev.jellyremote.ui.devices.DevicesScreen
import dev.jellyremote.ui.library.BrowseScreen
import dev.jellyremote.ui.library.ItemScreen
import dev.jellyremote.ui.library.LibraryHomeScreen
import dev.jellyremote.ui.library.SearchScreen
import dev.jellyremote.ui.livetv.LiveTvScreen
import dev.jellyremote.ui.login.LoginScreen
import dev.jellyremote.ui.remote.RemoteScreen
import dev.jellyremote.ui.servers.ServersScreen

@Composable
fun AppRoot(viewModel: MainViewModel = hiltViewModel()) {
    val authState by viewModel.authState.collectAsStateWithLifecycle()
    when (authState) {
        AuthState.Unknown -> FullScreenLoading()
        else -> AppNavHost(isLoggedIn = authState is AuthState.LoggedIn)
    }
}

/**
 * Signing in and out is driven by [AuthState]: screens never navigate across the auth boundary
 * themselves, so a revoked token anywhere in the app lands the user back on server selection.
 */
@Composable
private fun AppNavHost(
    isLoggedIn: Boolean,
    navController: NavHostController = rememberNavController(),
) {
    val startDestination: Any = remember { if (isLoggedIn) DevicesRoute else ServersRoute }

    LaunchedEffect(isLoggedIn) {
        val destination = navController.currentBackStackEntry?.destination ?: return@LaunchedEffect
        val onAuthScreens = destination.hasRoute<ServersRoute>() || destination.hasRoute<LoginRoute>()
        val target: Any? = when {
            isLoggedIn && onAuthScreens -> DevicesRoute
            !isLoggedIn && !onAuthScreens -> ServersRoute
            else -> null
        }
        if (target != null) {
            navController.navigate(target) {
                popUpTo(navController.graph.id) { inclusive = true }
                launchSingleTop = true
            }
        }
    }

    val edition = LocalEdition.current
    CompositionLocalProvider(LocalNavController provides navController) {
        NavHost(navController = navController, startDestination = startDestination) {
            composable<ServersRoute> {
                ServersScreen(
                    onServerChosen = { server ->
                        navController.navigate(LoginRoute(serverName = server.name, serverAddress = server.address))
                    },
                )
            }
            composable<LoginRoute> {
                LoginScreen(onBack = { navController.popBackStack() })
            }
            composable<DevicesRoute> {
                DevicesScreen(
                    onDeviceChosen = { device ->
                        navController.navigate(RemoteRoute(deviceId = device.deviceId, deviceName = device.deviceName))
                    },
                    onBrowse = { navController.navigate(LibraryRoute) },
                )
            }
            composable<RemoteRoute> {
                RemoteScreen(
                    onBack = { navController.popBackStack() },
                    onBrowse = { navController.navigate(LibraryRoute) },
                    onMovedTo = { session ->
                        // Replace this remote with the new device's, so back still goes to the device list.
                        navController.navigate(RemoteRoute(deviceId = session.deviceId, deviceName = session.deviceName)) {
                            popUpTo<DevicesRoute> { inclusive = false }
                        }
                    },
                )
            }

            // Library: browse, search and send things to the selected device.
            val openItem: (MediaItem) -> Unit = { item -> navController.navigate(ItemRoute(item.id, item.name)) }
            val chooseDevice: () -> Unit = { navController.popBackStack<DevicesRoute>(inclusive = false) }
            val showRemote: (RemoteSession) -> Unit = { session ->
                // Back from the remote returns to the device list, not into the library.
                navController.navigate(RemoteRoute(deviceId = session.deviceId, deviceName = session.deviceName)) {
                    popUpTo<DevicesRoute> { inclusive = false }
                }
            }
            composable<LibraryRoute> {
                LibraryHomeScreen(
                    onBack = { navController.popBackStack() },
                    onOpenLibrary = { library ->
                        if (library.type == LibraryType.LiveTv) {
                            navController.navigate(LiveTvRoute)
                        } else {
                            navController.navigate(BrowseRoute(library.id, library.name, library.type.name))
                        }
                    },
                    onOpenItem = openItem,
                    onSearch = { navController.navigate(SearchRoute) },
                    onChooseDevice = chooseDevice,
                )
            }
            composable<BrowseRoute> {
                BrowseScreen(
                    onBack = { navController.popBackStack() },
                    onOpenItem = openItem,
                    onSearch = { navController.navigate(SearchRoute) },
                )
            }
            composable<ItemRoute> {
                ItemScreen(
                    onBack = { navController.popBackStack() },
                    onOpenItem = openItem,
                    onPlaybackStarted = showRemote,
                    onChooseDevice = chooseDevice,
                )
            }
            composable<LiveTvRoute> {
                LiveTvScreen(
                    onBack = { navController.popBackStack() },
                    onPlaybackStarted = showRemote,
                    onChooseDevice = chooseDevice,
                )
            }
            composable<SearchRoute> {
                SearchScreen(
                    onBack = { navController.popBackStack() },
                    onOpenItem = openItem,
                )
            }
            with(edition) { destinations(navController) }
        }
    }
}
