package dev.jellyremote.util

import android.content.Context
import dev.jellyremote.R
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.exception.InvalidContentException
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.client.exception.SecureConnectionException
import org.jellyfin.sdk.api.client.exception.TimeoutException

/** The Jellyfin SDK's errors as messages for the user, or null for anything else. */
fun Throwable.serverErrorMessage(context: Context): String? = when (this) {
    is InvalidStatusException -> httpStatusMessage(context, status)
    // The SDK reports unreachable hosts and refused connections as timeouts too.
    is TimeoutException -> context.getString(R.string.error_unreachable)
    is SecureConnectionException -> context.getString(R.string.error_secure_connection)
    is InvalidContentException -> context.getString(R.string.error_not_jellyfin)
    is ApiClientException -> context.getString(R.string.error_network)
    else -> null
}

val Throwable.isUnauthorized: Boolean
    get() = this is InvalidStatusException && status == 401

/** The HTTP status the server answered with, when that's what went wrong. */
val Throwable.httpStatus: Int?
    get() = (this as? InvalidStatusException)?.status
