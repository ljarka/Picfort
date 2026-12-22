package com.github.ljarka.picfort.ui.settings

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.ljarka.picfort.R
import com.github.ljarka.picfort.backup.BackupQueueState
import com.github.ljarka.picfort.backup.BackupStatus
import com.github.ljarka.picfort.local.RequestMediaPermission
import com.github.ljarka.picfort.ui.events.reminders.EventReminderSettings
import com.github.ljarka.picfort.ui.map.LocationSharingSettings

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onFrameClick: () -> Unit,
    onServersClick: () -> Unit = {},
    onFamilyClick: () -> Unit = {},
    onTrashClick: (() -> Unit)? = null,
    onCleanupClick: (() -> Unit)? = null,
    onExperimentalClick: () -> Unit = {},
    onTimelineClick: (() -> Unit)? = null,
) {
    val viewModel: SettingsViewModel = hiltViewModel()
    val backup by viewModel.backup.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    val queue by viewModel.queue.collectAsStateWithLifecycle()
    val picfortServer by viewModel.picfortServer.collectAsStateWithLifecycle()
    val showFamily by viewModel.showFamily.collectAsStateWithLifecycle()
    val wallpaperColors by viewModel.wallpaperColors.collectAsStateWithLifecycle()
    val batteryUnrestricted by viewModel.batteryUnrestricted.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LifecycleEventEffect(Lifecycle.Event.ON_START) { viewModel.refreshPicfortServer() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshBatteryOptimization() }

    val folders by viewModel.folders.collectAsStateWithLifecycle()
    var showFoldersDialog by remember { mutableStateOf(false) }
    if (showFoldersDialog) {
        BackupFolderDialog(
            state = folders,
            onToggle = viewModel::toggleFolder,
            onDismiss = { showFoldersDialog = false },
        )
    }

    LaunchedEffect(status) { viewModel.reloadCounts() }
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* backup works either way; this only shows its progress */ }
    val onEnable: (Boolean) -> Unit = { enabled ->
        if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        viewModel.setEnabled(enabled)
    }
    // Asks only for what's missing: photos, or (T-067) their locations.
    RequestMediaPermission(onGranted = viewModel::reloadCounts)
    SettingsContent(
        backup = backup,
        status = status,
        queue = queue,
        picfortServer = picfortServer,
        showFamily = showFamily,
        wallpaperColors = wallpaperColors,
        batteryUnrestricted = batteryUnrestricted,
        onBatteryOptimizationClick = { openBatteryOptimizationSettings(context, batteryUnrestricted) },
        onWallpaperColors = viewModel::setWallpaperColors,
        onBack = onBack,
        onServersClick = onServersClick,
        onFrameClick = onFrameClick,
        onFamilyClick = onFamilyClick,
        onTrashClick = onTrashClick,
        onCleanupClick = onCleanupClick,
        onExperimentalClick = onExperimentalClick,
        onTimelineClick = onTimelineClick,
        onEnable = onEnable,
        onWifiOnly = viewModel::setWifiOnly,
        onChargingOnly = viewModel::setChargingOnly,
        onBackUpNow = viewModel::backUpNow,
        onStopBackup = viewModel::stopBackup,
        onHomeUrl = viewModel::setHomeUrl,
        onLogout = viewModel::logout,
        onFoldersClick = {
            viewModel.loadFolders()
            showFoldersDialog = true
        },
        eventReminders = if (picfortServer.isNotEmpty()) {
            { EventReminderSettings() }
        } else {
            null
        },
        location = if (picfortServer.isNotEmpty()) {
            { LocationSharingSettings() }
        } else {
            null
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsContent(
    backup: BackupSettingsUi,
    status: BackupStatus,
    /** What the running backup uploads now and next; empty when idle. */
    queue: BackupQueueState = BackupQueueState(),
    /** Picfort server address, "" when not set. */
    picfortServer: String = "",
    showFamily: Boolean = false,
    /** "Colors from wallpaper" switch state; null hides it (Android < 12). */
    wallpaperColors: Boolean? = null,
    batteryUnrestricted: Boolean = true,
    onBatteryOptimizationClick: () -> Unit = {},
    onWallpaperColors: (Boolean) -> Unit = {},
    onBack: () -> Unit = {},
    onServersClick: () -> Unit = {},
    onFrameClick: () -> Unit = {},
    onFamilyClick: () -> Unit = {},
    onTrashClick: (() -> Unit)? = null,
    onCleanupClick: (() -> Unit)? = null,
    onExperimentalClick: () -> Unit = {},
    onTimelineClick: (() -> Unit)? = null,
    onEnable: (Boolean) -> Unit = {},
    onWifiOnly: (Boolean) -> Unit = {},
    onChargingOnly: (Boolean) -> Unit = {},
    onBackUpNow: () -> Unit = {},
    onStopBackup: () -> Unit = {},
    onHomeUrl: (String) -> Unit = {},
    onLogout: () -> Unit = {},
    onFoldersClick: () -> Unit = {},
    /** The "Event reminders" section from `:feature:events` (T-039); null hides it (no Picfort server). */
    eventReminders: (@Composable () -> Unit)? = null,
    /** The "Location" section from `:feature:map` (T-151); null hides it (no Picfort server). */
    location: (@Composable () -> Unit)? = null,
    /** Fixed "now" for screenshot tests. */
    now: Long = System.currentTimeMillis(),
    relativeTimeSpan: (lastRunAt: Long, now: Long) -> CharSequence =
        { lastRunAt, currentNow ->
            DateUtils.getRelativeTimeSpanString(lastRunAt, currentNow, DateUtils.MINUTE_IN_MILLIS)
        },
) {
    var confirmLogout by remember { mutableStateOf(false) }
    var editHome by remember { mutableStateOf(false) }
    if (editHome) {
        HomeAddressDialog(
            current = backup.homeUrl,
            onSave = {
                onHomeUrl(it)
                editHome = false
            },
            onDismiss = { editHome = false },
        )
    }
    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text("Log out?") },
            text = { Text("Backup stops until you log in again.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmLogout = false
                    onLogout()
                }) { Text("Log out") }
            },
            dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text("Cancel") } },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState()),
        ) {
            SettingsQuickActionsRow(
                onTrashClick = onTrashClick,
                onCleanupClick = onCleanupClick,
                onFamilyClick = if (showFamily) onFamilyClick else null,
            )
            SectionTitle("Backup")
            SwitchRow("Back up this phone", "Photos and videos are uploaded to Immich", backup.enabled, onEnable)
            SwitchRow("Only on Wi-Fi", null, backup.wifiOnly, onWifiOnly)
            SwitchRow("Only while charging", null, backup.chargingOnly, onChargingOnly)
            val folderLabel = if (backup.selectedBucketCount ==
                0
            ) {
                "All folders"
            } else {
                "${backup.selectedBucketCount} folder(s) selected"
            }
            ListItem(
                modifier = Modifier.clickable(onClick = onFoldersClick),
                headlineContent = { Text("Folders to back up") },
                supportingContent = { Text(folderLabel) },
            )
            ListItem(
                modifier = Modifier.clickable { editHome = true },
                headlineContent = { Text("Home network address") },
                supportingContent = {
                    Text(
                        backup.homeUrl.ifBlank { "Not set: large videos may not get through the public address" },
                    )
                },
            )

            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                when (val s = status) {
                    is BackupStatus.Running -> {
                        val done = backupDone(s, queue)
                        Text(
                            if (s.total > 0) "Backing up… $done of ${s.total}" else "Preparing backup…",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (s.total > 0) {
                            LinearProgressIndicator(
                                progress = { done.toFloat() / s.total },
                                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            )
                        } else {
                            LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
                        }
                    }

                    is BackupStatus.Waiting -> Text(s.reason, style = MaterialTheme.typography.bodyMedium)

                    BackupStatus.Idle -> Text(
                        "${backup.backedUp} of ${backup.onPhone} phone items are in Immich",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                if (backup.waitingForHome > 0) {
                    Text(
                        "${backup.waitingForHome} over 100 MB wait for the home network",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                backup.lastResult?.let {
                    val ago = relativeTimeSpan(backup.lastRunAt, now)
                    Text("Last backup $ago: $it", style = MaterialTheme.typography.bodySmall)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    Button(
                        onClick = onBackUpNow,
                        enabled = status !is BackupStatus.Running && backup.hasMediaAccess,
                    ) { Text("Back up now") }
                    if (status !is BackupStatus.Idle) OutlinedButton(onClick = onStopBackup) { Text("Stop") }
                }
            }
            BackupQueueRow(queue, Modifier.padding(bottom = 8.dp))

            if (onTimelineClick != null) {
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                SectionTitle("Timeline")
                ListItem(
                    modifier = Modifier.clickable(onClick = onTimelineClick),
                    headlineContent = { Text("Timeline & tags") },
                    supportingContent = { Text("Hide screenshots & documents, manage Immich search tags") },
                )
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionTitle("Servers")
            ListItem(
                modifier = Modifier.clickable(onClick = onServersClick),
                headlineContent = { Text("Servers") },
                supportingContent = {
                    Text(
                        if (picfortServer.isEmpty()) {
                            "Immich · Picfort server not set: Family Wall, shopping, events, school and frame"
                        } else {
                            "Immich, Picfort and school servers · invite to the family"
                        },
                    )
                },
            )

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionTitle("Picture frame")
            ListItem(
                modifier = Modifier.clickable(onClick = onFrameClick),
                headlineContent = { Text("Frame settings") },
                supportingContent = { Text("Slideshow, quiet hours and browser frame") },
            )

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionTitle("Notifications")
            ListItem(
                modifier = Modifier.clickable(onClick = onBatteryOptimizationClick),
                headlineContent = { Text("Background notifications") },
                supportingContent = {
                    Text(
                        if (batteryUnrestricted) {
                            "Unrestricted — notifications can arrive while the app is closed"
                        } else {
                            "Battery optimization may delay notifications until you open Picfort · Tap to allow"
                        },
                    )
                },
            )

            if (eventReminders != null) {
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                SectionTitle("Event reminders")
                eventReminders()
            }

            if (location != null) {
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                SectionTitle("Location")
                location()
            }

            if (wallpaperColors != null) {
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                SectionTitle("Appearance")
                SwitchRow(
                    "Colors from wallpaper",
                    "Use your phone's wallpaper colors instead of Picfort's",
                    wallpaperColors,
                    onWallpaperColors,
                )
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionTitle("Experimental")
            ListItem(
                modifier = Modifier.clickable(onClick = onExperimentalClick),
                headlineContent = { Text("Experimental features") },
                supportingContent = { Text("Check Gemini Nano and AppFunctions availability on this phone") },
            )

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionTitle("Account")
            ListItem(
                modifier = Modifier.clickable { confirmLogout = true },
                headlineContent = { Text("Log out", color = MaterialTheme.colorScheme.error) },
            )
        }
    }
}

@Composable
private fun SettingsQuickActionsRow(
    onTrashClick: (() -> Unit)?,
    onCleanupClick: (() -> Unit)?,
    onFamilyClick: (() -> Unit)?,
) {
    if (onTrashClick == null && onCleanupClick == null && onFamilyClick == null) return
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (onTrashClick != null) {
            SettingsQuickActionTile(
                icon = Icons.Default.Delete,
                label = "Trash",
                onClick = onTrashClick,
                modifier = Modifier.weight(1f),
            )
        }
        if (onCleanupClick != null) {
            SettingsQuickActionTile(
                icon = ImageVector.vectorResource(R.drawable.ic_cleaning_services),
                label = "Clean up",
                onClick = onCleanupClick,
                modifier = Modifier.weight(1f),
            )
        }
        if (onFamilyClick != null) {
            SettingsQuickActionTile(
                icon = ImageVector.vectorResource(R.drawable.ic_family),
                label = "Family",
                onClick = onFamilyClick,
                modifier = Modifier.weight(1f),
            )
        }
    }
    HorizontalDivider(Modifier.padding(bottom = 4.dp))
}

@Composable
private fun SettingsQuickActionTile(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = modifier,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 14.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp),
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun SwitchRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        modifier = Modifier.clickable { onChange(!checked) },
        headlineContent = { Text(title) },
        supportingContent = subtitle?.let { { Text(it) } },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange) },
    )
}

