package com.github.ljarka.picfort.ui.family

import android.content.Context
import com.github.ljarka.picfort.core.database.UsersDao
import com.github.ljarka.picfort.core.model.FamilyMemberProvider
import com.github.ljarka.picfort.core.model.ImmichUser
import com.github.ljarka.picfort.core.model.ImmichUsersSync
import com.github.ljarka.picfort.core.network.AccessTokenStore
import com.github.ljarka.picfort.core.network.FrameSettingsStore
import com.github.ljarka.picfort.core.network.PicfortServerClient
import com.github.ljarka.picfort.core.network.ServerUrlStore
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
private data class SavedFamilyProfiles(val server: String, val user: String, val raw: String)

@Singleton
class FileFamilyOfflineCopy @Inject constructor(
    @ApplicationContext context: Context,
    private val settings: FrameSettingsStore,
    private val tokens: AccessTokenStore,
    private val json: Json,
) : FamilyOfflineCopy {
    private val file = File(context.filesDir, "family_profiles.json")

    override fun save(raw: String) {
        val saved = SavedFamilyProfiles(settings.frameUrl, tokens.userId, raw)
        runCatching { file.writeText(json.encodeToString(SavedFamilyProfiles.serializer(), saved)) }
    }

    override fun load(): String? {
        val saved = runCatching {
            json.decodeFromString(SavedFamilyProfiles.serializer(), file.readText())
        }.getOrNull() ?: return null
        if (saved.server != settings.frameUrl || saved.user != tokens.userId) {
            file.delete()
            return null
        }
        return saved.raw
    }

    override fun clear() {
        runCatching { file.delete() }
    }
}

/** The synced users, with what the family's merge needs of them. */
internal fun UsersDao.immichUsers(): Flow<List<ImmichUser>> = all().map { users ->
    users.map { ImmichUser(it.id, it.name, it.avatarColor, it.hasProfileImage, it.profileChangedAt) }
}

/** Creates Family's classes shared with iOS: they carry no Hilt annotations (ADR 0028). */
@Module
@InstallIn(SingletonComponent::class)
abstract class FamilyModule {
    @Binds
    abstract fun offlineCopy(file: FileFamilyOfflineCopy): FamilyOfflineCopy

    @Binds
    abstract fun peopleSource(api: PeopleApi): PeopleSource

    @Binds
    abstract fun familyMemberProvider(repo: FamilyRepository): FamilyMemberProvider

    companion object {
        @Provides
        @Singleton
        fun backend(server: PicfortServerClient, json: Json): FamilyBackend = FamilyApi(server, json)

        @Provides
        @Singleton
        fun repository(
            backend: FamilyBackend,
            people: PeopleSource,
            offline: FamilyOfflineCopy,
            usersDao: UsersDao,
            serverUrlStore: ServerUrlStore,
            accessTokenStore: AccessTokenStore,
            usersSync: ImmichUsersSync,
        ): FamilyRepository = FamilyRepository(
            backend = backend,
            people = people,
            offline = offline,
            immichUsers = usersDao.immichUsers(),
            immichServerUrl = { serverUrlStore.serverUrl },
            currentUserId = { accessTokenStore.userId },
            syncImmichUsers = { usersSync.sync() },
        )
    }
}
