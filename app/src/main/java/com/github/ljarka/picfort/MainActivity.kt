package com.github.ljarka.picfort

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.github.ljarka.picfort.core.model.LocationSharing
import com.github.ljarka.picfort.core.network.AccessTokenStore
import com.github.ljarka.picfort.core.ui.theme.AccentTheme
import com.github.ljarka.picfort.core.ui.theme.PicfortTheme
import com.github.ljarka.picfort.network.SessionManager
import com.github.ljarka.picfort.ui.events.reminders.EXTRA_OPEN_EVENT_ID
import com.github.ljarka.picfort.ui.join.JoinLink
import com.github.ljarka.picfort.ui.join.PendingJoinLink
import com.github.ljarka.picfort.ui.schooljournal.EXTRA_OPEN_SCHOOL_JOURNAL
import com.github.ljarka.picfort.ui.settings.AppearanceSettingsStore
import com.github.ljarka.picfort.ui.shell.Tab
import com.github.ljarka.picfort.ui.shell.TabBar
import com.github.ljarka.picfort.ui.shopping.reminders.EXTRA_OPEN_SHOPPING_LIST_ID
import com.github.ljarka.picfort.ui.wall.EXTRA_OPEN_WALL_POST_ID
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

@OptIn(ExperimentalSharedTransitionApi::class)
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var sessionManager: SessionManager

    @Inject
    lateinit var appearanceSettings: AppearanceSettingsStore

    @Inject
    lateinit var locationSharing: LocationSharing

    @Inject
    lateinit var pendingJoinLink: PendingJoinLink

    @Inject
    lateinit var accessTokenStore: AccessTokenStore

    /** An event to open from a tapped reminder (T-039), once the app is past login. */
    private val openEventId = MutableStateFlow<Long?>(null)

    /** A shopping list to open from a tapped reminder (T-040). */
    private val openShoppingListId = MutableStateFlow<Long?>(null)

    /** A school-journal screen to open from a tapped notification (T-082, ADR 0017). */
    private val openSchoolJournal = MutableStateFlow<String?>(null)

    /** A wall post whose comments to open from a tapped notification (T-146). */
    private val openWallPostId = MutableStateFlow<Int?>(null)

    private fun takeEventFrom(intent: Intent?) {
        // picfort://join from the system camera (T-148): only for a phone that isn't set up yet.
        JoinLink.parse(intent?.dataString)?.let { link ->
            if (accessTokenStore.hasData()) {
                Toast.makeText(this, "Picfort is already set up on this phone", Toast.LENGTH_LONG).show()
            } else {
                pendingJoinLink.offer(link)
            }
        }
        intent?.getIntExtra(EXTRA_OPEN_WALL_POST_ID, -1)?.takeIf { it > 0 }?.let { openWallPostId.value = it }
        intent?.getLongExtra(EXTRA_OPEN_EVENT_ID, -1L)?.takeIf { it > 0 }?.let { openEventId.value = it }
        intent?.getLongExtra(EXTRA_OPEN_SHOPPING_LIST_ID, -1L)?.takeIf { it > 0 }?.let {
            openShoppingListId.value = it
        }
        intent?.getStringExtra(EXTRA_OPEN_SCHOOL_JOURNAL)?.takeIf { it.isNotBlank() }?.let {
            openSchoolJournal.value = it
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        takeEventFrom(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) takeEventFrom(intent)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT,
            ),
            navigationBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT,
            ),
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        lifecycleScope.launch {
            // My position for the family map while Picfort is open (T-151); never asks for the permission.
            repeatOnLifecycle(Lifecycle.State.STARTED) { locationSharing.shareWhileOpen() }
        }
        setContent {
            val navController = rememberNavController()
            LaunchedEffect(Unit) {
                // Token rejected (revoked, expired, server reset): back to login.
                sessionManager.loggedOut.collect {
                    navController.navigate(Screen.Init) {
                        popUpTo(navController.graph.id) { inclusive = true }
                    }
                }
            }
            val backStackEntry by navController.currentBackStackEntryAsState()
            val destination = backStackEntry?.destination
            val currentTab = Tab.entries.firstOrNull { tab ->
                destination?.hierarchy?.any { it.hasRoute(tab.graph::class) } == true
            }
            val onTabRoot = currentTab != null && destination?.hasRoute(currentTab.root::class) == true
            val pendingEvent by openEventId.collectAsStateWithLifecycle()
            LaunchedEffect(pendingEvent, currentTab != null) {
                // Waits for a tab: Init's navigation to the Wall would pop a detail opened before it.
                val id = pendingEvent ?: return@LaunchedEffect
                if (currentTab != null) {
                    openEventId.value = null
                    navController.navigate(Screen.EventDetail(id))
                }
            }
            val pendingWallPost by openWallPostId.collectAsStateWithLifecycle()
            LaunchedEffect(pendingWallPost, currentTab) {
                // To the Wall first; FamilyWallScreen then opens the post and calls back to clear it.
                if (pendingWallPost != null && currentTab != null && currentTab != Tab.WALL) {
                    navController.navigate(TabGraph.Wall) {
                        popUpTo(Screen.FamilyWall)
                        launchSingleTop = true
                    }
                }
            }
            val pendingList by openShoppingListId.collectAsStateWithLifecycle()
            LaunchedEffect(pendingList, currentTab != null) {
                val id = pendingList ?: return@LaunchedEffect
                if (currentTab != null) {
                    openShoppingListId.value = null
                    navController.navigate(Screen.ShoppingList(id))
                }
            }
            val pendingJournal by openSchoolJournal.collectAsStateWithLifecycle()
            LaunchedEffect(pendingJournal, currentTab != null) {
                val target = pendingJournal ?: return@LaunchedEffect
                if (currentTab != null) {
                    openSchoolJournal.value = null
                    if (target.startsWith("messages:")) {
                        navController.navigate(Screen.SchoolJournalMessage(target.removePrefix("messages:")))
                    } else {
                        navController.navigate(Screen.SchoolJournal(tab = target))
                    }
                }
            }
            val onDayJump = destination?.hasRoute(Screen.Timeline::class) == true &&
                backStackEntry?.toRoute<Screen.Timeline>()?.date != null
            // Bumped when Photos is reselected at its root: the timeline scrolls to the top.
            var photosScrollToTop by remember { mutableIntStateOf(0) }
            val openSettings = { navController.navigate(Screen.Settings) }

            val wallpaperColors by appearanceSettings.wallpaperColors.collectAsStateWithLifecycle()
            PicfortTheme(dynamicColor = wallpaperColors) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    // Each tab and its screens wear the tab's aperture color; Settings and login stay navy.
                    AccentTheme(currentTab?.accent) {
                        SharedTransitionLayout {
                            Box(Modifier.fillMaxSize()) {
                                PicfortNavHost(
                                    navController = navController,
                                    sharedTransitionScope = this@SharedTransitionLayout,
                                    pendingWallPost = pendingWallPost,
                                    onWallPostOpened = { openWallPostId.value = null },
                                    onOpenWallPost = { openWallPostId.value = it },
                                    photosScrollToTop = photosScrollToTop,
                                    openSettings = openSettings,
                                )
                                // Drawn over the screens and removed at once on other screens, so the
                                // photo viewer is edge to edge and its transition is unchanged.
                                if (onTabRoot) {
                                    TabBar(
                                        selected = currentTab,
                                        onSelect = { tab ->
                                            when {
                                                tab != currentTab -> navController.navigate(tab.graph) {
                                                    // Each tab keeps its stack; back from a tab root goes to Wall.
                                                    // Photos opened on a day from an event (T-056) sits on top of
                                                    // that event: not saved, or the event's tab would restore it.
                                                    popUpTo(Screen.FamilyWall) { saveState = !onDayJump }
                                                    launchSingleTop = true
                                                    restoreState = true
                                                }

                                                tab == Tab.PHOTOS -> photosScrollToTop++
                                            }
                                        },
                                        modifier = Modifier.align(Alignment.BottomCenter),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
