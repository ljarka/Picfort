package com.github.ljarka.picfort.ui.map

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.github.ljarka.picfort.core.model.MapNote
import com.github.ljarka.picfort.core.ui.R as CoreR
import com.github.ljarka.picfort.core.ui.avatar.MemberAvatar
import com.github.ljarka.picfort.core.ui.avatar.MemberCarousel
import com.github.ljarka.picfort.core.ui.avatar.initials
import com.github.ljarka.picfort.core.ui.component.ServerRequiredContent
import com.github.ljarka.picfort.feature.map.R
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.hazeGlass
import dev.chrisbanes.haze.glass.material3.material3
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

private const val FIND_HUB = "com.google.android.apps.adm"
private const val AVATAR_PX = 192
private const val NOTE_PHOTO_PX = 160

/** Opens the family map; `:app` puts it in the Family Wall's top bar. */
@Composable
fun FamilyMapTopBarAction(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(painterResource(R.drawable.ic_map), contentDescription = "Family map")
    }
}

/** Where everyone is (T-152), the family's notes (T-154) and my best photos (T-153, ADR 0027). */
@Composable
fun FamilyMapScreen(
    onBack: () -> Unit,
    onSetUpServer: () -> Unit,
    /** A note to open the map at: a Wall post's place. */
    noteId: Int? = null,
    onOpenOnWall: (Int) -> Unit = {},
    /** Opens the full-screen viewer at the first photo of its list [source]. */
    onOpenPhoto: (id: String, source: String) -> Unit = { _, _ -> },
    /** Family settings of a member not linked to a person in Immich. */
    onLinkMember: (memberId: String) -> Unit = {},
    /** The Wall's sheet for a new note at the phone's position, from `:app`; [onPosted] gets the note's id. */
    noteSheet: @Composable (onDismiss: () -> Unit, onPosted: (Int) -> Unit) -> Unit = { _, _ -> },
) {
    val viewModel: FamilyMapViewModel = hiltViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.keepFresh() }
    }
    LaunchedEffect(noteId) { noteId?.let(viewModel::openAt) }
    var addingNote by rememberSaveable { mutableStateOf(false) }
    if (addingNote) {
        noteSheet({ addingNote = false }) {
            addingNote = false
            viewModel.onNotePosted(it)
        }
    }
    val askForAccess = rememberLocationAccessRequest { viewModel.onAccessChanged() }
    val locate = rememberWhileInUseRequest(viewModel::locate)
    FamilyMapContent(
        state = state,
        onBack = onBack,
        onSetUpServer = onSetUpServer,
        onSelect = viewModel::select,
        onShare = {
            viewModel.turnSharingOn()
            if (locationAccess(context) != LocationAccess.Always) askForAccess()
        },
        onFindThings = { openFindHub(context) },
        onLocate = locate,
        onShowNotes = viewModel::showNotes,
        onAddNote = { addingNote = true },
        onNextNote = viewModel::nextNote,
        onCloseNote = viewModel::closeNote,
        onOpenOnWall = onOpenOnWall,
        onShowPhotos = viewModel::showPhotos,
        onRetryPhotos = viewModel::retryPhotos,
        onLinkMember = onLinkMember,
        map = { modifier ->
            FamilyMap(
                state = state,
                onSelect = viewModel::select,
                onSelectNotes = viewModel::selectNotes,
                onOpenPhotos = { ids -> ids.firstOrNull()?.let { onOpenPhoto(it, viewModel.viewerSource(ids)) } },
                modifier = modifier,
            )
        },
    )
}

/** Bluetooth tags are only known to Google's app; without it, its store page. */
private fun openFindHub(context: Context) {
    val launch = context.packageManager.getLaunchIntentForPackage(FIND_HUB)
        ?: Intent(Intent.ACTION_VIEW, "market://details?id=$FIND_HUB".toUri())
    try {
        context.startActivity(launch)
    } catch (_: ActivityNotFoundException) { // no Play Store either
        val web = Intent(Intent.ACTION_VIEW, "https://play.google.com/store/apps/details?id=$FIND_HUB".toUri())
        runCatching { context.startActivity(web) }.getOrNull()
    }
}

