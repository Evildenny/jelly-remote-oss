package dev.jellyremote.data.library

import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import dev.jellyremote.R
import dagger.hilt.android.qualifiers.ApplicationContext
import android.content.Context

interface LibraryRepository {
    suspend fun getLibraries(): Result<List<Library>>

    /** Partly watched or listened items, most recent first. */
    suspend fun getResumeItems(limit: Int = 20): Result<List<MediaItem>>

    /** The top level of a library: movies, shows or albums depending on its type. Paged. */
    suspend fun getLibraryItems(libraryId: String, type: LibraryType, startIndex: Int, limit: Int): Result<ItemPage>

    suspend fun getItem(itemId: String): Result<MediaItem>

    /** Seasons of a series, episodes of a season, tracks of an album, or the contents of a folder. */
    suspend fun getChildren(item: MediaItem): Result<List<MediaItem>>

    suspend fun search(query: String, limit: Int = 50): Result<List<MediaItem>>
}
