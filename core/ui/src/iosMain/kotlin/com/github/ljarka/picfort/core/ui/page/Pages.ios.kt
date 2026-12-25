package com.github.ljarka.picfort.core.ui.page

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.backhandler.BackHandler
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.cancel

/** A view model that lives as long as its page. */
@Composable
fun <T : ViewModel> pageViewModel(key: Any?, create: () -> T): T {
    val viewModel = remember(key) { create() }
    DisposableEffect(viewModel) { onDispose { viewModel.viewModelScope.cancel() } }
    return viewModel
}

/** Runs [block] each time the page or the app comes back to the screen. */
@Composable
fun WhileVisible(key: Any, block: suspend () -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(key, lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { block() } }
}

/** The swipe from the edge. Its replacement, `NavigationEventHandler`, does nothing more for us. */
@Suppress("DEPRECATION")
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SwipeBack(onBack: () -> Unit) = BackHandler(onBack = onBack)
