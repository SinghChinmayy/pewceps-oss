package me.chinmaysingh.pewceps.feature.photos.api.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import me.chinmaysingh.pewceps.feature.photos.api.DefaultPhotosCheckIn
import me.chinmaysingh.pewceps.feature.photos.api.PhotosCheckIn

@Module
@InstallIn(SingletonComponent::class)
internal abstract class PhotosApiModule {
    @Binds
    abstract fun bindPhotosCheckIn(impl: DefaultPhotosCheckIn): PhotosCheckIn
}
