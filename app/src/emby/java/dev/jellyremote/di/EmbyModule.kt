package dev.jellyremote.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.jellyremote.data.auth.AuthRepository
import dev.jellyremote.data.auth.EmbyAuthRepository
import dev.jellyremote.data.library.EmbyLibraryRepository
import dev.jellyremote.data.library.LibraryRepository
import dev.jellyremote.data.livetv.EmbyLiveTvRepository
import dev.jellyremote.data.livetv.LiveTvRepository
import dev.jellyremote.data.remote.EmbyRemoteControlRepository
import dev.jellyremote.data.remote.RemoteControlRepository
import dev.jellyremote.data.server.EmbyServerRepository
import dev.jellyremote.data.server.ServerRepository
import javax.inject.Singleton

/** The Emby build's server API. */
@Module
@InstallIn(SingletonComponent::class)
abstract class EmbyRepositoryModule {

    @Binds
    @Singleton
    abstract fun bindAuthRepository(impl: EmbyAuthRepository): AuthRepository

    @Binds
    @Singleton
    abstract fun bindServerRepository(impl: EmbyServerRepository): ServerRepository

    @Binds
    @Singleton
    abstract fun bindRemoteControlRepository(impl: EmbyRemoteControlRepository): RemoteControlRepository

    @Binds
    @Singleton
    abstract fun bindLibraryRepository(impl: EmbyLibraryRepository): LibraryRepository

    @Binds
    @Singleton
    abstract fun bindLiveTvRepository(impl: EmbyLiveTvRepository): LiveTvRepository
}
