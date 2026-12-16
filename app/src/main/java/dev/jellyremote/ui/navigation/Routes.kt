package dev.jellyremote.ui.navigation

import kotlinx.serialization.Serializable

@Serializable
data object ServersRoute

@Serializable
data class LoginRoute(
    val serverName: String,
    val serverAddress: String,
)

@Serializable
data object DevicesRoute

@Serializable
data class RemoteRoute(
    val deviceId: String,
    val deviceName: String,
)

@Serializable
data object LibraryRoute

@Serializable
data class BrowseRoute(
    val libraryId: String,
    val title: String,
    /** A [dev.jellyremote.data.library.LibraryType] name. */
    val libraryType: String,
)

@Serializable
data class ItemRoute(
    val itemId: String,
    /** Shown in the top bar while the item loads. */
    val title: String,
)

@Serializable
data object SearchRoute

@Serializable
data object LiveTvRoute
