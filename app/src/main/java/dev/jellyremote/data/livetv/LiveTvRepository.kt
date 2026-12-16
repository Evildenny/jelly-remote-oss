package dev.jellyremote.data.livetv

import java.time.LocalDateTime
import javax.inject.Inject
import javax.inject.Singleton
import dev.jellyremote.R
import dagger.hilt.android.qualifiers.ApplicationContext
import android.content.Context

/** A live TV channel. Channels play on a device like any other video item. */
data class Channel(
    val id: String,
    val name: String,
    val number: String?,
    val imageUrl: String?,
    val isFavorite: Boolean,
)

/** One guide entry. Times are local to the phone. */
data class Program(
    val id: String,
    val channelId: String,
    val name: String,
    val episodeTitle: String?,
    val overview: String?,
    val start: LocalDateTime,
    val end: LocalDateTime,
    /** [CATEGORY_MOVIE], [CATEGORY_NEWS], [CATEGORY_SPORTS] or [CATEGORY_KIDS], if the guide says so. Shown translated. */
    val category: String?,
    /** Part of a series, so "record every episode" makes sense. */
    val isSeries: Boolean = false,
    /** Set when this program is scheduled to record: the recording's id, to cancel it. */
    val timerId: String? = null,
    /** Set when a series recording covers this program. */
    val seriesTimerId: String? = null,
) {
    fun isAiringAt(time: LocalDateTime): Boolean = !start.isAfter(time) && end.isAfter(time)

    /** How far through the program [time] is, from 0 to 1. */
    fun progressAt(time: LocalDateTime): Float {
        val total = java.time.Duration.between(start, end).seconds.toFloat()
        if (total <= 0f) return 0f
        return (java.time.Duration.between(start, time).seconds / total).coerceIn(0f, 1f)
    }
}

interface LiveTvRepository {
    /** Every channel this user can watch, favorites first. */
    suspend fun getChannels(): Result<List<Channel>>

    /** Guide entries overlapping [from]..[to] for all channels, grouped by channel id and sorted by start. */
    suspend fun getPrograms(from: LocalDateTime, to: LocalDateTime): Result<Map<String, List<Program>>>
}

const val CATEGORY_MOVIE = "Movie"
const val CATEGORY_NEWS = "News"
const val CATEGORY_SPORTS = "Sports"
const val CATEGORY_KIDS = "Kids"
