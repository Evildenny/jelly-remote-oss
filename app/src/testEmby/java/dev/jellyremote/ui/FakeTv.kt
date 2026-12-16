package dev.jellyremote.ui

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.Closeable
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * A pretend Emby TV client, signed in as the test user. Emby only lets remotes control clients with a
 * live WebSocket, so this keeps one open. It records every command it receives and behaves like a
 * simple player, reporting each change back to the server so the app sees it as it would a real TV.
 */
class FakeTv(
    val name: String = NAME,
    private val deviceId: String = DEVICE_ID,
    /** False acts like a player that advertises volume commands but never reports its level. */
    private val reportsVolume: Boolean = true,
    /** The app name the server shows for this device. */
    private val client: String = "Fake TV",
    /** False acts like a TV app that can't take typed text (the Jellyfin Android TV app). */
    private val takesText: Boolean = true,
) : Closeable {
    private val http = OkHttpClient.Builder().readTimeout(30, TimeUnit.SECONDS).build()
    private var token: String? = null
    private var socket: WebSocket? = null
    private val lock = Any()

    /** True acts like Emby for Android TV with live TV: takes play commands but never plays. */
    @Volatile var ignoresPlay: Boolean = false

    val playRequests: MutableList<FakePlay> = CopyOnWriteArrayList()
    val playstateRequests: MutableList<FakePlaystate> = CopyOnWriteArrayList()
    val generalCommands: MutableList<FakeGeneralCommand> = CopyOnWriteArrayList()

    @Volatile var queue: List<String> = emptyList()
        private set
    @Volatile var queueIndex: Int = -1
        private set
    @Volatile var positionTicks: Long = 0L
        private set
    @Volatile var isPaused: Boolean = false
        private set
    @Volatile var volume: Int = 60
        private set
    @Volatile var isMuted: Boolean = false
        private set
    @Volatile var audioStreamIndex: Int? = null
        private set
    @Volatile var subtitleStreamIndex: Int? = null
        private set

    val nowPlayingId: String? get() = queue.getOrNull(queueIndex)

    private fun authHeader() =
        "Emby Client=\"$client\", Device=\"$name\", DeviceId=\"$deviceId\", Version=\"1.0\""

    private fun post(path: String, body: JsonObject? = null): String {
        val request = Request.Builder()
            .url("${TestServer.baseUrl}/$path")
            .header("X-Emby-Authorization", authHeader())
            .apply { token?.let { header("X-Emby-Token", it) } }
            .post((body?.toString() ?: "{}").toRequestBody("application/json".toMediaType()))
            .build()
        http.newCall(request).execute().use { response ->
            val text = response.body.string()
            check(response.isSuccessful) { "FakeTv POST $path: ${response.code} $text" }
            return text
        }
    }

    fun start() {
        val auth = Json.parseToJsonElement(
            post("Users/AuthenticateByName", buildJsonObject {
                put("Username", TestServer.user!!)
                put("Pw", TestServer.password)
            }),
        ).jsonObject
        token = auth["AccessToken"]!!.jsonPrimitive.content
        val opened = CountDownLatch(1)
        socket = http.newWebSocket(
            Request.Builder()
                .url("${TestServer.baseUrl.replaceFirst("http", "ws")}/embywebsocket?api_key=$token&deviceId=$deviceId")
                .build(),
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) = opened.countDown()
                override fun onMessage(webSocket: WebSocket, text: String) {
                    runCatching { onMessage(Json.parseToJsonElement(text).jsonObject) }
                        .onFailure { println("FakeTv($name): ${it.message}") }
                }
            },
        )
        check(opened.await(10, TimeUnit.SECONDS)) { "FakeTv socket didn't open" }
        Thread.sleep(SOCKET_SETTLE_MS)
        val userId = auth["User"]!!.jsonObject["Id"]!!.jsonPrimitive.content
        // Right after the previous test's TV (same device id) went away, the server can drop the first
        // capabilities: send them until the server lists this TV as one a remote can control.
        val deadline = System.currentTimeMillis() + LISTED_TIMEOUT_MS
        do {
            post("Sessions/Capabilities/Full", buildJsonObject {
                put("PlayableMediaTypes", buildJsonArray { add(JsonPrimitive("Video")); add(JsonPrimitive("Audio")) })
                put("SupportedCommands", JsonArray(listOf("SetVolume", "Mute", "Unmute", "ToggleMute", "VolumeUp", "VolumeDown", "SetAudioStreamIndex", "SetSubtitleStreamIndex").plus(if (takesText) listOf("SendString") else emptyList()).map(::JsonPrimitive)))
                put("SupportsMediaControl", true)
            })
            if (isListed(userId)) return
            Thread.sleep(SOCKET_SETTLE_MS)
        } while (System.currentTimeMillis() < deadline)
        error("FakeTv($name) never showed up as controllable")
    }

    private fun isListed(userId: String): Boolean {
        val request = Request.Builder()
            .url("${TestServer.baseUrl}/Sessions?ControllableByUserId=$userId&DeviceId=$deviceId")
            .header("X-Emby-Authorization", authHeader())
            .header("X-Emby-Token", token!!)
            .build()
        val body = http.newCall(request).execute().use { it.body.string() }
        return Json.parseToJsonElement(body).jsonArray.any {
            it.jsonObject["SupportsRemoteControl"]?.jsonPrimitive?.content == "true" &&
                it.jsonObject["PlayableMediaTypes"]?.jsonArray?.isNotEmpty() == true
        }
    }

    private fun onMessage(message: JsonObject) {
        val data = message["Data"] as? JsonObject ?: return
        when (message["MessageType"]?.jsonPrimitive?.content) {
            "Play" -> onPlay(data)
            "Playstate" -> onPlaystate(data)
            "GeneralCommand" -> onGeneralCommand(data)
        }
    }

    /** As if someone started [itemIds] on the TV itself. */
    fun startPlaying(itemIds: List<String>, startIndex: Int = 0, positionTicks: Long = 0L) = synchronized(lock) {
        queue = itemIds
        queueIndex = startIndex
        this.positionTicks = positionTicks
        isPaused = false
        report("Sessions/Playing")
    }

    private fun onPlay(data: JsonObject) {
        val itemIds = data["ItemIds"]!!.jsonArray.map { it.jsonPrimitive.content }
        val command = data["PlayCommand"]?.jsonPrimitive?.content ?: "PlayNow"
        val start = data["StartIndex"]?.jsonPrimitive?.intOrNull
        val startTicks = data["StartPositionTicks"]?.jsonPrimitive?.longOrNull
        playRequests.add(FakePlay(command, itemIds, start, startTicks))
        if (command != "PlayNow") return
        if (ignoresPlay) return
        synchronized(lock) {
            queue = itemIds
            queueIndex = start ?: 0
            positionTicks = startTicks ?: 0L
            isPaused = false
            report("Sessions/Playing")
        }
    }

    private fun onPlaystate(data: JsonObject) {
        val command = data["Command"]!!.jsonPrimitive.content
        val seek = data["SeekPositionTicks"]?.jsonPrimitive?.longOrNull
        playstateRequests.add(FakePlaystate(command, seek))
        synchronized(lock) {
            if (nowPlayingId == null) return
            when (command) {
                "Pause" -> isPaused = true
                "Unpause" -> isPaused = false
                "PlayPause" -> isPaused = !isPaused
                "Seek" -> positionTicks = seek ?: positionTicks
                "NextTrack" -> if (queueIndex < queue.lastIndex) {
                    queueIndex++
                    positionTicks = 0
                    report("Sessions/Playing")
                    return
                }
                "PreviousTrack" -> if (queueIndex > 0) {
                    queueIndex--
                    positionTicks = 0
                    report("Sessions/Playing")
                    return
                }
                "Stop" -> {
                    stopped()
                    queue = emptyList()
                    queueIndex = -1
                    return
                }
            }
            report("Sessions/Playing/Progress")
        }
    }

    private fun onGeneralCommand(data: JsonObject) {
        val name = data["Name"]!!.jsonPrimitive.content
        val arguments = (data["Arguments"] as? JsonObject).orEmpty().mapValues { (it.value as? JsonPrimitive)?.contentOrNull }
        generalCommands.add(FakeGeneralCommand(name, arguments))
        synchronized(lock) {
            when (name) {
                "SetVolume" -> arguments["Volume"]?.toIntOrNull()?.let { volume = it }
                "Mute" -> isMuted = true
                "Unmute" -> isMuted = false
                "ToggleMute" -> isMuted = !isMuted
                "SetAudioStreamIndex" -> audioStreamIndex = arguments["Index"]?.toIntOrNull()
                "SetSubtitleStreamIndex" -> subtitleStreamIndex = arguments["Index"]?.toIntOrNull()
                else -> return
            }
            if (nowPlayingId != null) report("Sessions/Playing/Progress")
        }
    }

    /**
     * Reports playback stopped at 0. Emby saves the stop position as a resume point, which would
     * leave the test account with a "Continue watching" row that changes what the next test sees.
     */
    private fun stopped() {
        positionTicks = 0
        report("Sessions/Playing/Stopped")
    }

    private fun report(path: String) {
        val itemId = nowPlayingId ?: return
        post(path, buildJsonObject {
            put("ItemId", itemId)
            put("PositionTicks", positionTicks)
            put("IsPaused", isPaused)
            put("IsMuted", isMuted)
            put("CanSeek", true)
            if (reportsVolume) put("VolumeLevel", volume)
            audioStreamIndex?.let { put("AudioStreamIndex", it) }
            subtitleStreamIndex?.let { put("SubtitleStreamIndex", it) }
            put("PlayMethod", "DirectPlay")
            // Emby turns reports without one down ("Value cannot be null (key)").
            put("PlaySessionId", "fake-$deviceId-$queueIndex")
            put("PlaylistIndex", queueIndex)
            put("PlaylistLength", queue.size)
            put("NowPlayingQueue", JsonArray(queue.mapIndexed { i, id -> buildJsonObject { put("Id", id); put("PlaylistItemId", "playlistItem$i") } }))
            put("PlaylistItemId", "playlistItem$queueIndex")
        })
    }

    override fun close() {
        synchronized(lock) {
            runCatching { stopped() }
            queue = emptyList()
            queueIndex = -1
        }
        runCatching { post("Sessions/Logout") }
        socket?.close(1000, null)
    }

    companion object {
        const val NAME = "Fake TV"
        const val DEVICE_ID = "embyremote-fake-tv"
        private const val SOCKET_SETTLE_MS = 1_000L
        private const val LISTED_TIMEOUT_MS = 15_000L
    }
}
