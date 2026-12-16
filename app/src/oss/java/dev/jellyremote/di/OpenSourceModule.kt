package dev.jellyremote.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.jellyremote.data.remote.PlaybackWaker
import dev.jellyremote.edition.Edition
import dev.jellyremote.edition.OpenSourceEdition
import dev.jellyremote.review.ReviewLauncher
import dev.jellyremote.review.ReviewPrompt

/** The open-source edition: the shared app, with nothing added. */
@Module
@InstallIn(SingletonComponent::class)
object OpenSourceModule {
    @Provides
    fun provideEdition(): Edition = OpenSourceEdition

    /** Without the TV remote there's no TV box to wake before playing. */
    @Provides
    fun providePlaybackWaker(): PlaybackWaker = PlaybackWaker.None

    /** Builds from source aren't on Google Play, so nothing asks for a review. */
    @Provides
    fun provideReviewPrompt(): ReviewPrompt = ReviewPrompt.None

    @Provides
    fun provideReviewLauncher(): ReviewLauncher = ReviewLauncher.None
}
