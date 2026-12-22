package com.github.ljarka.picfort.ui.wall

import com.github.ljarka.picfort.core.model.MapNotes
import com.github.ljarka.picfort.core.model.NotificationChecker
import com.github.ljarka.picfort.core.model.WallAssistantProvider
import com.github.ljarka.picfort.core.network.PicfortHttpClient
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import java.util.concurrent.TimeUnit
import javax.inject.Singleton
import okhttp3.OkHttpClient

@Module
@InstallIn(SingletonComponent::class)
class WallModule {

    /**
     * The shared client: its PicfortAuthInterceptor adds the Immich token to `/wall` URLs on the
     * Picfort server (ADR 0006), and its AuthInterceptor leaves that host alone.
     */
    @PicfortHttpClient
    @Singleton
    @Provides
    fun wallHttpClient(shared: OkHttpClient): OkHttpClient = shared.newBuilder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS) // photo uploads over home Wi-Fi
        .build()

    @Provides
    fun placeNames(impl: ImmichPlaceNames): PlaceNames = impl

    @Provides
    fun mapNotes(impl: WallMapNotes): MapNotes = impl

    @Provides
    fun wallAssistant(impl: WallAssistantImpl): WallAssistantProvider = impl

    @Provides
    @IntoSet
    fun wallNotificationChecker(impl: WallNotificationChecker): NotificationChecker = impl
}
