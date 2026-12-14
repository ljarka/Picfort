package com.github.ljarka.picfort.ui.wall

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.content.MediaType
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.content.hasMediaType
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import coil3.compose.AsyncImage
import com.github.ljarka.picfort.core.ui.R
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun ComposeSheet(onDismiss: () -> Unit, onSend: (String, Uri?) -> Unit) {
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
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .imePadding()
                .padding(bottom = 16.dp),
        ) {
            Text("New post", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                state = textState,
                placeholder = { Text("Write something to the family…") },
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
                Spacer(Modifier.weight(1f))
                Button(enabled = text.isNotBlank() || photo != null, onClick = { onSend(text, photo) }) {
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
private suspend fun keepKeyboardImage(context: android.content.Context, uri: Uri): Uri? = withContext(Dispatchers.IO) {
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

@Composable
internal fun FramePhotoViewer(
    photoUrl: String,
    onDismiss: () -> Unit,
    onOpenMemories: (() -> Unit)?,
    onOpenFrame: (() -> Unit)?,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        FramePhotoViewerContent(
            photoUrl = photoUrl,
            onDismiss = onDismiss,
            onOpenMemories = onOpenMemories,
            onOpenFrame = onOpenFrame,
        )
    }
}

@Composable
internal fun FramePhotoViewerContent(
    photoUrl: String,
    onDismiss: () -> Unit = {},
    onOpenMemories: (() -> Unit)? = null,
    onOpenFrame: (() -> Unit)? = null,
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    Surface(color = Color.Black, modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val nextScale = (scale * zoom).coerceIn(1f, 4f)
                        scale = nextScale
                        offset = if (nextScale > 1f) offset + pan else Offset.Zero
                    }
                }
                .clickable { if (scale <= 1f) onDismiss() },
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                model = photoUrl,
                contentDescription = "On the frame",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    },
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(12.dp)
                    .background(Color.Black.copy(alpha = 0.5f), CircleShape),
            ) {
                Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
            }
            if (onOpenMemories != null || onOpenFrame != null) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f)),
                            ),
                        )
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 18.dp),
                ) {
                    if (onOpenMemories != null) {
                        ViewerActionPill(
                            icon = ImageVector.vectorResource(R.drawable.ic_image),
                            label = "Memories",
                            onClick = onOpenMemories,
                        )
                    }
                    if (onOpenFrame != null) {
                        ViewerActionPill(
                            icon = ImageVector.vectorResource(R.drawable.ic_photo_frame),
                            label = "Frame settings",
                            onClick = onOpenFrame,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ViewerActionPill(icon: ImageVector, label: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = Color.Black.copy(alpha = 0.55f),
        contentColor = Color.White,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
internal fun PhotoViewer(post: WallPost, myId: String, onToggleReaction: (String) -> Unit, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(color = Color.Black, modifier = Modifier.fillMaxSize()) {
            Box(Modifier.clickable(onClick = onDismiss)) {
                AsyncImage(
                    model = wallImage(post.photoUrl),
                    contentDescription = post.text,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.5f))
                        .navigationBarsPadding()
                        .padding(16.dp),
                ) {
                    if (!post.text.isNullOrBlank()) {
                        Text(post.text, color = Color.White, style = MaterialTheme.typography.bodyLarge)
                    }
                    if (post.id > 0) {
                        ReactionBar(
                            post = post,
                            myId = myId,
                            onToggle = onToggleReaction,
                            onDark = true,
                            modifier = Modifier.padding(top = if (post.text.isNullOrBlank()) 0.dp else 12.dp),
                        )
                    }
                }
            }
        }
    }
}
