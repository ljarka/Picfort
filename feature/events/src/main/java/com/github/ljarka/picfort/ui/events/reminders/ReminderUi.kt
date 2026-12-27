package com.github.ljarka.picfort.ui.events.reminders

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/** Asks for the notification permission (Android 13+) when it's missing; [onResult] gets the answer. */
@Composable
fun rememberNotificationPermissionRequest(onResult: (Boolean) -> Unit = {}): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission(), onResult)
    return remember(launcher) {
        {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !canPostNotifications(context)) {
                launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}

/** The Events tab asks once, so the default reminders can show without visiting Settings. */
@Composable
fun AskForNotificationsOnce() {
    val viewModel: ReminderSettingsViewModel = hiltViewModel()
    val ask = rememberNotificationPermissionRequest()
    LaunchedEffect(Unit) {
        if (!viewModel.store.askedPermission) {
            viewModel.store.askedPermission = true
            ask()
        }
    }
}

@HiltViewModel
class ReminderSettingsViewModel @Inject constructor(
    val store: ReminderStore,
    private val scheduler: ReminderScheduler,
) : ViewModel() {
    val defaults = store.defaults

    fun setDefault(kind: ReminderKind, preset: ReminderPreset?) = store.setDefault(kind, preset)

    fun exactAllowed() = scheduler.exactAllowed()
}

/** Settings section (T-039): the phone's default reminder per kind, and what keeps them from showing. */
@Composable
fun EventReminderSettings() {
    val viewModel: ReminderSettingsViewModel = hiltViewModel()
    val defaults by viewModel.defaults.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Re-read the permissions when coming back from the system settings.
    var resumed by remember { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            resumed++
        }
    }
    val notificationsOn = remember(resumed) { canPostNotifications(context) }
    val exactOn = remember(resumed) { viewModel.exactAllowed() }
    val askNotifications = rememberNotificationPermissionRequest { granted ->
        if (!granted) {
            // Denied for good: only the system settings can turn it on.
            context.startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
            )
        }
        resumed++
    }
    EventReminderSettingsContent(
        defaults = defaults,
        notificationsOn = notificationsOn,
        exactOn = exactOn,
        onDefault = viewModel::setDefault,
        onAllowNotifications = askNotifications,
        onAllowExact = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.startActivity(
                    Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}")),
                )
            }
        },
    )
}
