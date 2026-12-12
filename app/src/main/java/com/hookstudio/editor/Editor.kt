package com.hookstudio.editor

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import java.io.File
import kotlin.math.*
import kotlinx.coroutines.*

private val cache = LruCache<String, Bitmap>(96)
@OptIn(ExperimentalCoroutinesApi::class)
private val thumbnails = Dispatchers.IO.limitedParallelism(2)

@Composable
fun Thumb(media: Media, modifier: Modifier, time: Long = -1) {
    val key = media.path + ":" + time
    var bitmap by remember(key) { mutableStateOf(cache.get(key)) }
    LaunchedEffect(key) {
        bitmap =
            withContext(thumbnails) {
                cache.get(key)
                    ?: runCatching {
                            if (time < 0) BitmapFactory.decodeFile(media.path + ".png")
                            else
                                MediaMetadataRetriever().let { r ->
                                    try {
                                        r.setDataSource(media.path)
                                        if (android.os.Build.VERSION.SDK_INT >= 27)
                                            r.getScaledFrameAtTime(
                                                time * 1000,
                                                MediaMetadataRetriever.OPTION_CLOSEST,
                                                128,
                                                160,
                                            )
                                        else
                                            r.getFrameAtTime(
                                                    time * 1000,
                                                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                                                )
                                                ?.let {
                                                    Bitmap.createScaledBitmap(it, 108, 128, true)
                                                }
                                    } finally {
                                        r.release()
                                    }
                                }
                        }
                        .getOrNull()
                        ?.also { cache.put(key, it) }
            }
    }
    Box(modifier.background(Panel)) {
        bitmap?.let {
            Image(
                it.asImageBitmap(),
                media.name,
                Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

@Composable
fun Playback(path: String, modifier: Modifier, clip: Clip? = null) {
    val context = LocalContext.current
    val player = remember(path) { ExoPlayer.Builder(context).build() }
    var full by remember { mutableStateOf(false) }
    var loop by remember { mutableStateOf(true) }
    var position by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    DisposableEffect(player) {
        player.addListener(
            object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    failed = true
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    playing = isPlaying
                }
            }
        )
        player.setMediaItem(MediaItem.fromUri(Uri.fromFile(File(path))))
        player.prepare()
        onDispose { player.release() }
    }
    LifecycleResumeEffect(player) { onPauseOrDispose { player.pause() } }
    LaunchedEffect(player, clip?.start, clip?.length) {
        player.pause()
        player.seekTo(clip?.start ?: 0)
    }
    LaunchedEffect(clip?.volume) { player.volume = clip?.volume ?: 1f }
    LaunchedEffect(player, clip, loop) {
        while (isActive) {
            position = player.currentPosition
            if (
                clip != null &&
                    player.playWhenReady &&
                    (position >= clip.end || player.playbackState == Player.STATE_ENDED)
            ) {
                if (!loop) player.pause()
                player.seekTo(clip.start)
            }
            delay(35)
        }
    }
    val content =
        @Composable {
            Box(
                Modifier.fillMaxSize().background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                AndroidView(
                    factory = { PlayerView(it).apply { useController = clip == null } },
                    update = { it.player = player },
                    modifier = Modifier.fillMaxSize(),
                )
                if (failed) Text("Cannot preview this codec", color = Color.White)
                if (clip != null)
                    Row(
                        Modifier.align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(Color.Black.copy(.65f)),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton({
                            if (playing) player.pause()
                            else {
                                if (position !in clip.start until clip.end)
                                    player.seekTo(clip.start)
                                player.play()
                            }
                        }) {
                            if (!playing) Icon(Icons.Default.PlayArrow, "Play hook") else Text("Ⅱ")
                        }
                        Text(
                            stamp(position) + " / " + stamp(clip.media.ms),
                            Modifier.weight(1f),
                            fontSize = 11.sp,
                        )
                        TextButton({ loop = !loop }) {
                            Text("Loop", color = if (loop) Mint else Dim)
                        }
                        TextButton({ full = !full }) { Text(if (full) "Exit" else "Full") }
                    }
            }
        }
    Box(modifier) { if (!full) content() }
    if (full)
        Dialog({ full = false }, DialogProperties(usePlatformDefaultWidth = false)) { content() }
}

@Composable
fun Timeline(clip: Clip, haptic: Boolean, change: (Clip) -> Unit) {
    val current by rememberUpdatedState(clip)
    val feedback = LocalHapticFeedback.current
    val list = rememberLazyListState()
    var zoom by remember { mutableFloatStateOf(1f) }
    val density = LocalDensity.current
    val cell = with(density) { 48.dp.roundToPx() }
    val rate = cell * zoom
    val count = ceil(clip.media.ms * zoom / 1000.0).toInt()
    fun x() =
        current.start * rate / 1000f -
            list.firstVisibleItemIndex * cell -
            list.firstVisibleItemScrollOffset
    LaunchedEffect(zoom) {
        val target = clip.start * rate / 1000f
        list.scrollToItem((target / cell).toInt(), (target % cell).toInt())
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            stamp(clip.start) + " – " + stamp(clip.end),
            Modifier.weight(1f),
            color = Gold,
            fontSize = 12.sp,
        )
        TextButton({ zoom = (zoom / 2).coerceAtLeast(.125f) }) { Text("−") }
        TextButton({ zoom = (zoom * 2).coerceAtMost(4f) }) { Text("+") }
    }
    Box(Modifier.fillMaxWidth().height(62.dp).clip(RoundedCornerShape(8.dp))) {
        LazyRow(state = list) {
            items(count) { i ->
                key(zoom, i) {
                    Thumb(
                        clip.media,
                        Modifier.width(48.dp).fillMaxHeight(),
                        (i * 1000.0 / zoom).toLong(),
                    )
                }
            }
        }
        val width = with(density) { (clip.length * rate / 1000).toDp() }
        Box(
            Modifier.offset { IntOffset(x().roundToInt(), 0) }
                .width(width)
                .fillMaxHeight()
                .testTag("Hook selection")
                .border(3.dp, Gold, RoundedCornerShape(6.dp))
                .background(Gold.copy(.15f))
                .pointerInput(rate) {
                    detectHorizontalDragGestures(
                        onDragStart = {
                            if (haptic) feedback.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                    ) { event, dx ->
                        event.consume()
                        val right = x() + size.width
                        if (
                            (dx > 0 && right > list.layoutInfo.viewportEndOffset - 20) ||
                                (dx < 0 && x() < 20)
                        )
                            list.dispatchRawDelta(dx)
                        change(current.drag(dx, rate))
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Text("Ⅱ", color = Gold)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Hook  ${clip.length/1000f}s", fontSize = 13.sp)
        Slider(
            clip.length.toFloat(),
            { change(current.select(duration = it.roundToInt())) },
            Modifier.weight(1f).padding(horizontal = 10.dp).testTag("Duration"),
            valueRange = 3000f..6000f,
            steps = 29,
            colors = SliderDefaults.colors(thumbColor = Gold, activeTrackColor = Gold),
        )
        Text("Out  ${clip.total/1000f}s", fontSize = 12.sp, color = Dim)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Editor(s: Session, vm: StudioModel, add: () -> Unit, preset: () -> Unit, queue: () -> Unit) {
    val c = s.clip
    var manage by remember { mutableStateOf(false) }
    if (c == null) {
        Column(
            Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                painter = androidx.compose.ui.res.painterResource(R.drawable.mark),
                contentDescription = null,
                tint = Color.Unspecified,
                modifier = Modifier.size(124.dp),
            )
            Text("Hook Studio", style = MaterialTheme.typography.headlineMedium)
            Text("Select. Create. Export. Repeat.", color = Dim, modifier = Modifier.padding(10.dp))
            Spacer(Modifier.height(24.dp))
            Primary("Import videos", add)
            TextButton({ vm.screen.value = 1 }) { Text("${s.presets.size} saved presets") }
            TextButton({ vm.screen.value = 2 }) {
                Text(
                    "${s.jobs.count{it.status.pending}} in queue  •  ${s.jobs.count{it.status==Status.Completed}} completed"
                )
            }
        }
        return
    }
    val left = s.clips.count { !it.queued }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                { Studio.edit { it.copy(current = it.current - 1) } },
                enabled = s.current > 0,
            ) {
                Icon(Icons.Default.KeyboardArrowLeft, "Previous")
            }
            Column(Modifier.weight(1f).clickable { manage = true }) {
                Text(c.media.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp)
                Text(
                    "${s.current+1} / ${s.clips.size}   •   " +
                        (if (left == 0) "All queued" else "$left remaining") +
                        "   •   Manage",
                    color = Dim,
                    fontSize = 12.sp,
                )
            }
            IconButton(
                { Studio.edit { it.copy(current = it.current + 1) } },
                enabled = s.current < s.clips.lastIndex,
            ) {
                Icon(Icons.Default.KeyboardArrowRight, "Skip to next")
            }
        }
        key(c.media.path) {
            Playback(
                c.media.path,
                Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(12.dp)),
                c,
            )
            Timeline(c, s.options.haptic) { v -> vm.changeClip { v } }
        }
        val row = rememberLazyListState()
        LaunchedEffect(s.selected) {
            row.scrollToItem((s.presets.indexOf(s.preset) + 1).coerceAtLeast(0))
        }
        LazyRow(state = row, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                OutlinedButton(
                    preset,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.height(52.dp),
                ) {
                    Text("+ Preset")
                }
            }
            items(s.presets, key = { it.id }) { p ->
                Row(
                    Modifier.clip(RoundedCornerShape(12.dp))
                        .background(Panel)
                        .border(
                            2.dp,
                            if (p.id == s.selected) Mint else Panel,
                            RoundedCornerShape(12.dp),
                        )
                        .clickable { Studio.edit { it.copy(selected = p.id) } }
                        .padding(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Thumb(p.media, Modifier.size(40.dp).clip(RoundedCornerShape(6.dp)))
                    Text(
                        p.name,
                        Modifier.padding(horizontal = 8.dp).widthIn(max = 120.dp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Primary(
            if (s.preset == null) "Choose an overlay preset" else "Add to Export Queue",
            if (s.preset == null) ({ vm.screen.value = 1 }) else queue,
        )
    }
    if (manage)
        ModalBottomSheet({ manage = false }) {
            Column(Modifier.padding(horizontal = 16.dp)) {
                Adjust("Hook volume", c.volume) { v -> vm.changeClip { it.copy(volume = v) } }
                LazyColumn {
                    itemsIndexed(s.clips, key = { _, it -> it.media.path }) { index, item ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Thumb(item.media, Modifier.size(48.dp))
                            Column(
                                Modifier.weight(1f)
                                    .clickable {
                                        Studio.edit { it.copy(current = index) }
                                        manage = false
                                    }
                                    .padding(8.dp)
                            ) {
                                Text(
                                    item.media.name,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    stamp(item.media.ms) +
                                        if (item.queued) " • Queued" else " • Ready",
                                    color = Dim,
                                    fontSize = 12.sp,
                                )
                            }
                            fun move(to: Int?) {
                                Studio.edit { old ->
                                    val list = old.clips.toMutableList()
                                    val moved = list.removeAt(index)
                                    if (to != null) list.add(to, moved)
                                    old.copy(
                                        clips = list,
                                        current =
                                            list.indexOf(old.clip).takeIf { it >= 0 }
                                                ?: minOf(index, list.lastIndex).coerceAtLeast(0),
                                    )
                                }
                                if (s.clips.size == 1) manage = false
                            }
                            IconButton({ move(index - 1) }, enabled = index > 0) {
                                Icon(Icons.Default.KeyboardArrowUp, "Move up")
                            }
                            IconButton({ move(index + 1) }, enabled = index < s.clips.lastIndex) {
                                Icon(Icons.Default.KeyboardArrowDown, "Move down")
                            }
                            IconButton({ move(null) }) { Icon(Icons.Default.Close, "Remove") }
                        }
                    }
                }
            }
        }
}
