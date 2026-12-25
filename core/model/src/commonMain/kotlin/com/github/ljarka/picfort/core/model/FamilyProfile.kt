package com.github.ljarka.picfort.core.model

/** A user of the Immich server, as Immich's sync tells it (`UserV1`). */
data class ImmichUser(
    val id: String,
    val name: String,
    /** Immich's avatar color name (primary, pink, red, …), or null when nobody picked one. */
    val avatarColor: String? = null,
    val hasProfileImage: Boolean = false,
    /** Epoch millis; changes with the profile image (cache key). */
    val profileChangedAt: Long? = null,
)

/** What the family set for a member on the Picfort server (`/family`). */
data class FamilyProfile(
    val userId: String,
    val displayName: String? = null,
    /** Absolute URL on the Picfort server, or null. */
    val photoUrl: String? = null,
    val hidden: Boolean? = null,
    val manual: Boolean = false,
    val birthDate: String? = null,
    /** Initials instead of the Immich account picture ("Clear"). */
    val noPhoto: Boolean = false,
)
