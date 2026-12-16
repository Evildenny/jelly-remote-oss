package dev.jellyremote.ui

// What a FakeTv received, in the server's own command names ("PlayNow", "Seek", "Mute"...), which
// Jellyfin and Emby share, so the end-to-end tests run against either.

data class FakePlay(
    val playCommand: String,
    val itemIds: List<String>,
    val startIndex: Int?,
    val startPositionTicks: Long?,
)

data class FakePlaystate(val command: String, val seekPositionTicks: Long?)

data class FakeGeneralCommand(val name: String, val arguments: Map<String, String?>)
