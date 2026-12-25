package com.github.ljarka.picfort.ui.wall

import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityOptionsCompat
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import coil3.asImage
import com.android.resources.NightMode
import com.github.ljarka.picfort.core.model.FamilyEvent
import com.github.ljarka.picfort.core.model.FamilyMember
import com.github.ljarka.picfort.core.ui.avatar.avatarColor
import com.github.ljarka.picfort.core.ui.theme.PicfortTheme
import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import org.junit.Rule
import org.junit.Test

class WallScreenshotTest {

    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_6, maxPercentDifference = 0.1)

    private fun snap(dark: Boolean = false, content: @Composable () -> Unit) {
        if (dark) paparazzi.unsafeUpdateConfig(DeviceConfig.PIXEL_6.copy(nightMode = NightMode.NIGHT))
        paparazzi.snapshot {
            PicfortTheme(darkTheme = dark, dynamicColor = false) {
                content()
            }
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
        reactions: List<WallReaction> = emptyList(),
        comments: List<WallComment> = emptyList(),
        commentCount: Int = comments.size,
        place: PostPlace? = null,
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
        reactions = reactions,
        commentCount = commentCount,
        latestComments = comments,
        place = place,
    )

    private fun said(id: Int, author: String, minutesAgo: Long, text: String) = WallComment(
        id = id,
        postId = 0,
        authorId = author,
        authorName = members.first { it.id == author }.name,
        text = text,
        created = Instant.fromEpochMilliseconds(NOW - minutesAgo * 60_000),
    )

    private val tomatoComments = listOf(
        said(11, "babcia", 20, "Jakie piękne! Przywieziecie w niedzielę?"),
        said(12, "tata", 15, "Pierwsze w tym roku 🍅"),
        said(13, "ola", 12, "Mogę jednego?"),
        said(14, "mama", 10, "Jasne, zostawiłam ci trzy na parapecie"),
        said(15, "babcia", 5, "To ja poproszę jutro na sałatkę, dziękuję kochani ❤️"),
    )

    private fun reacted(emoji: Int, vararg who: String) =
        WallReaction(WALL_REACTIONS[emoji], who.toList(), who.map { id -> members.first { it.id == id }.name })

    private val wallPosts = listOf(
        wallPost(
            1,
            "mama",
            25,
            "Pierwsze pomidory z ogródka! 🍅",
            reactions = listOf(reacted(0, "tata", "ola"), reacted(1, "babcia")),
            comments = tomatoComments.takeLast(2),
            commentCount = tomatoComments.size,
        ),
        wallPost(2, "tata", 90, "Kto odbiera Olę z treningu w czwartek?", pinned = true),
        wallPost(3, "babcia", 300, "Dziękuję za odwiedziny, było cudownie ❤️"),
        wallPost(4, "ola", 600, "Mam piątkę z matmy!!!"),
        wallPost(
            5,
            "mama",
            40,
            "Wycieczka w Tatry",
            photo = 1920 to 1280,
            reactions = listOf(reacted(0, "babcia")),
            comments = listOf(said(21, "ola", 30, "Następnym razem idę z wami!")),
        ),
        wallPost(6, "tata", 120, null, photo = 1080 to 1440),
        wallPost(7, "ola", 200, "Burek", photo = 1440 to 1440),
        wallPost(8, "babcia", 500, null, photo = 1440 to 1080),
        wallPost(9, "mama", 900, null, photo = 1080 to 1620),
    )

    private val panelDay = LocalDate(2026, 11, 11)
    private val panelNow = LocalTime(12, 0)

    private fun panelEvent(
        id: Long,
        title: String,
        start: LocalDate = panelDay,
        end: LocalDate? = null,
        time: LocalTime? = null,
        location: String? = null,
    ) = FamilyEvent(
        id = id,
        title = title,
        startDate = start,
        endDate = end,
        startTime = time,
        location = location,
        created = "2026-11-0${id}T10:00:00Z",
    )

    private fun wallWithPanel(vararg events: FamilyEvent) = FamilyWallUiState(
        members = members,
        posts = wallPosts,
        myId = "mama",
        isLoading = false,
        panel = todayPanel(events.toList(), panelDay, panelNow),
    )

    @Test
    fun wall() = snap {
        FamilyWallContent(
            FamilyWallUiState(members = members, posts = wallPosts, myId = "mama", isLoading = false),
            now = NOW,
        )
    }

    /** The frame's current photo on top (T-091); tapping opens it full-screen. */
    @Test
    fun wall_frame_photo() = snap {
        FamilyWallContent(
            FamilyWallUiState(
                members = members,
                posts = wallPosts,
                myId = "mama",
                isLoading = false,
                framePhotoUrl = "frame-photo",
            ),
            now = NOW,
            onOpenFrame = {},
            onOpenMemories = {},
        )
    }

    /** Portrait photo on the frame: uncropped in the center over an ambient blurred background. */
    @OptIn(coil3.annotation.ExperimentalCoilApi::class)
    @Test
    fun wall_frame_photo_portrait() = snap {
        val bitmap = android.graphics.Bitmap.createBitmap(90, 160, android.graphics.Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(bitmap).apply {
            drawPaint(
                android.graphics.Paint().apply {
                    shader = android.graphics.LinearGradient(
                        0f,
                        0f,
                        0f,
                        160f,
                        intArrayOf(0xFF1F4E79.toInt(), 0xFF4CA1AF.toInt(), 0xFFF2D398.toInt()),
                        null,
                        android.graphics.Shader.TileMode.CLAMP,
                    )
                },
            )
            drawCircle(45f, 44f, 16f, android.graphics.Paint().apply { color = 0xFFFFF1C9.toInt() })
        }
        val handler = coil3.compose.AsyncImagePreviewHandler { bitmap.asImage() }
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.ui.platform.LocalInspectionMode provides true,
            coil3.compose.LocalAsyncImagePreviewHandler provides handler,
        ) {
            FamilyWallContent(
                FamilyWallUiState(
                    members = members,
                    posts = wallPosts,
                    myId = "mama",
                    isLoading = false,
                    framePhotoUrl = "frame-photo-portrait",
                    frameBackdropUrl = "frame-backdrop-portrait",
                ),
                now = NOW,
                onOpenFrame = {},
                onOpenMemories = {},
            )
        }
    }

    /** A warm sunset-like "photo" for the frame card and its blurred backdrop (T-106). */
    @OptIn(coil3.annotation.ExperimentalCoilApi::class)
    @Composable
    private fun WithSunsetPhoto(content: @Composable () -> Unit) {
        val bitmap = android.graphics.Bitmap.createBitmap(120, 80, android.graphics.Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(bitmap).apply {
            drawPaint(
                android.graphics.Paint().apply {
                    shader = android.graphics.LinearGradient(
                        0f,
                        0f,
                        0f,
                        80f,
                        intArrayOf(0xFF3B4CCA.toInt(), 0xFFE86A5C.toInt(), 0xFFF6C177.toInt()),
                        null,
                        android.graphics.Shader.TileMode.CLAMP,
                    )
                },
            )
            drawCircle(84f, 46f, 12f, android.graphics.Paint().apply { color = 0xFFFFF1C9.toInt() })
        }
        val handler = coil3.compose.AsyncImagePreviewHandler { bitmap.asImage() }
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.ui.platform.LocalInspectionMode provides true,
            coil3.compose.LocalAsyncImagePreviewHandler provides handler,
            content = content,
        )
    }

    private fun backdrop(dark: Boolean) = snap(dark) {
        WithSunsetPhoto {
            FamilyWallContent(
                FamilyWallUiState(
                    members = members,
                    posts = wallPosts,
                    myId = "mama",
                    isLoading = false,
                    framePhotoUrl = "frame-photo",
                    frameBackdropUrl = "frame-backdrop",
                ),
                now = NOW,
                onOpenFrame = {},
                onOpenMemories = {},
            )
        }
    }

    @Test
    fun wall_frame_backdrop() = backdrop(dark = false)

    @Test
    fun wall_frame_backdrop_dark() = backdrop(dark = true)

    /** Full-screen frame photo viewer with Memories and Frame settings buttons. */
    @Test
    fun wall_frame_photo_viewer() = snap {
        WithSunsetPhoto {
            FramePhotoViewerContent(
                photoUrl = "frame-photo-full",
                onOpenMemories = {},
                onOpenFrame = {},
            )
        }
    }

    /** The reactions under an opened post (T-084): mine highlighted, counts, who reacted. */
    @Test
    fun wall_reaction_bar() = snap {
        androidx.compose.material3.Surface {
            ReactionBar(
                post = wallPosts.first(),
                myId = "ola",
                onToggle = {},
                modifier = androidx.compose.ui.Modifier.padding(16.dp),
            )
        }
    }

    @Test
    fun wall_dark() = snap(dark = true) {
        FamilyWallContent(
            FamilyWallUiState(members = members, posts = wallPosts, myId = "mama", isLoading = false),
            now = NOW,
        )
    }

    @Test
    fun wall_filtered() = snap {
        FamilyWallContent(
            FamilyWallUiState(
                members = members,
                posts = wallPosts,
                myId = "mama",
                isLoading = false,
                selectedMemberId = "tata",
            ),
            now = NOW,
        )
    }

    @Test
    fun wall_panel_event_today() = snap {
        FamilyWallContent(
            wallWithPanel(panelEvent(1, "Dentist", time = LocalTime(18, 0), location = "Przychodnia Zdrowie")),
            now = NOW,
        )
    }

    @Test
    fun wall_panel_trip_ongoing() = snap {
        FamilyWallContent(
            wallWithPanel(
                panelEvent(
                    1,
                    "Mazury trip",
                    start = panelDay.minus(1, DateTimeUnit.DAY),
                    end = panelDay.plus(3, DateTimeUnit.DAY),
                    location = "Giżycko",
                ),
            ),
            now = NOW,
        )
    }

    @Test
    fun wall_panel_several_events() = snap {
        FamilyWallContent(
            wallWithPanel(
                panelEvent(
                    1,
                    "Mazury trip",
                    start = panelDay.minus(1, DateTimeUnit.DAY),
                    end = panelDay.plus(3, DateTimeUnit.DAY),
                    location = "Giżycko",
                ),
                panelEvent(2, "Ola's football match", time = LocalTime(17, 30), location = "Orlik"),
                panelEvent(3, "Grandma's birthday"),
            ),
            now = NOW,
        )
    }

    @Test
    fun wall_panel_next_event() = snap {
        FamilyWallContent(
            wallWithPanel(panelEvent(1, "Grandpa's 80th birthday", start = panelDay.plus(12, DateTimeUnit.DAY))),
            now = NOW,
        )
    }

    @Test
    fun wall_panel_date_only() = snap {
        FamilyWallContent(wallWithPanel(), now = NOW)
    }

    @Test
    fun wall_panel_empty_wall() = snap {
        FamilyWallContent(
            FamilyWallUiState(
                members = members,
                myId = "mama",
                isLoading = false,
                panel = todayPanel(listOf(panelEvent(1, "Dentist", time = LocalTime(18, 0))), panelDay, panelNow),
            ),
            now = NOW,
        )
    }

    @Test
    fun wall_panel_dark() = snap(dark = true) {
        FamilyWallContent(
            wallWithPanel(
                panelEvent(
                    1,
                    "Mazury trip",
                    start = panelDay.minus(1, DateTimeUnit.DAY),
                    end = panelDay.plus(3, DateTimeUnit.DAY),
                    location = "Giżycko",
                ),
                panelEvent(2, "Ola's football match", time = LocalTime(17, 30)),
            ),
            now = NOW,
        )
    }

    @Test
    fun wall_empty() = snap {
        FamilyWallContent(FamilyWallUiState(members = members, myId = "mama", isLoading = false), now = NOW)
    }

    @Test
    fun wall_no_server() = snap {
        FamilyWallContent(FamilyWallUiState(configured = false, isLoading = false), now = NOW)
    }

    /** A post opened from its card (T-146): reactions, all comments, the field to write one. */
    private fun detail(dark: Boolean, post: WallPost, loading: Boolean = false) = snap(dark) {
        androidx.compose.material3.Surface {
            WallPostDetail(
                post = post,
                state = FamilyWallUiState(
                    members = members,
                    posts = listOf(post),
                    myId = "mama",
                    isLoading = false,
                    openPostId = post.id,
                    commentsLoading = loading,
                ),
                now = NOW,
                onToggleReaction = {},
                onSend = {},
                onDeleteComment = {},
                onPhotoClick = {},
            )
        }
    }

    @Test
    fun wall_post_detail() = detail(dark = false, post = wallPosts.first().withComments(tomatoComments))

    @Test
    fun wall_post_detail_dark() = detail(dark = true, post = wallPosts.first().withComments(tomatoComments))

    @Test
    fun wall_post_detail_no_comments() = detail(dark = false, post = wallPosts[1])

    @Test
    fun wall_post_detail_loading() = detail(dark = false, post = wallPosts[2], loading = true)

    /** Posts with a place (T-154): with a name, with a photo, and one Immich has no name for. */
    private fun places(dark: Boolean) = snap(dark) {
        FamilyWallContent(
            FamilyWallUiState(
                members = members,
                posts = listOf(
                    wallPost(1, "mama", 25, "Wycieczka w Tatry", 1920 to 1280, place = PostPlace(0.0, 0.0, "Zakopane")),
                    wallPost(2, "tata", 90, "Dobre lody!", place = PostPlace(0.0, 0.0, null)),
                ),
                myId = "mama",
                isLoading = false,
            ),
            now = NOW,
        )
    }

    @Test
    fun wall_places() = places(dark = false)

    @Test
    fun wall_places_dark() = places(dark = true)

    @Test
    fun wall_post_detail_place() =
        detail(dark = false, post = wallPosts[1].copy(place = PostPlace(0.0, 0.0, "Zakopane")))

    private fun compose(place: PlaceState, dark: Boolean = false, note: Boolean = false, error: String? = null) =
        snap(dark) {
            // The photo picker and the camera register here; nothing is launched.
            val results = object : ActivityResultRegistryOwner {
                override val activityResultRegistry = object : ActivityResultRegistry() {
                    override fun <I, O> onLaunch(
                        requestCode: Int,
                        contract: ActivityResultContract<I, O>,
                        input: I,
                        options: ActivityOptionsCompat?,
                    ) = Unit
                }
            }
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides results) {
                Surface { ComposeSheetContent(ComposeState(place = place, error = error), note = note) }
            }
        }

    private val found = PlaceState.Found(PostPlace(0.0, 0.0, "Zakopane"))

    @Test
    fun compose_no_place() = compose(PlaceState.None)

    @Test
    fun compose_place() = compose(found)

    @Test
    fun compose_place_dark() = compose(found, dark = true)

    @Test
    fun compose_finding() = compose(PlaceState.Finding)

    @Test
    fun compose_not_allowed() = compose(PlaceState.Failed(denied = true))

    @Test
    fun note_rough_place() = compose(found.copy(accuracyM = 2_000.0), note = true)

    @Test
    fun note_no_position_dark() = compose(PlaceState.Failed(denied = false), dark = true, note = true)

    @Test
    fun note_not_sent() =
        compose(found, note = true, error = "Couldn't post: Can't reach the Picfort server at photos.example.com")

    /** Cards on their own (T-146): no comments, one comment, five (the last two and "View all"). */
    @Test
    fun wall_post_cards() = snap {
        androidx.compose.foundation.layout.Column(
            androidx.compose.ui.Modifier.padding(12.dp),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
        ) {
            listOf(wallPosts[3], wallPosts[4].copy(text = null), wallPosts[0]).forEach { post ->
                WallPostCard(
                    post = post,
                    author = members.first { it.id == post.authorId },
                    mine = post.authorId == "mama",
                    myId = "mama",
                    now = NOW,
                    commentAuthor = { c -> members.first { it.id == c.authorId } },
                    onPhotoClick = {},
                    onToggleReaction = {},
                    onOpenComments = {},
                    onDelete = {},
                    onTogglePin = {},
                )
            }
        }
    }

    private fun link(
        kind: String,
        image: Boolean,
        title: String?,
        site: String,
        url: String = "https://www.example.com/$kind",
    ) = WallLink(
        url = url,
        title = title,
        site = site,
        isVideo = kind == "video",
        imageUrl = if (image) "link-image" else null,
    )

    /** Link previews on cards (T-147): a page with its image, a reel. */
    @Test
    fun wall_link_cards() = linkCards(dark = false, linkPosts)

    @Test
    fun wall_link_cards_dark() = linkCards(dark = true, linkPosts)

    /** A YouTube video (landscape thumbnail across the card at 16:9) and a link without a preview. */
    @Test
    fun wall_link_card_youtube() = linkCards(dark = false, youtubePosts)

    @Test
    fun wall_link_card_youtube_dark() = linkCards(dark = true, youtubePosts)

    private val linkPosts
        get() = listOf(
            wallPost(31, "babcia", 15, "Na niedzielę https://kuchnia.example.com/pierogi")
                .copy(link = link("page", true, "Pierogi ruskie jak u babci", "Kuchnia Babci")),
            wallPost(32, "ola", 30, "Hahaha https://www.instagram.com/reel/Cx1/")
                .copy(link = link("video", true, "Reel on Instagram by @kot.filemon", "Instagram")),
        )

    private val youtubePosts
        get() = listOf(
            wallPost(34, "ola", 45, "Na święta https://youtu.be/abc123")
                .copy(link = link("video", true, "Kolędy w Tatrach", "YouTube", "https://youtu.be/abc123")),
            wallPost(33, "tata", 60, "Rozkład: https://rozklad.example.com")
                .copy(link = link("page", false, null, "rozklad.example.com")),
        )

    private fun linkCards(dark: Boolean, posts: List<WallPost>) = snap(dark) {
        androidx.compose.foundation.layout.Column(
            androidx.compose.ui.Modifier.padding(12.dp),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
        ) {
            posts.forEach { post ->
                WallPostCard(
                    post = post,
                    author = members.first { it.id == post.authorId },
                    mine = false,
                    myId = "mama",
                    now = NOW,
                    commentAuthor = { c -> members.first { it.id == c.authorId } },
                    onPhotoClick = {},
                    onToggleReaction = {},
                    onOpenComments = {},
                    onDelete = {},
                    onTogglePin = {},
                )
            }
        }
    }

    private companion object {
        const val NOW = 1_752_500_000_000L
    }
}
