package com.github.ljarka.picfort.ui.wall

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.content.MediaType
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.content.hasMediaType
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.FileProvider
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.github.ljarka.picfort.core.ui.R
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ComposeSheet(
    compose: ComposeState,
    onAddPlace: () -> Unit,
    onRemovePlace: () -> Unit,
    onDismiss: () -> Unit,
    /** A note on the map (T-154): always at the place where the phone is, so that place can't be taken off. */
    note: Boolean = false,
    onSend: (String, Uri?) -> Unit,
) {
    val sending by rememberUpdatedState(compose.sending)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        // While a note is being sent the sheet stays, so a failure doesn't lose the text.
        sheetState = rememberModalBottomSheetState(
            skipPartiallyExpanded = true,
            confirmValueChange = { it != SheetValue.Hidden || !sending },
        ),
    ) {
        ComposeSheetContent(compose, onAddPlace, onRemovePlace, note, onSend)
    }
}

/** The sheet's content, apart from the sheet so screenshot tests can draw it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ComposeSheetContent(
    compose: ComposeState,
    onAddPlace: () -> Unit = {},
    onRemovePlace: () -> Unit = {},
    note: Boolean = false,
    onSend: (String, Uri?) -> Unit = { _, _ -> },
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val textState = rememberTextFieldState()
    val text = textState.text.toString()
    var photo by rememberSaveable { mutableStateOf<Uri?>(null) }
    var pendingCamera by rememberSaveable { mutableStateOf<Uri?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) photo = uri
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        if (taken) photo = pendingCamera
    }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .navigationBarsPadding()
            .imePadding()
            .padding(bottom = 16.dp),
    ) {
        Text(if (note) "New note" else "New post", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            state = textState,
            placeholder = { Text(if (note) "What’s here?" else "Write something to the family…") },
            lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 3),
            modifier = Modifier
                .fillMaxWidth()
                // A GIF or sticker from the keyboard (Gboard) becomes the post's picture: memes (T-147).
                .contentReceiver { content ->
                    if (!content.hasMediaType(MediaType.Image)) return@contentReceiver content
                    content.consume { item ->
                        val uri = item.uri ?: return@consume false
                        scope.launch { keepKeyboardImage(context, uri)?.let { photo = it } }
                        true
                    }
                },
        )
        firstUrl(text)?.let { url ->
            Spacer(Modifier.height(8.dp))
            PendingLinkChip(url, onRemove = { textState.setTextAndPlaceCursorAtEnd(withoutUrl(text, url)) })
        }
        photo?.let { uri ->
            Spacer(Modifier.height(12.dp))
            Box {
                AsyncImage(
                    model = wallImage(uri.toString()),
                    contentDescription = "Attached photo",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(120.dp)
                        .clip(RoundedCornerShape(12.dp)),
                )
                IconButton(
                    onClick = { photo = null },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .size(28.dp)
                        .background(Color.Black.copy(alpha = 0.5f), CircleShape),
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Remove photo", tint = Color.White)
                }
            }
        }
        if (compose.place != PlaceState.None) {
            Spacer(Modifier.height(12.dp))
            PlaceChip(compose.place, onRetry = onAddPlace, onRemove = onRemovePlace.takeIf { !note })
        }
        compose.error?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 12.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = {
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }) {
                Icon(ImageVector.vectorResource(R.drawable.ic_image), contentDescription = "Choose a photo")
            }
            IconButton(onClick = {
                val dir = File(context.cacheDir, "wall").apply { mkdirs() }
                val file = File(dir, "${UUID.randomUUID()}.jpg")
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
                pendingCamera = uri
                camera.launch(uri)
            }) {
                Icon(ImageVector.vectorResource(R.drawable.ic_photo_camera), contentDescription = "Take a photo")
            }
            if (!note) {
                val added = compose.place is PlaceState.Found
                IconToggleButton(
                    checked = added,
                    onCheckedChange = { if (compose.place == PlaceState.None) onAddPlace() else onRemovePlace() },
                ) {
                    Icon(
                        ImageVector.vectorResource(R.drawable.ic_location),
                        contentDescription = if (added) "Remove place" else "Add place",
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            // Not while the place is being looked up: the post would go without it.
            val ready = compose.place != PlaceState.Finding && !compose.sending &&
                (!note || compose.place is PlaceState.Found)
            Button(enabled = ready && (text.isNotBlank() || photo != null), onClick = { onSend(text, photo) }) {
                if (compose.sending) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    Text("Post")
                }
            }
        }
    }
}

/** The link that will get a preview, before posting: just its domain; the server fetches the rest (T-147). */
@Composable
private fun PendingLinkChip(url: String, onRemove: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(start = 12.dp),
    ) {
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(
                linkDomain(url),
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "Preview appears after posting",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onRemove) {
            Icon(Icons.Default.Close, contentDescription = "Remove link")
        }
    }
}