/** The state as pins, circle and camera for [FamilyMapView]. */
@Composable
private fun FamilyMap(
    state: FamilyMapUi,
    onSelect: (String) -> Unit,
    onSelectNotes: (List<Int>) -> Unit,
    onOpenPhotos: (List<String>) -> Unit,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val allNotes = state.otherNotes + listOfNotNull(state.selectedNote)
    val photos = rememberAvatars(
        (state.onMap.map { it.member } + allNotes.map(state::authorOf))
            .mapNotNull { it.avatarUrl }
            .distinct(),
    )
    val noteAuthors = remember(allNotes, state.members, photos.toMap()) {
        allNotes.associate { note ->
            val author = state.authorOf(note)
            note.id to NoteAuthor(
                color = author.color.toArgb(),
                initials = initials(author.name),
                photo = photos[author.avatarUrl],
            )
        }
    }
    val drawn = remember(density) { mutableMapOf<PinLook, Bitmap>() }
    val pins = state.onMap.map { m ->
        val look = pinLook(m, checkNotNull(m.position), state, photos[m.member.avatarUrl])
        look to m
    }.let { looks ->
        remember(looks, state.selectedId) {
            drawn.keys.retainAll(looks.map { it.first }.toSet())
            looks.map { (look, m) ->
                MapPin(
                    memberId = m.member.id,
                    position = checkNotNull(m.position),
                    image = drawn.getOrPut(look) { drawPin(look, density.density) },
                    order = when {
                        m.member.id == state.selectedId -> 2
                        look.old -> 0
                        else -> 1
                    },
                )
            }
        }
    }
    val selected = state.selected
    val hereColor = MaterialTheme.colorScheme.primary.toArgb()
    val circle = remember(selected, state.here, hereColor) {
        if (selected != null) {
            selected.position?.let { AccuracyCircle(it, selected.member.color.toArgb()) }
        } else {
            state.here?.let { AccuracyCircle(it, hereColor) }
        }?.takeIf { it.position.accuracyM != null }
    }
    val statusBarTop = WindowInsets.statusBars.getTop(density)
    val insets = with(density) {
        MapInsets(
            left = 48.dp.roundToPx(),
            top = statusBarTop + (if (state.members.isEmpty()) 144.dp else 248.dp).roundToPx(),
            // Clear of the action buttons, which give way to a card.
            right = if (selected == null && state.selectedNote == null) 80.dp.roundToPx() else 48.dp.roundToPx(),
            bottom = when {
                state.selectedNote != null -> 344.dp
                selected != null -> 232.dp
                else -> 168.dp
            }.roundToPx(),
        )
    }
    FamilyMapView(
        pins = pins,
        notes = NoteMarkers(
            notes = state.otherNotes,
            selected = state.selectedNote,
            look = noteLook(),
            authors = noteAuthors,
            tapped = state.focus.noteId != state.selectedNote?.id,
            photo = { url -> loadBitmap(context, url, NOTE_PHOTO_PX) },
            onClick = onSelectNotes,
        ),
        photos = PhotoMarkers(
            photos = state.photos.orEmpty(),
            look = photoLook(),
            thumbnail = { url -> loadBitmap(context, url, NOTE_PHOTO_PX) },
            onClick = onOpenPhotos,
        ),
        circle = circle,
        here = state.here?.let { HereDot(it, hereColor) },
        camera = remember(state) { state.camera() },
        insets = insets,
        dark = isDark(),
        onPinClick = onSelect,
        modifier = modifier,
    )
}

@Composable
private fun isDark() = MaterialTheme.colorScheme.surface.luminance() < 0.5f

/** Cards and pins stand out from the map: white by day, a lighter night tone in dark theme. */
@Composable
private fun mapCardColor() = with(MaterialTheme.colorScheme) {
    if (isDark()) surfaceContainerHigh else surfaceContainerLowest
}

