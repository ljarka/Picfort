package com.github.ljarka.picfort.screenshots

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.NightMode
import com.github.ljarka.picfort.backup.BackupQueueState
import com.github.ljarka.picfort.backup.BackupStatus
import com.github.ljarka.picfort.backup.QueuedMedia
import com.github.ljarka.picfort.core.model.EventsSegment
import com.github.ljarka.picfort.core.model.FamilyEvent
import com.github.ljarka.picfort.core.model.FamilyMember
import com.github.ljarka.picfort.core.model.ReceiptAiStatus
import com.github.ljarka.picfort.core.model.ShoppingItem
import com.github.ljarka.picfort.core.model.ShoppingList
import com.github.ljarka.picfort.core.network.picfortImmichProblem
import com.github.ljarka.picfort.core.network.picfortUnreachableMessage
import com.github.ljarka.picfort.core.ui.R as CoreUiR
import com.github.ljarka.picfort.core.ui.avatar.avatarColor
import com.github.ljarka.picfort.core.ui.theme.AccentTheme
import com.github.ljarka.picfort.core.ui.theme.PicfortTheme
import com.github.ljarka.picfort.ui.events.EventsListContent
import com.github.ljarka.picfort.ui.events.EventsListUi
import com.github.ljarka.picfort.ui.init.JoinInvite
import com.github.ljarka.picfort.ui.init.JoinServerChoice
import com.github.ljarka.picfort.ui.init.SetupContent
import com.github.ljarka.picfort.ui.init.SetupStep
import com.github.ljarka.picfort.ui.init.SetupUi
import com.github.ljarka.picfort.ui.init.TypedAddresses
import com.github.ljarka.picfort.ui.school.SchoolContent
import com.github.ljarka.picfort.ui.school.SchoolUi
import com.github.ljarka.picfort.ui.settings.BackupSettingsUi
import com.github.ljarka.picfort.ui.settings.ExperimentalFeaturesContent
import com.github.ljarka.picfort.ui.settings.ExperimentalFeaturesUi
import com.github.ljarka.picfort.ui.settings.PhotoAccessLevel
import com.github.ljarka.picfort.ui.settings.SettingsContent
import com.github.ljarka.picfort.ui.settings.servers.InviteQr
import com.github.ljarka.picfort.ui.settings.servers.OtherServer
import com.github.ljarka.picfort.ui.settings.servers.ScannedInvite
import com.github.ljarka.picfort.ui.settings.servers.ServersContent
import com.github.ljarka.picfort.ui.settings.servers.ServersUi
import com.github.ljarka.picfort.ui.shell.Tab
import com.github.ljarka.picfort.ui.shell.TabBar
import com.github.ljarka.picfort.ui.shell.TabRoot
import com.github.ljarka.picfort.ui.shopping.ShoppingListsUi
import com.github.ljarka.picfort.ui.shopping.ShoppingTabContent
import com.github.ljarka.picfort.ui.wall.FamilyWallContent
import com.github.ljarka.picfort.ui.wall.FamilyWallUiState
import com.github.ljarka.picfort.ui.wall.WallPost
import java.util.Locale
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import org.junit.Rule
import org.junit.Test

/**
 * Screens rendered with sample data. Record after intended UI changes with
 * `./gradlew recordPaparazziDebug`; CI runs `verifyPaparazziDebug`.
 * The images are also used in the README.
 */
