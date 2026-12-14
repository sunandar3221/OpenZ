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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun FastScrollbar(
    totalItems: Int,
    visibleItems: Int,
    firstVisibleIndex: Int,
    isScrollInProgress: Boolean,
    labelForIndex: (Int) -> String,
    onScrollToIndex: suspend (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    if (totalItems <= 1 || visibleItems <= 0 || totalItems <= visibleItems) return

    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var scrubIndex by remember { mutableIntStateOf(firstVisibleIndex) }
    var thumbVisible by remember { mutableStateOf(false) }

    LaunchedEffect(isDragging, isScrollInProgress, firstVisibleIndex) {
        if (isDragging || isScrollInProgress) {
            thumbVisible = true
        } else if (thumbVisible) {
            delay(1200L)
            thumbVisible = false
        }
    }

    val thumbAlpha by animateFloatAsState(
        targetValue = if (thumbVisible || isDragging) 1f else 0f,
        animationSpec = tween(durationMillis = if (thumbVisible || isDragging) 120 else 300),
        label = "fastScrollAlpha"
    )

    val maxStartIndex = (totalItems - visibleItems).coerceAtLeast(1)
    val listFraction = (firstVisibleIndex.toFloat() / maxStartIndex).coerceIn(0f, 1f)
    val activeFraction = if (isDragging) dragFraction else listFraction

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val thumbHeightPx = with(density) { 48.dp.toPx() }
        val bubbleHeightPx = with(density) { 70.dp.toPx() }
        val trackHeightPx = (constraints.maxHeight.toFloat() - thumbHeightPx).coerceAtLeast(1f)
        val thumbOffsetY = (activeFraction * trackHeightPx).roundToInt()

        // Touch strip on the far right edge
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .width(32.dp)
                .fillMaxHeight()
                .pointerInput(totalItems, maxStartIndex, trackHeightPx) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        isDragging = true
                        fun updateAt(y: Float) {
                            val frac = ((y - thumbHeightPx / 2f) / trackHeightPx).coerceIn(0f, 1f)
                            dragFraction = frac
                            val target = (frac * maxStartIndex).roundToInt().coerceIn(0, totalItems - 1)
                            scrubIndex = target
                            scope.launch { onScrollToIndex(target) }
                        }
                        updateAt(down.position.y)
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            change.consume()
                            updateAt(change.position.y)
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
            val label = labelForIndex(scrubIndex)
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
