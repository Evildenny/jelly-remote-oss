package dev.jellyremote.data.library

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.jellyremote.R
import dev.jellyremote.data.api.AuthenticatedApi
import dev.jellyremote.data.emby.EmbyClient
import dev.jellyremote.data.emby.EmbyItem
import dev.jellyremote.data.emby.EmbyItems
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class EmbyLibraryRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val api: AuthenticatedApi,
) : LibraryRepository {

    override suspend fun getLibraries(): Result<List<Library>> = api.call { login ->
        get<EmbyItems>("Users/${login.userId}/Views").items
            // Books and photos can't be sent to a remote player in a useful way.
            .filter { it.collectionType !in UNSUPPORTED_LIBRARIES }
            .map { view ->
                Library(
                    id = view.id,
                    name = view.name ?: context.getString(R.string.library),
                    type = when (view.collectionType) {
                        "movies" -> LibraryType.Movies
                        "tvshows" -> LibraryType.Shows
                        "music" -> LibraryType.Music
                        "livetv" -> LibraryType.LiveTv
                        else -> LibraryType.Other
                    },
                    imageUrl = view.primaryImageTag?.let { imageUrl(view.id, it, maxWidth = 600) },
                )
            }
    }

    override suspend fun getResumeItems(limit: Int): Result<List<MediaItem>> = api.call { login ->
        get<EmbyItems>(
            "Users/${login.userId}/Items/Resume",
            // Without MediaTypes, Emby's resume list comes back empty.
            mapOf("Limit" to limit, "MediaTypes" to "Video,Audio", "Fields" to FIELDS, "EnableUserData" to true),
        ).items.map { toMediaItem(it) }
    }

    override suspend fun getLibraryItems(
        libraryId: String,
        type: LibraryType,
        startIndex: Int,
        limit: Int,
    ): Result<ItemPage> = api.call { login ->
        val topLevelKinds = when (type) {
            LibraryType.Movies -> listOf("Movie")
            LibraryType.Shows -> listOf("Series")
            LibraryType.Music -> listOf("MusicAlbum")
            LibraryType.LiveTv, LibraryType.Other -> emptyList()
        }
        val result = get<EmbyItems>(
            "Users/${login.userId}/Items",
            mapOf(
                "ParentId" to libraryId,
                // Typed libraries list everything of their main kind; others are browsed folder by folder.
                "Recursive" to topLevelKinds.isNotEmpty(),
                "IncludeItemTypes" to topLevelKinds,
                "SortBy" to "SortName",
                "StartIndex" to startIndex,
                "Limit" to limit,
                "Fields" to FIELDS,
                "EnableUserData" to true,
            ),
        )
        ItemPage(items = result.items.map { toMediaItem(it) }, totalCount = result.totalRecordCount ?: result.items.size)
    }

    override suspend fun getItem(itemId: String): Result<MediaItem> = api.call { login ->
        toMediaItem(get<EmbyItem>("Users/${login.userId}/Items/$itemId", mapOf("Fields" to FIELDS)))
    }

    override suspend fun getChildren(item: MediaItem): Result<List<MediaItem>> = api.call { login ->
        val userId = login.userId
        val common = mapOf("UserId" to userId, "Fields" to FIELDS, "EnableUserData" to true)
        val children = when (item.kind) {
            MediaKind.Series -> get<EmbyItems>("Shows/${item.id}/Seasons", common).items

            MediaKind.Season -> get<EmbyItems>(
                "Shows/${checkNotNull(item.seriesId) { "Season has no series." }}/Episodes",
                common + ("SeasonId" to item.id),
            ).items

            MediaKind.Album -> get<EmbyItems>(
                "Users/$userId/Items",
                common + mapOf("ParentId" to item.id, "SortBy" to "ParentIndexNumber,IndexNumber,SortName"),
            ).items

            MediaKind.Collection, MediaKind.Folder -> get<EmbyItems>(
                "Users/$userId/Items",
                common + mapOf("ParentId" to item.id, "SortBy" to "SortName", "Limit" to MAX_FOLDER_ITEMS),
            ).items

            else -> emptyList()
        }
        children.map { toMediaItem(it) }
    }

    override suspend fun search(query: String, limit: Int): Result<List<MediaItem>> = api.call { login ->
        get<EmbyItems>(
            "Users/${login.userId}/Items",
            mapOf(
                "SearchTerm" to query,
                "Recursive" to true,
                "IncludeItemTypes" to SEARCHABLE_KINDS,
                "Limit" to limit,
                "Fields" to FIELDS,
                "EnableUserData" to true,
            ),
        ).items.map { toMediaItem(it) }
    }

    private fun EmbyClient.toMediaItem(dto: EmbyItem): MediaItem {
        val kind = mediaKindOf(dto.type)

        // Fall back to the parent's art: episodes without stills use the series poster, tracks the album cover.
        val ownTag = dto.primaryImageTag
        val (imageUrl, aspectRatio) = when {
            ownTag != null -> imageUrl(dto.id, ownTag, 400) to defaultAspect(kind, dto.primaryImageAspectRatio)
            kind == MediaKind.Episode && dto.seriesId != null && dto.seriesPrimaryImageTag != null ->
                imageUrl(dto.seriesId, dto.seriesPrimaryImageTag, 400) to POSTER
            kind == MediaKind.Track && dto.albumId != null && dto.albumPrimaryImageTag != null ->
                imageUrl(dto.albumId, dto.albumPrimaryImageTag, 400) to SQUARE
            else -> null to defaultAspect(kind, null)
        }

        val subtitle = when (kind) {
            MediaKind.Episode -> listOfNotNull(dto.seriesName, episodeCode(dto)).joinToString(" · ")
            MediaKind.Track, MediaKind.Album -> dto.albumArtist ?: dto.artists?.firstOrNull()
            MediaKind.Season -> dto.seriesName
            else -> dto.productionYear?.toString()
        }

        val playable = when (dto.mediaType) {
            "Video" -> PlayableMediaType.Video
            "Audio" -> PlayableMediaType.Audio
            else -> if (kind == MediaKind.Album) PlayableMediaType.Audio else null
        }

        return MediaItem(
            id = dto.id,
            name = dto.name ?: context.getString(R.string.untitled),
            kind = kind,
            subtitle = subtitle?.takeIf { it.isNotBlank() },
            overview = dto.overview?.takeIf { it.isNotBlank() },
            imageUrl = imageUrl,
            imageAspectRatio = aspectRatio,
            runtimeTicks = dto.runTimeTicks,
            resumePositionTicks = dto.userData?.playbackPositionTicks ?: 0L,
            isPlayed = dto.userData?.played ?: false,
            playableMediaType = playable,
            productionYear = dto.productionYear,
            officialRating = dto.officialRating,
            indexNumber = dto.indexNumber,
            seriesId = dto.seriesId,
            seasonId = dto.seasonId,
        )
    }

    private fun episodeCode(dto: EmbyItem): String? {
        val season = dto.parentIndexNumber ?: return null
        val episode = dto.indexNumber ?: return null
        return "S${season}E$episode"
    }

    private fun defaultAspect(kind: MediaKind, reported: Double?): Float = reported?.toFloat()?.takeIf { it > 0f }
        ?: when (kind) {
            MediaKind.Album, MediaKind.Track -> SQUARE
            MediaKind.Episode, MediaKind.Video -> WIDE
            else -> POSTER
        }

    private companion object {
        const val POSTER = 2f / 3f
        const val SQUARE = 1f
        const val WIDE = 16f / 9f
        const val MAX_FOLDER_ITEMS = 500

        val FIELDS = listOf("Overview", "PrimaryImageAspectRatio", "ChildCount", "ProductionYear", "OfficialRating")
        val UNSUPPORTED_LIBRARIES = setOf("books", "photos")
        val SEARCHABLE_KINDS = listOf("Movie", "Series", "Episode", "MusicAlbum", "Audio", "MusicVideo", "Video", "BoxSet")
    }
}

/** Emby's item Type, as the app's kinds. */
internal fun mediaKindOf(type: String?): MediaKind = when (type) {
    "Movie" -> MediaKind.Movie
    "Series" -> MediaKind.Series
    "Season" -> MediaKind.Season
    "Episode" -> MediaKind.Episode
    "MusicAlbum" -> MediaKind.Album
    "Audio" -> MediaKind.Track
    "Video", "MusicVideo", "Trailer" -> MediaKind.Video
    "BoxSet" -> MediaKind.Collection
    "Folder", "CollectionFolder", "UserView", "Playlist" -> MediaKind.Folder
    else -> MediaKind.Other
}
