package com.github.ljarka.picfort.ui.map

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.NightMode
import com.github.ljarka.picfort.core.model.FamilyMember
import com.github.ljarka.picfort.core.model.MapNote
import com.github.ljarka.picfort.core.model.MapPhoto
import com.github.ljarka.picfort.core.ui.avatar.avatarColor
import com.github.ljarka.picfort.core.ui.theme.PicfortTheme
import java.time.Duration
import java.time.Instant
import org.junit.Rule
import org.junit.Test

class FamilyMapScreenshotTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_6, maxPercentDifference = 0.1)

    private val now = Instant.parse("2026-12-22T12:00:00Z")

    private fun member(name: String, color: String, ageMinutes: Long?, accuracy: Double = 25.0) = MapMember(
        FamilyMember(name.lowercase(), name, null, avatarColor(color)),
        ageMinutes?.let { Position(0.0, 0.0, accuracy, now - Duration.ofMinutes(it)) },
    )

    private val all = FamilyMapUi(
        loaded = true,
        members = listOf(
            member("Mama", "pink", 12),
            member("Tata", "blue", 0),
            member("Ola", "green", 4),
            member("Babcia Zosia", "yellow", 190, accuracy = 60.0),
            member("Dziadek", "purple", null),
        ),
        now = now,
    )
    private val withNotes = all.copy(
        notes = listOf(
            MapNote(
                1, "mama", "Mama", "Tu są najlepsze lody w mieście, koniecznie pistacjowe!", "photo",
                now - Duration.ofHours(3), 0.0, 0.0, "Zakopane",
            ),
            MapNote(2, "ola", "Ola", "Widziałam sarnę", null, now - Duration.ofDays(40), 0.0, 0.0, null),
        ),
    )
    private val sunset by lazy { createBitmap(90, 60).apply { eraseColor(0xFFE58A4F.toInt()) } }
    private val kuba = MapMember(
        FamilyMember("kuba", "Kuba", null, avatarColor("red"), isImmichUser = false),
        position = null,
    )
    private val withPhotos = withNotes.copy(
        members = withNotes.members + kuba,
        showPhotos = true,
        photos = List(12) { MapPhoto("$it", 0.0, 0.0, "photo") },
        linkedIds = setOf("mama", "ola", "kuba"),
    )
    private val nobody = all.copy(members = all.members.map { it.copy(position = null) })

    /** The real pins on a plain background: Paparazzi can't draw MapLibre. */
    private fun snap(state: FamilyMapUi, dark: Boolean = false) {
        paparazzi.unsafeUpdateConfig(
            DeviceConfig.PIXEL_6.copy(nightMode = if (dark) NightMode.NIGHT else NightMode.NOTNIGHT),
        )
        paparazzi.snapshot {
            PicfortTheme(darkTheme = dark, dynamicColor = false) {
                FamilyMapContent(state) { modifier ->
                    val density = LocalDensity.current.density
                    Box(
                        modifier.background(if (dark) Color(0xFF1B212C) else MaterialTheme.colorScheme.surfaceVariant),
                    ) {
                        state.onMap.forEachIndexed { i, m ->
                            Image(
                                drawPin(pinLook(m, checkNotNull(m.position), state, null), density).asImageBitmap(),
                                contentDescription = null,
                                modifier = Modifier.offset(x = (40 + 80 * i).dp, y = (210 + 60 * (i % 2)).dp),
                            )
                        }
                        if (state.notes != null && state.showNotes) {
                            val look = noteLook()
                            val ola = NoteAuthor(avatarColor("green").toArgb(), "O", null)
                            val mama = NoteAuthor(avatarColor("pink").toArgb(), "M", null)
                            val markers = listOf(
                                drawNote(look, density, author = ola),
                                drawNote(look, density, photo = sunset, author = mama),
                                drawNote(look, density, count = "3"),
                                drawNote(look, density, count = "99+"),
                            )
                            markers.forEachIndexed { i, marker ->
                                Image(
                                    marker.asImageBitmap(),
                                    contentDescription = null,
                                    modifier = Modifier.offset(x = (50 + 80 * i).dp, y = 390.dp),
                                )
                            }
                        }
                        if (state.photos != null) {
                            val look = photoLook()
                            val markers = listOf(
                                drawPhoto(look, density, null),
                                drawPhoto(look, density, sunset),
                                drawPhotoPile(look, density, "12"),
                                drawPhotoPile(look, density, "1.2k"),
                            )
                            markers.forEachIndexed { i, marker ->
                                Image(
                                    marker.asImageBitmap(),
                                    contentDescription = null,
                                    modifier = Modifier.offset(x = (50 + 80 * i).dp, y = 460.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    fun everyone() = snap(all)

    @Test
    fun everyone_dark() = snap(all, dark = true)

    @Test
    fun one_selected() = snap(all.copy(selectedId = "ola"))

    @Test
    fun old_position_selected_dark() = snap(all.copy(selectedId = "babcia zosia"), dark = true)

    @Test
    fun notes() = snap(withNotes)

    @Test
    fun notes_dark() = snap(withNotes, dark = true)

    @Test
    fun notes_off() = snap(withNotes.copy(showNotes = false))

    @Test
    fun note_selected() = snap(withNotes.copy(noteIds = listOf(1)))

    @Test
    fun note_several_here_dark() = snap(withNotes.copy(noteIds = listOf(2, 1)), dark = true)

    @Test
    fun photos() = snap(withPhotos)

    @Test
    fun photos_dark() = snap(withPhotos, dark = true)

    @Test
    fun photos_loading() = snap(withPhotos.copy(photos = null))

    @Test
    fun photos_none() = snap(withPhotos.copy(photos = emptyList()))

    @Test
    fun finding_my_location() = snap(withNotes.copy(locating = true))

    @Test
    fun my_location_not_found() = snap(withNotes.copy(hereFailed = true))

    @Test
    fun photos_failed() = snap(withPhotos.copy(photos = null, photosFailed = true))

    @Test
    fun photos_of_a_person() = snap(withPhotos.copy(selectedId = "ola"))

    @Test
    fun photos_of_a_child_without_a_phone() = snap(withPhotos.copy(selectedId = "kuba"))

    @Test
    fun photos_person_not_linked_dark() =
        snap(withPhotos.copy(selectedId = "babcia zosia", photos = emptyList()), dark = true)

    @Test
    fun not_sharing_selected() = snap(all.copy(selectedId = "dziadek"))

    @Test
    fun nobody_shares_and_my_sharing_is_off() = snap(nobody.copy(notSharing = true))

    @Test
    fun offline() = snap(all.copy(error = "Can't reach the Picfort server at photos.example.com"))

    @Test
    fun older_server() =
        snap(nobody.copy(loaded = false, error = "This Picfort server has no family map yet, update it"))

    @Test
    fun no_server() = snap(FamilyMapUi(configured = false))
}
