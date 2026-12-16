package dev.jellyremote.data.emby

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

// Emby's JSON, as far as the app reads it. Property names are Emby's with the first letter lowered
// (see EmbyClient.json); everything is optional because Emby leaves out empty fields.

@Serializable
data class EmbySystemInfo(
    val id: String? = null,
    val serverName: String? = null,
    val version: String? = null,
    val productName: String? = null,
)

@Serializable
data class EmbyUser(val id: String, val name: String? = null, val policy: EmbyUserPolicy? = null)

@Serializable
data class EmbyUserPolicy(val enableLiveTvManagement: Boolean? = null)

@Serializable
data class EmbyTimer(
    val id: String? = null,
    val programId: String? = null,
    val name: String? = null,
    val channelName: String? = null,
    val startDate: String? = null,
    val endDate: String? = null,
    val seriesTimerId: String? = null,
    val status: String? = null,
)

@Serializable
data class EmbyTimers(val items: List<EmbyTimer> = emptyList())

@Serializable
data class EmbySeriesTimer(
    val id: String? = null,
    val name: String? = null,
    val channelName: String? = null,
    val recordAnyChannel: Boolean? = null,
)

@Serializable
data class EmbySeriesTimers(val items: List<EmbySeriesTimer> = emptyList())

@Serializable
data class EmbyAuthResult(val user: EmbyUser? = null, val accessToken: String? = null)

@Serializable
data class EmbyUserData(
    val playbackPositionTicks: Long? = null,
    val played: Boolean? = null,
    val isFavorite: Boolean? = null,
)

@Serializable
data class EmbyItem(
    val id: String,
    val name: String? = null,
    val type: String? = null,
    val mediaType: String? = null,
    val collectionType: String? = null,
    val imageTags: Map<String, String>? = null,
    val primaryImageAspectRatio: Double? = null,
    val runTimeTicks: Long? = null,
    val userData: EmbyUserData? = null,
    val productionYear: Int? = null,
    val officialRating: String? = null,
    val overview: String? = null,
    val indexNumber: Int? = null,
    val parentIndexNumber: Int? = null,
    val seriesId: String? = null,
    val seriesName: String? = null,
    val seriesPrimaryImageTag: String? = null,
    val seasonId: String? = null,
    val albumId: String? = null,
    val album: String? = null,
    val albumArtist: String? = null,
    val albumPrimaryImageTag: String? = null,
    val artists: List<String>? = null,
    // Live TV
    val channelId: String? = null,
    val channelNumber: String? = null,
    val startDate: String? = null,
    val endDate: String? = null,
    val episodeTitle: String? = null,
    val isMovie: Boolean? = null,
    val isNews: Boolean? = null,
    val isSports: Boolean? = null,
    val isKids: Boolean? = null,
    val isSeries: Boolean? = null,
    val timerId: String? = null,
    val seriesTimerId: String? = null,
    val currentProgram: EmbyItem? = null,
    val mediaStreams: List<EmbyMediaStream>? = null,
) {
    val primaryImageTag: String? get() = imageTags?.get("Primary")
}

@Serializable
data class EmbyMediaStream(
    val index: Int,
    val type: String? = null,
    val displayTitle: String? = null,
    val title: String? = null,
    val language: String? = null,
    val codec: String? = null,
    val isDefault: Boolean? = null,
)

@Serializable
data class EmbyItems(val items: List<EmbyItem> = emptyList(), val totalRecordCount: Int? = null)

@Serializable
data class EmbyPlayState(
    val positionTicks: Long? = null,
    val isPaused: Boolean? = null,
    val canSeek: Boolean? = null,
    val volumeLevel: Int? = null,
    val isMuted: Boolean? = null,
    val audioStreamIndex: Int? = null,
    val subtitleStreamIndex: Int? = null,
)

@Serializable
data class EmbySession(
    val id: String? = null,
    val deviceId: String? = null,
    val deviceName: String? = null,
    val client: String? = null,
    val userName: String? = null,
    val supportsRemoteControl: Boolean? = null,
    val playableMediaTypes: List<String>? = null,
    val supportedCommands: List<String>? = null,
    val nowPlayingItem: EmbyItem? = null,
    val playState: EmbyPlayState? = null,
    val playlistIndex: Int? = null,
    val playlistLength: Int? = null,
    val remoteEndPoint: String? = null,
)

/** A WebSocket message: `{"MessageType": "Sessions", "Data": [...]}`. */
@Serializable
data class EmbySocketMessage(val messageType: String, val data: JsonElement? = null)

/** UDP discovery's answer to "who is EmbyServer?". */
@Serializable
data class EmbyDiscoveryReply(val address: String? = null, val id: String? = null, val name: String? = null)
