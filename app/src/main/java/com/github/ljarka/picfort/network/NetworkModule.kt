package com.github.ljarka.picfort.network

import com.github.ljarka.picfort.BuildConfig
import com.github.ljarka.picfort.core.network.CleartextPolicyInterceptor
import com.github.ljarka.picfort.core.network.PICFORT_KEY_HEADER
import com.github.ljarka.picfort.core.network.PicfortKeyInterceptor
import com.github.ljarka.picfort.core.network.ServerUrlStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
import javax.inject.Singleton
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import okhttp3.logging.HttpLoggingInterceptor.Level
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

@Module
@InstallIn(SingletonComponent::class)
class NetworkModule {

    @Singleton
    @Provides
    fun json() = Json { ignoreUnknownKeys = true }

    @Singleton
    @Provides
    fun okhttp(
        authInterceptor: AuthInterceptor,
        wallAuthInterceptor: PicfortAuthInterceptor,
        picfortKeyInterceptor: PicfortKeyInterceptor,
    ): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .addInterceptor(CleartextPolicyInterceptor())
            .addInterceptor(authInterceptor)
            // Coil loads Family Wall photos with this client too.
            .addInterceptor(wallAuthInterceptor)
            .addInterceptor(picfortKeyInterceptor)
            .addInterceptor(UploadTimeoutInterceptor())
        if (BuildConfig.DEBUG) {
            // Debug only: bodies include the login password. Added last so it
            // sees the final request, with credentials redacted.
            fun logger(level: HttpLoggingInterceptor.Level) = HttpLoggingInterceptor().apply {
                this.level = level
                redactHeader("Authorization")
                redactHeader("x-api-key")
                redactHeader(PICFORT_KEY_HEADER)
            }
            builder.addInterceptor(DebugLoggingInterceptor(logger(Level.BODY), logger(Level.HEADERS)))
        }
        return builder.build()
    }

    @Provides
    fun retrofit(okHttpClient: OkHttpClient, serverUrlStore: ServerUrlStore, json: Json) = Retrofit.Builder()
        .baseUrl(serverUrlStore.serverUrl)
        .client(okHttpClient)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()
}
