package com.github.ljarka.picfort.ui.map

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.github.ljarka.picfort.core.ui.avatar.MemberAvatar
import com.github.ljarka.picfort.core.ui.avatar.MemberCarousel
import com.github.ljarka.picfort.core.ui.avatar.initials
import com.github.ljarka.picfort.core.ui.component.ServerRequiredContent
import com.github.ljarka.picfort.feature.map.R

private const val FIND_HUB = "com.google.android.apps.adm"
private const val AVATAR_PX = 192

/** Opens the family map; `:app` puts it in the Family Wall's top bar. */
@Composable
fun FamilyMapTopBarAction(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(painterResource(R.drawable.ic_map), contentDescription = "Family map")
    }
}

/** Where everyone is (T-152, ADR 0027). */
@Composable
fun FamilyMapScreen(onBack: () -> Unit, onSetUpServer: () -> Unit) {
    val viewModel: FamilyMapViewModel = hiltViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.keepFresh() }
    }
    val askForAccess = rememberLocationAccessRequest { viewModel.onAccessChanged() }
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
        map = { modifier -> FamilyMap(state, viewModel::select, modifier) },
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
private fun FamilyMap(state: FamilyMapUi, onSelect: (String) -> Unit, modifier: Modifier) {
    val density = LocalDensity.current
    val photos = rememberAvatars(state.onMap.mapNotNull { it.member.avatarUrl })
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
    val circle = remember(selected) {
        selected?.position?.takeIf { it.accuracyM != null }?.let { AccuracyCircle(it, selected.member.color.toArgb()) }
    }
    val camera = when {
        selected == null -> boundsOf(state.onMap.map { checkNotNull(it.position) })?.let { CameraTarget("all", it) }

        // Someone who doesn't share: the map stays where it is.
        selected.position == null -> null

        else -> boundsOf(listOf(selected.position))?.let { CameraTarget(selected.member.id, it) }
    }
    val insets = with(density) {
        MapInsets(
            left = 48.dp.roundToPx(),
            top = 88.dp.roundToPx(),
            right = 48.dp.roundToPx(),
            bottom = (if (selected == null) 112.dp else 216.dp).roundToPx(),
        )
    }
    FamilyMapView(
        pins = pins,
        circle = circle,
        camera = camera,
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

/** Member pictures as bitmaps, loaded once each with the app's image loader. */
@Composable
private fun rememberAvatars(urls: List<String>): Map<String, Bitmap> {
    val context = LocalContext.current
    val photos = remember { mutableStateMapOf<String, Bitmap>() }
    LaunchedEffect(urls) {
        (urls - photos.keys).forEach { url ->
            val request = ImageRequest.Builder(context).data(url).size(AVATAR_PX).allowHardware(false).build()
            val result = SingletonImageLoader.get(context).execute(request)
            if (result is SuccessResult) photos[url] = result.image.toBitmap()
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
    /** The map itself; a placeholder in screenshot tests, which can't draw it. */
    map: @Composable (Modifier) -> Unit,
) {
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
        if (!state.configured) {
            ServerRequiredContent(
                "The family map needs your Picfort server.",
                onSetUpServer,
                Modifier.padding(padding),
            )
            return@Scaffold
        }
        Column(Modifier.padding(top = padding.calculateTopPadding()).fillMaxSize()) {
            MemberCarousel(
                members = state.members.map { it.member },
                selectedId = state.selectedId,
                onSelect = onSelect,
                onEditMember = null,
                dimmedIds = state.members.filter { it.position == null }.map { it.member.id }.toSet(),
            )
            Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))) {
                map(Modifier.fillMaxSize())
                if (!state.loaded && state.error == null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
                }
                Notices(state, onShare, Modifier.align(Alignment.TopCenter))
                BottomControls(state, onSelect, onFindThings, Modifier.align(Alignment.BottomCenter))
            }
        }
    }
}

/** What's wrong or missing, over the top of the map. */
@Composable
private fun Notices(state: FamilyMapUi, onShare: () -> Unit, modifier: Modifier) {
    Column(modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.notSharing) {
            NoticeCard("Your family can’t see where you are.") { Button(onClick = onShare) { Text("Share") } }
        }
        if (state.error != null) {
            NoticeCard(if (state.onMap.isEmpty()) state.error else "${state.error}. These are the last known places.")
        } else if (state.nobodyShares) {
            NoticeCard("Nobody shares their location yet.")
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

@Composable
private fun BottomControls(
    state: FamilyMapUi,
    onSelect: (String?) -> Unit,
    onFindThings: () -> Unit,
    modifier: Modifier,
) {
    Column(modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.selected != null) MapButton("Show everyone", { onSelect(null) })
            MapButton("Find things", onFindThings) {
                Icon(Icons.Default.Search, contentDescription = null)
                Spacer(Modifier.width(8.dp))
            }
        }
        state.selected?.let {
            Spacer(Modifier.height(12.dp))
            SelectedCard(it, state)
        }
        Text(
            "OpenFreeMap © OpenMapTiles Data from OpenStreetMap",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

@Composable
private fun MapButton(text: String, onClick: () -> Unit, icon: @Composable () -> Unit = {}) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        color = mapCardColor(),
        shadowElevation = 4.dp,
    ) {
        Row(
            Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            icon()
            Text(text, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun SelectedCard(selected: MapMember, state: FamilyMapUi) {
    MapCard(RoundedCornerShape(24.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            MemberAvatar(selected.member, size = 60.dp, ring = 3.dp)
            Column {
                Text(selected.member.name, style = MaterialTheme.typography.titleMedium)
                val lines = selected.position
                    ?.let { listOfNotNull(it.ageLine(state.now), it.accuracyLine()) }
                    ?: listOf("Not sharing location")
                lines.forEach {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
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
