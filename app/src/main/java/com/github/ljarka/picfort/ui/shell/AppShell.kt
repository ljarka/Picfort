package com.github.ljarka.picfort.ui.shell

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import androidx.lifecycle.ViewModel
import com.github.ljarka.picfort.R
import com.github.ljarka.picfort.core.network.FrameSettingsStore
import com.github.ljarka.picfort.core.network.normalizeFrameUrl
import com.github.ljarka.picfort.core.ui.component.FloatingTabBar
import com.github.ljarka.picfort.core.ui.component.TabBarItem
import com.github.ljarka.picfort.core.ui.theme.BrandAccent
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/** The five bottom-bar tabs (T-017), in bar order. Daily family things first, photos last. */
enum class Tab(val label: String, @param:DrawableRes val icon: Int, val accent: BrandAccent) {
    WALL("Wall", R.drawable.ic_forum, BrandAccent.Coral),
    SHOPPING("Shopping", R.drawable.ic_shopping_cart, BrandAccent.Mint),
    EVENTS("Events", R.drawable.ic_event, BrandAccent.Amber),
    SCHOOL("School", R.drawable.ic_school, BrandAccent.Sky),
    PHOTOS("Photos", R.drawable.ic_photo_library, BrandAccent.Periwinkle),
}

/** The floating bar of `:core:ui` with Picfort's five tabs. */
@Composable
fun TabBar(selected: Tab?, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier) {
    FloatingTabBar(
        tabs = Tab.entries.map { TabBarItem(it.label, ImageVector.vectorResource(it.icon)) },
        selected = selected?.ordinal,
        onSelect = { onSelect(Tab.entries[it]) },
        modifier = modifier,
    )
}

/**
 * Wraps a tab root. Content draws edge-to-edge behind the floating navigation bar.
 */
@Composable
fun TabRoot(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize()) { content() }
}

/** Settings action for every tab root's top bar. */
@Composable
fun SettingsAction(onClick: () -> Unit) = com.github.ljarka.picfort.core.ui.component.SettingsAction(onClick)

/** Shown by the family features when no Picfort server address is set. */
@Composable
fun ServerRequiredContent(message: String, onSetUpServer: () -> Unit, modifier: Modifier = Modifier) =
    com.github.ljarka.picfort.core.ui.component.ServerRequiredContent(message, onSetUpServer, modifier)

@HiltViewModel
class ServerStatusViewModel @Inject constructor(private val store: FrameSettingsStore) : ViewModel() {
    var configured by mutableStateOf(isConfigured())
        private set

    fun recheck() {
        configured = isConfigured()
    }

    private fun isConfigured() = normalizeFrameUrl(store.frameUrl) != null
}
