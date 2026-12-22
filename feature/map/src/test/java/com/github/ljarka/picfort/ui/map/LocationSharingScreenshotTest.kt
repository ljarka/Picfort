package com.github.ljarka.picfort.ui.map

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.NightMode
import com.github.ljarka.picfort.core.ui.theme.PicfortTheme
import org.junit.Rule
import org.junit.Test

class LocationSharingScreenshotTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_6, maxPercentDifference = 0.1)

    private fun snap(dark: Boolean = false, content: @Composable () -> Unit) {
        paparazzi.unsafeUpdateConfig(
            DeviceConfig.PIXEL_6.copy(nightMode = if (dark) NightMode.NIGHT else NightMode.NOTNIGHT),
        )
        paparazzi.snapshot { PicfortTheme(darkTheme = dark, dynamicColor = false) { Surface { content() } } }
    }

    @Test
    fun sharing() = snap { LocationSharingSettingsContent(sharing = true, access = LocationAccess.Always) }

    @Test
    fun only_while_open() = snap { LocationSharingSettingsContent(sharing = true, access = LocationAccess.WhileInUse) }

    @Test
    fun no_permission_dark() = snap(dark = true) {
        LocationSharingSettingsContent(sharing = true, access = LocationAccess.None)
    }

    @Test
    fun off() = snap { LocationSharingSettingsContent(sharing = false, access = LocationAccess.Always) }

    @Test
    fun background_explanation() = snap {
        Surface(Modifier.fillMaxSize()) { BackgroundLocationDialog(onContinue = {}, onDismiss = {}) }
    }
}
