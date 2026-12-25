package com.github.ljarka.picfort.ui.family

import android.content.Context
import com.github.ljarka.picfort.core.database.UserEntity
import com.github.ljarka.picfort.core.database.UsersDao
import com.github.ljarka.picfort.core.model.BirthDate
import com.github.ljarka.picfort.core.model.FamilyMember
import com.github.ljarka.picfort.core.model.FamilyMemberProvider
import com.github.ljarka.picfort.core.model.FamilyProfile
import com.github.ljarka.picfort.core.model.ImmichUser
import com.github.ljarka.picfort.core.model.ImmichUsersSync
import com.github.ljarka.picfort.core.network.AccessTokenStore
import com.github.ljarka.picfort.core.network.FrameSettingsStore
import com.github.ljarka.picfort.core.network.PicfortServerException
import com.github.ljarka.picfort.core.network.ServerUrlStore
import com.github.ljarka.picfort.core.ui.family.FamilyUserUi
import com.github.ljarka.picfort.core.ui.family.hiddenIds
import com.github.ljarka.picfort.core.ui.family.immichMembers
import com.github.ljarka.picfort.core.ui.family.mergeFamilyUsers
import com.github.ljarka.picfort.core.ui.family.visibleMembers
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Last `GET /family` response saved on disk so custom names and photos survive a cold start offline (T-032). */
interface FamilyOfflineCopy {
    fun save(raw: String)
    fun load(): String?
    fun clear()
}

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

/** What the merge needs of a synced user. */
internal fun UserEntity.toImmichUser() = ImmichUser(id, name, avatarColor, hasProfileImage, profileChangedAt)

/**
 * Single source of family members across the app (T-032): Wall, Shopping, Events, Receipts, Settings.
 */
