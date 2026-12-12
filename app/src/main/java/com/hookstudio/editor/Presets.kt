package com.hookstudio.editor

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.*

@Composable
fun Adjust(
    name: String,
    v: Float,
    range: ClosedFloatingPointRange<Float> = 0f..1f,
    set: (Float) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.width(106.dp), fontSize = 13.sp)
        Slider(v, set, Modifier.weight(1f), valueRange = range)
        Text(
            "${(v*100).roundToInt()}%",
            Modifier.padding(start = 6.dp).width(48.dp),
            fontSize = 12.sp,
        )
    }
}

@Composable
fun Choices(items: List<String>, value: String, select: (String) -> Unit) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items.forEach { FilterChip(it == value, { select(it) }, { Text(it) }) }
    }
}

@Composable
fun Library(s: Session, vm: StudioModel, add: () -> Unit) {
    var search by remember { mutableStateOf("") }
    var delete by remember { mutableStateOf<Preset?>(null) }
    Column {
        Primary("Import overlay", add)
        OutlinedTextField(
            search,
            { search = it },
            Modifier.fillMaxWidth().padding(vertical = 12.dp),
            singleLine = true,
            placeholder = { Text("Search presets") },
            leadingIcon = { Icon(Icons.Default.Search, null) },
        )
        if (s.presets.isEmpty()) {
            Text("Build your overlay library", style = MaterialTheme.typography.titleLarge)
            Text(
                "Import a green screen video or an RGBA animated PNG. Each preset plays for 8 seconds over the frozen frame.",
                color = Dim,
                modifier = Modifier.padding(vertical = 10.dp),
            )
        }
        LazyColumn {
            items(s.presets.filter { it.name.contains(search, true) }, key = { it.id }) { p ->
                val index = s.presets.indexOf(p)
                fun move(delta: Int) =
                    Studio.edit { old ->
                        val list = old.presets.toMutableList()
                        list.add(index + delta, list.removeAt(index))
                        old.copy(presets = list)
                    }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(vertical = 8.dp),
                ) {
                    Thumb(
                        p.media,
                        Modifier.size(68.dp).clip(RoundedCornerShape(10.dp)).clickable {
                            vm.draft.value = p
                        },
                    )
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).clickable { vm.draft.value = p }) {
                                Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${p.mode} • ${p.media.ms/1000f}s",
                                    color = Dim,
                                    fontSize = 12.sp,
                                )
                            }
                            IconButton({
                                Studio.edit {
                                    it.copy(
                                        presets =
                                            it.presets.map { item ->
                                                if (item.id == p.id) p.copy(favorite = !p.favorite)
                                                else item
                                            }
                                    )
                                }
                            }) {
                                Icon(
                                    Icons.Default.Star,
                                    "Favorite",
                                    tint = if (p.favorite) Mint else Dim,
                                )
                            }
                            TextButton({
                                Studio.edit { it.copy(selected = p.id) }
                                vm.screen.value = 0
                            }) {
                                Text("Use")
                            }
                        }
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            IconButton({ vm.draft.value = p }) { Icon(Icons.Default.Edit, "Edit") }
                            IconButton({ move(-1) }, enabled = index > 0) {
                                Icon(Icons.Default.KeyboardArrowUp, "Move up")
                            }
                            IconButton({ move(1) }, enabled = index < s.presets.lastIndex) {
                                Icon(Icons.Default.KeyboardArrowDown, "Move down")
                            }
                            TextButton({
                                vm.draft.value =
                                    p.copy(
                                        id = uid(),
                                        name = p.name + " copy",
                                        created = System.currentTimeMillis(),
                                    )
                            }) {
                                Text("Copy")
                            }
                            IconButton({ delete = p }) { Icon(Icons.Default.Delete, "Delete") }
                        }
                    }
                }
                HorizontalDivider(color = Panel)
            }
        }
    }
    delete?.let { p ->
        AlertDialog(
            { delete = null },
            title = { Text("Delete ${p.name}?") },
            text = { Text("Queued exports keep their copy.") },
            confirmButton = {
                TextButton({
                    Studio.edit {
                        it.copy(
                            presets = it.presets - p,
                            selected = if (it.selected == p.id) "" else it.selected,
                        )
                    }
                    delete = null
                }) {
                    Text("Delete")
                }
            },
            dismissButton = { TextButton({ delete = null }) { Text("Keep") } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PresetSheet(initial: Preset, vm: StudioModel, opt: Options) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var p by remember(initial.id) { mutableStateOf(initial) }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var movie by remember { mutableStateOf<File?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var still by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(p.keyed, p.color, p.similarity, p.softness, p.spill) {
        delay(180)
        try {
            still = vm.engine.poster(p)
        } catch (e: Exception) {
            if (e !is CancellationException) error = e.message.orEmpty()
        }
    }
    ModalBottomSheet({ vm.draft.value = null }, sheetState = sheet) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).imePadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Overlay", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                TextButton(
                    enabled = !busy,
                    onClick = {
                        scope.launch {
                            busy = true
                            val file = File(context.cacheDir, uid() + ".mp4")
                            try {
                                p.validate()
                                vm.engine.preview(p, opt, file)
                                movie = file
                            } catch (e: Exception) {
                                file.delete()
                                error = e.message.orEmpty()
                            } finally {
                                busy = false
                            }
                        }
                    },
                ) {
                    Text(if (busy) "Rendering…" else "Preview 8s")
                }
                Button({
                    try {
                        p.validate()
                        val saved =
                            p.copy(name = p.name.trim(), modified = System.currentTimeMillis())
                        Studio.edit { s ->
                            val list =
                                if (s.presets.any { it.id == p.id })
                                    s.presets.map { if (it.id == p.id) saved else it }
                                else s.presets + saved
                            s.copy(presets = list, selected = p.id)
                        }
                        vm.draft.value = null
                    } catch (e: Exception) {
                        error = e.message.orEmpty()
                    }
                }) {
                    Text("Save")
                }
            }
            val (w, h) = opt.dimensions(p.media)
            val (ow, oh) = Graph.overlaySize(p, w, h)
            Box(
                Modifier.fillMaxWidth().height(204.dp).background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                BoxWithConstraints(
                    Modifier.aspectRatio(w.toFloat() / h)
                        .background(Color(0xff394252))
                        .clip(RoundedCornerShape(2.dp))
                        .pointerInput(w, h) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val (a, b) = Graph.overlaySize(p, w, h)
                                fun move(f: Float, dx: Float, space: Float) =
                                    if (kotlin.math.abs(space) < 1) f
                                    else (f + dx / space).coerceIn(0f, 1f)
                                p =
                                    p.copy(
                                        x = move(p.x, pan.x, size.width * (1 - a.toFloat() / w)),
                                        y = move(p.y, pan.y, size.height * (1 - b.toFloat() / h)),
                                        scale = (p.scale * zoom).coerceIn(.1f, 2f),
                                    )
                            }
                        }
                ) {
                    val width = maxWidth * ow / w
                    val height = maxHeight * oh / h
                    still?.let {
                        Image(
                            it.asImageBitmap(),
                            "Overlay",
                            Modifier.offset((maxWidth - width) * p.x, (maxHeight - height) * p.y)
                                .wrapContentSize(Alignment.TopStart, unbounded = true)
                                .requiredSize(width, height),
                            alpha = p.opacity,
                            contentScale = ContentScale.FillBounds,
                        )
                    }
                }
            }
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            Column(
                Modifier.weight(1f, false)
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 32.dp)
            ) {
                OutlinedTextField(
                    p.name,
                    {
                        p = p.copy(name = it.take(64))
                        error = ""
                    },
                    Modifier.fillMaxWidth(),
                    label = { Text("Preset name") },
                    singleLine = true,
                )
                Text(
                    "${p.media.ms/1000f}s  •  " +
                        when {
                            p.media.ms > 8000 -> "Trim to first 8 seconds"
                            p.media.ms == 8000L -> "8 second overlay"
                            else -> "Choose how to fill 8 seconds"
                        },
                    color = Dim,
                    modifier = Modifier.padding(top = 10.dp),
                )
                if (p.media.ms < 8000) {
                    if (p.media.alpha)
                        Text(
                            "Hold last frame • reimport a longer animation to replace",
                            color = Dim,
                        )
                    else
                        Choices(
                            listOf("Hold last frame", "Loop"),
                            if (p.loop) "Loop" else "Hold last frame",
                        ) {
                            p = p.copy(loop = it == "Loop")
                        }
                }
                Choices(Mode.entries.map { it.name }, p.mode.name) {
                    p = p.copy(mode = Mode.valueOf(it))
                    error = ""
                }
                if (p.mode == Mode.Auto)
                    Text(
                        when {
                            p.media.alpha -> "RGBA transparency"
                            p.keyed -> "Green background detected"
                            else -> "Opaque video • choose Green to key manually"
                        },
                        color = Dim,
                    )
                if (p.keyed) {
                    OutlinedTextField(
                        p.color,
                        {
                            p = p.copy(color = it.take(6))
                            error = ""
                        },
                        label = { Text("Key color • RRGGBB") },
                        singleLine = true,
                    )
                    Adjust("Similarity", p.similarity, .01f..1f) { p = p.copy(similarity = it) }
                    Adjust("Softness", p.softness) { p = p.copy(softness = it) }
                    Adjust("Green spill", p.spill) { p = p.copy(spill = it) }
                }
                Text("Drag or pinch the preview", color = Dim)
                Choices(
                    listOf("Reset", "Top", "Center", "Lower third", "Bottom", "Full screen"),
                    "",
                ) {
                    p =
                        when (it) {
                            "Reset" -> p.copy(scale = 1f, x = .5f, y = .5f)
                            "Full screen" ->
                                p.copy(
                                    scale =
                                        maxOf(w * p.scale / ow, h * p.scale / oh).coerceIn(.1f, 2f),
                                    x = .5f,
                                    y = .5f,
                                )
                            else ->
                                p.copy(
                                    x = .5f,
                                    y =
                                        when (it) {
                                            "Top" -> 0f
                                            "Bottom" -> 1f
                                            "Lower third" -> .8f
                                            else -> .5f
                                        },
                                )
                        }
                }
                Adjust("Scale", p.scale, .1f..2f) { p = p.copy(scale = it) }
                Adjust("Horizontal", p.x) { p = p.copy(x = it) }
                Adjust("Vertical", p.y) { p = p.copy(y = it) }
                Adjust("Opacity", p.opacity) { p = p.copy(opacity = it) }
                Adjust("Volume", p.volume) { p = p.copy(volume = it) }
            }
        }
    }
    movie?.let { file ->
        DisposableEffect(file) { onDispose { file.delete() } }
        Dialog({ movie = null }) {
            Column {
                Playback(file.path, Modifier.fillMaxWidth().weight(1f))
                Primary("Close", { movie = null })
            }
        }
    }
}
