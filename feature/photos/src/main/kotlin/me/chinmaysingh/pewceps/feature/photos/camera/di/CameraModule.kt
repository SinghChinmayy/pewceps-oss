package me.chinmaysingh.pewceps.feature.photos.camera.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import me.chinmaysingh.pewceps.feature.photos.camera.SensorTiltSource
import me.chinmaysingh.pewceps.feature.photos.camera.TiltSource

@Module
@InstallIn(SingletonComponent::class)
abstract class CameraModule {
    @Binds
    abstract fun bindTiltSource(impl: SensorTiltSource): TiltSource
}
