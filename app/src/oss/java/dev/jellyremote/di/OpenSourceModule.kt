package dev.jellyremote.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.jellyremote.data.remote.PlaybackWaker
import dev.jellyremote.edition.Edition
import dev.jellyremote.edition.OpenSourceEdition

/** The open-source edition: the shared app, with nothing added. */
@Module
@InstallIn(SingletonComponent::class)
object OpenSourceModule {
    @Provides
    fun provideEdition(): Edition = OpenSourceEdition

    /** Without the TV remote there's no TV box to wake before playing. */
    @Provides
    fun providePlaybackWaker(): PlaybackWaker = PlaybackWaker.None
}
