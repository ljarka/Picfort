package com.github.ljarka.picfort.ui.settings.servers

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.ljarka.picfort.R
import com.github.ljarka.picfort.core.network.normalizeFrameUrl
import com.github.ljarka.picfort.ui.frame.ConnectionTest
import com.github.ljarka.picfort.ui.frame.PicfortServerForm
import com.github.ljarka.picfort.ui.join.scanJoinQr
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.delay

/** Settings → Servers (T-148): every server this phone uses, and the family invite QR code. */
@Composable
fun ServersScreen(onBack: () -> Unit, onPicfortServerChanged: () -> Unit = {}) {
    val viewModel: ServersViewModel = hiltViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_START) { viewModel.reload() }
    // Leaving the screen withdraws the invite: a QR nobody looks at shouldn't stay valid.
    DisposableEffect(Unit) { onDispose { viewModel.closeInvite() } }
    val context = LocalContext.current
    ServersContent(
        state = state,
        onBack = onBack,
        onPicfortAddress = viewModel::onPicfortAddress,
        onPicfortApiKey = viewModel::onPicfortApiKey,
        onTestPicfort = viewModel::testPicfort,
        onSavePicfort = {
            viewModel.savePicfort()
            onPicfortServerChanged()
        },
        onInvite = viewModel::createInvite,
        onCloseInvite = viewModel::closeInvite,
        onScanQr = { scanJoinQr(context, viewModel::onScanned, viewModel::onScanFailed) },
        onToggleScannedServer = viewModel::toggleScannedServer,
        onApplyScanned = { viewModel.applyScanned(onPicfortServerChanged) },
        onCancelScanned = viewModel::cancelScanned,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServersContent(
    state: ServersUi,
    onBack: () -> Unit = {},
    onPicfortAddress: (String) -> Unit = {},
    onPicfortApiKey: (String) -> Unit = {},
    onTestPicfort: () -> Unit = {},
    onSavePicfort: () -> Unit = {},
    onInvite: () -> Unit = {},
    onCloseInvite: () -> Unit = {},
    onScanQr: () -> Unit = {},
    onToggleScannedServer: (String) -> Unit = {},
    onApplyScanned: () -> Unit = {},
    onCancelScanned: () -> Unit = {},
    /** Fixed "now" for screenshot tests; null ticks every second. */
    now: Long? = null,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Servers") },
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
            InviteSection(
                state = state,
                onInvite = onInvite,
                onClose = onCloseInvite,
                onScanQr = onScanQr,
                onToggleScannedServer = onToggleScannedServer,
                onApplyScanned = onApplyScanned,
                onCancelScanned = onCancelScanned,
                fixedNow = now,
            )

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionTitle("Immich")
            ListItem(
                headlineContent = { Text("Address") },
                supportingContent = { Text(state.immichAddress.ifEmpty { "Not set" }) },
            )
            if (state.immichAccount.isNotEmpty()) {
                ListItem(headlineContent = { Text("Signed in as") }, supportingContent = { Text(state.immichAccount) })
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionTitle("Picfort server")
            PicfortServerForm(
                address = state.picfortAddress,
                onAddressChange = onPicfortAddress,
                apiKey = state.picfortApiKey,
                onApiKeyChange = onPicfortApiKey,
                test = state.picfortTest,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            val valid = normalizeFrameUrl(state.picfortAddress) != null
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            ) {
                TextButton(enabled = valid && state.picfortTest != ConnectionTest.Running, onClick = onTestPicfort) {
                    Text("Test")
                }
                Button(enabled = valid && state.picfortChanged, onClick = onSavePicfort) { Text("Save") }
            }

            state.others.forEach { other ->
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                SectionTitle(other.label)
                ListItem(
                    headlineContent = { Text("Address") },
                    supportingContent = {
                        Text(other.address?.removeSuffix("/") ?: "Not connected: set it up in ${other.label}")
                    },
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InviteSection(
    state: ServersUi,
    onInvite: () -> Unit,
    onClose: () -> Unit,
    onScanQr: () -> Unit,
    onToggleScannedServer: (String) -> Unit,
    onApplyScanned: () -> Unit,
    onCancelScanned: () -> Unit,
    fixedNow: Long?,
) {
    SectionTitle("Invite to the family")
    val scanned = state.scanned
    if (scanned != null) {
        ScannedInviteCard(
            scanned = scanned,
            busy = state.scanBusy,
            error = state.scanError,
            onToggleServer = onToggleScannedServer,
            onApply = onApplyScanned,
            onCancel = onCancelScanned,
        )
        return
    }
    val invite = state.invite
    if (invite == null) {
        Text(
            "Show a QR code to set up Picfort on a family member's phone, or scan theirs to pull in " +
                "the family's servers here.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        val canInvite = state.picfortSaved.isNotEmpty() && !state.inviteBusy && !state.scanBusy
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            OutlinedButton(onClick = onInvite, enabled = canInvite) {
                if (state.inviteBusy) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Icon(painterResource(R.drawable.ic_qr_code_scanner), contentDescription = null)
                }
                Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                Text("Show QR code")
            }
            OutlinedButton(onClick = onScanQr, enabled = !state.scanBusy && !state.inviteBusy) {
                if (state.scanBusy) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Icon(painterResource(R.drawable.ic_qr_code_scanner), contentDescription = null)
                }
                Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                Text("Scan QR code")
            }
        }
        val error = state.scanError ?: state.inviteError
        val note = error
            ?: "Showing a QR needs the Picfort server saved below; you can scan one right away."
                .takeIf { state.picfortSaved.isEmpty() }
        if (note != null) {
            Text(
                note,
                style = MaterialTheme.typography.bodySmall,
                color = if (error != null) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
        return
    }
    var now by remember { mutableLongStateOf(fixedNow ?: System.currentTimeMillis()) }
    if (fixedNow == null) {
        LaunchedEffect(invite) {
            while (true) {
                now = System.currentTimeMillis()
                if (now >= invite.expiresAt) break
                delay(1_000)
            }
        }
    }
    InviteQrCard(invite, now, onInvite, onClose)
}

@Composable
private fun ScannedInviteCard(
    scanned: ScannedInvite,
    busy: Boolean,
    error: String?,
    onToggleServer: (String) -> Unit,
    onApply: () -> Unit,
    onCancel: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.size(12.dp))
                Text(
                    "Apply family servers",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.height(12.dp))
            ScannedInviteRow("Picfort server", scanned.picfortServer)
            if (scanned.immichHomeUrl.isNotBlank()) {
                ScannedInviteRow("Home network address", scanned.immichHomeUrl)
            }
            if (scanned.immichMismatch != null) {
                Text(
                    "This QR is for a different Immich server (${scanned.immichMismatch}). " +
                        "Your Immich login won't change.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            scanned.servers.forEach { server ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !busy, role = Role.Checkbox) { onToggleServer(server.id) }
                        .padding(top = 6.dp),
                ) {
                    Checkbox(checked = server.selected, onCheckedChange = null, enabled = !busy)
                    Spacer(Modifier.size(8.dp))
                    Column {
                        Text(server.label, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            server.url.removeSuffix("/"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (error != null) {
                Text(
                    error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            ) {
                TextButton(onClick = onCancel, enabled = !busy) { Text("Cancel") }
                Button(onClick = onApply, enabled = !busy) {
                    if (busy) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                    }
                    Text("Apply")
                }
            }
        }
    }
}

@Composable
private fun ScannedInviteRow(label: String, value: String) {
    Column(Modifier.padding(vertical = 2.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun InviteQrCard(invite: InviteQr, now: Long, onNew: () -> Unit, onClose: () -> Unit) {
    val left = ((invite.expiresAt - now) / 1000).coerceAtLeast(0)
    val qr = remember(invite.link) { qrImage(invite.link) }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "Scan with the new phone",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "In Picfort: \"Scan QR code to join the family\", or with the camera app.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            // Always black on white, also in dark mode: scanners need the contrast.
            Box(
                Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White)
                    .padding(12.dp),
            ) {
                if (left > 0) {
                    Image(
                        qr,
                        contentDescription = "Family invite QR code",
                        filterQuality = FilterQuality.None,
                        modifier = Modifier.size(232.dp),
                    )
                } else {
                    Box(Modifier.size(232.dp), contentAlignment = Alignment.Center) {
                        Text("Expired", color = Color.Black, style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                if (left > 0) {
                    "Works once, for ${left / 60}:${(left % 60).toString().padStart(2, '0')}. " +
                        "Anyone with this code can join: show it only in person."
                } else {
                    "This code has expired."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                TextButton(onClick = onNew) { Text("New code") }
                Button(onClick = onClose) { Text("Done") }
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
    )
}

/** [text] as a black-on-white QR code, one pixel per module (scaled up without smoothing). */
internal fun qrImage(text: String): ImageBitmap {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 0))
    val pixels = IntArray(matrix.width * matrix.height) { i ->
        if (matrix[i % matrix.width, i / matrix.width]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
    }
    return Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888).asImageBitmap()
}
