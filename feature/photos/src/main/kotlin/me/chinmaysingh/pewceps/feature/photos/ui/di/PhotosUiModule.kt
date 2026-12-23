package me.chinmaysingh.pewceps.feature.photos.ui.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import me.chinmaysingh.pewceps.feature.photos.ui.ContentPhotoDateReader
import me.chinmaysingh.pewceps.feature.photos.ui.PhotoDateReader

@Module
@InstallIn(SingletonComponent::class)
abstract class PhotosUiModule {
    @Binds
    abstract fun bindPhotoDateReader(impl: ContentPhotoDateReader): PhotoDateReader
}