@Composable
internal fun pinLook(member: MapMember, position: Position, state: FamilyMapUi, photo: Bitmap?) = PinLook(
    color = member.member.color.toArgb(),
    initials = initials(member.member.name),
    photo = photo,
    age = position.shortAge(state.now),
    old = position.isOld(state.now),
    card = mapCardColor().toArgb(),
    ink = MaterialTheme.colorScheme.onSurface.toArgb(),
)

@Composable
internal fun noteLook() = with(MaterialTheme.colorScheme) {
    NoteLook(
        card = mapCardColor().toArgb(),
        accent = secondaryContainer.toArgb(),
        onAccent = onSecondaryContainer.toArgb(),
        ink = onSurface.toArgb(),
    )
}

@Composable
internal fun photoLook() = with(MaterialTheme.colorScheme) {
    NoteLook(card = mapCardColor().toArgb(), accent = primaryContainer.toArgb(), onAccent = onPrimaryContainer.toArgb())
}

/** Null when it can't be loaded. */
private suspend fun loadBitmap(context: Context, url: String, sizePx: Int): Bitmap? {
    val request = ImageRequest.Builder(context).data(url).size(sizePx).allowHardware(false).build()
    return (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap()
}

/** Member pictures as bitmaps, loaded once each with the app's image loader. */
@Composable
private fun rememberAvatars(urls: List<String>): Map<String, Bitmap> {
    val context = LocalContext.current
    val photos = remember { mutableStateMapOf<String, Bitmap>() }
    LaunchedEffect(urls) {
        (urls - photos.keys).forEach { url ->
            loadBitmap(context, url, AVATAR_PX)?.let { photos[url] = it }
        }
    }
    return photos
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FamilyMapContent(
    state: FamilyMapUi,
    onBack: () -> Unit = {},
    onSetUpServer: () -> Unit = {},
    onSelect: (String?) -> Unit = {},
    onShare: () -> Unit = {},
    onFindThings: () -> Unit = {},
    onLocate: () -> Unit = {},
    onShowNotes: (Boolean) -> Unit = {},
    onAddNote: () -> Unit = {},
    onNextNote: () -> Unit = {},
    onCloseNote: () -> Unit = {},
    onOpenOnWall: (Int) -> Unit = {},
    onShowPhotos: (Boolean) -> Unit = {},
    onRetryPhotos: () -> Unit = {},
    onLinkMember: (String) -> Unit = {},
    /** The map itself; a placeholder in screenshot tests, which can't draw it. */
    map: @Composable (Modifier) -> Unit,
) {
    if (!state.configured) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Family map") },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                )
            },
        ) { padding ->
            ServerRequiredContent(
                "The family map needs your Picfort server.",
                onSetUpServer,
                Modifier.padding(padding),
            )
        }
        return
    }
    Surface(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize()) {
            val glass = rememberHazeState()
            map(Modifier.fillMaxSize().hazeSource(glass))
            Column(Modifier.align(Alignment.TopCenter).fillMaxWidth()) {
                MapTopPanel(state, glass, onBack, onSelect)
                if ((!state.loaded && state.error == null) || state.photosLoading) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                Notices(
                    state,
                    onShare,
                    onRetryPhotos,
                    Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    MapFilters(state, glass, onShowNotes, onShowPhotos, Modifier.weight(1f))
                    MapActions(state, glass, onSelect, onLocate, onAddNote, onFindThings)
                }
                state.selected?.let { SelectedCard(it, state, onLinkMember) }
                state.selectedNote?.let { NoteCard(it, state, onNextNote, onCloseNote, onOpenOnWall) }
                Attribution()
            }
        }
    }
}

