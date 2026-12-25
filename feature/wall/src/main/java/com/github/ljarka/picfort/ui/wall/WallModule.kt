package com.github.ljarka.picfort.ui.wall

import com.github.ljarka.picfort.core.model.MapNotes
import com.github.ljarka.picfort.core.model.NotificationChecker
import com.github.ljarka.picfort.core.model.WallAssistantProvider
import com.github.ljarka.picfort.core.network.AccessTokenStore
import com.github.ljarka.picfort.core.network.PicfortHttpClient
import com.github.ljarka.picfort.core.network.PicfortServerClient
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import java.util.concurrent.TimeUnit
import javax.inject.Singleton
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient

/** Also creates the classes shared with iOS: they carry no Hilt annotations (ADR 0028). */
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
    fun wallPhotos(impl: UriWallPhotos): WallPhotos = impl

    @Provides
    @Singleton
    fun wallApi(server: PicfortServerClient, json: Json): WallApi = WallApi(server, json)

    @Provides
    @Singleton
    fun wallRepository(api: WallApi, photos: WallPhotos, tokens: AccessTokenStore): WallRepository =
        WallRepository(api, photos, currentUserId = { tokens.userId })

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
