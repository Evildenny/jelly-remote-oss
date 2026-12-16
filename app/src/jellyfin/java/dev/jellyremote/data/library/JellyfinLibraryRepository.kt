package dev.jellyremote.data.library
import dev.jellyremote.data.api.AuthenticatedApi
import dev.jellyremote.data.api.userUuid
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.imageApi
import org.jellyfin.sdk.api.client.extensions.libraryApi
import org.jellyfin.sdk.api.client.extensions.showApi
import org.jellyfin.sdk.api.client.extensions.userViewApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.MediaType
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import dev.jellyremote.R
import dagger.hilt.android.qualifiers.ApplicationContext
import android.content.Context

@Singleton
class JellyfinLibraryRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val api: AuthenticatedApi,
) : LibraryRepository {

    override suspend fun getLibraries(): Result<List<Library>> = api.call { login ->
        userViewApi.getUserViews(userId = login.userUuid).content.items
            // Books and photos can't be sent to a remote player in a useful way.
            .filter { it.collectionType !in UNSUPPORTED_LIBRARIES }
            .map { view ->
                Library(
                    id = view.id.toString(),
                    name = view.name ?: context.getString(R.string.library),
                    type = when (view.collectionType) {
                        CollectionType.MOVIES -> LibraryType.Movies
                        CollectionType.TVSHOWS -> LibraryType.Shows
                        CollectionType.MUSIC -> LibraryType.Music
                        CollectionType.LIVETV -> LibraryType.LiveTv
                        else -> LibraryType.Other
                    },
                    imageUrl = imageUrl(view.id, view.imageTags?.get(ImageType.PRIMARY), maxWidth = 600),
                )
            }
    }

    override suspend fun getResumeItems(limit: Int): Result<List<MediaItem>> = api.call { login ->
        libraryApi.getResumeItems(
            userId = login.userUuid,
            limit = limit,
            fields = FIELDS,
            enableUserData = true,
        ).content.items.map { toMediaItem(it) }
    }

    override suspend fun getLibraryItems(
        libraryId: String,
        type: LibraryType,
        startIndex: Int,
        limit: Int,
    ): Result<ItemPage> = api.call { login ->
        val topLevelKinds = when (type) {
            LibraryType.Movies -> listOf(BaseItemKind.MOVIE)
            LibraryType.Shows -> listOf(BaseItemKind.SERIES)
            LibraryType.Music -> listOf(BaseItemKind.MUSIC_ALBUM)
            LibraryType.LiveTv, LibraryType.Other -> emptyList()
        }
        val result = libraryApi.getItems(
            userId = login.userUuid,
            parentId = UUID.fromString(libraryId),
            // Typed libraries list everything of their main kind; others are browsed folder by folder.
            recursive = topLevelKinds.isNotEmpty(),
            includeItemTypes = topLevelKinds,
            sortBy = listOf(ItemSortBy.SORT_NAME),
            startIndex = startIndex,
            limit = limit,
            fields = FIELDS,
            enableUserData = true,
        ).content
        ItemPage(items = result.items.map { toMediaItem(it) }, totalCount = result.totalRecordCount)
    }

    override suspend fun getItem(itemId: String): Result<MediaItem> = api.call { login ->
        toMediaItem(libraryApi.getItem(itemId = UUID.fromString(itemId), userId = login.userUuid).content)
    }

    override suspend fun getChildren(item: MediaItem): Result<List<MediaItem>> = api.call { login ->
        val userId = login.userUuid
        val itemId = UUID.fromString(item.id)
        val children = when (item.kind) {
            MediaKind.Series -> showApi.getSeasons(
                seriesId = itemId,
                userId = userId,
                fields = FIELDS,
                enableUserData = true,
            ).content.items

            MediaKind.Season -> showApi.getEpisodes(
                seriesId = UUID.fromString(checkNotNull(item.seriesId) { "Season has no series." }),
                seasonId = itemId,
                userId = userId,
                fields = FIELDS,
                enableUserData = true,
            ).content.items

            MediaKind.Album -> libraryApi.getItems(
                userId = userId,
                parentId = itemId,
                sortBy = listOf(ItemSortBy.PARENT_INDEX_NUMBER, ItemSortBy.INDEX_NUMBER, ItemSortBy.SORT_NAME),
                fields = FIELDS,
                enableUserData = true,
            ).content.items

            MediaKind.Collection, MediaKind.Folder -> libraryApi.getItems(
                userId = userId,
                parentId = itemId,
                sortBy = listOf(ItemSortBy.SORT_NAME),
                limit = MAX_FOLDER_ITEMS,
                fields = FIELDS,
                enableUserData = true,
            ).content.items

            else -> emptyList()
        }
        children.map { toMediaItem(it) }
    }

    override suspend fun search(query: String, limit: Int): Result<List<MediaItem>> = api.call { login ->
        libraryApi.getItems(
            userId = login.userUuid,
            searchTerm = query,
            recursive = true,
            includeItemTypes = SEARCHABLE_KINDS,
            limit = limit,
            fields = FIELDS,
            enableUserData = true,
        ).content.items.map { toMediaItem(it) }
    }

    private fun ApiClient.imageUrl(itemId: UUID, tag: String?, maxWidth: Int = 400): String? =
        tag?.let { imageApi.getItemImageUrl(itemId = itemId, imageType = ImageType.PRIMARY, maxWidth = maxWidth, tag = it) }

    private fun ApiClient.toMediaItem(dto: BaseItemDto): MediaItem {
        val kind = when (dto.type) {
            BaseItemKind.MOVIE -> MediaKind.Movie
            BaseItemKind.SERIES -> MediaKind.Series
            BaseItemKind.SEASON -> MediaKind.Season
            BaseItemKind.EPISODE -> MediaKind.Episode
            BaseItemKind.MUSIC_ALBUM -> MediaKind.Album
            BaseItemKind.AUDIO -> MediaKind.Track
            BaseItemKind.VIDEO, BaseItemKind.MUSIC_VIDEO, BaseItemKind.TRAILER -> MediaKind.Video
            BaseItemKind.BOX_SET -> MediaKind.Collection
            BaseItemKind.FOLDER, BaseItemKind.COLLECTION_FOLDER, BaseItemKind.USER_VIEW -> MediaKind.Folder
            else -> MediaKind.Other
        }

        // Fall back to the parent's art: episodes without stills use the series poster, tracks the album cover.
        val ownTag = dto.imageTags?.get(ImageType.PRIMARY)
        val (imageUrl, aspectRatio) = when {
            ownTag != null -> imageUrl(dto.id, ownTag) to defaultAspect(kind, dto.primaryImageAspectRatio)
            kind == MediaKind.Episode && dto.seriesId != null && dto.seriesPrimaryImageTag != null ->
                imageUrl(dto.seriesId!!, dto.seriesPrimaryImageTag) to POSTER
            kind == MediaKind.Track && dto.albumId != null && dto.albumPrimaryImageTag != null ->
                imageUrl(dto.albumId!!, dto.albumPrimaryImageTag) to SQUARE
            else -> null to defaultAspect(kind, null)
        }

        val subtitle = when (kind) {
            MediaKind.Episode -> listOfNotNull(dto.seriesName, episodeCode(dto)).joinToString(" · ")
            MediaKind.Track, MediaKind.Album -> dto.albumArtist ?: dto.artists?.firstOrNull()
            MediaKind.Season -> dto.seriesName
            else -> dto.productionYear?.toString()
        }

        val playable = when (dto.mediaType) {
            MediaType.VIDEO -> PlayableMediaType.Video
            MediaType.AUDIO -> PlayableMediaType.Audio
            else -> if (kind == MediaKind.Album) PlayableMediaType.Audio else null
        }

        return MediaItem(
            id = dto.id.toString(),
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
            seriesId = dto.seriesId?.toString(),
            seasonId = dto.seasonId?.toString(),
        )
    }

    private fun episodeCode(dto: BaseItemDto): String? {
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

        val FIELDS = listOf(ItemFields.OVERVIEW, ItemFields.PRIMARY_IMAGE_ASPECT_RATIO, ItemFields.CHILD_COUNT)

        val UNSUPPORTED_LIBRARIES = setOf(
            CollectionType.BOOKS,
            CollectionType.PHOTOS,
        )

        val SEARCHABLE_KINDS = listOf(
            BaseItemKind.MOVIE,
            BaseItemKind.SERIES,
            BaseItemKind.EPISODE,
            BaseItemKind.MUSIC_ALBUM,
            BaseItemKind.AUDIO,
            BaseItemKind.MUSIC_VIDEO,
            BaseItemKind.VIDEO,
            BaseItemKind.BOX_SET,
        )
    }
}