/** Full-width frosted glass header over the map: top bar and the family's avatars. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MapTopPanel(state: FamilyMapUi, glass: HazeState, onBack: () -> Unit, onSelect: (String?) -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .hazeGlass(input = HazeInput.Sources(glass), style = mapGlassStyle(RoundedCornerShape(0.dp))),
    ) {
        TopAppBar(
            title = { Text("Family map") },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
        )
        if (state.members.isNotEmpty()) {
            MemberCarousel(
                members = state.members.map { it.member },
                selectedId = state.selectedId,
                onSelect = onSelect,
                onEditMember = null,
                dimmedIds = state.dimmedIds,
            )
        }
    }
}

/** What's wrong or missing, under the top panel. */
@Composable
private fun Notices(
    state: FamilyMapUi,
    onShare: () -> Unit,
    onRetryPhotos: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.notSharing) {
            NoticeCard("Your family can’t see where you are.") { Button(onClick = onShare) { Text("Share") } }
        }
        if (state.error != null) {
            NoticeCard(if (state.onMap.isEmpty()) state.error else "${state.error}. These are the last known places.")
        } else if (state.nobodyShares) {
            NoticeCard("Nobody shares their location yet.")
        }
        if (state.hereFailed) NoticeCard("Can’t find where you are. Is location on in this phone?")
        if (state.notesFailed && state.error == null) NoticeCard("Can’t load the notes.")
        if (state.photosFailed) {
            NoticeCard("Can’t load the photos.") { TextButton(onClick = onRetryPhotos) { Text("Try again") } }
        } else if (state.noPhotos) {
            NoticeCard("No best photos with a location yet.")
        }
    }
}

@Composable
private fun NoticeCard(text: String, action: @Composable () -> Unit = {}) {
    MapCard(RoundedCornerShape(20.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text, Modifier.weight(1f).padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
            action()
        }
    }
}

/** What the map shows besides the people. */
@Composable
private fun MapFilters(
    state: FamilyMapUi,
    glass: HazeState,
    onShowNotes: (Boolean) -> Unit,
    onShowPhotos: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MapSwitch("Photos", glass, CoreR.drawable.ic_image, state.showPhotos, onShowPhotos)
        if (state.notes != null) MapSwitch("Notes", glass, R.drawable.ic_note, state.showNotes, onShowNotes)
    }
}

/** Things to do on the map; over a card only the way back to everyone. */
@Composable
private fun MapActions(
    state: FamilyMapUi,
    glass: HazeState,
    onSelect: (String?) -> Unit,
    onLocate: () -> Unit,
    onAddNote: () -> Unit,
    onFindThings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (state.selected != null || state.selectedNote != null) {
        GlassButton(glass, { onSelect(null) }, modifier) {
            Text("Show everyone", style = MaterialTheme.typography.labelLarge)
        }
        return
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GlassButton(glass, onLocate, size = 56.dp) {
            // The button stays as wide as with its icon.
            Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                if (state.locating) {
                    CircularProgressIndicator(
                        Modifier.size(20.dp).semantics { contentDescription = "Finding my location" },
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(painterResource(R.drawable.ic_my_location), contentDescription = "My location")
                }
            }
        }
        if (state.notes != null) MapAction("Add note", glass, R.drawable.ic_note_add, onAddNote)
        MapAction("Find things", glass, R.drawable.ic_find_things, onFindThings)
    }
}

@Composable
private fun MapAction(description: String, glass: HazeState, @DrawableRes icon: Int, onClick: () -> Unit) {
    GlassButton(glass, onClick, size = 56.dp) {
        Icon(painterResource(icon), contentDescription = description)
    }
}

@Composable
private fun Attribution() = Text(
    "OpenFreeMap © OpenMapTiles Data from OpenStreetMap",
    style = MaterialTheme.typography.labelSmall,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)

/** What the map shows, on or off. */
@Composable
private fun MapSwitch(
    text: String,
    glass: HazeState,
    @DrawableRes icon: Int,
    on: Boolean,
    onChange: (Boolean) -> Unit,
) = GlassButton(
    glass,
    { onChange(!on) },
    Modifier.semantics {
        role = Role.Switch
        toggleableState = ToggleableState(on)
    },
    highlighted = on,
) {
    Icon(painterResource(icon), contentDescription = null)
    Spacer(Modifier.width(8.dp))
    Text(text, style = MaterialTheme.typography.labelLarge)
}

