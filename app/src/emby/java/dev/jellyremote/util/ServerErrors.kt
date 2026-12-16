package dev.jellyremote.util

import android.content.Context
import dev.jellyremote.R
import dev.jellyremote.data.emby.EmbyHttpException
import kotlinx.serialization.SerializationException
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** Errors from talking to Emby as messages for the user, or null for anything else. */
fun Throwable.serverErrorMessage(context: Context): String? = when (this) {
    is EmbyHttpException -> httpStatusMessage(context, status)
    is SocketTimeoutException, is ConnectException, is UnknownHostException, is NoRouteToHostException ->
        context.getString(R.string.error_unreachable)
    is SSLException -> context.getString(R.string.error_secure_connection)
    is SerializationException -> context.getString(R.string.error_not_jellyfin)
    is IOException -> context.getString(R.string.error_network)
    else -> null
}

val Throwable.isUnauthorized: Boolean
    get() = this is EmbyHttpException && status == 401

/** The HTTP status the server answered with, when that's what went wrong. */
val Throwable.httpStatus: Int?
    get() = (this as? dev.jellyremote.data.emby.EmbyHttpException)?.status
