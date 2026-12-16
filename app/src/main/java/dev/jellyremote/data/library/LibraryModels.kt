package dev.jellyremote.data.library

/** What a device can play. Mirrors the server's media types that matter for remote playback. */
enum class PlayableMediaType { Video, Audio }

enum class MediaKind { Movie, Series, Season, Episode, Album, Track, Video, Collection, Folder, Other }

/** [LiveTv] opens the channel guide instead of a browse grid. */
enum class LibraryType { Movies, Shows, Music, LiveTv, Other }

data class Library(
    val id: String,
    val name: String,
    val type: LibraryType,
    val imageUrl: String?,
)

/** A browsable or playable thing, already shaped for display. */
data class MediaItem(
    val id: String,
    val name: String,
    val kind: MediaKind,
    /** Short secondary line, e.g. "2019", "S1E3 · Pilot show name" or an artist. */
    val subtitle: String?,
    val overview: String?,
    val imageUrl: String?,
    /** Width / height of [imageUrl]: 2:3 posters, 1:1 album art, 16:9 episode stills. */
    val imageAspectRatio: Float,
    val runtimeTicks: Long?,
    val resumePositionTicks: Long,
    val isPlayed: Boolean,
    val playableMediaType: PlayableMediaType?,
    val productionYear: Int?,
    val officialRating: String?,
    /** Track or episode number, where it applies. */
    val indexNumber: Int?,
    val seriesId: String?,
    val seasonId: String?,
) {
    /** Can be sent to a device as-is. Albums play via their tracks instead. */
    val isPlayable: Boolean get() = playableMediaType != null && kind != MediaKind.Album

    val canResume: Boolean get() = resumePositionTicks > 0 && !isPlayed

    /** 0..1 progress for a resume bar, or null. */
    val resumeProgress: Float?
        get() {
            val runtime = runtimeTicks ?: return null
            if (!canResume || runtime <= 0) return null
            return (resumePositionTicks.toFloat() / runtime).coerceIn(0f, 1f)
        }
}

data class ItemPage(
    val items: List<MediaItem>,
    val totalCount: Int,
)
