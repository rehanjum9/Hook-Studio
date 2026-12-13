package com.hookstudio.editor

import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import kotlin.math.*
import kotlinx.coroutines.*

// Use the source presentation timestamps, including on variable-rate recordings.
// Sorting after extraction puts B-frames into display order.
internal suspend fun frameTimes(clip: Clip): LongArray =
    withContext(Dispatchers.IO) {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(clip.media.path)
            val track =
                (0 until extractor.trackCount).first {
                    extractor
                        .getTrackFormat(it)
                        .getString(MediaFormat.KEY_MIME)
                        ?.startsWith("video/") == true
                }
            extractor.selectTrack(track)
            val start = clip.start * 1000
            val end = clip.end * 1000
            extractor.seekTo(start, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            var samples = LongArray(1024)
            var count = 0
            while (extractor.sampleTrackIndex >= 0) {
                ensureActive()
                val time = extractor.sampleTime
                if (time >= end && extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0)
                    break
                if (time in start until end) {
                    if (count == samples.size) {
                        check(count < 1048576) { "Trim the video before choosing a frame" }
                        samples = samples.copyOf(count * 2)
                    }
                    samples[count++] = time
                }
                if (!extractor.advance()) break
            }
            check(count > 0) { "Choose a longer selection with at least one frame" }
            samples.copyOf(count).apply { sort() }
        } finally {
            extractor.release()
        }
    }

