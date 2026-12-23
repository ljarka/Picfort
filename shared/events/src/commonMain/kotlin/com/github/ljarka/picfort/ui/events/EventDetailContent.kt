package com.github.ljarka.picfort.ui.events

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.github.ljarka.picfort.core.model.FamilyEvent
import com.github.ljarka.picfort.core.ui.component.PicfortIcons

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventDetailContent(
    state: EventDetailUi,
    locale: Locale = ENGLISH,
    onBack: () -> Unit = {},
    onEdit: () -> Unit = {},
    onDelete: () -> Unit = {},
    onLocationClick: (String) -> Unit = {},
    onRetry: () -> Unit = {},
    onMessageShown: () -> Unit = {},
    /** Birthdays live in Family settings (T-036): their only action opens it. */
    onEditBirthday: () -> Unit = {},
    onOpenAlbum: (String, String, Boolean) -> Unit = { _, _, _ -> },
    /** This phone's reminder for the event; null leaves the row out. */
    reminderRow: (@Composable (FamilyEvent) -> Unit)? = null,
    /** Scrolls the event, which it is given as a header; Android adds gift ideas and birthday photos under it. */
    list: @Composable (Modifier, header: @Composable () -> Unit) -> Unit = { modifier, header ->
        LazyColumn(modifier, contentPadding = PaddingValues(bottom = 24.dp)) { item { header() } }
    },
) {
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            onMessageShown()
        }
    }
    var confirmDelete by remember { mutableStateOf(false) }
    if (confirmDelete && state.event != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete event?") },
            text = { Text("\"${state.event.title}\" will be removed for everyone in the family.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onDelete()
                }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Cancel") }
            },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (state.event != null && !state.event.isBirthday) {
                        IconButton(onClick = onEdit) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit")
                        }
                        if (state.canDelete) {
                            IconButton(onClick = { confirmDelete = true }) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete")
                            }
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val event = state.event
        when {
            state.isLoading && event == null -> CenteredBox(Modifier.padding(padding)) {
                CircularProgressIndicator()
            }

            state.loadError != null && event == null -> CenteredBox(Modifier.padding(padding)) {
                Text(state.loadError, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(16.dp))
                Button(onClick = onRetry) { Text("Retry") }
            }

            event != null -> {
                val dateRange = remember(event.startDate, event.endDate, state.today, locale) {
                    formatEventDateRange(event.startDate, event.endDate, state.today, locale)
                }
                val timeStr = remember(event.startTime) { event.startTime?.hhmm() }
                val relLabel = remember(event, state.today) {
                    if (event.isOngoingOn(state.today)) "Now" else relativeEventLabel(event, state.today)
                }
                list(Modifier.fillMaxSize().padding(padding)) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                        if (relLabel != null) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                            ) {
                                Text(
                                    text = relLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                        }
                        Text(
                            text = event.displayTitle(state.memberNames::get),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(16.dp))

                        val turns = turnsLabel(event)
                        if (event.isBirthday && turns != null) {
                            DetailLine(PicfortIcons.Cake, turns.replaceFirstChar { it.uppercase() })
                            Spacer(Modifier.height(14.dp))
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.DateRange,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = if (timeStr != null) "$dateRange · $timeStr" else dateRange,
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }

                        val who = membersOf(event.who, state.members)
                        if (who.isNotEmpty()) {
                            Spacer(Modifier.height(14.dp))
                            WhoLine(who)
                        }

                        val repeatText =
                            remember(event, state.today, locale) { repeatSummary(event, state.today, locale) }
                        if (repeatText != null && !event.isBirthday) {
                            Spacer(Modifier.height(14.dp))
                            DetailLine(PicfortIcons.Repeat, repeatText)
                        }

                        reminderRow?.let { row ->
                            Spacer(Modifier.height(10.dp))
                            row(event)
                        }

                        val location = event.location
                        if (!location.isNullOrBlank()) {
                            Spacer(Modifier.height(14.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onLocationClick(location) }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Place,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    text = location,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }

                        val note = event.note
                        if (!note.isNullOrBlank()) {
                            Spacer(Modifier.height(20.dp))
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                            ) {
                                Text(
                                    text = note,
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.padding(16.dp),
                                )
                            }
                        }

                        EventAlbumDetailCard(
                            album = state.album,
                            unavailable = state.albumUnavailable,
                            onClick = {
                                state.album?.let { a ->
                                    val canDelete = state.myId.isBlank() || a.ownerId == null || a.ownerId == state.myId
                                    onOpenAlbum(a.id, a.name, canDelete)
                                }
                            },
                        )

                        Spacer(Modifier.height(24.dp))
                        HorizontalDivider()
                        Spacer(Modifier.height(12.dp))
                        if (event.isBirthday) {
                            Text(
                                text = "Birthdays come from the birth dates in Family settings.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(12.dp))
                            FilledTonalButton(onClick = onEditBirthday) {
                                Text("Edit in Family settings")
                            }
                        } else {
                            Text(
                                text = "Added by ${state.authorName}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailLine(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.width(12.dp))
        Text(text = text, style = MaterialTheme.typography.bodyLarge)
    }
}
