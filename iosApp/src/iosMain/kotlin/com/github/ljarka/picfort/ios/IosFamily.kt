package com.github.ljarka.picfort.ios

import com.github.ljarka.picfort.core.model.FamilyMember
import com.github.ljarka.picfort.core.model.FamilyMemberProvider
import com.github.ljarka.picfort.core.model.FamilyProfile
import com.github.ljarka.picfort.core.model.ImmichUser
import com.github.ljarka.picfort.core.network.PicfortServerException
import com.github.ljarka.picfort.core.server.PicfortServer
import com.github.ljarka.picfort.core.server.ServerMethod
import com.github.ljarka.picfort.core.server.ServerRequest
import com.github.ljarka.picfort.core.ui.family.FamilyUserUi
import com.github.ljarka.picfort.core.ui.family.hiddenIds
import com.github.ljarka.picfort.core.ui.family.immichMembers
import com.github.ljarka.picfort.core.ui.family.mergeFamilyUsers
import com.github.ljarka.picfort.core.ui.family.visibleMembers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What both servers last said about the family, as it is saved on the iPhone. */
@Serializable
internal data class FamilyAnswers(
    val users: List<SavedUser> = emptyList(),
    val profiles: List<ProfileDto> = emptyList(),
    /** Member id → who they are in my Immich photos. */
    val faces: Map<String, String> = emptyMap(),
)

@Serializable
internal data class SavedUser(
    val id: String,
    val name: String,
    val avatarColor: String? = null,
    val hasProfileImage: Boolean = false,
    val profileChangedAt: Long? = null,
)

@Serializable
internal data class ProfileDto(
    @SerialName("user_id") val userId: String,
    @SerialName("display_name") val displayName: String? = null,
    @SerialName("photo_url") val photoUrl: String? = null,
    val hidden: Boolean? = null,
    val manual: Boolean = false,
    @SerialName("birth_date") val birthDate: String? = null,
    @SerialName("no_photo") val noPhoto: Boolean = false,
)

@Serializable
private data class ProfilesDto(val profiles: List<ProfileDto> = emptyList())

@Serializable
private data class PeopleDto(val people: Map<String, String> = emptyMap())

/**
 * The family on an iPhone, read only: what `FamilyRepository` is on Android, with the same names, colors and
 * photos ([mergeFamilyUsers]). Without a connection it is the last one, from [saved].
 */
internal class IosFamily(
    private val server: PicfortServer,
    private val immichUsers: suspend () -> List<ImmichUser>?,
    private val saved: SavedFamily,
    private val immich: String,
    override val myId: String,
) : FamilyMemberProvider {
    private val json = Json { ignoreUnknownKeys = true }
    private val answers = MutableStateFlow(saved.load() ?: FamilyAnswers())
    private val refreshing = Mutex()

    /** Nobody before Immich has answered once: the profiles alone would give people other colors. */
    private val family: Flow<List<FamilyUserUi>> = answers.map { known ->
        if (known.users.isEmpty()) return@map emptyList()
        mergeFamilyUsers(
            immichUsers = known.users.map {
                ImmichUser(it.id, it.name, it.avatarColor, it.hasProfileImage, it.profileChangedAt)
            },
            profiles = known.profiles.associate { it.userId to it.toProfile() },
            myId = myId,
            immichServerUrl = immich,
            myPersonIds = known.faces,
        )
    }

    override val members: Flow<List<FamilyMember>> = family.map { it.immichMembers(myId) }
    override val allMembers: Flow<List<FamilyMember>> = family.map { it.visibleMembers(myId) }
    override val hiddenIds: Flow<Set<String>> = family.map { it.hiddenIds() }
    override val myPersonIds: Flow<Map<String, String>> = answers.map { it.faces }

    /** Asks both servers; what one of them doesn't say stays as it was. */
    override suspend fun refresh(): PicfortServerException? {
        // Both tabs and the detail ask on their own: one at a time is enough.
        if (!refreshing.tryLock()) return null
        try {
            return coroutineScope {
                val users = async { immichUsers() }
                val before = answers.value
                var error: PicfortServerException? = null
                val profiles = try {
                    get<ProfilesDto>("family").profiles
                } catch (e: PicfortServerException.Outdated) {
                    error = e
                    emptyList()
                } catch (e: PicfortServerException) {
                    error = e
                    before.profiles
                }
                // A server older than T-052 has no faces.
                val faces = if (error != null) {
                    before.faces
                } else {
                    try {
                        get<PeopleDto>("family", "people").people
                    } catch (_: PicfortServerException) {
                        before.faces
                    }
                }
                val now = FamilyAnswers(users.await()?.map { it.toSaved() } ?: before.users, profiles, faces)
                if (now != before) {
                    answers.value = now
                    saved.save(now)
                }
                error
            }
        } finally {
            refreshing.unlock()
        }
    }

    private suspend inline fun <reified T> get(vararg path: String): T {
        val body = server.call(ServerRequest(ServerMethod.GET, path.toList())) {
            PicfortServerException.Outdated("family profiles")
        }.body
        return try {
            json.decodeFromString<T>(body)
        } catch (_: IllegalArgumentException) {
            throw PicfortServerException.Other("The Picfort server sent something else than the family")
        }
    }

    private fun ProfileDto.toProfile() = FamilyProfile(
        userId = userId,
        displayName = displayName?.trim()?.takeIf { it.isNotEmpty() },
        photoUrl = photoUrl?.let(server::resolve),
        hidden = hidden,
        manual = manual,
        birthDate = birthDate,
        noPhoto = noPhoto,
    )

    private fun ImmichUser.toSaved() = SavedUser(id, name, avatarColor, hasProfileImage, profileChangedAt)
}
