package com.hookstudio.editor

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.unit.*
import kotlin.math.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private enum class Drag {
    Start,
    End,
    Move,
    Scroll,
    Pinch,
}

@Composable
fun Timeline(
    clip: Clip,
    presetMs: Long?,
    playhead: Long,
    haptic: Boolean,
    reduced: Boolean,
    onFreeze: () -> Unit,
    change: (Clip, Long) -> Unit,
) {
    val current by rememberUpdatedState(clip)
    val update by rememberUpdatedState(change)
    val feedback = LocalHapticFeedback.current
    val duration = clip.media.ms
    val maxZoom = maxOf(4f, duration / 500f)
    var zoom by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableFloatStateOf(0f) } // milliseconds at left edge
    val visible = duration / zoom
    fun scale(to: Float, pivot: Float, pan: Float = 0f) {
        val before = duration / zoom
        zoom = to.coerceIn(1f, maxZoom)
        val after = duration / zoom
        offset = (offset + pivot * (before - after) - pan * after).coerceIn(0f, duration - after)
    }

    val scope = rememberCoroutineScope()
    var motion by remember { mutableStateOf<Job?>(null) }
    fun focus(): Float {
        val pivot = (playhead - offset) / visible
        return if (pivot in 0f..1f) pivot else .5f
    }
    fun step(delta: Float) {
        motion?.cancel()
        val pivot = focus()
        val from = log2(zoom)
        val to = (from + delta).coerceIn(0f, log2(maxZoom))
        if (reduced) scale(2f.pow(to), pivot)
        else
            motion =
                scope.launch {
                    animate(from, to, animationSpec = tween(180)) { level, _ ->
                        scale(2f.pow(level), pivot)
                    }
                }
    }
    Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                stamp(clip.start) + " – " + stamp(clip.end),
                color = Dim,
                fontSize = 11.sp,
                maxLines = 1,
            )
            Text(
                "Hook  ${clip.length/1000f}s" +
                    (presetMs?.let { "  •  Out ${(clip.length+it)/1000f}s" } ?: ""),
                color = Gold,
                fontSize = 12.sp,
                maxLines = 1,
            )
        }
        TextButton(onFreeze, modifier = Modifier.testTag("Freeze")) {
            Text(if (clip.freeze == null) "Freeze frame" else "Frame ✓", fontSize = 13.sp)
        }
        TextButton({
            motion?.cancel()
            scale(1f, 0f)
            update(Clip(clip.media, volume = clip.volume, queued = clip.queued), 0L)
        }) {
            Text("Reset", fontSize = 13.sp, color = Dim)
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().height(64.dp).testTag("Hook selection")) {
        val density = LocalDensity.current
        val grip = with(density) { 19.dp.toPx() }
        val width = (constraints.maxWidth - 2 * grip).coerceAtLeast(1f)
        fun x(time: Long) = grip + (time - offset) * width / visible
        val left = x(clip.start)
        val right = x(clip.end)
        val columns = max(1, (width / (grip * 2.3f)).roundToInt())
        Box(
            Modifier.fillMaxSize()
                .padding(horizontal = 19.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(Panel)
        ) {
            Filmstrip(clip.media, columns, offset, visible)
        }
        Canvas(
            Modifier.fillMaxSize().pointerInput(duration, width, haptic) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    motion?.cancel()
                    val origin = current
                    val initialOffset = offset
                    val span = duration / zoom
                    val downX = down.position.x
                    fun pixel(ms: Long) = grip + (ms - initialOffset) * width / span
                    val start = pixel(origin.start)
                    val end = pixel(origin.end)
                    val startDist = abs(downX - (start - grip / 2))
                    val endDist = abs(downX - (end + grip / 2))
                    var drag =
                        when {
                            min(startDist, endDist) <= grip * 1.75f &&
                                startDist < endDist &&
                                start >= grip - 1 -> Drag.Start
                            endDist <= grip * 1.75f && end <= width + grip + 1 -> Drag.End
                            downX in start..end && end - start < width - 1 -> Drag.Move
                            else -> Drag.Scroll
                        }
                    var moved = false
                    do {
                        val event = awaitPointerEvent()
                        val touches = event.changes.filter { it.pressed }
                        if (touches.size > 1) {
                            drag = Drag.Pinch
                            val center = event.calculateCentroid(useCurrent = false)
                            if (center != Offset.Unspecified && center.x.isFinite()) {
                                scale(
                                    zoom * event.calculateZoom(),
                                    ((center.x - grip) / width).coerceIn(0f, 1f),
                                    event.calculatePan().x / width,
                                )
                            }
                        } else if (drag != Drag.Pinch) {
                            val touch = event.changes.first()
                            val dx = touch.position.x - downX
                            if (!moved && abs(dx) >= viewConfiguration.touchSlop) {
                                moved = true
                                if (haptic && drag != Drag.Scroll)
                                    feedback.performHapticFeedback(HapticFeedbackType.LongPress)
                            }
                            if (moved) {
                                val delta = dx * span / width
                                // Snap to tenths of a second, retaining the exact original
                                // endpoints.
                                fun snap(ms: Float) =
                                    when {
                                        ms <= 0f -> 0L
                                        ms >= duration -> duration
                                        else -> (ms / 100f).roundToLong() * 100
                                    }
                                if (drag == Drag.Scroll)
                                    offset = (initialOffset - delta).coerceIn(0f, duration - span)
                                else {
                                    val next =
                                        when (drag) {
                                            Drag.Start ->
                                                origin.trimStart(snap(origin.start + delta))
                                            Drag.End -> origin.trimEnd(snap(origin.end + delta))
                                            else -> origin.moveTo(snap(origin.start + delta))
                                        }
                                    update(next, if (drag == Drag.End) next.end - 1 else next.start)
                                }
                            } else if (touches.isEmpty()) {
                                val time = initialOffset + (downX - grip) * span / width
                                update(origin, time.toLong().coerceIn(origin.start, origin.end - 1))
                            }
                        }
                        event.changes.forEach { it.consume() }
                    } while (touches.isNotEmpty())
                }
            }
        ) {
            val h = size.height
            val stroke = 2.dp.toPx()
            val dim = Color.Black.copy(.62f)
            fun rect(color: Color, a: Float, b: Float, y: Float = 0f, bottom: Float = h) {
                if (b > a) drawRect(color, Offset(a, y), Size(b - a, bottom - y))
            }
            rect(dim, grip, min(left, grip + width))
            rect(dim, max(right, grip), grip + width)
            rect(Gold, left, right, 0f, stroke)
            rect(Gold, left, right, h - stroke, h)
            fun handle(at: Float) {
                val radius = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx())
                drawRoundRect(Gold, Offset(at, 0f), Size(grip, h), radius)
                rect(Ink, at + grip * .43f, at + grip * .57f, h * .32f, h * .68f)
            }
            if (left >= grip - 1 && left <= width + grip) handle(left - grip)
            if (right <= width + grip + 1 && right >= grip) handle(right)
            val cursor = x(playhead)
            if (cursor in grip..(width + grip))
                rect(Color.White, cursor - stroke / 2, cursor + stroke / 2)
        }
    }
    Row(Modifier.height(50.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton({ step(-1f) }) { Text("−", fontSize = 23.sp) }
        Slider(
            log2(zoom),
            {
                motion?.cancel()
                scale(2f.pow(it), focus())
            },
            Modifier.weight(1f).testTag("Zoom"),
            valueRange = 0f..log2(maxZoom),
        )
        IconButton({ step(1f) }) { Text("+", fontSize = 23.sp) }
        Text(
            "${(zoom*10).roundToInt()/10f}×",
            color = Dim,
            fontSize = 12.sp,
            modifier = Modifier.widthIn(min = 40.dp),
        )
    }
}