/**
 * Files done: the worker reports once per batch of 50, the queue after every file (T-063), so
 * whichever is further on.
 */
fun backupDone(status: BackupStatus.Running, queue: BackupQueueState): Int =
    if (queue.pending.isEmpty()) status.done else maxOf(status.done, status.total - queue.pending.size)

@Composable
private fun BackupFolderDialog(state: FoldersState?, onToggle: (String) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Folders to back up") },
        text = {
            when (state) {
                null, FoldersState.Loading -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        CircularProgressIndicator()
                    }
                }

                is FoldersState.Loaded -> {
                    if (state.buckets.isEmpty()) {
                        Text("No media folders found on this phone.")
                    } else {
                        LazyColumn {
                            items(state.buckets, key = { it.id }) { bucket ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onToggle(bucket.id) },
                                ) {
                                    Checkbox(
                                        checked = bucket.selected,
                                        onCheckedChange = { onToggle(bucket.id) },
                                    )
                                    Column(Modifier.weight(1f)) {
                                        Text(bucket.name, style = MaterialTheme.typography.bodyMedium)
                                        Text(
                                            "${bucket.mediaCount} items",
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
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

@SuppressLint("BatteryLife")
private fun openBatteryOptimizationSettings(context: Context, alreadyUnrestricted: Boolean) {
    val pkg = Uri.parse("package:${context.packageName}")
    val intents = if (alreadyUnrestricted) {
        listOf(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg),
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
        )
    } else {
        listOf(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg),
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg),
        )
    }
    for (intent in intents) {
        if (runCatching { context.startActivity(intent) }.isSuccess) return
    }
}
