package dev.jellyremote.data.emby

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.jellyremote.BuildConfig
import dev.jellyremote.ServerBrand
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNamingStrategy
import kotlinx.serialization.serializer
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** The server answered with an error status. */
class EmbyHttpException(val status: Int, message: String) : IOException("HTTP $status: $message")

/**
 * A small Emby REST client. Its base URL and token follow the saved login (see EmbyAuthRepository).
 *
 * Calls block: run them off the main thread (AuthenticatedApi does).
 */
@Singleton
class EmbyClient @Inject constructor(@ApplicationContext context: Context) {

    val deviceId: String
    val deviceName: String

    init {
        @SuppressLint("HardwareIds")
        val androidId: String? = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        // Under Robolectric there's no ANDROID_ID.
        deviceId = androidId ?: "embyremote-${Build.MANUFACTURER}-${Build.MODEL}"
        deviceName = if (Build.MODEL.startsWith(Build.MANUFACTURER, ignoreCase = true)) {
            Build.MODEL
        } else {
            "${Build.MANUFACTURER} ${Build.MODEL}"
        }
    }

    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    @Volatile var baseUrl: String? = null
        private set

    @Volatile var accessToken: String? = null
        private set

    fun update(baseUrl: String?, accessToken: String?) {
        this.baseUrl = baseUrl?.trimEnd('/')
        this.accessToken = accessToken
    }

    /** Identifies this app and phone to the server, which ties the session to [deviceId]. */
    fun authorizationHeader(): String {
        fun clean(value: String) = value.replace("\"", "'").replace(",", " ")
        return "Emby Client=\"${clean(ServerBrand.APP_NAME)}\", Device=\"${clean(deviceName)}\", " +
            "DeviceId=\"${clean(deviceId)}\", Version=\"${BuildConfig.VERSION_NAME}\""
    }

    fun url(path: String, query: Map<String, Any?> = emptyMap(), base: String? = baseUrl): HttpUrl {
        val root = checkNotNull(base) { "No server." }
        val builder = "$root/${path.trimStart('/')}".toHttpUrl().newBuilder()
        for ((key, value) in query) {
            val text = when (value) {
                null -> continue
                is Collection<*> -> value.takeIf { it.isNotEmpty() }?.joinToString(",") ?: continue
                else -> value.toString()
            }
            builder.addQueryParameter(key, text)
        }
        return builder.build()
    }

    /** Sends a request and returns the body, or throws [EmbyHttpException]. */
    fun execute(
        method: String,
        path: String,
        query: Map<String, Any?> = emptyMap(),
        jsonBody: String? = null,
        base: String? = baseUrl,
        token: String? = accessToken,
    ): String {
        val body = when {
            jsonBody != null -> jsonBody.toRequestBody(JSON_TYPE)
            method == "POST" -> ByteArray(0).toRequestBody(null)
            else -> null
        }
        val request = Request.Builder()
            .url(url(path, query, base))
            .header("X-Emby-Authorization", authorizationHeader())
            .header("Accept", "application/json")
            .apply { if (token != null) header("X-Emby-Token", token) }
            .method(method, body)
            .build()
        http.newCall(request).execute().use { response ->
            val text = response.body.string()
            if (!response.isSuccessful) throw EmbyHttpException(response.code, text.take(200).ifBlank { response.message })
            return text
        }
    }

    fun <T> decode(deserializer: DeserializationStrategy<T>, text: String): T = json.decodeFromString(deserializer, text)

    inline fun <reified T> get(path: String, query: Map<String, Any?> = emptyMap(), base: String? = baseUrl): T =
        decode(serializer<T>(), execute("GET", path, query, base = base))

    fun post(path: String, query: Map<String, Any?> = emptyMap(), jsonBody: String? = null) {
        execute("POST", path, query, jsonBody)
    }

    /** An image's URL, for Coil. Emby serves images without a token. */
    fun imageUrl(itemId: String, tag: String, maxWidth: Int): String =
        url("Items/$itemId/Images/Primary", mapOf("maxWidth" to maxWidth, "tag" to tag, "quality" to 90)).toString()

    fun openWebSocket(listener: WebSocketListener): WebSocket {
        val root = checkNotNull(baseUrl) { "No server." }
        val token = checkNotNull(accessToken) { "Not signed in." }
        val url = url("embywebsocket", mapOf("api_key" to token, "deviceId" to deviceId), root).toString()
            .replaceFirst("http", "ws")
        val request = Request.Builder()
            .url(url)
            .header("X-Emby-Authorization", authorizationHeader())
            .header("X-Emby-Token", token)
            .build()
        return http.newWebSocket(request, listener)
    }

    companion object {
        private val JSON_TYPE = "application/json".toMediaType()

        @OptIn(ExperimentalSerializationApi::class)
        val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            explicitNulls = false
            // Emby's names are PascalCase; Kotlin's are camelCase.
            namingStrategy = JsonNamingStrategy { _, _, name -> name.replaceFirstChar(Char::uppercaseChar) }
        }
    }
}
