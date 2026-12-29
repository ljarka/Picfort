package com.github.ljarka.picfort.ios

import androidx.compose.foundation.ComposeFoundationFlags
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.ComposeUIViewController
import coil3.compose.setSingletonImageLoaderFactory
import com.github.ljarka.picfort.core.server.KtorPicfortServer
import com.github.ljarka.picfort.core.server.serverHttpClient
import com.github.ljarka.picfort.core.ui.component.FloatingTabBar
import com.github.ljarka.picfort.core.ui.component.PicfortIcons
import com.github.ljarka.picfort.core.ui.component.TabBarItem
import com.github.ljarka.picfort.core.ui.page.WhileVisible
import com.github.ljarka.picfort.core.ui.theme.AccentTheme
import com.github.ljarka.picfort.core.ui.theme.BrandAccent
import com.github.ljarka.picfort.core.ui.theme.PicfortTheme
import com.github.ljarka.picfort.ui.events.EventsScreen
import com.github.ljarka.picfort.ui.events.EventsTab
import com.github.ljarka.picfort.ui.events.reminders.EventRemindersScreen
import com.github.ljarka.picfort.ui.family.FamilyScreen
import com.github.ljarka.picfort.ui.join.JoinLink
import com.github.ljarka.picfort.ui.join.PendingJoinLink
import com.github.ljarka.picfort.ui.school.SchoolScreen
import com.github.ljarka.picfort.ui.school.SchoolTab
import com.github.ljarka.picfort.ui.shopping.ShoppingScreen
import com.github.ljarka.picfort.ui.shopping.ShoppingTab
import com.github.ljarka.picfort.ui.wall.WallScreen
import com.github.ljarka.picfort.ui.wall.WallTab
import io.ktor.client.HttpClient
import platform.Foundation.NSUserDefaults
import platform.UIKit.UIViewController

private const val LAST_TAB = "last_tab"

private val joinLinks = PendingJoinLink()

/** What opened the app: a `picfort://join` link, when the Camera app reads the family's QR code (ADR 0026). */
fun openLink(url: String) {
    JoinLink.parse(url)?.let(joinLinks::offer)
}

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

/** The setup page until someone signs in, then the tabs. */
@Composable
private fun PicfortApp() {
    val http = remember { serverHttpClient() }
    var connection by remember { mutableStateOf(Connection.load()) }
    val photos = remember { MemberPhotos { connection } }
    setSingletonImageLoaderFactory { photos.loader }
    when (val current = connection) {
        null -> SetupScreen(http, joinLinks, onConnected = { connection = it })

        else -> {
            val session = remember(current) { Session(current, http) }
            DisposableEffect(session) {
                BackgroundRefresh.open = session
                onDispose {
                    BackgroundRefresh.open = null
                    session.close()
                }
            }
            SignedIn(
                session = session,
                onSignOut = {
                    BackgroundRefresh.cancel()
                    Connection.clear()
                    session.forget()
                    photos.clear()
                    connection = null
                },
            )
            AlreadySetUp(joinLinks)
        }
    }
}

/** A family's QR code is only for a phone that isn't set up yet. */
@Composable
private fun AlreadySetUp(links: PendingJoinLink) {
    val link by links.link.collectAsState()
    if (link != null) {
        AlertDialog(
            onDismissRequest = { links.take() },
            title = { Text("Picfort is already set up on this iPhone") },
            text = { Text("To join with this QR code, sign out first.") },
            confirmButton = { TextButton(onClick = { links.take() }) { Text("Close") } },
        )
    }
}

/** What someone signed in works with: `:iosApp` makes by hand what Hilt makes on Android. */
internal class Session(val connection: Connection, http: HttpClient) {
    private val server = KtorPicfortServer(http) { connection.access() }
    private val savedFamily = SavedFamily("${connection.immich} ${connection.picfort}", connection.userId)
    val family = IosFamily(
        server = server,
        immichUsers = ImmichUsers(http) { connection.immichAccess() }::all,
        people = ImmichPeople(http) { connection.immichAccess() },
        saved = savedFamily,
        immich = connection.immich,
        myId = connection.userId,
    )
    val events = EventsTab(server, family)
    val shopping = ShoppingTab(
        server = server,
        family = family,
        address = connection.picfort,
        userId = connection.userId,
        onNotificationsAllowed = events::replanReminders,
    )
    val school = SchoolTab(server, connection.picfort, connection.userId, family)
    val wall =
        WallTab(server, family, events.upcoming, connection.userId, onNotificationsAllowed = events::replanReminders)

    fun close() {
        wall.close()
        shopping.close()
        events.close()
        school.close()
    }

    /** Signing out: stops first, so that no answer still on its way is saved again. */
    fun forget() {
        close()
        savedFamily.delete()
        shopping.forget()
        events.forget()
        school.forget()
        wall.forget()
    }
}

/** In Android's order, with its icons and colors. */
private enum class Tab(val item: TabBarItem, val accent: BrandAccent) {
    Wall(TabBarItem("Wall", PicfortIcons.Forum), BrandAccent.Coral),
    Shopping(TabBarItem("Shopping", PicfortIcons.ShoppingCart), BrandAccent.Mint),
    Events(TabBarItem("Events", PicfortIcons.Event), BrandAccent.Amber),
    School(TabBarItem("School", PicfortIcons.School), BrandAccent.Sky),
    ;