class ScreenshotTest {

    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_6, maxPercentDifference = 0.1)

    private fun snap(dark: Boolean = false, content: @Composable () -> Unit) {
        val previousLocale = Locale.getDefault()
        Locale.setDefault(Locale.US)
        paparazzi.unsafeUpdateConfig(
            DeviceConfig.PIXEL_6.copy(
                nightMode = if (dark) NightMode.NIGHT else NightMode.NOTNIGHT,
            ),
        )
        try {
            paparazzi.snapshot {
                PicfortTheme(darkTheme = dark, dynamicColor = false) {
                    WithSamplePhotos(content)
                }
            }
        } finally {
            Locale.setDefault(previousLocale)
        }
    }

    private val members = listOf(
        FamilyMember("mama", "Mama", avatarUrl = "avatar-mama", color = avatarColor("pink")),
        FamilyMember("tata", "Tata", avatarUrl = null, color = avatarColor("blue")),
        FamilyMember("ola", "Ola", avatarUrl = "avatar-ola", color = avatarColor("green")),
        FamilyMember("babcia", "Babcia Zosia", avatarUrl = null, color = avatarColor("amber")),
    )

    private fun wallPost(
        id: Int,
        author: String,
        minutesAgo: Long,
        text: String?,
        photo: Pair<Int, Int>? = null,
        pinned: Boolean = false,
    ) = WallPost(
        id = id,
        authorId = author,
        authorName = author,
        text = text,
        photoUrl = photo?.let { "photo-$id" },
        photoWidth = photo?.first,
        photoHeight = photo?.second,
        pinned = pinned,
        created = Instant.fromEpochMilliseconds(NOW - minutesAgo * 60_000),
    )

    private val wallPosts = listOf(
        wallPost(1, "mama", 25, "Pierwsze pomidory z ogródka! 🍅"),
        wallPost(2, "tata", 90, "Kto odbiera Olę z treningu w czwartek?", pinned = true),
        wallPost(3, "babcia", 300, "Dziękuję za odwiedziny, było cudownie ❤️"),
        wallPost(4, "ola", 600, "Mam piątkę z matmy!!!"),
        wallPost(5, "mama", 40, "Wycieczka w Tatry", photo = 1920 to 1280),
        wallPost(6, "tata", 120, null, photo = 1080 to 1440),
        wallPost(7, "ola", 200, "Burek", photo = 1440 to 1440),
        wallPost(8, "babcia", 500, null, photo = 1440 to 1080),
        wallPost(9, "mama", 900, null, photo = 1080 to 1620),
    )

    private val groceries = ShoppingList(
        id = 1,
        title = "Biedronka",
        createdBy = "mama",
        items = listOf(
            ShoppingItem(1, "Mleko 2x", position = 1.0),
            ShoppingItem(2, "Chleb", position = 2.0),
            ShoppingItem(3, "Jajka", position = 3.0),
            ShoppingItem(4, "Pomidory", position = 4.0),
            ShoppingItem(5, "Masło", checked = true, checkedBy = "tata", checkedAt = "2026-11-10T12:05:00Z"),
            ShoppingItem(6, "Ser żółty", checked = true, checkedBy = "ola", checkedAt = "2026-11-10T12:04:00Z"),
            ShoppingItem(7, "Kawa", checked = true, checkedBy = "mama", checkedAt = "2026-11-10T12:01:00Z"),
        ),
    )

    private val shoppingLists = listOf(
        groceries,
        ShoppingList(
            2,
            "Weekend: grill",
            items = listOf(
                ShoppingItem(10, "Węgiel", position = 1.0),
                ShoppingItem(11, "Kiełbasa", position = 2.0),
                ShoppingItem(12, "Musztarda", position = 3.0),
            ),
        ),
        ShoppingList(
            3,
            "Apteka",
            items = listOf(
                ShoppingItem(20, "Witamina D", checked = true, checkedAt = "x"),
            ),
        ),
        ShoppingList(
            4,
            "Rossmann",
            items = (1..9).map {
                ShoppingItem(
                    30L + it,
                    listOf(
                        "Pasta do zębów",
                        "Szampon",
                        "Płyn do naczyń",
                        "Ręczniki papierowe",
                        "Mydło",
                        "Chusteczki",
                        "Krem",
                        "Gąbki",
                        "Worki",
                    )[it - 1],
                    position = it.toDouble(),
                )
            },
        ),
    )

    private val sampleToday = LocalDate(2026, 11, 11)

    private val sampleUpcomingEvents = listOf(
        FamilyEvent(
            id = 1,
            title = "Mazury trip",
            startDate = LocalDate(2026, 11, 10),
            endDate = LocalDate(2026, 11, 14),
            location = "Giżycko",
            note = "Cottage by the lake. Remember life jackets for the kids and raincoats.",
            createdBy = "mama",
        ),
        FamilyEvent(
            id = 2,
            title = "Ola's school concert",
            startDate = LocalDate(2026, 11, 12),
            startTime = LocalTime(17, 30),
            location = "SP nr 12, aula",
            createdBy = "mama",
        ),
        FamilyEvent(
            id = 3,
            title = "Christmas Eve",
            startDate = LocalDate(2026, 12, 24),
            startTime = LocalTime(18, 0),
            location = "Babcia Zosia's home",
            createdBy = "tata",
        ),
        FamilyEvent(
            id = 4,
            title = "Skiing in Białka",
            startDate = LocalDate(2027, 1, 3),
            endDate = LocalDate(2027, 1, 10),
            location = "Białka Tatrzańska",
            createdBy = "tata",
        ),
    )

    private val backup = BackupSettingsUi(
        enabled = true,
        wifiOnly = true,
        chargingOnly = false,
        homeUrl = "192.168.0.10:2283",
        waitingForHome = 2,
        backedUp = 2_418,
        onPhone = 2_546,
        lastResult = "Uploaded 37 · 4 were already in Immich",
        lastRunAt = NOW - 2 * 3_600_000,
    )

    private val schoolChoice = JoinServerChoice("school", "School journal", "https://school.example.com", "key")

    private val setupJoining = SetupUi(
        immichAddress = "https://photos.example.com",
        email = "ola@example.com",
        picfortAddress = "https://picfort.example.com",
        picfortApiKey = "key",
        invite = JoinInvite("https://picfort.example.com", listOf(schoolChoice)),
    )

    private val setupFilled = SetupUi(
        immichAddress = "192.168.0.10:2283",
        email = "ola@example.com",
        password = "secret",
    )

    @Composable
    private fun Setup(state: SetupUi) = SetupContent(state, painterResource(CoreUiR.drawable.icon), TypedAddresses)

    @Test
    fun setup() = snap { Setup(SetupUi()) }

    @Test
    fun setup_filled() = snap { Setup(setupFilled) }

    @Test
    fun setup_filled_dark() = snap(dark = true) {
        Setup(setupFilled.copy(picfortAddress = "picfort.example.com", showApiKey = true))
    }

    /** T-148: joined with the family QR code; only email and password left, school can be unticked. */
    @Test
    fun setup_joining() = snap {
        Setup(setupJoining)
    }

    @Test
    fun setup_joining_dark() = snap(dark = true) {
        Setup(
            setupJoining.copy(
                invite = setupJoining.invite?.copy(servers = listOf(schoolChoice.copy(selected = false))),
            ),
        )
    }

    @Test
    fun setup_join_failed() = snap {
        Setup(SetupUi(joinError = "This QR code was already used or has expired. Ask for a new one."))
    }

    @Test
    fun setup_connecting() = snap {
        Setup(setupFilled.copy(picfortAddress = "192.168.0.10:5000", step = SetupStep.SigningIn))
    }

    @Test
    fun setup_picfort_failed() = snap {
        Setup(
            setupFilled.copy(
                immichAddress = "photos.example.com",
                password = "",
                signedIn = true,
                picfortAddress = "picfort.example.com",
                picfortError = picfortUnreachableMessage("picfort.example.com", 443),
            ),
        )
    }

    /** T-086: the server answers but can't reach Immich; saved, with the fix and "Continue anyway". */
    @Test
    fun setup_picfort_immich_problem() = snap {
        Setup(
            setupFilled.copy(
                password = "",
                signedIn = true,
                picfortAddress = "192.168.0.10:5000",
                picfortError = picfortImmichProblem("unreachable"),
                picfortSavedWithProblem = true,
            ),
        )
    }

    @Test
    fun wall() = snap {
        WithTabBar(Tab.WALL) {
            FamilyWallContent(
                FamilyWallUiState(members = members, posts = wallPosts, myId = "mama", isLoading = false),
                now = NOW,
            )
        }
    }

    @Test
    fun wall_dark() = snap(dark = true) {
        WithTabBar(Tab.WALL) {
            FamilyWallContent(
                FamilyWallUiState(members = members, posts = wallPosts, myId = "mama", isLoading = false),
                now = NOW,
            )
        }
    }

    @Test
    fun shopping_lists() = snap {
        WithTabBar(Tab.SHOPPING) {
            ShoppingTabContent(ShoppingListsUi(lists = shoppingLists))
        }
    }

    @Test
    fun events_upcoming() = snap {
        WithTabBar(Tab.EVENTS) {
            EventsListContent(
                EventsListUi(
                    today = sampleToday,
                    segment = EventsSegment.UPCOMING,
                    upcomingEvents = sampleUpcomingEvents,
                ),
            )
        }
    }

    @Test
    fun events_upcoming_dark() = snap(dark = true) {
        WithTabBar(Tab.EVENTS) {
            EventsListContent(
                EventsListUi(
                    today = sampleToday,
                    segment = EventsSegment.UPCOMING,
                    upcomingEvents = sampleUpcomingEvents,
                ),
            )
        }
    }

    @Test
    fun events_no_server() = snap {
        WithTabBar(Tab.EVENTS) {
            EventsListContent(EventsListUi(configured = false, isLoading = false))
        }
    }

    @Test
    fun school_no_children_dark() = snap(dark = true) {
        WithTabBar(Tab.SCHOOL) {
            SchoolContent(SchoolUi())
        }
    }

    @Test
    fun settings() = snap {
        SettingsContent(
            backup = backup,
            status = BackupStatus.Running(done = 2_455, total = 2_546),
            queue = BackupQueueState(
                pending = (1L..8L).map { QueuedMedia(it, isVideo = it == 3L) },
                uploadingId = 2L,
                uploadProgress = 0.4f,
            ),
            picfortServer = "http://192.168.0.105:5000",
            showFamily = true,
            wallpaperColors = false,
            batteryUnrestricted = false,
            onTrashClick = {},
            onCleanupClick = {},
            now = NOW,
            relativeTimeSpan = { _, _ -> "2 hours ago" },
        )
    }

    @Test
    fun settings_dark() = snap(dark = true) {
        SettingsContent(
            backup = backup,
            status = BackupStatus.Idle,
            showFamily = true,
            onTrashClick = {},
            onCleanupClick = {},
            now = NOW,
        )
    }

    private val servers = ServersUi(
        immichAddress = "https://photos.example.com",
        immichAccount = "ola@example.com",
        picfortSaved = "http://192.168.0.105:5000",
        picfortAddress = "http://192.168.0.105:5000",
        others = listOf(OtherServer("School journal", "https://school.example.com/")),
    )

    /** T-148: Settings → Servers. */
    @Test
    fun servers() = snap { ServersContent(servers, now = NOW) }

    @Test
    fun servers_invite_qr() = snap {
        ServersContent(
            servers.copy(
                invite = InviteQr(
                    "picfort://join?server=http%3A%2F%2F192.168.0.105%3A5000&code=abc",
                    NOW + 754_000,
                ),
            ),
            now = NOW,
        )
    }

    @Test
    fun servers_invite_qr_dark() = snap(dark = true) {
        ServersContent(
            servers.copy(
                others = listOf(OtherServer("School journal", null)),
                invite = InviteQr("picfort://join?server=http%3A%2F%2F192.168.0.105%3A5000&code=abc", NOW + 754_000),
            ),
            now = NOW,
        )
    }

    @Test
    fun servers_scanned_invite() = snap {
        ServersContent(
            servers.copy(
                picfortSaved = "",
                picfortAddress = "",
                others = listOf(OtherServer("School journal", null)),
                scanned = ScannedInvite(
                    picfortServer = "http://192.168.0.105:5000",
                    immichHomeUrl = "http://192.168.0.105:2283",
                    servers = listOf(
                        JoinServerChoice("school", "School journal", "https://school.example.com", "k"),
                    ),
                ),
            ),
            now = NOW,
        )
    }

    @Test
    fun experimental_features() = snap {
        ExperimentalFeaturesContent(
            ui = ExperimentalFeaturesUi(
                deviceLabel = "Nothing A069P",
                sdkInt = 36,
                receiptAiStatus = ReceiptAiStatus.Unavailable,
                aiCoreInstalled = false,
                appFunctionsServiceRegistered = true,
                mediaLocationGranted = true,
                photoAccess = PhotoAccessLevel.Full,
                exactAlarmsAllowed = true,
            ),
        )
    }

    /** T-017: the five labels on one line each at 360 dp and font scale 1.3. */
    @Test
    fun tab_bar_narrow_large_font() = snap {
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 1.3f)) {
            Box(Modifier.width(360.dp)) { TabBar(selected = Tab.SHOPPING, onSelect = {}) }
        }
    }

    /** A tab root with the bottom bar over it, as in the app. */
    @Composable
    private fun WithTabBar(tab: Tab, content: @Composable () -> Unit) {
        AccentTheme(tab.accent) {
            Box(Modifier.fillMaxSize()) {
                TabRoot(content)
                TabBar(selected = tab, onSelect = {}, modifier = Modifier.align(Alignment.BottomCenter))
            }
        }
    }

    private companion object {
        const val NOW = 1_752_500_000_000L
    }
}
