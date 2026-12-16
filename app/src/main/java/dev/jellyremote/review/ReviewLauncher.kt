package dev.jellyremote.review

import android.app.Activity

/** Shows the store's review sheet. Failures are silent: the user never sees an error for it. */
interface ReviewLauncher {
    suspend fun launch(activity: Activity)

    companion object {
        /** Builds that aren't from a store: there's nothing to review. */
        val None = object : ReviewLauncher {
            override suspend fun launch(activity: Activity) = Unit
        }
    }
}
