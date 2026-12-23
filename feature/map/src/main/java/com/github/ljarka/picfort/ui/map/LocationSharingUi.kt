package com.github.ljarka.picfort.ui.map

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.core.app.ActivityCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.ljarka.picfort.core.model.NotificationPollTrigger
import com.github.ljarka.picfort.core.network.AppScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

@HiltViewModel
class LocationSharingViewModel @Inject constructor(
    private val reporter: LocationReporter,
    private val pollTrigger: NotificationPollTrigger,
    // Not viewModelScope: turning sharing off must reach the server even when Settings closes.
    @AppScope private val appScope: CoroutineScope,
) : ViewModel() {
    private val _sharing = MutableStateFlow(reporter.isSharing)
    val sharing: StateFlow<Boolean> = _sharing.asStateFlow()

    fun setSharing(on: Boolean) {
        reporter.setSharing(on)
        _sharing.value = on
        apply()
    }

    /** After a change of the switch or of Android's permission: re-plan the job and send or delete now. */
    fun apply() {
        pollTrigger.refresh()
        appScope.launch { reporter.report() }
    }
}

/** Settings section (T-151): share my position with the family, and what Android still blocks. */
@Composable
fun LocationSharingSettings() {
    val viewModel: LocationSharingViewModel = hiltViewModel()
    val sharing by viewModel.sharing.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var access by remember { mutableStateOf(locationAccess(context)) }
    // The permission may change in the system settings.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        val now = locationAccess(context)
        if (now != access) {
            access = now
            viewModel.apply()
        }
    }
    val askForAccess = rememberLocationAccessRequest {
        access = it
        viewModel.apply()
    }
    LocationSharingSettingsContent(
        sharing = sharing,
        access = access,
        onSharing = {
            viewModel.setSharing(it)
            if (it && access != LocationAccess.Always) askForAccess()
        },
        onFixAccess = askForAccess,
    )
}

/**
 * Asks in Android's two steps: while using the app, then (after a short explanation) all the time.
 * When Android no longer shows its question, opens Picfort's page in the system settings.
 */
@Composable
internal fun rememberLocationAccessRequest(onChange: (LocationAccess) -> Unit): () -> Unit {
    val context = LocalContext.current
    val activity = LocalActivity.current
    var explain by remember { mutableStateOf(false) }

    val always = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        onChange(locationAccess(context))
        if (!granted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            activity.neverAsksAgain(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        ) {
            context.openAppSettings()
        }
    }
    val whileInUse = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val access = locationAccess(context)
        onChange(access)
        when (access) {
            LocationAccess.Always -> Unit

            LocationAccess.WhileInUse -> explain = true

            LocationAccess.None ->
                if (activity.neverAsksAgain(Manifest.permission.ACCESS_COARSE_LOCATION)) context.openAppSettings()
        }
    }
    if (explain) {
        BackgroundLocationDialog(
            onContinue = {
                explain = false
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    always.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                }
            },
            onDismiss = { explain = false },
        )
    }
    return {
        if (locationAccess(context) == LocationAccess.None) {
            whileInUse.launch(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
            )
        } else {
            explain = true
        }
    }
}

/**
 * Runs [onAllowed] at once, or after Android's question about the position while Picfort is open: enough
 * for "My location". When Android no longer asks, opens Picfort's page in the system settings.
 */
@Composable
internal fun rememberWhileInUseRequest(onAllowed: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (locationAccess(context) != LocationAccess.None) {
            onAllowed()
        } else if (activity.neverAsksAgain(Manifest.permission.ACCESS_COARSE_LOCATION)) {
            context.openAppSettings()
        }
    }
    return {
        if (locationAccess(context) == LocationAccess.None) {
            ask.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        } else {
            onAllowed()
        }
    }
}

private fun Context.openAppSettings() = startActivity(
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
)

private fun Activity?.neverAsksAgain(permission: String): Boolean =
    this != null && !ActivityCompat.shouldShowRequestPermissionRationale(this, permission)

@Composable
internal fun BackgroundLocationDialog(onContinue: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Share when Picfort is closed?") },
        text = {
            Text(
                "Choose “Allow all the time” in the next step. Picfort then sends your position to your " +
                    "family's own server about every 15 minutes. Only the last one is kept.",
            )
        },
        confirmButton = { TextButton(onClick = onContinue) { Text("Continue") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Not now") } },
    )
}

@Composable
internal fun LocationSharingSettingsContent(
    sharing: Boolean,
    access: LocationAccess,
    onSharing: (Boolean) -> Unit = {},
    onFixAccess: () -> Unit = {},
) {
    Column {
        ListItem(
            modifier = Modifier.toggleable(sharing, role = Role.Switch, onValueChange = onSharing),
            headlineContent = { Text("Share my location") },
            supportingContent = {
                Text(
                    when {
                        !sharing -> "Off. Your position is removed from the family map"

                        access == LocationAccess.Always ->
                            "Your family sees where you are, updated about every 15 minutes"

                        else -> "Your family sees where you are on the family map"
                    },
                )
            },
            trailingContent = { Switch(checked = sharing, onCheckedChange = null) },
        )
        if (sharing && access != LocationAccess.Always) {
            val missing = access == LocationAccess.None
            ListItem(
                modifier = Modifier.clickable(onClick = onFixAccess),
                headlineContent = {
                    Text(
                        if (missing) "No permission" else "Only while Picfort is open",
                        color = MaterialTheme.colorScheme.error,
                    )
                },
                supportingContent = {
                    Text(
                        if (missing) {
                            "Nothing is shared yet. Tap to allow location"
                        } else {
                            "Tap and choose “Allow all the time” to share when Picfort is closed"
                        },
                    )
                },
            )
        }
    }
}
