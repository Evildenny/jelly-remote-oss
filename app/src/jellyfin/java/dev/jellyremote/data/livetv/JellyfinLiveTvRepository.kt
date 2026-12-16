package dev.jellyremote.data.livetv
import dev.jellyremote.data.api.AuthenticatedApi
import dev.jellyremote.data.api.userUuid
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.imageApi
import org.jellyfin.sdk.api.client.extensions.liveTvApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import java.time.LocalDateTime
import javax.inject.Inject
import javax.inject.Singleton
import dev.jellyremote.R
import dagger.hilt.android.qualifiers.ApplicationContext
import android.content.Context

@Singleton
class JellyfinLiveTvRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val api: AuthenticatedApi,
) : LiveTvRepository {

    override suspend fun getChannels(): Result<List<Channel>> = api.call { login ->
        // A few hundred channels is a few hundred kB: one request, filtered on the phone.
        liveTvApi.getLiveTvChannels(
            userId = login.userUuid,
            enableImages = true,
            imageTypeLimit = 1,
            enableImageTypes = listOf(ImageType.PRIMARY),
            enableUserData = true,
            sortBy = listOf(ItemSortBy.SORT_NAME),
            sortOrder = SortOrder.ASCENDING,
            enableFavoriteSorting = true,
            addCurrentProgram = false,
        ).content.items.map { toChannel(it) }
    }

    override suspend fun getPrograms(
        from: LocalDateTime,
        to: LocalDateTime,
    ): Result<Map<String, List<Program>>> = api.call { login ->
        liveTvApi.getLiveTvPrograms(
            userId = login.userUuid,
            minEndDate = from,
            maxStartDate = to,
            sortBy = listOf(ItemSortBy.START_DATE),
            fields = listOf(ItemFields.OVERVIEW),
            enableImages = false,
            enableUserData = false,
            enableTotalRecordCount = false,
        ).content.items
            .mapNotNull { toProgram(it) }
            .groupBy { it.channelId }
            .mapValues { (_, programs) -> programs.sortedBy { it.start } }
    }

    private fun ApiClient.toChannel(dto: BaseItemDto): Channel {
        val tag = dto.imageTags?.get(ImageType.PRIMARY)
        return Channel(
            id = dto.id.toString(),
            name = dto.name ?: context.getString(R.string.channel),
            number = dto.channelNumber?.takeIf { it.isNotBlank() },
            imageUrl = tag?.let {
                imageApi.getItemImageUrl(itemId = dto.id, imageType = ImageType.PRIMARY, maxWidth = 200, tag = it)
            },
            isFavorite = dto.userData?.isFavorite ?: false,
        )
    }

    private fun toProgram(dto: BaseItemDto): Program? {
        val channelId = dto.channelId ?: return null
        val start = dto.startDate ?: return null
        val end = dto.endDate ?: return null
        if (!end.isAfter(start)) return null
        return Program(
            id = dto.id.toString(),
            channelId = channelId.toString(),
            name = dto.name ?: context.getString(R.string.untitled),
            episodeTitle = dto.episodeTitle?.takeIf { it.isNotBlank() && it != dto.name },
            overview = dto.overview?.takeIf { it.isNotBlank() },
            start = start,
            end = end,
            category = when {
                dto.isMovie == true -> "Movie"
                dto.isNews == true -> "News"
                dto.isSports == true -> "Sports"
                dto.isKids == true -> "Kids"
                else -> null
            },
            isSeries = dto.isSeries == true,
            timerId = dto.timerId?.takeIf { it.isNotEmpty() },
            seriesTimerId = dto.seriesTimerId?.takeIf { it.isNotEmpty() },
        )
    }
}
