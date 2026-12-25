package com.github.ljarka.picfort.core.ui.family

import com.github.ljarka.picfort.core.model.BirthDate
import com.github.ljarka.picfort.core.model.FamilyProfile
import com.github.ljarka.picfort.core.model.ImmichUser
import com.github.ljarka.picfort.core.ui.avatar.avatarColor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The family looks the same on Android and iOS: these run on both. */
class FamilyUsersTest {

    private val immichUsers = listOf(
        ImmichUser("mama", "Anna Kowalska", "pink", hasProfileImage = true, profileChangedAt = 42L),
        ImmichUser("tata", "Piotr Kowalski", "blue"),
        ImmichUser("test", "LukaszTest", "gray"),
    )

    @Test
    fun `members without a picked Immich color get different ones and picked colors stay`() {
        val users = listOf(
            ImmichUser("c", "Ola", null),
            ImmichUser("a", "Mama", "primary"),
            ImmichUser("b", "Tata", null),
            ImmichUser("d", "Babcia", "green"),
        )
        val merged = mergeFamilyUsers(users, emptyMap(), myId = "a", immichServerUrl = "").associateBy { it.id }

        assertEquals(3, listOf("a", "b", "c").map { merged.getValue(it).color }.toSet().size)
        // Handed out in id order, so every phone shows the same colors.
        assertEquals(avatarColor(null, 0), merged.getValue("a").color)
        assertEquals(avatarColor(null, 2), merged.getValue("c").color)
        assertEquals(avatarColor("green"), merged.getValue("d").color)
    }

    @Test
    fun `merge rules for name and avatar and hidden default and override and logged-in user`() {
        // Without profiles: Immich names & pictures, LukaszTest hidden by default.
        val defaults = mergeFamilyUsers(
            immichUsers = immichUsers,
            profiles = emptyMap(),
            myId = "mama",
            immichServerUrl = "https://photos.example.com/",
        ).associateBy { it.id }

        assertEquals("Anna Kowalska", defaults.getValue("mama").name)
        assertEquals(
            "https://photos.example.com/api/users/mama/profile-image?v=42",
            defaults.getValue("mama").avatarUrl,
        )
        assertFalse(defaults.getValue("mama").hasCustomPhoto)
        assertFalse(defaults.getValue("mama").hidden)
        assertTrue(defaults.getValue("mama").isMe)

        assertNull(defaults.getValue("tata").avatarUrl)
        assertFalse(defaults.getValue("tata").hidden)
        assertTrue(defaults.getValue("test").hidden)

        // Custom profile: rename Mama, custom photo for Tata, unhide LukaszTest, hide Tata, try to hide me.
        val profiles = mapOf(
            "mama" to
                FamilyProfile(
                    "mama",
                    displayName = "Mama",
                    photoUrl = "http://picfort/family/photo/m.jpg",
                    hidden = true,
                ),
            "tata" to
                FamilyProfile(
                    "tata",
                    displayName = "Tata",
                    photoUrl = "http://picfort/family/photo/t.jpg",
                    hidden = true,
                ),
            "test" to FamilyProfile("test", displayName = null, photoUrl = null, hidden = false),
        )
        val merged = mergeFamilyUsers(
            immichUsers = immichUsers,
            profiles = profiles,
            myId = "mama",
            immichServerUrl = "https://photos.example.com",
        ).associateBy { it.id }

        assertEquals("Mama", merged.getValue("mama").name)
        assertEquals("Anna Kowalska", merged.getValue("mama").immichName)
        assertEquals("http://picfort/family/photo/m.jpg", merged.getValue("mama").avatarUrl)
        assertEquals(
            "https://photos.example.com/api/users/mama/profile-image?v=42",
            merged.getValue("mama").immichAvatarUrl,
        )
        assertTrue(merged.getValue("mama").hasCustomPhoto)
        // Logged-in user is never hidden, even if the profile says hidden = true or name has "test".
        assertFalse(merged.getValue("mama").hidden)

        assertTrue(merged.getValue("tata").hidden)
        assertFalse(merged.getValue("test").hidden)
    }

    @Test
    fun `renaming a member updates the display name in merged family members`() {
        val merged = mergeFamilyUsers(
            immichUsers = immichUsers,
            profiles = mapOf("mama" to FamilyProfile("mama", displayName = "Mama")),
            myId = "mama",
            immichServerUrl = "https://photos.example.com",
        )
        val mama = merged.find { it.id == "mama" }
        assertEquals("Mama", mama?.name)
        assertEquals("Mama", mama?.toMember()?.name)
    }

    @Test
    fun `merge family users marks immich vs manual and parses birth dates`() {
        val immich = listOf(
            ImmichUser("1", "Mama", avatarColor = "pink"),
        )
        val profiles = mapOf(
            "1" to FamilyProfile("1", displayName = "Mama Anna", birthDate = "1985-05-17"),
            "2" to FamilyProfile("2", displayName = "Babcia Zosia", manual = true, birthDate = "--12-05"),
        )
        val merged = mergeFamilyUsers(immich, profiles, myId = "1", immichServerUrl = "http://immich")
        assertEquals(2, merged.size)

        val u1 = merged.first { it.id == "1" }
        assertTrue(u1.isImmichUser)
        assertEquals("Mama Anna", u1.name)
        assertEquals("Mama", u1.immichName)
        assertEquals(BirthDate(5, 17, 1985), u1.birthDate)

        val u2 = merged.first { it.id == "2" }
        assertFalse(u2.isImmichUser)
        assertEquals("Babcia Zosia", u2.name)
        assertEquals("", u2.immichName)
        assertEquals(BirthDate(12, 5, null), u2.birthDate)
    }

    @Test
    fun `me first then by name and without the hidden ones`() {
        val family = mergeFamilyUsers(
            immichUsers = immichUsers + ImmichUser("z", "adam"),
            profiles = mapOf("b" to FamilyProfile("b", displayName = "Babcia", manual = true)),
            myId = "tata",
            immichServerUrl = "",
        )
        assertEquals(listOf("tata", "z", "mama", "b"), family.visibleMembers("tata").map { it.id })
        assertEquals(listOf("tata", "z", "mama"), family.immichMembers("tata").map { it.id })
        assertEquals(setOf("test"), family.hiddenIds())
    }
}
