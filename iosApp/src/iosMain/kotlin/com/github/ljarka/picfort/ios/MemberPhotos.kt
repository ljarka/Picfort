package com.github.ljarka.picfort.ios

import coil3.ImageLoader
import coil3.PlatformContext
import coil3.annotation.ExperimentalCoilApi
import coil3.disk.DiskCache
import coil3.network.ktor3.KtorNetworkFetcherFactory
import coil3.serviceLoaderEnabled
import com.github.ljarka.picfort.core.server.darwinEngine
import com.github.ljarka.picfort.core.server.photosHttpClient
import io.ktor.client.engine.HttpClientEngine
import okio.Path
import okio.Path.Companion.toPath
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask

/** The photos of family members and of the Wall: loaded with the login of whoever is signed in ([connection]), kept on disk. */
internal class MemberPhotos(
    private val directory: Path = cachesDirectory() / "member_photos",
    private val engine: HttpClientEngine = darwinEngine(),
    private val connection: () -> Connection?,
) {
    @OptIn(ExperimentalCoilApi::class)
    val loader: ImageLoader by lazy {
        val http = photosHttpClient(
            engine = engine,
            immich = { connection()?.immichAccess() },
            picfort = { connection()?.access() },
        )
        ImageLoader.Builder(PlatformContext.INSTANCE)
            // Coil would add a client of its own, which knows nothing about our servers.
            .serviceLoaderEnabled(false)
            .components {
                add(KtorNetworkFetcherFactory(httpClient = http))
                add(GifDecoder.Factory())
            }
            .diskCache { DiskCache.Builder().directory(directory).maxSizeBytes(MAX_BYTES).build() }
            .build()
    }

    /** At sign-out. */
    fun clear() {
        loader.memoryCache?.clear()
        loader.diskCache?.clear()
    }

    private companion object {
        const val MAX_BYTES = 200L * 1024 * 1024
    }
}

/** iOS leaves this folder out of backups and may empty it when space runs out. */
private fun cachesDirectory(): Path =
    (NSSearchPathForDirectoriesInDomains(NSCachesDirectory, NSUserDomainMask, true).first() as String).toPath()