@Singleton
class FamilyRepository(
    private val backend: FamilyBackend,
    private val people: PeopleSource,
    private val offline: FamilyOfflineCopy,
    private val usersDao: UsersDao,
    private val immichServerUrl: () -> String,
    private val currentUserId: () -> String,
    /** Fills [UsersDao] (the timeline sync); run when it's empty, e.g. right after login. */
    private val syncImmichUsers: suspend () -> Unit = {},
) : FamilyMemberProvider {
    @Inject
    constructor(
        backend: FamilyBackend,
        people: PeopleSource,
        offline: FamilyOfflineCopy,
        usersDao: UsersDao,
        serverUrlStore: ServerUrlStore,
        accessTokenStore: AccessTokenStore,
        usersSync: ImmichUsersSync,
    ) : this(
        backend = backend,
        people = people,
        offline = offline,
        usersDao = usersDao,
        immichServerUrl = { serverUrlStore.serverUrl },
        currentUserId = { accessTokenStore.userId },
        syncImmichUsers = { usersSync.sync() },
    )

    override val myId: String get() = currentUserId()
    val isConfigured: Boolean get() = backend.isConfigured

    private val profiles = MutableStateFlow<Map<String, FamilyProfile>>(loadOfflineProfiles())

    private val _supported = MutableStateFlow(backend.isConfigured)

    /** False when no Picfort server is set or the server is older than T-031 (`404` on `/family`). */
    val supported: StateFlow<Boolean> = _supported.asStateFlow()

    private val _canAddMembers = MutableStateFlow(backend.isConfigured)

    private val _myPersonIds = MutableStateFlow<Map<String, String>>(emptyMap())
    override val myPersonIds: Flow<Map<String, String>> = _myPersonIds
    val canAddMembers: StateFlow<Boolean> = _canAddMembers.asStateFlow()

    /** Every Immich user merged with their custom profile (visible and hidden alike). */
    val users: Flow<List<FamilyUserUi>> =
        combine(usersDao.all(), profiles, _myPersonIds) { immichUsers, profMap, faces ->
            mergeFamilyUsers(
                immichUsers = immichUsers.map { it.toImmichUser() },
                profiles = profMap,
                myId = myId,
                immichServerUrl = immichServerUrl(),
                myPersonIds = faces,
            )
        }

    /** Visible Immich members (people who can post or write). */
    override val members: Flow<List<FamilyMember>> = users.map { it.immichMembers(myId) }

    /** All visible family members (Immich and manual): Wall avatar row, Shopping, Events, pickers. */
    override val allMembers: Flow<List<FamilyMember>> = users.map { it.visibleMembers(myId) }

    /** Ids of hidden users (default test accounts + explicitly hidden), whose posts the wall hides. */
    override val hiddenIds: Flow<Set<String>> = users.map { it.hiddenIds() }

    /** Refreshes profiles from the Picfort server; keeps the offline copy on network errors. */
    private val syncingUsers = java.util.concurrent.atomic.AtomicBoolean(false)

    override suspend fun refresh(): PicfortServerException? {
        // Immich users come only from the sync stream. Before the Photos tab has ever synced
        // (a fresh install) there are none, so the Wall and Shopping had no names or avatars.
        // One at a time: on a big library this is a full timeline sync, and screens refresh every minute.
        if (usersDao.all().first().isEmpty() && syncingUsers.compareAndSet(false, true)) {
            try {
                runCatching { syncImmichUsers() }
            } finally {
                syncingUsers.set(false)
            }
        }
        if (!backend.isConfigured) {
            _supported.value = false
            _canAddMembers.value = false
            profiles.value = emptyMap()
            return null
        }
        if (profiles.value.isEmpty()) {
            val cached = loadOfflineProfiles()
            if (cached.isNotEmpty()) profiles.value = cached
        }
        return try {
            val (fresh, raw) = backend.profiles()
            profiles.value = fresh.associateBy { it.userId }
            offline.save(raw)
            // Optional: a server before T-052 has no /family/people; keep what we had.
            runCatching { backend.myPeople() }.onSuccess { _myPersonIds.value = it }
            _supported.value = true
            // Set at creation from isConfigured: false on a fresh install until setup saves the server.
            _canAddMembers.value = true
            null
        } catch (e: PicfortServerException.Outdated) {
            // Old server without /family: fall back to Immich names/pictures and hide the Settings row.
            _supported.value = false
            _canAddMembers.value = false
            profiles.value = emptyMap()
            offline.clear()
            e
        } catch (e: PicfortServerException) {
            if (profiles.value.isEmpty()) {
                profiles.value = loadOfflineProfiles()
            }
            e
        }
    }

    /**
     * Saves changes from the member sheet (T-032, T-034). Not optimistic: throws [PicfortServerException]
     * on failure so the sheet stays open with a snackbar.
     */
    suspend fun saveMember(
        user: FamilyUserUi,
        displayName: String,
        pickedPersonId: String? = null,
        clearPhoto: Boolean = false,
        showInFamily: Boolean = true,
        birthDate: BirthDate? = null,
        clearBirthDate: Boolean = false,
        /** "Clear" on an Immich user: initials instead of the account picture. */
        noPhoto: Boolean = user.noPhoto,
    ) {
        val sharedPhoto = profiles.value[user.id]?.photoUrl != null
        if (pickedPersonId != null) {
            // The chosen face is who this member is in my photos (T-052), and my avatar for them (T-073).
            backend.linkPerson(user.id, pickedPersonId)
            // The shared photo is only a fallback for those who haven't linked the member:
            // the first face sets it, later ones don't overwrite what others see.
            if (!sharedPhoto) backend.uploadPhoto(user.id, people.faceThumbnailJpeg(pickedPersonId))
        } else if (clearPhoto) {
            if (_myPersonIds.value.containsKey(user.id)) backend.unlinkPerson(user.id)
            if (sharedPhoto) backend.deletePhoto(user.id)
        }
        val trimmedName = displayName.trim().takeIf { it.isNotEmpty() && (!user.isImmichUser || it != user.immichName) }
        val newHidden = !showInFamily
        val hiddenChanged = !user.isMe && (newHidden != user.hidden || profiles.value[user.id]?.hidden != null)
        val birthDateStr = if (clearBirthDate) null else birthDate?.toIsoString()
        val birthDateChanged = clearBirthDate || (birthDate != user.birthDate)
        val today = java.time.LocalDate.now().toString()

        backend.update(
            userId = user.id,
            displayName = trimmedName,
            hidden = if (hiddenChanged) newHidden else null,
            includeHidden = hiddenChanged,
            birthDate = birthDateStr,
            includeBirthDate = birthDateChanged,
            today = today,
            // A new photo resets the flag on the server.
            noPhoto = noPhoto.takeIf {
                user.isImmichUser && pickedPersonId == null && it != user.noPhoto
            },
        )
        refresh()
    }

    suspend fun addMember(displayName: String, birthDate: BirthDate? = null, pickedPersonId: String? = null) {
        val today = java.time.LocalDate.now().toString()
        val birthDateStr = birthDate?.toIsoString()
        try {
            // Fetch the face first: a failure then doesn't leave a member without the chosen photo.
            val photo = pickedPersonId?.let { people.faceThumbnailJpeg(it) }
            val created = backend.addMember(displayName, birthDateStr, today)
            if (photo != null) {
                backend.uploadPhoto(created.userId, photo)
            }
            if (pickedPersonId != null) backend.linkPerson(created.userId, pickedPersonId)
            refresh()
        } catch (e: PicfortServerException.Outdated) {
            _canAddMembers.value = false
            throw e
        }
    }

    suspend fun deleteMember(userId: String) {
        backend.deleteMember(userId)
        refresh()
    }

    suspend fun namedPeople(): List<ImmichPersonItem> = people.namedPeople()

    private fun loadOfflineProfiles(): Map<String, FamilyProfile> {
        if (!backend.isConfigured) return emptyMap()
        val raw = offline.load() ?: return emptyMap()
        return runCatching { backend.decodeProfiles(raw).associateBy { it.userId } }.getOrDefault(emptyMap())
    }
}
