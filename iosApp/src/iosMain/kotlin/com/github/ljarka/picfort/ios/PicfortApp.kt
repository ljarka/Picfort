package com.github.ljarka.picfort.ios

import androidx.compose.foundation.ComposeFoundationFlags
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.ComposeUIViewController
import androidx.lifecycle.viewModelScope
import coil3.compose.setSingletonImageLoaderFactory
import com.github.ljarka.picfort.core.server.KtorPicfortServer
import com.github.ljarka.picfort.core.server.serverHttpClient
import com.github.ljarka.picfort.core.ui.component.FloatingTabBar
import com.github.ljarka.picfort.core.ui.component.PicfortIcons
import com.github.ljarka.picfort.core.ui.component.TabBarItem
import com.github.ljarka.picfort.core.ui.theme.AccentTheme
import com.github.ljarka.picfort.core.ui.theme.BrandAccent
import com.github.ljarka.picfort.core.ui.theme.PicfortTheme
import com.github.ljarka.picfort.ui.events.EventsScreen
import com.github.ljarka.picfort.ui.events.EventsTab
import com.github.ljarka.picfort.ui.school.SchoolScreen
import com.github.ljarka.picfort.ui.school.schoolViewModel
import com.github.ljarka.picfort.ui.shopping.ShoppingScreen
import com.github.ljarka.picfort.ui.shopping.ShoppingTab
import io.ktor.client.HttpClient
import kotlinx.coroutines.cancel
import platform.Foundation.NSUserDefaults
import platform.UIKit.UIViewController

private const val LAST_TAB = "last_tab"

/** What Swift shows. */
fun picfortViewController(): UIViewController {
    flingSheetsClosed()
    return ComposeUIViewController { PicfortTheme { PicfortApp() } }
}

/**
 * In Compose 1.13.0 a quick swipe down doesn't close a sheet on iOS: it springs back. The speed is measured
 * inside the sheet, which moves with the finger. The older way of measuring adds the sheet's own movement.
 * Compose 1.14.0-alpha01 measures it on the screen: delete this with the update to 1.14.
 */
@OptIn(ExperimentalFoundationApi::class)
private fun flingSheetsClosed() {
    ComposeFoundationFlags.isDraggableVelocityTrackerFixEnabled = false
    ComposeFoundationFlags.isDragNodeOffsetDoubleCountingFixEnabled = false
}

/** The connect form until someone signs in, then the tabs. */
@Composable
private fun PicfortApp() {
    val http = remember { serverHttpClient() }
    var connection by remember { mutableStateOf(Connection.load()) }
    val photos = remember { MemberPhotos { connection } }
    setSingletonImageLoaderFactory { photos.loader }
    when (val current = connection) {
        null -> ConnectScreen(remember { Connector(http) }, onConnected = { connection = it })

        else -> {
            val session = remember(current) { Session(current, http) }
            DisposableEffect(session) { onDispose { session.close() } }
            Tabs(
                session = session,
                onSignOut = {
                    Connection.clear()
                    session.forget()
                    photos.clear()
                    connection = null
                },
            )
        }
    }
}

/** What someone signed in works with: `:iosApp` makes by hand what Hilt makes on Android. */
private class Session(val connection: Connection, http: HttpClient) {
    private val server = KtorPicfortServer(http) { connection.access() }
    private val savedFamily = SavedFamily("${connection.immich} ${connection.picfort}", connection.userId)
    private val family = IosFamily(
        server = server,
        immichUsers = ImmichUsers(http) { connection.immichAccess() }::all,
        saved = savedFamily,
        immich = connection.immich,
        myId = connection.userId,
    )
    val shopping = ShoppingTab(server, family, connection.picfort, connection.userId)
    val events = EventsTab(server, family)
    val school = schoolViewModel(server, connection.picfort, connection.userId, family)

    fun close() {
        shopping.close()
        events.close()
        school.viewModelScope.cancel()
    }

    /** Signing out: stops first, so that no answer still on its way is saved again. */
    fun forget() {
        close()
        savedFamily.delete()
        shopping.forget()
    }
}

/** In Android's order, with its icons and colors. */
private enum class Tab(val item: TabBarItem, val accent: BrandAccent) {
    Shopping(TabBarItem("Shopping", PicfortIcons.ShoppingCart), BrandAccent.Mint),
    Events(TabBarItem("Events", PicfortIcons.Event), BrandAccent.Amber),
    School(TabBarItem("School", PicfortIcons.School), BrandAccent.Sky),
    ;

    /** The app opens on the last one used. */
    fun save() = NSUserDefaults.standardUserDefaults.setObject(name, LAST_TAB)

    companion object {
        fun last(): Tab {
            val name = NSUserDefaults.standardUserDefaults.stringForKey(LAST_TAB)
            return entries.firstOrNull { it.name == name } ?: Events
        }
    }
}

private enum class Info { Account, AddChildren, EditBirthday }

@Composable
private fun Tabs(session: Session, onSignOut: () -> Unit) {
    var tab by remember { mutableStateOf(Tab.last()) }
    var info by remember { mutableStateOf<Info?>(null) }
    // Keeps each tab's scroll position; the rest lives in the session.
    val tabs = rememberSaveableStateHolder()
    AccentTheme(tab.accent) {
        Box(Modifier.fillMaxSize()) {
            tabs.SaveableStateProvider(tab.name) {
                when (tab) {
                    Tab.Shopping -> ShoppingScreen(
                        tab = session.shopping,
                        onSettingsClick = { info = Info.Account },
                    )

                    Tab.Events -> EventsScreen(
                        tab = session.events,
                        onSettingsClick = { info = Info.Account },
                        onEditBirthday = { info = Info.EditBirthday },
                    )

                    Tab.School -> SchoolScreen(
                        viewModel = session.school,
                        onSettingsClick = { info = Info.Account },
                        onOpenFamily = { info = Info.AddChildren },
                    )
                }
            }
            val atRoot = when (tab) {
                Tab.Shopping -> session.shopping.isAtLists
                Tab.Events -> session.events.isAtList
                Tab.School -> true
            }
            if (atRoot) {
                FloatingTabBar(
                    tabs = Tab.entries.map { it.item },
                    selected = tab.ordinal,
                    onSelect = { tab = Tab.entries[it].also(Tab::save) },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
        info?.let { InfoDialog(it, session.connection, onClose = { info = null }, onSignOut) }
    }
}

@Composable
private fun InfoDialog(info: Info, connection: Connection, onClose: () -> Unit, onSignOut: () -> Unit) = when (info) {
    Info.Account -> InfoDialog(
        title = "Signed in as ${connection.email}",
        text = "Immich: ${connection.immich}\nPicfort: ${connection.picfort}",
        onClose = onClose,
        action = { TextButton(onClick = onSignOut) { Text("Sign out") } },
    )

    Info.AddChildren -> InfoDialog(
        title = "Add children on Android",
        text = "In Picfort on Android, open Family settings, tap the child and switch on \"Goes to school\".",
        onClose = onClose,
    )

    Info.EditBirthday -> InfoDialog(
        title = "Edit birthdays on Android",
        text = "In Picfort on Android, open Family settings and tap the person.",
        onClose = onClose,
    )
}

@Composable
private fun InfoDialog(title: String, text: String, onClose: () -> Unit, action: @Composable () -> Unit = {}) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
        dismissButton = action,
    )
}
