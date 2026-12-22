package com.github.ljarka.picfort.ui.map

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.NightMode
import com.github.ljarka.picfort.core.model.FamilyMember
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
                                modifier = Modifier.offset(x = (40 + 80 * i).dp, y = (150 + 60 * (i % 2)).dp),
                            )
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