/**
 * Copies an image the keyboard sent (its permission lasts only a moment) into `cache/wall/`;
 * null when it can't be read.
 */
private suspend fun keepKeyboardImage(context: Context, uri: Uri): Uri? = withContext(Dispatchers.IO) {
    runCatching {
        val dir = File(context.cacheDir, "wall").apply { mkdirs() }
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readUpTo(KEYBOARD_IMAGE_MAX_BYTES + 1) }
        if (bytes == null || bytes.isEmpty() || bytes.size > KEYBOARD_IMAGE_MAX_BYTES) return@runCatching null
        val file = File(dir, "${UUID.randomUUID()}.${if (isGif(bytes)) "gif" else "img"}")
        file.writeBytes(bytes)
        Uri.fromFile(file)
    }.getOrNull()
}

private const val KEYBOARD_IMAGE_MAX_BYTES = 10 * 1024 * 1024

/** Where the post says it was written (T-154): being looked up, found, or why not. */
@Composable
private fun PlaceChip(place: PlaceState, onRetry: () -> Unit, onRemove: (() -> Unit)?) {
    val failed = place is PlaceState.Failed
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = with(MaterialTheme.colorScheme) { if (failed) errorContainer else secondaryContainer },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.heightIn(min = 48.dp).padding(
                start = 16.dp,
                end = if (onRemove ==
                    null
                ) {
                    16.dp
                } else {
                    0.dp
                },
            ),
        ) {
            if (place == PlaceState.Finding) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
                Icon(ImageVector.vectorResource(R.drawable.ic_location), null, Modifier.size(18.dp))
            }
            Text(
                when (place) {
                    PlaceState.None -> ""
                    PlaceState.Finding -> "Finding where you are…"
                    is PlaceState.Found -> place.chipText()
                    PlaceState.Failed(denied = true) -> "No permission for location"
                    is PlaceState.Failed -> "Can’t tell where you are"
                },
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.weight(1f, fill = false).padding(vertical = 8.dp),
            )
            if (failed) {
                TextButton(
                    onClick = onRetry,
                    colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current),
                ) {
                    Text(
                        if (place.denied) "Allow" else "Try again",
                        textDecoration = TextDecoration.Underline,
                    )
                }
            }
            if (onRemove != null) {
                IconButton(onClick = onRemove) {
                    Icon(Icons.Default.Close, contentDescription = "Clear place")
                }
            }
        }
    }
}

/**
 * Looks up the place for a post, asking first for the permission to use the position while the app is
 * open. When Android no longer shows its question, opens Picfort's page in the system settings.
 */
@Composable
internal fun rememberPlaceRequest(viewModel: ComposePlaceViewModel, exact: Boolean): () -> Unit {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val coarse = Manifest.permission.ACCESS_COARSE_LOCATION
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val asksAgain = activity != null && ActivityCompat.shouldShowRequestPermissionRationale(activity, coarse)
        // An empty result is Android's answer to a question that was interrupted, not a refusal.
        if (!viewModel.isAllowed && !asksAgain && it.isNotEmpty()) {
            context.startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", context.packageName, null),
                ),
            )
        }
        viewModel.findPlace(exact)
    }
    return {
        if (viewModel.isAllowed) {
            viewModel.findPlace(exact)
        } else {
            ask.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, coarse))
        }
    }
}

/**
 * Adds a note to the family map (T-154): a Family Wall post at the exact place where the phone is now.
 * `:app` shows it over the map.
 */
@Composable
fun WallNoteSheet(onDismiss: () -> Unit, onPosted: (Int) -> Unit) {
    val viewModel = hiltViewModel<ComposePlaceViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val findPlace = rememberPlaceRequest(viewModel, exact = true)
    // Once per sheet; after turning the phone the place is still there.
    var started by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!started || state.place == PlaceState.None) findPlace()
        started = true
    }
    LaunchedEffect(state.postedId) {
        state.postedId?.let {
            viewModel.reset()
            onPosted(it)
        }
    }
    ComposeSheet(
        compose = state,
        onAddPlace = findPlace,
        onRemovePlace = {},
        onDismiss = {
            viewModel.reset()
            onDismiss()
        },
        note = true,
        onSend = viewModel::sendNote,
    )
}
