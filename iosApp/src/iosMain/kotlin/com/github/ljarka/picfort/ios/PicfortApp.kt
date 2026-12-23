package com.github.ljarka.picfort.ios

import androidx.compose.foundation.ComposeFoundationFlags
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.ComposeUIViewController
import androidx.lifecycle.viewModelScope
import com.github.ljarka.picfort.core.model.FamilyMember
import com.github.ljarka.picfort.core.model.FamilyMemberProvider
import com.github.ljarka.picfort.core.server.KtorPicfortServer
import com.github.ljarka.picfort.core.server.serverHttpClient
import com.github.ljarka.picfort.core.ui.theme.PicfortTheme
import com.github.ljarka.picfort.ui.school.SchoolScreen
import com.github.ljarka.picfort.ui.school.schoolViewModel
import io.ktor.client.HttpClient
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import platform.UIKit.UIViewController

/** What Swift shows. */
fun picfortViewController(): UIViewController {
    flingSheetsClosed()
    return ComposeUIViewController { PicfortTheme { PicfortApp() } }
}

/**
 * In Compose 1.13.0 a quick swipe down doesn't close a sheet on iOS: it springs back. The speed is measured
 * inside the sheet, which moves with the finger. The older way of measuring adds the sheet's own movement.
 * Compose 1.14.0-alpha01 measures it on the screen: delete this with the update to 1.14.
 */
@OptIn(ExperimentalFoundationApi::class)
private fun flingSheetsClosed() {
    ComposeFoundationFlags.isDraggableVelocityTrackerFixEnabled = false
    ComposeFoundationFlags.isDragNodeOffsetDoubleCountingFixEnabled = false
}

/** The connect form until someone signs in, then School: the pilot's only tab (T-158). */
@Composable
private fun PicfortApp() {
    val http = remember { serverHttpClient() }
    var connection by remember { mutableStateOf(Connection.load()) }
    when (val current = connection) {
        null -> ConnectScreen(remember { Connector(http) }, onConnected = { connection = it })

        else -> School(
            connection = current,
            http = http,
            onSignOut = {
                Connection.clear()
                connection = null
            },
        )
    }
}

private enum class Info { Account, AddChildren }

@Composable
private fun School(connection: Connection, http: HttpClient, onSignOut: () -> Unit) {
    val viewModel = remember(connection) {
        val server = KtorPicfortServer(http) { connection.access() }
        schoolViewModel(server, connection.picfort, connection.userId, NoFamilyYet(connection.userId))
    }
    DisposableEffect(viewModel) { onDispose { viewModel.viewModelScope.cancel() } }
    var info by remember { mutableStateOf<Info?>(null) }
    SchoolScreen(viewModel, onSettingsClick = { info = Info.Account }, onOpenFamily = { info = Info.AddChildren })
    when (info) {
        Info.Account -> InfoDialog(
            title = "Signed in as ${connection.email}",
            text = "Immich: ${connection.immich}\nPicfort: ${connection.picfort}",
            onClose = { info = null },
            action = { TextButton(onClick = onSignOut) { Text("Sign out") } },
        )

        Info.AddChildren -> InfoDialog(
            title = "Add children on Android",
            text = "In Picfort on Android, open Family settings, tap the child and switch on \"Goes to school\".",
            onClose = { info = null },
        )

        null -> Unit
    }
}

@Composable
private fun InfoDialog(title: String, text: String, onClose: () -> Unit, action: @Composable () -> Unit = {}) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
        dismissButton = action,
    )
}

/** Family isn't on iOS yet: children show the name and color the timetable has, without photos. */
private class NoFamilyYet(override val myId: String) : FamilyMemberProvider {
    override val members: Flow<List<FamilyMember>> = flowOf(emptyList())
    override suspend fun refresh(): Any? = null
}
