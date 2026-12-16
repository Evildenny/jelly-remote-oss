package dev.jellyremote.util

/** Jellyfin positions are in .NET ticks: 10,000 per millisecond. */
const val TICKS_PER_MILLISECOND = 10_000L

/** Formats ticks as `m:ss` or `h:mm:ss`. */
fun formatTicks(ticks: Long): String {
    val totalSeconds = (ticks / TICKS_PER_MILLISECOND / 1000).coerceAtLeast(0)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
    }
}

/** Formats a runtime as `1h 52m` or `47m`. */
fun formatRuntime(ticks: Long): String {
    val totalMinutes = (ticks / TICKS_PER_MILLISECOND / 60_000).coerceAtLeast(1)
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return if (hours > 0) "${hours}h ${minutes}m" else "${minutes}m"
}
