package org.openz.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import org.openz.core.model.FsEntry
import kotlin.math.roundToInt

/**
 * Self-contained fast scrollbar for [LazyListState].
 * Reading scroll state inside this composable prevents recomposing the parent screen per pixel.
 */
@Composable
fun ListFastScrollbar(
    listState: LazyListState,
    entries: List<FsEntry>,
    hasParent: Boolean,
    modifier: Modifier = Modifier
) {
    val totalItems = entries.size + if (hasParent) 1 else 0
    val metrics by remember(listState, totalItems) {
        derivedStateOf {
            val visible = listState.layoutInfo.visibleItemsInfo
            val count = visible.size
            if (totalItems <= 1 || count <= 0 || totalItems <= count) {
                null
            } else {
                var sum = 0L
                for (i in 0 until count) sum += visible[i].size
                val avg = (sum.toFloat() / count).coerceAtLeast(1f)
                val smoothPos = listState.firstVisibleItemIndex +
                    (listState.firstVisibleItemScrollOffset / avg).coerceIn(0f, 1f)
                Triple(count, avg, smoothPos)
            }
        }
    }
    val current = metrics ?: return
    val (visibleItems, avgItemHeightPx, smoothPos) = current
    val isScrollInProgress by remember(listState) {
        derivedStateOf { listState.isScrollInProgress }
    }
    FastScrollbar(
        totalItems = totalItems,
        visibleItems = visibleItems,
        smoothPos = smoothPos,
        avgItemHeightPx = avgItemHeightPx,
        isScrollInProgress = isScrollInProgress,
        indexAtViewportY = { y ->
            listState.layoutInfo.visibleItemsInfo.firstOrNull { y in it.offset..(it.offset + it.size) }?.index
        },
        labelForIndex = { idx ->
            val entryIdx = (idx - if (hasParent) 1 else 0).coerceIn(0, (entries.size - 1).coerceAtLeast(0))
            entries.getOrNull(entryIdx)?.name?.firstOrNull()?.uppercaseChar()?.toString() ?: ""
        },
        onScrollTo = { idx, offsetPx -> listState.scrollToItem(idx, offsetPx) },
        modifier = modifier
    )
}

/**
 * Self-contained fast scrollbar for [LazyGridState].
 * Reading scroll state inside this composable prevents recomposing the parent screen per pixel.
 */
@Composable
fun GridFastScrollbar(
    gridState: LazyGridState,
    entries: List<FsEntry>,
    hasParent: Boolean,
    modifier: Modifier = Modifier
) {
    val totalItems = entries.size + if (hasParent) 1 else 0
    val metrics by remember(gridState, totalItems) {
        derivedStateOf {
            val visible = gridState.layoutInfo.visibleItemsInfo
            val count = visible.size
            if (totalItems <= 1 || count <= 0 || totalItems <= count) {
                null
            } else {
                var sum = 0L
                for (i in 0 until count) sum += visible[i].size.height
                val avg = (sum.toFloat() / count).coerceAtLeast(1f)
                val smoothPos = gridState.firstVisibleItemIndex +
                    (gridState.firstVisibleItemScrollOffset / avg).coerceIn(0f, 1f)
                Triple(count, avg, smoothPos)
            }
        }
    }
    val current = metrics ?: return
    val (visibleItems, avgItemHeightPx, smoothPos) = current
    val isScrollInProgress by remember(gridState) {
        derivedStateOf { gridState.isScrollInProgress }
    }
    FastScrollbar(
        totalItems = totalItems,
        visibleItems = visibleItems,
        smoothPos = smoothPos,
        avgItemHeightPx = avgItemHeightPx,
        isScrollInProgress = isScrollInProgress,
        indexAtViewportY = { y ->
            gridState.layoutInfo.visibleItemsInfo.firstOrNull { y in it.offset.y..(it.offset.y + it.size.height) }?.index
        },
        labelForIndex = { idx ->
            val entryIdx = (idx - if (hasParent) 1 else 0).coerceIn(0, (entries.size - 1).coerceAtLeast(0))
            entries.getOrNull(entryIdx)?.name?.firstOrNull()?.uppercaseChar()?.toString() ?: ""
        },
        onScrollTo = { idx, offsetPx -> gridState.scrollToItem(idx, offsetPx) },
        modifier = modifier
    )
}

