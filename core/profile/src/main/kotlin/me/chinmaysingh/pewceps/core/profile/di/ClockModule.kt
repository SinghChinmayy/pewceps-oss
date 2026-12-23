package me.chinmaysingh.pewceps.core.profile.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.time.Clock
import javax.inject.Singleton

/**
 * App-wide [Clock] for "today" and "now". Lives here because every data module already depends on
 * `:core:profile`, and `:core:common` has no Android or Hilt. Tests pass a fixed Clock directly.
 */
@Module
@InstallIn(SingletonComponent::class)
object ClockModule {
    @Provides
    @Singleton
    fun provideClock(): Clock = Clock.systemDefaultZone()
}
