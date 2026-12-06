package com.github.ljarka.picfort.ui.image

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import coil3.compose.AsyncImage
import coil3.compose.SubcomposeAsyncImage
import com.github.ljarka.picfort.core.database.AssetType
import com.github.ljarka.picfort.core.ui.R as CoreUiR
import com.github.ljarka.picfort.ui.timeline.AssetIndex
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalSharedTransitionApi::class, ExperimentalMaterial3Api::class)
@Composable
fun ImageDetailsScreen(
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onDismissRequest: () -> Unit,
    assetId: String,
    assetType: AssetType,
    imageIndex: Int,
    frameSettingsDialog: @Composable (onDismiss: () -> Unit) -> Unit = {},
    /** A tag in Details tapped (T-100): `:app` opens Search filtered by it. */
    onTagClick: ((tagId: String, label: String) -> Unit)? = null,
) {
    var coroutineScope = rememberCoroutineScope()
    var offset by remember { mutableStateOf(Offset.Zero) }
    var scale by remember { mutableFloatStateOf(1f) }
    var imageSize by remember { mutableStateOf(IntSize.Zero) }
    fun dismiss() = coroutineScope.launch {
        if (!sharedTransitionScope.isTransitionActive) {
            if (scale > 1f) {
                scale = 1f
                offset = Offset.Zero
                delay(200)
            }
            onDismissRequest()
        }
    }
    BackHandler(enabled = true) { dismiss() }
    val viewModel = hiltViewModel<ImageDetailsViewModel>()
    val revision by viewModel.revision.collectAsState()
    val pagerState = rememberPagerState(
        pageCount = {
            revision // a trashed photo left the list
            viewModel.getNumberOfPages()
        },
        initialPage = imageIndex,
    )
    // The asset on screen now, not the one the viewer was opened with.
    val currentPage = pagerState.currentPage
    val currentAsset by remember(currentPage, revision) { viewModel.getAssetIndex(currentPage) }
        .collectAsState(
            initial = AssetIndex(imageIndex, assetId, assetType).takeIf { currentPage == imageIndex && revision == 0 },
        )
    val isSending by viewModel.isSendingToFrame.collectAsState()
    val isTrashing by viewModel.isTrashing.collectAsState()
    val isUpdatingLock by viewModel.isUpdatingLock.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    var showFrameSettings by remember { mutableStateOf(false) }
    var confirmTrash by remember { mutableStateOf<AssetIndex?>(null) }
    var pinPrompt by remember { mutableStateOf<FrameEvent.RequestPin?>(null) }
    val localTrashLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result -> viewModel.onLocalTrashResult(result.resultCode == Activity.RESULT_OK) }

    // The last photo of an album or Clean up list went to the trash: nothing left to show.
    LaunchedEffect(revision) {
        if (revision > 0 && viewModel.getNumberOfPages() == 0) onDismissRequest()
    }

    LaunchedEffect(viewModel) {
        viewModel.frameEvents.collect { event ->
            when (event) {
                FrameEvent.OpenSettings -> showFrameSettings = true

                is FrameEvent.ConfirmLocalTrash ->
                    localTrashLauncher.launch(IntentSenderRequest.Builder(event.request).build())

                is FrameEvent.RequestPin -> pinPrompt = event

                is FrameEvent.Message -> {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    snackbarHostState.showSnackbar(event.text)
                }
            }
        }
    }

    if (showFrameSettings) {
        frameSettingsDialog { showFrameSettings = false }
    }

    confirmTrash?.let { asset ->
        AlertDialog(
            onDismissRequest = { confirmTrash = null },
            title = { Text(if (asset.isVideo) "Move video to trash?" else "Move photo to trash?") },
            text = { Text("It stays in Immich's trash until you empty it, so you can still restore it.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmTrash = null
                    viewModel.trash(asset)
                }) { Text("Move to trash") }
            },
            dismissButton = { TextButton(onClick = { confirmTrash = null }) { Text("Cancel") } },
        )
    }

    pinPrompt?.let { req ->
        var pin by remember(req.asset.assetId, req.setupRequired) { mutableStateOf("") }
        var confirm by remember(req.asset.assetId, req.setupRequired) { mutableStateOf("") }
        val pinMismatch = req.setupRequired && confirm.isNotEmpty() && pin != confirm
        AlertDialog(
            onDismissRequest = { pinPrompt = null },
            title = { Text(if (req.setupRequired) "Set up Locked Folder PIN" else "Enter Locked Folder PIN") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = pin,
                        onValueChange = { pin = it.filter(Char::isDigit).take(if (req.setupRequired) 6 else 12) },
                        singleLine = true,
                        label = { Text(if (req.setupRequired) "6-digit PIN" else "PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    )
                    if (req.setupRequired) {
                        OutlinedTextField(
                            value = confirm,
                            onValueChange = { confirm = it.filter(Char::isDigit).take(6) },
                            singleLine = true,
                            label = { Text("Confirm PIN") },
                            isError = pinMismatch,
                            supportingText = if (pinMismatch) {
                                { Text("PINs don't match") }
                            } else {
                                null
                            },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        )
                    }
                }
            },
            confirmButton = {
                val ready = if (req.setupRequired) pin.length == 6 && pin == confirm else pin.isNotBlank()
                TextButton(
                    enabled = ready,
                    onClick = {
                        pinPrompt = null
                        viewModel.unlockAndToggleLock(req.asset, pin, setupPin = req.setupRequired)
                    },
                ) { Text(if (req.setupRequired) "Set PIN" else "Unlock") }
            },
            dismissButton = { TextButton(onClick = { pinPrompt = null }) { Text("Cancel") } },
        )
    }

    var showDetails by remember { mutableStateOf(false) }
    if (showDetails) {
        val details by viewModel.details.collectAsState()
        AssetDetailsSheet(
            state = details,
            onDismiss = { showDetails = false },
            onTagClick = onTagClick?.let { open ->
                { tag ->
                    showDetails = false
                    open(tag.id, tag.label)
                }
            },
        )
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                title = {},
                navigationIcon = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = null,
                        modifier = Modifier
                            .padding(horizontal = 8.dp)
                            .size(32.dp)
                            .clickable { dismiss() },
                    )
                },
                actions = {
                    val asset = currentAsset?.takeIf { it.index == currentPage && it.assetId.isNotEmpty() }
                    if (viewModel.canToggleLock(asset)) {
                        IconButton(
                            enabled = asset != null && !isUpdatingLock,
                            onClick = { asset?.let(viewModel::toggleLock) },
                        ) {
                            if (viewModel.isInLockedFolder) {
                                Icon(
                                    ImageVector.vectorResource(CoreUiR.drawable.ic_lock_open),
                                    contentDescription = "Move back to timeline",
                                )
                            } else {
                                Icon(Icons.Filled.Lock, contentDescription = "Move to locked folder")
                            }
                        }
                    }
                    if (viewModel.canTrash(asset)) {
                        IconButton(
                            enabled = asset != null && !isTrashing,
                            onClick = {
                                asset?.let {
                                    // Phone-only photos get the system's own trash dialog instead.
                                    if (it.assetType == AssetType.LOCAL) viewModel.trash(it) else confirmTrash = it
                                }
                            },
                        ) {
                            Icon(Icons.Filled.Delete, contentDescription = "Move to trash")
                        }
                    }
                    var showMenu by remember { mutableStateOf(false) }
                    Box {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "More")
                        }
                        DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                            DropdownMenuItem(
                                text = { Text("Show on frame") },
                                enabled = asset != null && !isSending,
                                leadingIcon = {
                                    if (isSending) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(20.dp),
                                            strokeWidth = 2.dp,
                                        )
                                    } else {
                                        Icon(
                                            ImageVector.vectorResource(CoreUiR.drawable.ic_photo_frame),
                                            contentDescription = null,
                                        )
                                    }
                                },
                                onClick = {
                                    showMenu = false
                                    asset?.let { viewModel.sendToImageFrame(it.assetId, it.assetType) }
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Frame settings") },
                                onClick = {
                                    showMenu = false
                                    showFrameSettings = true
                                },
                            )
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        Box(Modifier.fillMaxSize()) {
            with(sharedTransitionScope) {
                HorizontalPager(
                    state = pagerState,
                    beyondViewportPageCount = 3,
                    userScrollEnabled = scale == 1f && !sharedTransitionScope.isTransitionActive,
                    pageSpacing = 16.dp,
                    modifier = Modifier
                        .pointerInput(imageSize) {
                            detectTransformGestures { centroid: Offset, pan: Offset, zoom: Float, rotation: Float ->
                                if (currentAsset?.isVideo == true) return@detectTransformGestures
                                val offsetX =
                                    calculateOffset(offset.x, pan.x, imageSize.width / 2f, scale)
                                val offsetY =
                                    calculateOffset(offset.y, pan.y, imageSize.height / 2f, scale)
                                offset = Offset(
                                    x = offsetX,
                                    y = offsetY,
                                )
                                scale = max(
                                    ZoomStatus.Zoom1().scale,
                                    minOf(scale * zoom, ZoomStatus.Zoom4().scale),
                                )
                            }
                        },
                ) { page ->

                    val isCurrentPage = page == pagerState.currentPage

                    if (!(scale > 1f && !isCurrentPage)) {
                        Page(
                            modifier = Modifier.padding(innerPadding),
                            isCurrentPage = isCurrentPage,
                            initialAssetId = assetId,
                            initialAssetType = assetType,
                            scale = scale,
                            offset = offset,
                            page = page,
                            dismissRequest = { dismiss() },
                            onScaleChanged = { scale = it },
                            onOffsetChanged = { offset = it },
                            onImageSizeChanged = { imageSize = it },
                            animatedVisibilityScope = animatedVisibilityScope,
                        )
                    }
                }
            }
            val visibleAsset = currentAsset?.takeIf { it.index == currentPage }
            if (scale == 1f && visibleAsset != null) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(innerPadding)
                        .navigationBarsPadding()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (visibleAsset.isPartner) {
                        PartnerBadge()
                    }
                    IconButton(
                        onClick = {
                            viewModel.loadDetails(visibleAsset)
                            showDetails = true
                        },
                        modifier = Modifier
                            .size(40.dp)
                            .background(Color.Black.copy(alpha = 0.35f), CircleShape),
                    ) {
                        Icon(
                            Icons.Filled.Info,
                            contentDescription = "Details",
                            tint = Color.White.copy(alpha = 0.9f),
                        )
                    }
                }
            }
        }
    }
}

