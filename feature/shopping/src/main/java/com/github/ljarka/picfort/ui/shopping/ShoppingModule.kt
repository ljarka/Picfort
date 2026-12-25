package com.github.ljarka.picfort.ui.shopping

import android.content.Context
import com.github.ljarka.picfort.core.model.ReceiptAiStatusProvider
import com.github.ljarka.picfort.core.model.ShoppingAssistantProvider
import com.github.ljarka.picfort.core.model.WishlistProvider
import com.github.ljarka.picfort.core.network.AccessTokenStore
import com.github.ljarka.picfort.core.network.AppScope
import com.github.ljarka.picfort.core.network.FrameSettingsStore
import com.github.ljarka.picfort.core.network.PicfortServerClient
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
private data class SavedLists(val savedAt: Long, val server: String, val user: String, val raw: String)

/** A JSON file, not Room: no schema to wipe. Ignored (and deleted) for another server or user. */
@Singleton
class FileOfflineCopy @Inject constructor(
    @ApplicationContext context: Context,
    private val settings: FrameSettingsStore,
    private val tokens: AccessTokenStore,
    private val json: Json,
) : OfflineCopy {
    private val file = File(context.filesDir, "shopping_lists.json")

    override fun save(raw: String) {
        val saved = SavedLists(System.currentTimeMillis(), settings.frameUrl, tokens.userId, raw)
        runCatching { file.writeText(json.encodeToString(SavedLists.serializer(), saved)) }
    }

    override fun load(): Pair<Long, String>? {
        val saved =
            runCatching { json.decodeFromString(SavedLists.serializer(), file.readText()) }.getOrNull() ?: return null
        if (saved.server != settings.frameUrl || saved.user != tokens.userId) {
            file.delete()
            return null
        }
        return saved.savedAt to saved.raw
    }
}

/** Creates the classes of Shopping shared with iOS: they carry no Hilt annotations (ADR 0028). */
@Module
@InstallIn(SingletonComponent::class)
abstract class ShoppingModule {
    @Binds
    abstract fun offlineCopy(file: FileOfflineCopy): OfflineCopy

    @Binds
    abstract fun receiptReader(reader: GeminiNanoReceiptReader): ReceiptReader

    @Binds
    abstract fun receiptAiStatus(reader: GeminiNanoReceiptReader): ReceiptAiStatusProvider

    @Binds
    abstract fun assistant(impl: ShoppingAssistantImpl): ShoppingAssistantProvider

    @Binds
    abstract fun wishlistBackend(api: WishlistApi): WishlistBackend

    @Binds
    abstract fun wishlistProvider(repo: WishlistRepository): WishlistProvider

    companion object {
        @Provides
        @Singleton
        fun backend(server: PicfortServerClient, json: Json): ShoppingBackend = ShoppingApi(server, json)

        @Provides
        @Singleton
        fun repository(
            backend: ShoppingBackend,
            offline: OfflineCopy,
            @AppScope scope: CoroutineScope,
        ): ShoppingRepository = ShoppingRepository(backend, offline, scope)
    }
}
