package com.github.ljarka.picfort.ui.timeline

import android.annotation.SuppressLint
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.github.ljarka.picfort.ui.timeline.layout.MonthMarker
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.hazeGlass
import dev.chrisbanes.haze.glass.material3.material3
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@SuppressLint("UnusedBoxWithConstraintsScope")
@Composable
fun FastScrollComponent(
    months: List<MonthMarker>,
    listState: LazyListState,
    /** List items before the first row (the family carousel). */
    firstRowIndex: Int = 0,
    /** Room above the month pill (the family carousel's height). */
    extraTop: Dp = 0.dp,
    /** Background content source for the frosted-glass pill; falls back to translucent surface when null. */
    hazeState: HazeState? = null,
    /** Keeps the track clear of what floats at the bottom (the tab bar), so the pill stays grabbable. */
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
    ) {
        val numberOfItems = months.size
        // TopAppBar (64 dp) + first month header center offset (17 dp) aligns the pill with the month title.
        val startTop = 81.dp + extraTop
        val maxOffset = with(LocalDensity.current) { (maxHeight - startTop - 48.dp).toPx() }
        val minDelta = maxOffset / numberOfItems
        var offsetY by rememberSaveable { mutableStateOf(0) }
        var index by rememberSaveable { mutableStateOf(0) }
        val coroutineScope = rememberCoroutineScope()
        // Keyed on the months: after a filter or a sync the pill never shows a month that is gone.
        var text by remember(months) { mutableStateOf(months.first().shortTitle) }
        val haptics = LocalHapticFeedback.current
        var currentJob by remember { mutableStateOf<Job?>(null) }
        var isDragging by remember { mutableStateOf(false) }
        val interactionSource = remember { MutableInteractionSource() }
        val draggableState = rememberDraggableState(onDelta = { delta ->
            // Kept on the track: dragging past either end and back moves the pill at once,
            // instead of first making up the distance dragged beyond the end.
            offsetY = (offsetY + delta).toInt().coerceIn(0, maxOffset.toInt().coerceAtLeast(0))
            val newIndex = fastScrollIndex(offsetY.toFloat(), minDelta, months.size)
            if (newIndex != index) {
                // A light tick per month, so months are felt while dragging.
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            }
            index = newIndex

            currentJob?.cancel()
            currentJob = coroutineScope.launch {
                // Rows are laid out ahead of time, so the header row is exactly where it will be.
                listState.scrollToItem(months[index].rowIndex + firstRowIndex)
                text = months[index].shortTitle
            }
        })
        LaunchedEffect(listState, isDragging, months) {
            snapshotFlow { listState.firstVisibleItemIndex }
                .collect { firstItemIndex ->
                    if (!isDragging) {
                        withContext(Dispatchers.Default) {
                            val month = months.lastOrNull { it.rowIndex + firstRowIndex <= firstItemIndex }
                            if (month != null) {
                                text = month.shortTitle
                                if (listState.isScrollInProgress) {
                                    offsetY = (minDelta * months.indexOf(month)).toInt()
                                }
                            }
                        }
                    }
                }
        }
        val pillShape = RoundedCornerShape(50)
        val scale by animateFloatAsState(
            targetValue = if (isDragging) 1.05f else 1f,
            label = "fastScrollScale",
        )
        val surfaceModifier = if (hazeState != null) {
            val glassStyle = GlassStyle.regular
                .material3(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    tint = MaterialTheme.colorScheme.surface.copy(alpha = if (isDragging) 0.34f else 0.22f),
                )
                .then {
                    shape(pillShape)
                }
            Modifier.hazeGlass(
                input = HazeInput.Sources(hazeState),
                style = glassStyle,
                interactionSource = interactionSource,
            )
        } else {
            Modifier
                .clip(pillShape)
                .background(
                    MaterialTheme.colorScheme.surface.copy(alpha = if (isDragging) 0.88f else 0.72f),
                    pillShape,
                )
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    shape = pillShape,
                )
        }
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = startTop, end = 8.dp)
                .offset { IntOffset(0, offsetY.coerceIn(0, maxOffset.toInt().coerceAtLeast(0))) }
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .then(surfaceModifier)
                .heightIn(min = 38.dp)
                .draggable(
                    state = draggableState,
                    orientation = Orientation.Vertical,
                    interactionSource = interactionSource,
                    onDragStarted = {
                        isDragging = true
                    },
                    onDragStopped = {
                        isDragging = false
                    },
                )
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
            Box(
                modifier = Modifier
                    .size(width = 3.dp, height = 14.dp)
                    .background(
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f),
                        shape = CircleShape,
                    ),
            )
        }
    }
}

/** The month under the pill at [offsetY] on a track of [count] months [step] px apart. */
internal fun fastScrollIndex(offsetY: Float, step: Float, count: Int): Int {
    if (count <= 0 || step <= 0f) return 0
    return (offsetY / step).roundToInt().coerceIn(0, count - 1)
}
