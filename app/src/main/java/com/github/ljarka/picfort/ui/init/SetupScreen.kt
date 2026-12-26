package com.github.ljarka.picfort.ui.init

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.ljarka.picfort.core.model.JoinableServer
import com.github.ljarka.picfort.core.ui.R as CoreUiR
import com.github.ljarka.picfort.ui.join.PendingJoinLink
import com.github.ljarka.picfort.ui.join.scanJoinQr
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/** [SetupViewModel] with what Hilt gives it on Android. */
@HiltViewModel
class SetupHiltViewModel @Inject constructor(
    system: AndroidSetup,
    pendingJoinLink: PendingJoinLink,
    joinableServers: Set<@JvmSuppressWildcards JoinableServer>,
) : SetupViewModel(system, pendingJoinLink, joinableServers)

/** The first screen (T-058): Immich and the Picfort server on one page; done → [onDone]. */
@Composable
fun SetupScreen(onDone: () -> Unit) {
    val viewModel: SetupHiltViewModel = hiltViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.step) { if (state.step == SetupStep.Done) onDone() }
    // Only while on top (RESUMED): a join link can open a second activity over this one.
    val pendingLink by viewModel.pendingLink.collectAsStateWithLifecycle(minActiveState = Lifecycle.State.RESUMED)
    LaunchedEffect(pendingLink) { if (pendingLink != null) viewModel.takePendingLink() }
    val context = LocalContext.current
    SetupPage(
        state = state,
        viewModel = viewModel,
        logo = painterResource(CoreUiR.drawable.icon),
        addresses = TypedAddresses,
        // Google code scanner (ADR 0026): its own camera screen, no camera permission here.
        onScanQr = { scanJoinQr(context, viewModel::onScanned, viewModel::onScanFailed) },
    )
}
