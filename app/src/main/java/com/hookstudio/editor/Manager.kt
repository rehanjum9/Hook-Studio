package com.hookstudio.editor

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import java.io.File
import kotlinx.coroutines.*

@Composable
fun Exports(s: Session) {
    val context = LocalContext.current
    val progress by Studio.progress.collectAsState()
    val completed = s.jobs.count { it.status == Status.Completed }
    Column {
        Text(
            "${s.jobs.size} total   •   $completed done   •   ${s.jobs.count{it.status==Status.Failed}} failed"
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${s.jobs.count{it.status.active}} active   •   ${s.jobs.count{it.status==Status.Waiting}} waiting",
                Modifier.weight(1f),
                color = Dim,
            )
            TextButton({
                Studio.edit { it.copy(paused = !s.paused) }
                if (s.paused && Studio.state.value.waiting != null) ExportService.start(context)
            }) {
                Text(if (s.paused) "Resume queue" else "Pause queue")
            }
        }
        if (s.paused) Text("Active export will finish. New jobs will wait.", color = Dim)
        if (s.jobs.isEmpty())
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Your queued videos will appear here.", color = Dim)
            }
        LazyColumn {
            items(s.jobs, key = { it.id }) { job ->
                val (w, h) = job.options.dimensions(job.clip.media)
                HorizontalDivider(color = Panel)
                Row(Modifier.padding(vertical = 14.dp)) {
                    Thumb(
                        job.clip.media,
                        Modifier.size(60.dp, 80.dp).clip(RoundedCornerShape(8.dp)),
                    )
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(
                            job.filename,
                            fontSize = 13.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "${job.preset.name} • ${job.clip.length/1000f}s → ${job.clip.total/1000f}s",
                            color = Dim,
                            fontSize = 13.sp,
                        )
                        Text(
                            "$w × $h  •  ${job.options.fps} fps  •  ${job.status}",
                            fontSize = 12.sp,
                            color =
                                when (job.status) {
                                    Status.Completed -> Color(0xff34c759)
                                    Status.Failed -> MaterialTheme.colorScheme.error
                                    else -> Mint
                                },
                        )
                        if (job.status.active) {
                            val fraction =
                                progress
                                    ?.takeIf {
                                        it.first == job.id && job.status == Status.Processing
                                    }
                                    ?.second
                            if (fraction == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                            else {
                                val value by animateFloatAsState(fraction, label = "Encoded time")
                                LinearProgressIndicator(
                                    { if (s.options.reduced) fraction else value },
                                    Modifier.fillMaxWidth(),
                                )
                                Text("${(fraction*100).toInt()}%", fontSize = 12.sp)
                            }
                        }
                        if (job.error.isNotBlank())
                            Text(
                                job.error,
                                color = MaterialTheme.colorScheme.error,
                                fontSize = 12.sp,
                            )
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            if (job.status == Status.Completed) {
                                fun open(share: Boolean) {
                                    val uri = Uri.parse(job.uri)
                                    val intent =
                                        if (share)
                                            Intent(Intent.ACTION_SEND)
                                                .setType("video/mp4")
                                                .putExtra(Intent.EXTRA_STREAM, uri)
                                        else
                                            Intent(Intent.ACTION_VIEW)
                                                .setDataAndType(uri, "video/mp4")
                                    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    runCatching {
                                            context.startActivity(
                                                Intent.createChooser(intent, job.filename)
                                            )
                                        }
                                        .onFailure {
                                            Studio.messages.trySend(
                                                "Cannot open this video. Check Gallery."
                                            )
                                        }
                                }
                                TextButton({ open(false) }) { Text("Play") }
                                TextButton({ open(true) }) { Text("Share") }
                            }
                            if (job.status.pending && job.status != Status.Saving)
                                TextButton({
                                    Studio.job(job.id) {
                                        if (it.status == Status.Saving) it
                                        else it.copy(status = Status.Cancelled)
                                    }
                                }) {
                                    Text("Cancel")
                                }
                            if (job.status.retryable)
                                TextButton({
                                    Studio.job(job.id) {
                                        it.copy(status = Status.Waiting, error = "", tries = 0)
                                    }
                                    if (!s.paused) ExportService.start(context)
                                }) {
                                    Text("Retry")
                                }
                            if (!job.status.active)
                                TextButton({
                                    Studio.edit {
                                        it.copy(
                                            jobs =
                                                it.jobs.filterNot { j ->
                                                    j.id == job.id && !j.status.active
                                                }
                                        )
                                    }
                                }) {
                                    Text("Remove")
                                }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Section(name: String) {
    Text(
        name,
        Modifier.padding(top = 22.dp, bottom = 10.dp),
        color = Mint,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun Toggle(label: String, value: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontSize = 15.sp)
        Switch(value, change)
    }
}

@Composable
fun Settings(s: Session, idle: Boolean) {
    val context = LocalContext.current
    val o = s.options
    fun set(v: Options) {
        Studio.edit { it.copy(options = v) }
    }
    val scope = rememberCoroutineScope()
    var storage by remember { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(refresh, idle) {
        storage =
            withContext(Dispatchers.IO) {
                fun size(files: List<File>) = files.sumOf { it.length() } / 1048576
                val presets = s.presets.map { File(it.media.path) }.distinct()
                val cache = context.cacheDir.listFiles().orEmpty().toList()
                "Presets ${size(presets)} MB   •   Cache ${size(cache)} MB"
            }
    }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        Section("Editing")
        Text("Default hook  ${o.duration/1000f}s")
        Slider(
            o.duration.toFloat(),
            { set(o.copy(duration = (it.toInt() + 50) / 100 * 100)) },
            valueRange = 3000f..6000f,
            steps = 29,
        )
        Toggle("Remember hook duration", o.remember) { set(o.copy(remember = it)) }
        Toggle("Auto load next clip", o.next) { set(o.copy(next = it)) }
        Toggle("Remember last preset", o.last) { set(o.copy(last = it)) }
        Toggle("Timeline haptics", o.haptic) { set(o.copy(haptic = it)) }
        Section("MP4 export")
        Choices(
            listOf("720p", "1080p", "Original"),
            if (o.size == 0) "Original" else "${o.size}p",
        ) {
            set(o.copy(size = it.removeSuffix("p").toIntOrNull() ?: 0))
        }
        Choices(listOf("24 fps", "25 fps", "30 fps", "60 fps"), "${o.fps} fps") {
            set(o.copy(fps = it.take(2).toInt()))
        }
        Choices(listOf("Standard", "High", "Very high"), o.quality) { set(o.copy(quality = it)) }
        Choices(listOf("9:16", "16:9", "1:1", "4:5", "Original"), o.aspect) {
            set(o.copy(aspect = it))
        }
        Choices(listOf("Fit", "Fill / crop"), o.fit) { set(o.copy(fit = it)) }
        OutlinedTextField(
            o.prefix,
            { set(o.copy(prefix = it.take(36))) },
            Modifier.fillMaxWidth(),
            label = { Text("Filename prefix") },
            singleLine = true,
        )
        Toggle("Try hardware encoding", o.hardware) { set(o.copy(hardware = it)) }
        Toggle("Preset subfolders", o.albums) { set(o.copy(albums = it)) }
        Section("Background processing")
        Toggle("Start next job when minimized", o.background) { set(o.copy(background = it)) }
        Toggle("Retry failures once", o.retry) { set(o.copy(retry = it)) }
        Toggle("Notify when queue finishes", o.notify) { set(o.copy(notify = it)) }
        Section("Appearance")
        Toggle("Reduce animations", o.reduced) { set(o.copy(reduced = it)) }
        Section("Storage")
        Text(storage, color = Dim)
        TextButton(
            enabled = idle && s.jobs.none { it.status.pending },
            onClick = {
                scope.launch(Dispatchers.IO) {
                    val now = Studio.state.value
                    val keep =
                        (now.clips.map { it.media.path } +
                                now.presets.map { it.media.path } +
                                now.jobs.flatMap {
                                    listOf(it.clip.media.path, it.preset.media.path)
                                })
                            .toSet()
                    val id = Regex("[a-f0-9-]{36}(\\.png)?")
                    val cutoff = System.currentTimeMillis() - 60000
                    context.filesDir
                        .listFiles()
                        ?.filter {
                            id.matches(it.name) &&
                                it.lastModified() < cutoff &&
                                it.path.removeSuffix(".png") !in keep
                        }
                        ?.forEach { it.delete() }
                    context.cacheDir
                        .listFiles()
                        ?.filter { it.name.endsWith(".mp4") && it.lastModified() < cutoff }
                        ?.forEach { it.delete() }
                    withContext(Dispatchers.Main) { refresh++ }
                }
            },
        ) {
            Text("Clear unused imports and previews")
        }
        Section("Hook Studio  •  1.0.0")
        Text(
            "Select. Create. Export. Repeat.\n\nPrivate and offline. Files stay on this device. Video support depends on Android codecs. Use H.264/AAC MP4 for video and RGBA APNG for animated transparency.\n\nAndroidX and Gson • Apache 2.0\nFFmpeg 7.1.5 and x264 • GPLv2 or later",
            color = Dim,
        )
    }
}
