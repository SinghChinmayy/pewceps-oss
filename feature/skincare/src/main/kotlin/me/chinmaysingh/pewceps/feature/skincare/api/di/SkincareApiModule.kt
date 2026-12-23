package me.chinmaysingh.pewceps.feature.skincare.api.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import me.chinmaysingh.pewceps.feature.skincare.api.DefaultSkincareCheckIn
import me.chinmaysingh.pewceps.feature.skincare.api.SkincareCheckIn

@Module
@InstallIn(SingletonComponent::class)
abstract class SkincareApiModule {
    @Binds
    abstract fun bindSkincareCheckIn(impl: DefaultSkincareCheckIn): SkincareCheckIn
}
