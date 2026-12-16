package dev.jellyremote

/** What differs between the Jellyfin and Emby builds, outside the server API itself. */
object ServerBrand {
    const val NAME = "Emby"
    const val APP_NAME = "Remote for Emby"

    /**
     * Whether the app a session reports ([RemoteSession.client]) ignores live TV sent from a remote.
     * Emby for Android TV (also on Fire TV) calls itself "AndroidTv", and drops channels and programs.
     */
    fun ignoresRemoteLiveTv(client: String): Boolean = client.equals("AndroidTv", ignoreCase = true)

    /** Emby's default port, and the TrueNAS SCALE app's default. */
    val DEFAULT_PORTS = listOf(8096, 9096)

    /**
     * Whether `/System/Info/Public` came from Emby. Emby doesn't send a ProductName; Jellyfin, which
     * answers the same request, says "Jellyfin Server".
     */
    fun isThisServer(productName: String?): Boolean = productName.isNullOrBlank() || productName.contains("Emby", ignoreCase = true)
}
