package dev.jellyremote

/** What differs between the Jellyfin and Emby builds, outside the server API itself. */
object ServerBrand {
    const val NAME = "Jellyfin"
    const val APP_NAME = "Jelly Remote"

    /** Jellyfin's apps all take live TV from a remote. */
    fun ignoresRemoteLiveTv(client: String): Boolean = false

    /** Jellyfin's default port, and the TrueNAS SCALE app's default. */
    val DEFAULT_PORTS = listOf(8096, 30013)

    /** Whether `/System/Info/Public`'s ProductName is this kind of server. */
    fun isThisServer(productName: String?): Boolean = productName?.contains("Jellyfin", ignoreCase = true) == true
}
