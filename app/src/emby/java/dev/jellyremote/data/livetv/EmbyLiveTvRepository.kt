package dev.jellyremote.data.livetv

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.jellyremote.R
import dev.jellyremote.data.api.AuthenticatedApi
import dev.jellyremote.data.emby.EmbyClient
import dev.jellyremote.data.emby.EmbyItem
import dev.jellyremote.data.emby.EmbyItems
import dev.jellyremote.data.emby.toEmbyDate
import dev.jellyremote.data.emby.toLocalDateTime
import java.time.LocalDateTime
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class EmbyLiveTvRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val api: AuthenticatedApi,
) : LiveTvRepository {

    override suspend fun getChannels(): Result<List<Channel>> = api.call { login ->
        // A few hundred channels is a few hundred kB: one request, filtered on the phone.
        get<EmbyItems>(
            "LiveTv/Channels",
            mapOf(
                "UserId" to login.userId,
                "EnableImages" to true,
                "ImageTypeLimit" to 1,
                "EnableImageTypes" to "Primary",
                "EnableUserData" to true,
                "SortBy" to "SortName",
                "SortOrder" to "Ascending",
                "EnableFavoriteSorting" to true,
                "AddCurrentProgram" to false,
            ),
        ).items.map { toChannel(it) }
    }

    override suspend fun getPrograms(
        from: LocalDateTime,
        to: LocalDateTime,
    ): Result<Map<String, List<Program>>> = api.call { login ->
        get<EmbyItems>(
            "LiveTv/Programs",
            mapOf(
                "UserId" to login.userId,
                "MinEndDate" to from.toEmbyDate(),
                "MaxStartDate" to to.toEmbyDate(),
                "SortBy" to "StartDate",
                "Fields" to "Overview",
                "EnableImages" to false,
                "EnableUserData" to false,
                "EnableTotalRecordCount" to false,
            ),
        ).items
            .mapNotNull { toProgram(it) }
            .groupBy { it.channelId }
            .mapValues { (_, programs) -> programs.sortedBy { it.start } }
    }

    private fun EmbyClient.toChannel(dto: EmbyItem): Channel = Channel(
        id = dto.id,
        name = dto.name ?: context.getString(R.string.channel),
        number = dto.channelNumber?.takeIf { it.isNotBlank() },
        imageUrl = dto.primaryImageTag?.let { imageUrl(dto.id, it, maxWidth = 200) },
        isFavorite = dto.userData?.isFavorite ?: false,
    )

    private fun toProgram(dto: EmbyItem): Program? {
        val channelId = dto.channelId ?: return null
        val start = dto.startDate?.toLocalDateTime() ?: return null
        val end = dto.endDate?.toLocalDateTime() ?: return null
        if (!end.isAfter(start)) return null
        return Program(
            id = dto.id,
            channelId = channelId,
            name = dto.name ?: context.getString(R.string.untitled),
            episodeTitle = dto.episodeTitle?.takeIf { it.isNotBlank() && it != dto.name },
            overview = dto.overview?.takeIf { it.isNotBlank() },
            start = start,
            end = end,
            category = when {
                dto.isMovie == true -> CATEGORY_MOVIE
                dto.isNews == true -> CATEGORY_NEWS
                dto.isSports == true -> CATEGORY_SPORTS
                dto.isKids == true -> CATEGORY_KIDS
                else -> null
            },
            isSeries = dto.isSeries == true,
            timerId = dto.timerId?.takeIf { it.isNotEmpty() },
            seriesTimerId = dto.seriesTimerId?.takeIf { it.isNotEmpty() },
        )
    }
}
