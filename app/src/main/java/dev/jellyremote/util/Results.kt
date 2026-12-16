package dev.jellyremote.util

import kotlinx.coroutines.CancellationException
import dev.jellyremote.data.server.ServerNotFoundException
import dev.jellyremote.data.remote.TransferException
import dev.jellyremote.data.api.NotLoggedInException
import dev.jellyremote.R
import android.content.Context

/** Like [runCatching], but never swallows coroutine cancellation. */
inline fun <T> suspendRunCatching(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}

/** A short message suitable for showing to the user, in the app's language. */
fun Throwable.userMessage(context: Context): String = serverErrorMessage(context) ?: when (this) {
    is NotLoggedInException -> context.getString(R.string.error_not_signed_in)
    is ServerNotFoundException -> context.getString(R.string.error_server_not_found, input)
    is TransferException -> when (reason) {
        TransferException.Reason.NothingPlaying -> context.getString(R.string.error_nothing_playing_on, deviceName)
        TransferException.Reason.CantPlay -> context.getString(R.string.error_cant_play_this, deviceName)
    }
    // Name the exception so unexpected failures can be diagnosed from a screenshot.
    else -> context.getString(R.string.error_unexpected, javaClass.simpleName + (message?.let { ": $it" } ?: ""))
}

/** An HTTP status's message, shared by both servers' error types. */
fun httpStatusMessage(context: Context, status: Int): String = when (status) {
    401 -> context.getString(R.string.error_unauthorized)
    403 -> context.getString(R.string.error_forbidden)
    404 -> context.getString(R.string.error_not_found)
    else -> context.getString(R.string.error_http, status)
}
