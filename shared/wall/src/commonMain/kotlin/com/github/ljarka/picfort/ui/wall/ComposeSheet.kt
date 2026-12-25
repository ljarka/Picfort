package com.github.ljarka.picfort.ui.wall

import androidx.compose.foundation.background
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
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.github.ljarka.picfort.core.ui.component.PicfortIcons

/**
 * The photo of the post being written. Each system has its own ways to one; it lives next to the sheet, because
 * the camera covers the whole app.
 */
@Stable
interface ComposePhoto {
    /** Where the chosen photo can be shown from, or null. */
    val address: String?

    /** True while the chosen photo is still on its way, for example from iCloud. */
    val loading: Boolean get() = false

    /** Why the chosen photo can't be used, or null. */
    val error: String? get() = null

    /** For the text field: where a picture from the keyboard can arrive. */
    val textField: Modifier get() = Modifier

    fun choose()

    fun take()

    fun remove()
}

/** No photo, and no way to one: previews and screenshots. */
object NoComposePhoto : ComposePhoto {
    override val address: String? = null

    override fun choose() = Unit

    override fun take() = Unit

    override fun remove() = Unit
}

/** [onAddPlace] is null where a post can't get a place. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ComposeSheet(
    compose: ComposeState,
    photo: ComposePhoto,
    onAddPlace: (() -> Unit)?,
    onRemovePlace: () -> Unit,
    onDismiss: () -> Unit,
    /** A note on the map (T-154): always at the place where the phone is, so that place can't be taken off. */
    note: Boolean = false,
    onSend: (String) -> Unit,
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
        ComposeSheetContent(compose, photo, onAddPlace, onRemovePlace, note, onSend)
    }
}

/** The sheet's content, apart from the sheet so screenshot tests can draw it. */
@Composable
fun ComposeSheetContent(
    compose: ComposeState,
    photo: ComposePhoto = NoComposePhoto,
    onAddPlace: (() -> Unit)? = {},
    onRemovePlace: () -> Unit = {},
    note: Boolean = false,
    onSend: (String) -> Unit = {},
) {
    val textState = rememberTextFieldState()
    val text = textState.text.toString()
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
                .then(photo.textField),
        )
        firstUrl(text)?.let { url ->
            Spacer(Modifier.height(8.dp))
            PendingLinkChip(url, onRemove = { textState.setTextAndPlaceCursorAtEnd(withoutUrl(text, url)) })
        }
        photo.address?.let { address ->
            Spacer(Modifier.height(12.dp))
            Box {
                AsyncImage(
                    model = wallImage(address),
                    contentDescription = "Attached photo",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(120.dp)
                        .clip(RoundedCornerShape(12.dp)),
                )
                IconButton(
                    onClick = photo::remove,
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
        if (photo.loading) {
            Spacer(Modifier.height(12.dp))
            CircularProgressIndicator(Modifier.size(28.dp))
        }
        if (compose.place != PlaceState.None) {
            Spacer(Modifier.height(12.dp))
            PlaceChip(compose.place, onRetry = onAddPlace ?: {}, onRemove = onRemovePlace.takeIf { !note })
        }
        (compose.error ?: photo.error)?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 12.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = photo::choose) {
                Icon(PicfortIcons.Image, contentDescription = "Choose a photo")
            }
            IconButton(onClick = photo::take) {
                Icon(PicfortIcons.PhotoCamera, contentDescription = "Take a photo")
            }
            if (!note && onAddPlace != null) {
                val added = compose.place is PlaceState.Found
                IconToggleButton(
                    checked = added,
                    onCheckedChange = { if (compose.place == PlaceState.None) onAddPlace() else onRemovePlace() },
                ) {
                    Icon(
                        PicfortIcons.Location,
                        contentDescription = if (added) "Remove place" else "Add place",
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            // Not while the place is being looked up or the photo loads: the post would go without it.
            val ready = compose.place != PlaceState.Finding && !photo.loading && !compose.sending &&
                (!note || compose.place is PlaceState.Found)
            Button(enabled = ready && (text.isNotBlank() || photo.address != null), onClick = { onSend(text) }) {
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
                Icon(PicfortIcons.Location, null, Modifier.size(18.dp))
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