/** The timeline's partner icon, bigger: this photo is a partner's, shared with you (T-120). */
@Composable
private fun PartnerBadge(modifier: Modifier = Modifier) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(32.dp)
            .background(Color.Black.copy(alpha = 0.35f), CircleShape),
    ) {
        Icon(
            painter = painterResource(CoreUiR.drawable.ic_status_partner),
            contentDescription = "Partner's photo",
            tint = Color.White.copy(alpha = 0.9f),
            modifier = Modifier.size(20.dp),
        )
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun SharedTransitionScope.Page(
    modifier: Modifier = Modifier,
    isCurrentPage: Boolean,
    initialAssetId: String,
    initialAssetType: AssetType,
    scale: Float,
    offset: Offset,
    page: Int,
    onScaleChanged: (scale: Float) -> Unit,
    onOffsetChanged: (offset: Offset) -> Unit,
    onImageSizeChanged: (size: IntSize) -> Unit,
    dismissRequest: () -> Unit,
    animatedVisibilityScope: AnimatedVisibilityScope,
) {
    val viewModel = hiltViewModel<ImageDetailsViewModel>()
    val revision by viewModel.revision.collectAsState()
    val assetIndex by remember(page, revision) { viewModel.getAssetIndex(page) }
        .collectAsState(AssetIndex(page, initialAssetId, initialAssetType))

    if (assetIndex.isVideo && isCurrentPage && assetIndex.index == page) {
        VideoPlayer(
            url = viewModel.getVideoUrl(assetIndex),
            okHttpClient = viewModel.okHttpClient,
            modifier = modifier.fillMaxSize(),
        )
        return
    }

    PinchToZoom(
        modifier = modifier,
        onScaleChanged = onScaleChanged,
        onOffsetChanged = onOffsetChanged,
        scale = if (isCurrentPage) scale else 1f,
        offset = if (isCurrentPage) offset else Offset.Zero,
        onActionUp = { scale, offset ->
            if ((abs(offset.x) > 0 || abs(offset.y) > 0) && scale == ZoomStatus.Zoom1().scale && isCurrentPage) {
                dismissRequest()
            }
        },
    ) {
        Box(contentAlignment = Alignment.Center) {
            SubcomposeAsyncImage(
                modifier = Modifier
                    .fillMaxWidth()
                    .onPlaced { onImageSizeChanged(it.size) }
                    .then(
                        if (isCurrentPage) {
                            Modifier.sharedElement(
                                sharedContentState = rememberSharedContentState(key = assetIndex.assetId),
                                animatedVisibilityScope = animatedVisibilityScope,
                            )
                        } else {
                            Modifier
                        },
                    )
                    .clip(RoundedCornerShape(8.dp)),
                model = viewModel.getPreview(assetIndex),
                contentDescription = null,
                loading = {
                    AsyncImage(
                        modifier = Modifier.fillMaxWidth(),
                        model = viewModel.getThumbnail(assetIndex),
                        contentDescription = null,
                    )
                },
            )
            if (assetIndex.isVideo) {
                Icon(
                    Icons.Filled.PlayArrow,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(64.dp),
                )
            }
        }
    }
}

private fun calculateOffset(value: Float, change: Float, center: Float, scale: Float): Float {
    val newValue = value + change
    return if (value < 0) {
        maxOf(newValue, -center * scale)
    } else {
        minOf(newValue, center * scale)
    }
}