@Composable
private fun mapGlassStyle(shape: RoundedCornerShape, highlighted: Boolean = false): GlassStyle {
    val colors = MaterialTheme.colorScheme
    return GlassStyle.regular
        .material3(
            containerColor = colors.surfaceContainerHigh,
            // "On" stays readable over any map; the rest lets it through.
            tint = if (highlighted) colors.primary.copy(alpha = 0.8f) else colors.surface.copy(alpha = 0.22f),
        )
        .then { shape(shape) }
}

/** Frosted glass over the map, like the timeline's fast scroll pill. */
@Composable
private fun GlassButton(
    glass: HazeState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    size: Dp = 48.dp,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(50)
    val interactions = remember { MutableInteractionSource() }
    val style = mapGlassStyle(shape, highlighted)
    CompositionLocalProvider(LocalContentColor provides if (highlighted) colors.onPrimary else colors.onSurface) {
        Row(
            modifier
                .hazeGlass(input = HazeInput.Sources(glass), style = style, interactionSource = interactions)
                .clip(shape)
                .clickable(interactions, ripple(), role = Role.Button, onClick = onClick)
                .defaultMinSize(minWidth = size, minHeight = size)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            content = content,
        )
    }
}

/** A tapped note: the Wall post without its comments, which are on the Wall. */
@Composable
private fun NoteCard(
    note: MapNote,
    state: FamilyMapUi,
    onNext: () -> Unit,
    onClose: () -> Unit,
    onOpenOnWall: (Int) -> Unit,
) {
    val author = state.authorOf(note)
    MapCard(RoundedCornerShape(24.dp)) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, top = 8.dp, end = 8.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MemberAvatar(author, size = 40.dp, ring = 2.dp)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(author.name, style = MaterialTheme.typography.titleSmall)
                    Text(
                        listOfNotNull(noteDate(note.created, state.now), note.place).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = onClose) { Icon(Icons.Default.Close, contentDescription = "Close note") }
            }
            Row(Modifier.padding(top = 8.dp, end = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (note.photoUrl != null) {
                    AsyncImage(
                        model = note.photoUrl,
                        contentDescription = "Photo by ${author.name}",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(88.dp).clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                    )
                }
                if (!note.text.isNullOrBlank()) {
                    Text(
                        note.text.orEmpty(),
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { onOpenOnWall(note.id) }) { Text("Open on the Wall") }
                Spacer(Modifier.weight(1f))
                val here = state.tappedNotes
                if (here.size > 1) {
                    TextButton(onClick = onNext) { Text("${here.indexOf(note) + 1} of ${here.size} here · Next") }
                }
            }
        }
    }
}

@Composable
private fun SelectedCard(selected: MapMember, state: FamilyMapUi, onLink: (String) -> Unit) {
    MapCard(RoundedCornerShape(24.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            MemberAvatar(selected.member, size = 60.dp, ring = 3.dp)
            Column(Modifier.weight(1f)) {
                Text(selected.member.name, style = MaterialTheme.typography.titleMedium)
                val lines = selected.position
                    ?.let { listOfNotNull(it.ageLine(state.now), it.accuracyLine()) }
                    // Someone added by hand has no phone here.
                    ?: listOfNotNull("Not sharing location".takeIf { selected.member.isImmichUser })
                (lines + listOfNotNull(state.photoLine())).forEach {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (state.showPhotos && selected.member.id !in state.linkedIds) {
                TextButton(onClick = { onLink(selected.member.id) }) { Text("Link") }
            }
        }
    }
}

@Composable
private fun MapCard(shape: RoundedCornerShape, content: @Composable () -> Unit) {
    Surface(
        shape = shape,
        color = mapCardColor(),
        shadowElevation = 4.dp,
        content = content,
    )
}
