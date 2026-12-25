package com.github.ljarka.picfort.core.ui.family

import androidx.compose.ui.graphics.Color
import com.github.ljarka.picfort.core.model.BirthDate
import com.github.ljarka.picfort.core.model.FamilyMember
import com.github.ljarka.picfort.core.model.FamilyProfile
import com.github.ljarka.picfort.core.model.ImmichUser
import com.github.ljarka.picfort.core.model.isTestAccount
import com.github.ljarka.picfort.core.model.meFirst
import com.github.ljarka.picfort.core.ui.avatar.avatarColor
import com.github.ljarka.picfort.core.ui.avatar.isChosenAvatarColor

/** One family member (T-032, T-034): an Immich user or a person added by hand, with what the family set. */
data class FamilyUserUi(
    val id: String,
    /** Shown name (`display_name` ?: [immichName]). */
    val name: String,
    val immichName: String = "",
    val avatarUrl: String?,
    val immichAvatarUrl: String? = null,
    val hasCustomPhoto: Boolean = false,
    /** "Clear" was used: initials even though Immich has a picture. */
    val noPhoto: Boolean = false,
    val color: Color,
    val hidden: Boolean = false,
    val isMe: Boolean = false,
    val isImmichUser: Boolean = true,
    val birthDate: BirthDate? = null,
) {
    fun toMember() = FamilyMember(
        id = id,
        name = name,
        avatarUrl = avatarUrl,
        color = color,
        isImmichUser = isImmichUser,
        birthDate = birthDate,
    )
}

/**
 * Pure merge of Immich users ([ImmichUser]) and Picfort server profiles (`/family`) (T-032):
 * - name = `display_name` ?: Immich name
 * - avatar = the face from **my** Immich people ([myPersonIds], T-073) ?: shared profile photo ?:
 *   Immich profile picture (unless `no_photo`) ?: initials on the Immich avatar color.
 *   Person ids belong to one Immich library, so each viewer sees the member's face from their own photos;
 *   the shared photo is only a fallback for viewers who haven't linked the member.
 * - hidden = `hidden` ?: `isTestAccount(Immich name)`; the logged-in user ([myId]) is never hidden.
 */
fun mergeFamilyUsers(
    immichUsers: List<ImmichUser>,
    profiles: Map<String, FamilyProfile>,
    myId: String,
    immichServerUrl: String,
    myPersonIds: Map<String, String> = emptyMap(),
): List<FamilyUserUi> {
    val base = immichServerUrl.trimEnd('/')
    fun myFace(memberId: String): String? =
        myPersonIds[memberId]?.takeIf { base.isNotEmpty() }?.let { "$base/api/people/$it/thumbnail" }
    val immichIds = immichUsers.mapTo(HashSet()) { it.id }
    val manualProfiles = profiles.values.filter { it.manual || !immichIds.contains(it.userId) }
    // Members without a picked color get aperture colors in id order: distinct and the same on every phone.
    val fallbackIndex = (
        immichUsers.filterNot { isChosenAvatarColor(it.avatarColor) }.map { it.id } +
            manualProfiles.map { it.userId }
        ).sorted().withIndex().associate { (i, id) -> id to i }
    val immichList = immichUsers.map { u ->
        val profile = profiles[u.id]
        val shownName = profile?.displayName?.trim()?.takeIf { it.isNotEmpty() } ?: u.name
        val immichAvatar = if (u.hasProfileImage && base.isNotEmpty()) {
            "$base/api/users/${u.id}/profile-image?v=${u.profileChangedAt ?: 0}"
        } else {
            null
        }
        val noPhoto = profile?.noPhoto == true
        val myFace = myFace(u.id)
        val avatarUrl = myFace ?: profile?.photoUrl ?: immichAvatar.takeUnless { noPhoto }
        val isMe = u.id == myId
        val hidden = if (isMe) false else (profile?.hidden ?: isTestAccount(u.name))
        FamilyUserUi(
            id = u.id,
            name = shownName,
            immichName = u.name,
            avatarUrl = avatarUrl,
            immichAvatarUrl = immichAvatar,
            hasCustomPhoto = myFace != null || profile?.photoUrl != null,
            noPhoto = noPhoto,
            color = avatarColor(u.avatarColor, fallbackIndex[u.id] ?: 0),
            hidden = hidden,
            isMe = isMe,
            isImmichUser = true,
            birthDate = BirthDate.parse(profile?.birthDate),
        )
    }

    val manualList = manualProfiles.map { p ->
        val myFace = myFace(p.userId)
        FamilyUserUi(
            id = p.userId,
            name = p.displayName ?: "Member",
            immichName = "",
            avatarUrl = myFace ?: p.photoUrl,
            immichAvatarUrl = null,
            hasCustomPhoto = myFace != null || p.photoUrl != null,
            color = avatarColor(null, fallbackIndex[p.userId] ?: 0),
            hidden = p.hidden ?: false,
            isMe = false,
            isImmichUser = false,
            birthDate = BirthDate.parse(p.birthDate),
        )
    }

    return immichList + manualList
}

/** The visible family, me first, then by name. */
fun List<FamilyUserUi>.visibleMembers(myId: String): List<FamilyMember> = filter { !it.hidden }
    .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    .map { it.toMember() }
    .meFirst(myId)

/** [visibleMembers] without the people added by hand. */
fun List<FamilyUserUi>.immichMembers(myId: String): List<FamilyMember> = filter { it.isImmichUser }.visibleMembers(myId)

fun List<FamilyUserUi>.hiddenIds(): Set<String> = filter { it.hidden }.mapTo(HashSet()) { it.id }
