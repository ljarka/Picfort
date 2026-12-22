package com.github.ljarka.picfort

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.navigation
import androidx.navigation.toRoute
import com.github.ljarka.picfort.cleanup.CleanupScreen
import com.github.ljarka.picfort.collections.AlbumScreen
import com.github.ljarka.picfort.collections.AlbumsScreen
import com.github.ljarka.picfort.collections.GridAsset
import com.github.ljarka.picfort.collections.SearchScreen
import com.github.ljarka.picfort.core.database.AssetType
import com.github.ljarka.picfort.locked.LockedFolderScreen
import com.github.ljarka.picfort.memories.MemoriesScreen
import com.github.ljarka.picfort.trash.TrashScreen
import com.github.ljarka.picfort.ui.events.EventDetailScreen
import com.github.ljarka.picfort.ui.events.EventFormScreen
import com.github.ljarka.picfort.ui.events.EventsListScreen
import com.github.ljarka.picfort.ui.family.FamilySettingsScreen
import com.github.ljarka.picfort.ui.frame.FrameScreen
import com.github.ljarka.picfort.ui.frame.FrameSettingsDialog
import com.github.ljarka.picfort.ui.frame.PicfortServerSetupScreen
import com.github.ljarka.picfort.ui.image.ImageDetailsScreen
import com.github.ljarka.picfort.ui.init.InitScreen
import com.github.ljarka.picfort.ui.map.FamilyMapScreen
import com.github.ljarka.picfort.ui.map.FamilyMapTopBarAction
import com.github.ljarka.picfort.ui.school.SchoolScreen
import com.github.ljarka.picfort.ui.schooljournal.JournalTab
import com.github.ljarka.picfort.ui.schooljournal.SchoolJournalMessageScreen
import com.github.ljarka.picfort.ui.schooljournal.SchoolJournalScreen
import com.github.ljarka.picfort.ui.schooljournal.SchoolJournalTopBarAction
import com.github.ljarka.picfort.ui.settings.ExperimentalFeaturesScreen
import com.github.ljarka.picfort.ui.settings.SettingsScreen
import com.github.ljarka.picfort.ui.settings.servers.ServersScreen
import com.github.ljarka.picfort.ui.shell.ServerStatusViewModel
import com.github.ljarka.picfort.ui.shell.TabRoot
import com.github.ljarka.picfort.ui.shopping.ShoppingListScreen
import com.github.ljarka.picfort.ui.shopping.ShoppingListsScreen
import com.github.ljarka.picfort.ui.shopping.SpendingScreen
import com.github.ljarka.picfort.ui.timeline.AlbumRoute
import com.github.ljarka.picfort.ui.timeline.ImageDetailsRoute
import com.github.ljarka.picfort.ui.timeline.TimelineScreen
import com.github.ljarka.picfort.ui.timeline.TimelineSettingsScreen
import com.github.ljarka.picfort.ui.wall.FamilyWallScreen
import com.github.ljarka.picfort.ui.wall.WallNoteSheet
import com.github.ljarka.picfort.videos.VideosScreen
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
internal fun PicfortNavHost(
    navController: NavHostController,
    sharedTransitionScope: SharedTransitionScope,
    pendingWallPost: Int?,
    onWallPostOpened: () -> Unit,
    /** Opens a post with its comments once the Wall is on screen. */
    onOpenWallPost: (Int) -> Unit,
    photosScrollToTop: Int,
    openSettings: () -> Unit,
) {
    NavHost(
        navController = navController,
        startDestination = Screen.Init,
    ) {
        composable<Screen.Init> {
            InitScreen(
                onInitialized = { picfortServerStep ->
                    if (picfortServerStep) {
                        navController.navigate(Screen.PicfortServerSetup) {
                            popUpTo(Screen.Init) { inclusive = true }
                        }
                    } else {
                        navController.navigate(TabGraph.Wall) {
                            popUpTo(Screen.Init) { inclusive = true }
                        }
                    }
                },
            )
        }
        composable<Screen.PicfortServerSetup> {
            PicfortServerSetupScreen(
                onDone = {
                    navController.navigate(TabGraph.Wall) {
                        popUpTo(Screen.PicfortServerSetup) { inclusive = true }
                    }
                },
            )
        }
        navigation<TabGraph.Wall>(startDestination = Screen.FamilyWall) {
            composable<Screen.FamilyWall> {
                TabRoot {
                    FamilyWallScreen(
                        openPostId = pendingWallPost,
                        onPostOpened = onWallPostOpened,
                        onSettingsClick = openSettings,
                        onEditMember = { userId ->
                            navController.navigate(Screen.FamilySettings(userId))
                        },
                        onOpenFamily = { navController.navigate(Screen.FamilySettings()) },
                        onOpenEvent = { id ->
                            navController.navigate(Screen.EventDetail(id))
                        },
                        onOpenEvents = {
                            navController.navigate(TabGraph.Events) {
                                popUpTo(Screen.FamilyWall) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        onOpenFrame = { navController.navigate(Screen.Frame) },
                        onOpenMemories = { navController.navigate(Screen.Memories) },
                        onOpenPlace = { postId -> navController.navigate(Screen.FamilyMap(postId)) },
                        topBarActions = {
                            FamilyMapTopBarAction { navController.navigate(Screen.FamilyMap()) }
                            SchoolJournalTopBarAction {
                                navController.navigate(Screen.SchoolJournal())
                            }
                        },
                    )
                }
            }
        }
        navigation<TabGraph.Shopping>(startDestination = Screen.Shopping) {
            composable<Screen.Shopping> {
                TabRoot {
                    ShoppingListsScreen(
                        onOpen = { list, focusAdd ->
                            navController.navigate(Screen.ShoppingList(list.id, focusAdd))
                        },
                        onArchivedClick = {
                            navController.navigate(Screen.ArchivedShopping())
                        },
                        onSpendingClick = {
                            navController.navigate(Screen.Spending)
                        },
                        onOpenEvent = { id ->
                            navController.navigate(Screen.EventDetail(id))
                        },
                        onSettingsClick = openSettings,
                    )
                }
            }
            composable<Screen.Spending> {
                SpendingScreen(onBack = { navController.popBackStack() })
            }
            composable<Screen.ArchivedShopping> {
                ShoppingListsScreen(
                    onOpen = { list, _ ->
                        navController.navigate(Screen.ShoppingList(list.id))
                    },
                    onBack = { navController.popBackStack() },
                )
            }
            composable<Screen.ShoppingList> { entry ->
                ShoppingListScreen(
                    onBack = { navController.popBackStack() },
                    focusAdd = entry.toRoute<Screen.ShoppingList>().focusAdd,
                )
            }
        }
        navigation<TabGraph.Events>(startDestination = Screen.Events) {
            composable<Screen.Events> {
                TabRoot {
                    EventsListScreen(
                        onOpenEvent = { id ->
                            navController.navigate(Screen.EventDetail(id))
                        },
                        onAddEvent = { navController.navigate(Screen.EventForm()) },
                        onSettingsClick = openSettings,
                    )
                }
            }
        }
        navigation<TabGraph.School>(startDestination = Screen.School) {
            composable<Screen.School> {
                TabRoot {
                    SchoolScreen(
                        onSettingsClick = openSettings,
                        onOpenFamily = { navController.navigate(Screen.FamilySettings()) },
                        topBarActions = {
                            SchoolJournalTopBarAction {
                                navController.navigate(Screen.SchoolJournal())
                            }
                        },
                    )
                }
            }
        }
        navigation<TabGraph.Photos>(startDestination = Screen.Timeline()) {
            composable<Screen.Timeline> { entry ->
                val picfortServer = hiltViewModel<ServerStatusViewModel>()
                // Back from Settings, where the address may have been set or removed.
                LifecycleEventEffect(Lifecycle.Event.ON_START) { picfortServer.recheck() }
                TabRoot {
                    TimelineScreen(
                        sharedTransitionScope = sharedTransitionScope,
                        animatedVisibilityScope = this@composable,
                        onImageClick = { assetId, assetType, imageIndex ->
                            navController.navigate(
                                ImageDetailsRoute(assetId, assetType, imageIndex),
                            ) {
                                popUpTo<Screen.Timeline>()
                            }
                        },
                        onSettingsClick = openSettings,
                        onSearchClick = { navController.navigate(Screen.Search()) },
                        onAlbumsClick = { navController.navigate(Screen.Albums) },
                        onVideosClick = { navController.navigate(Screen.Videos) },
                        scrollToTop = photosScrollToTop,
                        onPersonAssetClick = { asset, index, source ->
                            navController.navigate(
                                ImageDetailsRoute(
                                    asset.id,
                                    AssetType.REMOTE,
                                    index,
                                    source,
                                ),
                            )
                        },
                        // Family settings need the Picfort server: no way in without one.
                        onEditMember = if (picfortServer.configured) {
                            { id -> navController.navigate(Screen.FamilySettings(id)) }
                        } else {
                            null
                        },
                        onOpenFamily = if (picfortServer.configured) {
                            { navController.navigate(Screen.FamilySettings()) }
                        } else {
                            null
                        },
                        scrollToDate = entry.toRoute<Screen.Timeline>().date?.let(
                            LocalDate::parse,
                        ),
                    )
                }
            }
            val openFromCollection: (GridAsset, Int, String) -> Unit = { asset, index, source ->
                navController.navigate(
                    ImageDetailsRoute(asset.id, AssetType.REMOTE, index, source),
                )
            }
            composable<Screen.Cleanup> {
                CleanupScreen(
                    onBack = { navController.popBackStack() },
                    onAssetClick = openFromCollection,
                )
            }
            composable<Screen.Albums> {
                AlbumsScreen(
                    onBack = { navController.popBackStack() },
                    onAlbumClick = { id, name, canDelete ->
                        navController.navigate(AlbumRoute(id, name, canDelete))
                    },
                    onAssetClick = openFromCollection,
                    onLockedFolderClick = { navController.navigate(Screen.LockedFolder) },
                )
            }
            composable<Screen.LockedFolder> {
                LockedFolderScreen(
                    onBack = { navController.popBackStack() },
                    onAssetClick = openFromCollection,
                )
            }
            composable<Screen.Videos> {
                VideosScreen(onBack = { navController.popBackStack() })
            }
            composable<AlbumRoute> {
                AlbumScreen(
                    onBack = { navController.popBackStack() },
                    onAssetClick = openFromCollection,
                )
            }
            composable<Screen.Search> {
                SearchScreen(
                    onBack = { navController.popBackStack() },
                    onAssetClick = openFromCollection,
                )
            }
        }
        composable<Screen.Settings> {
            val picfortServer = hiltViewModel<ServerStatusViewModel>()
            LifecycleEventEffect(Lifecycle.Event.ON_START) { picfortServer.recheck() }
            SettingsScreen(
                onBack = { navController.popBackStack() },
                onFrameClick = { navController.navigate(Screen.Frame) },
                onServersClick = { navController.navigate(Screen.Servers) },
                onFamilyClick = { navController.navigate(Screen.FamilySettings()) },
                onTrashClick = { navController.navigate(Screen.Trash) },
                onCleanupClick = if (picfortServer.configured) {
                    { navController.navigate(Screen.Cleanup) }
                } else {
                    null
                },
                onExperimentalClick = {
                    navController.navigate(Screen.ExperimentalFeatures)
                },
                onTimelineClick = {
                    navController.navigate(Screen.TimelineSettings)
                },
            )
        }
        composable<Screen.Servers> {
            // Settings re-checks the Picfort server when it is back on screen.
            ServersScreen(onBack = { navController.popBackStack() })
        }
        composable<Screen.Trash> {
            TrashScreen(
                onBack = { navController.popBackStack() },
                onAssetClick = { asset, index, source ->
                    navController.navigate(
                        ImageDetailsRoute(asset.id, AssetType.REMOTE, index, source),
                    )
                },
            )
        }
        composable<Screen.TimelineSettings> {
            TimelineSettingsScreen(onBack = { navController.popBackStack() })
        }
        composable<Screen.ExperimentalFeatures> {
            ExperimentalFeaturesScreen(onBack = { navController.popBackStack() })
        }
        composable<Screen.EventDetail> {
            EventDetailScreen(
                onBack = { navController.popBackStack() },
                onEdit = { id -> navController.navigate(Screen.EventForm(id)) },
                onEditBirthday = { memberId ->
                    navController.navigate(Screen.FamilySettings(memberId))
                },
                onOpenPhoto = { id, index, source ->
                    navController.navigate(
                        ImageDetailsRoute(id, AssetType.REMOTE, index, source),
                    )
                },
                // On top of the detail, so Back returns to the birthday.
                onOpenDay = { day ->
                    navController.navigate(Screen.Timeline(day.toString()))
                },
                onOpenAlbum = { id, name, canDelete ->
                    navController.navigate(AlbumRoute(id, name, canDelete))
                },
            )
        }
        composable<Screen.EventForm> {
            EventFormScreen(
                onBack = { navController.popBackStack() },
                // A new event returns to the list, an edit to the detail (which reloads).
                onSaved = { navController.popBackStack() },
                onEventGone = {
                    if (!navController.popBackStack<Screen.EventDetail>(inclusive = true)) {
                        navController.popBackStack()
                    }
                },
            )
        }
        composable<Screen.FamilyMap> { entry ->
            FamilyMapScreen(
                onBack = { navController.popBackStack() },
                onSetUpServer = { navController.navigate(Screen.Servers) },
                noteId = entry.toRoute<Screen.FamilyMap>().noteId,
                onOpenOnWall = { postId ->
                    onOpenWallPost(postId)
                    navController.popBackStack(Screen.FamilyWall, inclusive = false)
                },
                onOpenPhoto = { id, source ->
                    navController.navigate(ImageDetailsRoute(id, AssetType.REMOTE, 0, source))
                },
                onLinkMember = { id -> navController.navigate(Screen.FamilySettings(id)) },
                noteSheet = { onDismiss, onPosted -> WallNoteSheet(onDismiss, onPosted) },
            )
        }
        composable<Screen.SchoolJournal> { entry ->
            val tab = entry.toRoute<Screen.SchoolJournal>().tab
            SchoolJournalScreen(
                onBack = { navController.popBackStack() },
                onOpenMessage = { id ->
                    navController.navigate(Screen.SchoolJournalMessage(id))
                },
                initialTab = if (tab == "grades") JournalTab.GRADES else null,
            )
        }
        composable<Screen.SchoolJournalMessage> { entry ->
            SchoolJournalMessageScreen(
                messageId = entry.toRoute<Screen.SchoolJournalMessage>().id,
                onBack = { navController.popBackStack() },
            )
        }
        composable<Screen.FamilySettings> {
            FamilySettingsScreen(onBack = { navController.popBackStack() })
        }
        composable<Screen.Memories> {
            MemoriesScreen(
                onBack = { navController.popBackStack() },
                onAssetClick = { asset, index, source ->
                    navController.navigate(
                        ImageDetailsRoute(asset.id, AssetType.REMOTE, index, source),
                    )
                },
            )
        }
        composable<Screen.Frame> {
            FrameScreen(onBack = { navController.popBackStack() })
        }
        composable<ImageDetailsRoute> { backStackEntry ->
            val imageDetails = backStackEntry.toRoute<ImageDetailsRoute>()
            val assetId = imageDetails.assetId
            val assetType = imageDetails.assetType
            val imageIndex = imageDetails.imageIndex
            var isPopBackStackCalled by remember { mutableStateOf(false) }
            ImageDetailsScreen(
                sharedTransitionScope = sharedTransitionScope,
                animatedVisibilityScope = this@composable,
                onDismissRequest = {
                    if (!isPopBackStackCalled) {
                        isPopBackStackCalled = true
                        navController.popBackStack()
                    }
                },
                assetId = requireNotNull(assetId),
                assetType = requireNotNull(assetType),
                imageIndex = requireNotNull(imageIndex),
                frameSettingsDialog = { onDismiss ->
                    FrameSettingsDialog(onDismiss = onDismiss)
                },
                onTagClick = { tagId, label ->
                    navController.navigate(Screen.Search(tagId = tagId, tagLabel = label))
                },
            )
        }
    }
}
