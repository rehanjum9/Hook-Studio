package com.hookstudio.editor

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.*
import java.util.TreeMap
import kotlin.math.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

private data class Tiles(val period: Float, val first: Int, val last: Int) {
    fun at(i: Int) = (period * (i + .5f)).roundToLong()
}

// Draw from a continuous time axis. Keep older resolutions visible while a
// single decoder fills the gaps, so zoom and scroll never wait for decoding.
@Composable
fun Filmstrip(media: Media, columns: Int, offset: Float, span: Float) {
    val zoom = media.ms / span
    val period = media.ms / (columns * 2f.pow(floor(log2(zoom))))
    val tiles =
        Tiles(period, floor(offset / period).toInt(), ceil((offset + span) / period).toInt() - 1)
    val latest by rememberUpdatedState(tiles)
    val images = remember(media) { TreeMap<Long, ImageBitmap>() }
    var updates by remember(media) { mutableIntStateOf(0) }
    LaunchedEffect(media, columns) {
        val recent = LinkedHashSet<Long>()
        val retriever = MediaMetadataRetriever()
        try {
            val poster =
                withContext(Dispatchers.IO) {
                    BitmapFactory.decodeFile(media.path + ".png")?.asImageBitmap()
                }
            if (poster != null) {
                images[0] = poster
                updates++
            }
            withContext(Dispatchers.IO) { retriever.setDataSource(media.path) }
            suspend fun load(time: Long) {
                val ms = time.coerceIn(0, media.ms - 1)
                if (recent.remove(ms)) {
                    recent.add(ms)
                    return
                }
                val bitmap =
                    withContext(Dispatchers.IO) {
                        runCatching {
                                if (Build.VERSION.SDK_INT >= 27)
                                    retriever.getScaledFrameAtTime(
                                        ms * 1000,
                                        MediaMetadataRetriever.OPTION_CLOSEST,
                                        160,
                                        160,
                                    )
                                else
                                    retriever
                                        .getFrameAtTime(
                                            ms * 1000,
                                            MediaMetadataRetriever.OPTION_CLOSEST,
                                        )
                                        ?.let { Bitmap.createScaledBitmap(it, 128, 128, true) }
                            }
                            .getOrNull()
                            ?.asImageBitmap()
                    } ?: return
                images[ms] = bitmap
                if (ms != 0L) recent.add(ms)
                if (recent.size > 96) {
                    val old = recent.first()
                    recent.remove(old)
                    images.remove(old)
                }
                updates++
            }
            // Seed the middle of the clip before decoding the rest of the initial view.
            load(media.ms / 2)
            snapshotFlow { latest }
                .conflate()
                .collect { view ->
                    if (view != tiles) delay(85)
                    for (i in view.first..view.last) {
                        if (view != latest) break
                        load(view.at(i))
                    }
                }
        } catch (e: Exception) {
            ensureActive()
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { runCatching { retriever.release() } }
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        if (updates == 0 || images.isEmpty()) return@Canvas
        val px = size.width / span
        for (i in tiles.first..tiles.last) {
            val t = tiles.at(i)
            val a = images.floorKey(t) ?: images.firstKey()
            val b = images.ceilingKey(t) ?: images.lastKey()
            val img = images.getValue(if (t - a <= b - t) a else b)
            val left = ((i * period - offset) * px).roundToInt()
            val right = (((i + 1) * period - offset) * px).roundToInt()
            val width = maxOf(1, right - left)
            val height = size.height.roundToInt().coerceAtLeast(1)
            val scale = max(width.toFloat() / img.width, height.toFloat() / img.height)
            val sw = (width / scale).roundToInt().coerceIn(1, img.width)
            val sh = (height / scale).roundToInt().coerceIn(1, img.height)
            drawImage(
                img,
                srcOffset = IntOffset((img.width - sw) / 2, (img.height - sh) / 2),
                srcSize = IntSize(sw, sh),
                dstOffset = IntOffset(left, 0),
                dstSize = IntSize(width, height),
            )
        }
    }
}
