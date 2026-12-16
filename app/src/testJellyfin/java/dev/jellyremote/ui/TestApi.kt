package dev.jellyremote.ui

import dev.jellyremote.data.api.AuthenticatedApi
import dev.jellyremote.data.api.userUuid
import kotlinx.coroutines.runBlocking
import org.jellyfin.sdk.api.client.extensions.userDataApi
import org.jellyfin.sdk.model.api.UpdateUserItemDataDto
import java.util.UUID

/** Sets the test user's saved position on an item, as if they had stopped watching there. */
fun AuthenticatedApi.setResumePosition(itemId: String, ticks: Long) = runBlocking {
    call { login ->
        userDataApi.updateItemUserData(
            itemId = UUID.fromString(itemId),
            userId = login.userUuid,
            data = UpdateUserItemDataDto(playbackPositionTicks = ticks, played = false),
        )
    }.getOrThrow()
}
