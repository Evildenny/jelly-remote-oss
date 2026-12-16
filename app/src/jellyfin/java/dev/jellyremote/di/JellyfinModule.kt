package dev.jellyremote.di

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.jellyremote.BuildConfig
import dev.jellyremote.ServerBrand
import dev.jellyremote.data.auth.AuthRepository
import dev.jellyremote.data.auth.DefaultAuthRepository
import dev.jellyremote.data.library.JellyfinLibraryRepository
import dev.jellyremote.data.library.LibraryRepository
import dev.jellyremote.data.livetv.JellyfinLiveTvRepository
import dev.jellyremote.data.livetv.LiveTvRepository
import dev.jellyremote.data.remote.JellyfinRemoteControlRepository
import dev.jellyremote.data.remote.RemoteControlRepository
import dev.jellyremote.data.server.JellyfinServerRepository
import dev.jellyremote.data.server.ServerRepository
import org.jellyfin.sdk.Jellyfin
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.createJellyfin
import org.jellyfin.sdk.model.ClientInfo
import org.jellyfin.sdk.model.DeviceInfo
import javax.inject.Singleton

/** The Jellyfin build's server API: the Jellyfin SDK. */
@Module
@InstallIn(SingletonComponent::class)
object JellyfinModule {

    @Provides
    @Singleton
    fun provideJellyfin(@ApplicationContext context: Context): Jellyfin {
        // The SDK logs through kotlin-logging, which on Android defaults to SLF4J. This app doesn't ship
        // SLF4J, so the first SDK log line would crash with NoClassDefFoundError. Send it to logcat instead.
        // Every SDK call goes through this instance, so this runs before the SDK can log anything.
        System.setProperty("kotlin-logging-to-android-native", "true")
        return createJellyfin {
            this.context = context
            deviceInfo = deviceInfo(context)
            clientInfo = ClientInfo(name = ServerBrand.APP_NAME, version = BuildConfig.VERSION_NAME)
        }
    }

    /**
     * Same as the SDK's androidDevice(), but tolerates a missing ANDROID_ID (e.g. under Robolectric)
     * instead of throwing.
     */
    @SuppressLint("HardwareIds")
    private fun deviceInfo(context: Context): DeviceInfo {
        val id = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
            ?: "jellyremote-${Build.MANUFACTURER}-${Build.MODEL}"
        val name = if (Build.MODEL.startsWith(Build.MANUFACTURER, ignoreCase = true)) {
            Build.MODEL
        } else {
            "${Build.MANUFACTURER} ${Build.MODEL}"
        }
        return DeviceInfo(id = id, name = name)
    }

    /**
     * One long-lived client. Its base URL and token are filled in by
     * [dev.jellyremote.data.auth.AuthRepository] whenever the stored login changes.
     */
    @Provides
    @Singleton
    fun provideApiClient(jellyfin: Jellyfin): ApiClient = jellyfin.createApi()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class JellyfinRepositoryModule {

    @Binds
    @Singleton
    abstract fun bindAuthRepository(impl: DefaultAuthRepository): AuthRepository

    @Binds
    @Singleton
    abstract fun bindServerRepository(impl: JellyfinServerRepository): ServerRepository

    @Binds
    @Singleton
    abstract fun bindRemoteControlRepository(impl: JellyfinRemoteControlRepository): RemoteControlRepository

    @Binds
    @Singleton
    abstract fun bindLibraryRepository(impl: JellyfinLibraryRepository): LibraryRepository

    @Binds
    @Singleton
    abstract fun bindLiveTvRepository(impl: JellyfinLiveTvRepository): LiveTvRepository
}
