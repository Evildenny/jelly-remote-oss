package dev.jellyremote.ui

import dev.jellyremote.data.api.AuthenticatedApi
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Sets the test user's saved position on an item, as if they had stopped watching there. */
fun AuthenticatedApi.setResumePosition(itemId: String, ticks: Long) = runBlocking {
    call { login ->
        post(
            "Users/${login.userId}/Items/$itemId/UserData",
            jsonBody = buildJsonObject {
                put("PlaybackPositionTicks", ticks)
                put("Played", false)
            }.toString(),
        )
    }.getOrThrow()
}