    /** The app opens on the last one used. */
    fun save() = NSUserDefaults.standardUserDefaults.setObject(name, LAST_TAB)

    companion object {
        fun last(): Tab {
            val name = NSUserDefaults.standardUserDefaults.stringForKey(LAST_TAB)
            return entries.firstOrNull { it.name == name } ?: Wall
        }
    }
}

/** Family over the tabs; [editUserId]'s sheet opens at once. */
private class FamilyPage(val editUserId: String? = null)

@Composable
private fun SignedIn(session: Session, onSignOut: () -> Unit) {
    var account by remember { mutableStateOf(false) }
    var family by remember { mutableStateOf<FamilyPage?>(null) }
    var reminders by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(Tab.last()) }
    WhileVisible(session) {
        session.shopping.pruneExpiredReminders()
        session.events.refreshReminders()
        session.shopping.refreshReminders()
        if (!session.wall.isShown) session.wall.checkNews()
    }
    val tapped by tappedNotification.collectAsState()
    // Waits for an open event form to close.
    LaunchedEffect(tapped, session.events.isFormOpen) {
        val opened = tapped
        if (opened != null && !session.events.isFormOpen) {
            account = false
            family = null
            reminders = false
            when (opened) {
                is Tapped.Event -> session.events.showReminded(opened.id)

                is Tapped.ShoppingList -> {
                    session.events.closePages()
                    selected = Tab.Shopping
                    session.shopping.show(opened.id)
                }

                is Tapped.WallPost -> {
                    session.events.closePages()
                    selected = Tab.Wall
                    session.wall.show(opened.id)
                }
            }
            tappedNotification.value = null
        }
    }
    // Keeps each tab's scroll position; the rest lives in the session.
    val tabs = rememberSaveableStateHolder()
    val page = family
    when {
        reminders -> EventRemindersScreen(session.events, onBack = { reminders = false })

        page == null -> Tabs(
            session = session,
            saved = tabs,
            selected = selected,
            onSelect = {
                selected = it
                it.save()
            },
            onSettingsClick = { account = true },
            onOpenFamily = { family = FamilyPage(editUserId = it) },
        )

        else -> FamilyScreen(
            repository = session.family.repository,
            school = session.school.membership,
            onBack = { family = null },
            editUserId = page.editUserId,
        )
    }
    if (account) {
        AccountDialog(
            connection = session.connection,
            onClose = { account = false },
            onOpenFamily = {
                account = false
                family = FamilyPage()
            },
            onOpenReminders = {
                account = false
                reminders = true
            },
            onSignOut = onSignOut,
        )
    }
}

/** [onOpenFamily] gets the member to edit, or null for the whole family. */
@Composable
private fun Tabs(
    session: Session,
    saved: SaveableStateHolder,
    selected: Tab,
    onSelect: (Tab) -> Unit,
    onSettingsClick: () -> Unit,
    onOpenFamily: (String?) -> Unit,
) {
    // An event can be opened on the Wall as well; going back from it returns there, as on Android.
    val tab = if (session.events.isAtList) selected else Tab.Events

    AccentTheme(tab.accent) {
        Box(Modifier.fillMaxSize()) {
            saved.SaveableStateProvider(tab.name) {
                when (tab) {
                    Tab.Wall -> WallScreen(
                        tab = session.wall,
                        onSettingsClick = onSettingsClick,
                        onEditMember = onOpenFamily,
                        onOpenFamily = { onOpenFamily(null) },
                        onOpenEvent = session.events::show,
                        onOpenEvents = { onSelect(Tab.Events) },
                    )

                    Tab.Shopping -> ShoppingScreen(session.shopping, onSettingsClick)

                    Tab.Events -> EventsScreen(session.events, onSettingsClick, onEditBirthday = onOpenFamily)

                    Tab.School -> SchoolScreen(
                        tab = session.school,
                        onSettingsClick = onSettingsClick,
                        onOpenFamily = { onOpenFamily(null) },
                    )
                }
            }
            val atRoot = when (tab) {
                Tab.Shopping -> session.shopping.isAtLists
                Tab.Events -> session.events.isAtList
                Tab.Wall, Tab.School -> true
            }
            if (atRoot) {
                FloatingTabBar(
                    tabs = Tab.entries.map { it.item },
                    selected = tab.ordinal,
                    onSelect = { onSelect(Tab.entries[it]) },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }
}

/** Behind the gear, until the iPhone has Settings. */
@Composable
private fun AccountDialog(
    connection: Connection,
    onClose: () -> Unit,
    onOpenFamily: () -> Unit,
    onOpenReminders: () -> Unit,
    onSignOut: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Signed in as ${connection.email}") },
        text = {
            Column {
                Text("Immich: ${connection.immich}\nPicfort: ${connection.picfort}")
                TextButton(onClick = onOpenFamily) { Text("Family settings") }
                TextButton(onClick = onOpenReminders) { Text("Event reminders") }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
        dismissButton = { TextButton(onClick = onSignOut) { Text("Sign out") } },
    )
}