@Composable
fun FreezeEditor(
    clip: Clip,
    preset: Preset?,
    opt: Options,
    engine: Renderer,
    close: () -> Unit,
    apply: (Freeze?) -> Unit,
) {
    var samples by remember { mutableStateOf(longArrayOf()) }
    var index by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf("") }
    var custom by remember { mutableStateOf(clip.freeze != null) }
    var frame by remember { mutableStateOf(clip.freeze ?: Freeze(0)) }
    var showLayer by remember { mutableStateOf(true) }
    var layer by remember { mutableStateOf<ImageBitmap?>(null) }
    var layerError by remember { mutableStateOf(false) }
    var image by remember { mutableStateOf<ImageBitmap?>(null) }
    var readyAt by remember { mutableLongStateOf(-1L) }
    val time = samples.getOrNull(index)
    val (w, h) = opt.dimensions(clip.media)
    LaunchedEffect(clip) {
        try {
            val times = frameTimes(clip)
            index =
                clip.freeze?.let { times.binarySearch(it.timeUs).takeIf { i -> i >= 0 } }
                    ?: times.lastIndex
            samples = times
        } catch (e: Exception) {
            ensureActive()
            error =
                e.message?.takeIf { it.startsWith("Choose") || it.startsWith("Trim") }
                    ?: "Frame selection unavailable for this video"
        }
    }
    LaunchedEffect(preset) {
        if (preset != null)
            try {
                layer = withContext(Dispatchers.IO) { engine.poster(preset).asImageBitmap() }
            } catch (e: Exception) {
                ensureActive()
                layerError = true
            }
    }
    LaunchedEffect(time) {
        if (time != null) {
            error = ""
            try {
                delay(55)
                image = engine.still(clip.media, time).asImageBitmap()
                readyAt = time
            } catch (e: Exception) {
                ensureActive()
                error = "Cannot preview this frame. Try another."
            }
        }
    }
    fun choose(i: Int) {
        index = i.coerceIn(0, samples.lastIndex)
        custom = true
    }
    fun auto() {
        custom = false
        frame = Freeze(0)
        index = samples.lastIndex.coerceAtLeast(0)
    }
    fun transform(z: Float, x: Float, y: Float) {
        custom = true
        frame =
            frame.copy(
                zoom = z.coerceIn(.5f, 3f),
                x = x.coerceIn(-.9f, .9f),
                y = y.coerceIn(-.9f, .9f),
            )
    }
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(color = Ink, modifier = Modifier.fillMaxSize()) {
            Column(
                Modifier.safeDrawingPadding().padding(horizontal = 14.dp).padding(bottom = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(close) { Icon(Icons.Default.Close, "Cancel") }
                    Text(
                        "Freeze frame",
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    TextButton(
                        { apply(if (custom) frame.copy(timeUs = readyAt) else null) },
                        enabled = !custom || readyAt == time,
                    ) {
                        Text("Apply")
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Canvas(
                        Modifier.aspectRatio(w.toFloat() / h)
                            .clipToBounds()
                            .background(Color.Black)
                            .testTag("Frame canvas")
                            .pointerInput(Unit) {
                                detectTransformGestures { center, pan, zoom, _ ->
                                    val next = (frame.zoom * zoom).coerceIn(.5f, 3f)
                                    val ratio = next / frame.zoom
                                    fun move(
                                        old: Float,
                                        pivot: Float,
                                        delta: Float,
                                        side: Int,
                                    ): Float {
                                        val anchor = pivot / side - .5f
                                        return anchor + (old - anchor) * ratio + delta / side
                                    }
                                    transform(
                                        next,
                                        move(frame.x, center.x, pan.x, size.width),
                                        move(frame.y, center.y, pan.y, size.height),
                                    )
                                }
                            }
                    ) {
                        fun DrawScope.paint(
                            bitmap: ImageBitmap,
                            x: Int,
                            y: Int,
                            width: Int,
                            height: Int,
                            opacity: Float = 1f,
                        ) {
                            val sx = size.width / w
                            val sy = size.height / h
                            drawImage(
                                bitmap,
                                dstOffset = IntOffset((x * sx).roundToInt(), (y * sy).roundToInt()),
                                dstSize =
                                    IntSize(
                                        max(1, (width * sx).roundToInt()),
                                        max(1, (height * sy).roundToInt()),
                                    ),
                                alpha = opacity,
                            )
                        }
                        image?.let {
                            val pos = Graph.placement(clip.media, opt, frame)
                            paint(it, pos.left, pos.top, pos.width, pos.height)
                        }
                        if (showLayer && preset != null)
                            layer?.let {
                                val (ow, oh) = Graph.overlaySize(preset, w, h)
                                paint(
                                    it,
                                    ((w - ow) * preset.x).roundToInt(),
                                    ((h - oh) * preset.y).roundToInt(),
                                    ow,
                                    oh,
                                    preset.opacity,
                                )
                            }
                    }
                    if (error.isNotEmpty())
                        Text(
                            error,
                            color = Color.White,
                            modifier = Modifier.background(Ink).padding(8.dp),
                        )
                    else if (time != readyAt)
                        CircularProgressIndicator(modifier = Modifier.size(24.dp))
                }
                Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (layerError) "Preset preview unavailable"
                            else "Drag to move  •  Pinch to zoom",
                            Modifier.weight(1f),
                            color = Dim,
                            fontSize = 12.sp,
                        )
                        if (preset != null)
                            TextButton({ showLayer = !showLayer }) {
                                Text(if (showLayer) "Hide preset" else "Show preset")
                            }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton({ choose(index - 1) }, enabled = index > 0) {
                            Icon(Icons.Default.KeyboardArrowLeft, "Previous frame")
                        }
                        Column(
                            Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(time?.let { stamp(it / 1000) } ?: "—", color = Gold)
                            Text(
                                if (custom) "Frame ${index+1} / ${samples.size}"
                                else "Auto • last frame",
                                color = Dim,
                                fontSize = 11.sp,
                            )
                        }
                        IconButton({ choose(index + 1) }, enabled = index < samples.lastIndex) {
                            Icon(Icons.Default.KeyboardArrowRight, "Next frame")
                        }
                        TextButton({ auto() }) { Text("Auto last") }
                    }
                    Slider(
                        index.toFloat(),
                        { choose(it.roundToInt()) },
                        Modifier.testTag("Frame selection"),
                        enabled = samples.size > 1,
                        valueRange = 0f..samples.lastIndex.coerceAtLeast(1).toFloat(),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Zoom ${(frame.zoom*100).roundToInt()}%",
                            Modifier.width(96.dp),
                            fontSize = 13.sp,
                        )
                        Slider(
                            frame.zoom,
                            { transform(it, frame.x, frame.y) },
                            Modifier.weight(1f).testTag("Frame zoom"),
                            valueRange = .5f..3f,
                        )
                        TextButton({ frame = Freeze(0) }) { Text("Center") }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Height", Modifier.width(70.dp), fontSize = 13.sp)
                        IconButton({ transform(frame.zoom, frame.x, frame.y + .025f) }) {
                            Icon(Icons.Default.KeyboardArrowDown, "Move frame down")
                        }
                        Slider(
                            -frame.y,
                            { transform(frame.zoom, frame.x, -it) },
                            Modifier.weight(1f).testTag("Frame height"),
                            valueRange = -0.9f..0.9f,
                        )
                        IconButton({ transform(frame.zoom, frame.x, frame.y - .025f) }) {
                            Icon(Icons.Default.KeyboardArrowUp, "Move frame up")
                        }
                    }
                }
            }
        }
    }
}