@Composable
fun FastScrollbar(
    totalItems: Int,
    visibleItems: Int,
    smoothPos: Float,
    avgItemHeightPx: Float,
    isScrollInProgress: Boolean,
    indexAtViewportY: (Int) -> Int?,
    labelForIndex: (Int) -> String,
    onScrollTo: suspend (index: Int, offsetPx: Int) -> Unit,
    modifier: Modifier = Modifier
) {
    if (totalItems <= 1 || visibleItems <= 0 || totalItems <= visibleItems) return

    val density = LocalDensity.current

    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var thumbVisible by remember { mutableStateOf(false) }

    val latestTotal by rememberUpdatedState(totalItems)
    val latestVisible by rememberUpdatedState(visibleItems)
    val latestAvgHeight by rememberUpdatedState(avgItemHeightPx.coerceAtLeast(1f))
    val latestOnScrollTo by rememberUpdatedState(onScrollTo)

    LaunchedEffect(isDragging, isScrollInProgress) {
        if (isDragging || isScrollInProgress) {
            thumbVisible = true
        } else if (thumbVisible) {
            delay(1200L)
            thumbVisible = false
        }
    }

    LaunchedEffect(isDragging) {
        if (!isDragging) return@LaunchedEffect
        snapshotFlow { dragFraction }.collectLatest { frac ->
            val maxStart = (latestTotal - latestVisible).coerceAtLeast(1)
            val exactPos = frac * maxStart
            val idx = exactPos.toInt().coerceIn(0, latestTotal - 1)
            val offsetPx = ((exactPos - idx) * latestAvgHeight).roundToInt().coerceAtLeast(0)
            latestOnScrollTo(idx, offsetPx)
        }
    }

    val thumbAlpha by animateFloatAsState(
        targetValue = if (thumbVisible || isDragging) 1f else 0f,
        animationSpec = tween(durationMillis = if (thumbVisible || isDragging) 120 else 300),
        label = "fastScrollAlpha"
    )

    val maxStartIndex = (totalItems - visibleItems).coerceAtLeast(1)
    val listFraction = (smoothPos / maxStartIndex).coerceIn(0f, 1f)
    val activeFraction = if (isDragging) dragFraction else listFraction

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val thumbHeightPx = with(density) { 48.dp.toPx() }
        val bubbleHeightPx = with(density) { 70.dp.toPx() }
        val trackHeightPx = (constraints.maxHeight.toFloat() - thumbHeightPx).coerceAtLeast(1f)
        val latestTrackHeight by rememberUpdatedState(trackHeightPx)
        val thumbOffsetY = (activeFraction * trackHeightPx).roundToInt()

        // Touch strip on the far right edge (keyed on Unit so fluctuating visibleItems never cancels drag)
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .width(36.dp)
                .fillMaxHeight()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        isDragging = true
                        dragFraction = ((down.position.y - thumbHeightPx / 2f) / latestTrackHeight).coerceIn(0f, 1f)
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            change.consume()
                            dragFraction = ((change.position.y - thumbHeightPx / 2f) / latestTrackHeight).coerceIn(0f, 1f)
                        }
                        isDragging = false
                    }
                }
        )

        // Vertical capsule thumb
        if (thumbAlpha > 0.01f) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 3.dp)
                    .offset { IntOffset(0, thumbOffsetY) }
                    .width(5.dp)
                    .height(48.dp)
                    .alpha(thumbAlpha)
                    .clip(CircleShape)
                    .background(if (isDragging) Color(0xFFB5B0EB) else Color(0xFF9A9AA6).copy(alpha = 0.65f))
            )
        }

        // Floating section index bubble (visible only while dragging)
        if (isDragging) {
            val bubbleOffsetY = (thumbOffsetY + (thumbHeightPx - bubbleHeightPx) / 2f)
                .roundToInt()
                .coerceIn(0, (constraints.maxHeight - bubbleHeightPx.roundToInt()).coerceAtLeast(0))
            val thumbCenterY = (thumbOffsetY + thumbHeightPx / 2f).roundToInt()
            val activeIndex = indexAtViewportY(thumbCenterY)
                ?: (dragFraction * (totalItems - 1)).roundToInt().coerceIn(0, totalItems - 1)
            val label = labelForIndex(activeIndex)
            if (label.isNotEmpty()) {
                Surface(
                    color = Color(0xFFB5B0EB),
                    shape = RoundedCornerShape(27.dp),
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = 20.dp)
                        .offset { IntOffset(0, bubbleOffsetY) }
                        .size(width = 54.dp, height = 70.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = label,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color(0xFF141418)
                        )
                    }
                }
            }
        }
    }
}
