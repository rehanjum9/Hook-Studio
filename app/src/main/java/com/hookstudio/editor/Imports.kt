package com.hookstudio.editor

import android.Manifest.permission.*
import android.content.ContentResolver
import android.content.ContentUris
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.MediaStore.Video.Media as VideoTable
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import kotlinx.coroutines.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberImports(vm: StudioModel): (Boolean) -> Unit {
    val ctx = LocalContext.current
    var menu by rememberSaveable { mutableStateOf(false) }
    var overlay by rememberSaveable { mutableStateOf(false) }
    var albums by rememberSaveable { mutableStateOf(false) }
    fun receive(uris: List<Uri>) {
        vm.import(uris.distinct(), overlay)
    }
    val videos = rememberLauncherForActivityResult(PickMultipleVisualMedia()) { receive(it) }
    val one =
        rememberLauncherForActivityResult(PickVisualMedia()) { it?.let { receive(listOf(it)) } }
    val legacy = rememberLauncherForActivityResult(GetMultipleContents()) { receive(it) }
    val single = rememberLauncherForActivityResult(GetContent()) { it?.let { receive(listOf(it)) } }
    val files = rememberLauncherForActivityResult(OpenMultipleDocuments()) { receive(it) }
    val presetFile =
        rememberLauncherForActivityResult(OpenDocument()) { it?.let { receive(listOf(it)) } }
    val permissions =
        when {
            Build.VERSION.SDK_INT >= 34 ->
                arrayOf(READ_MEDIA_VIDEO, READ_MEDIA_VISUAL_USER_SELECTED)
            Build.VERSION.SDK_INT >= 33 -> arrayOf(READ_MEDIA_VIDEO)
            else -> arrayOf(READ_EXTERNAL_STORAGE)
        }
    fun granted(p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    val allow =
        rememberLauncherForActivityResult(RequestMultiplePermissions()) {
            if (permissions.any(::granted)) albums = true
            else {
                albums = false
                menu = true
                Studio.messages.trySend(
                    "Use Photos or Files to select videos without library access."
                )
            }
        }
    fun documents() {
        menu = false
        try {
            if (overlay) presetFile.launch(arrayOf("video/*", "image/png", "image/apng"))
            else files.launch(arrayOf("video/*"))
        } catch (e: android.content.ActivityNotFoundException) {
            Studio.messages.trySend("No file picker available. Try Photos or Gallery.")
        }
    }
    fun gallery(png: Boolean = false) {
        menu = false
        try {
            if (PickVisualMedia.isPhotoPickerAvailable(ctx)) {
                val request =
                    PickVisualMediaRequest(
                        if (png) PickVisualMedia.SingleMimeType("image/png")
                        else PickVisualMedia.VideoOnly
                    )
                if (overlay) one.launch(request) else videos.launch(request)
            } else if (overlay) single.launch(if (png) "image/png" else "video/*")
            else legacy.launch("video/*")
        } catch (e: android.content.ActivityNotFoundException) {
            documents()
        } catch (e: SecurityException) {
            documents()
        }
    }
    if (menu)
        ModalBottomSheet(
            { menu = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(
                Modifier.fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp)
            ) {
                Text(
                    if (overlay) "Add a preset" else "Import videos",
                    style = MaterialTheme.typography.titleLarge,
                )
                Spacer(Modifier.height(16.dp))
                Primary("Photos & Gallery") { gallery() }
                if (overlay)
                    TextButton({ gallery(true) }, Modifier.fillMaxWidth()) {
                        Text("PNG from Photos")
                    }
                TextButton(
                    {
                        menu = false
                        if (permissions.any(::granted)) albums = true else allow.launch(permissions)
                    },
                    Modifier.fillMaxWidth(),
                ) {
                    Text("Device folders")
                }
                Text(
                    "Browse video albums on this phone. Requires video access.",
                    color = Dim,
                    fontSize = 12.sp,
                )
                HorizontalDivider(Modifier.padding(vertical = 10.dp))
                OutlinedButton({ documents() }, Modifier.fillMaxWidth()) {
                    Text(if (overlay) "Files • video, PNG or APNG" else "Files")
                }
            }
        }
    if (albums)
        DeviceFolders(
            overlay,
            permissions.size > 1 && !granted(permissions.first()),
            {
                albums = false
                allow.launch(permissions)
            },
            {
                albums = false
                menu = true
            },
            {
                albums = false
                receive(it)
            },
        )
    return { preset ->
        overlay = preset
        menu = true
    }
}

internal data class LocalVideo(val uri: Uri, val folder: String, val album: String, val ms: Long)

internal fun listDeviceVideos(resolver: ContentResolver): List<LocalVideo> {
    val fields =
        arrayOf(
            VideoTable._ID,
            VideoTable.BUCKET_ID,
            VideoTable.BUCKET_DISPLAY_NAME,
            VideoTable.DURATION,
        )
    val collection = VideoTable.EXTERNAL_CONTENT_URI
    return buildList {
        resolver.query(collection, fields, null, null, VideoTable.DATE_ADDED + " DESC")?.use { rows
            ->
            while (rows.moveToNext()) {
                val uri = ContentUris.withAppendedId(collection, rows.getLong(0))
                add(
                    LocalVideo(
                        uri,
                        rows.getString(1) ?: "",
                        rows.getString(2) ?: "Videos",
                        rows.getLong(3),
                    )
                )
            }
        }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
private val galleryIO = Dispatchers.IO.limitedParallelism(3)

@Suppress("DEPRECATION")
@Composable
private fun Cover(video: LocalVideo, modifier: Modifier) {
    val resolver = LocalContext.current.contentResolver
    val cover by
        produceState<ImageBitmap?>(null, video.uri) {
            value =
                withContext(galleryIO) {
                    runCatching {
                            if (Build.VERSION.SDK_INT >= 29)
                                resolver.loadThumbnail(video.uri, Size(260, 260), null)
                            else
                                MediaStore.Video.Thumbnails.getThumbnail(
                                    resolver,
                                    ContentUris.parseId(video.uri),
                                    MediaStore.Video.Thumbnails.MINI_KIND,
                                    null,
                                )
                        }
                        .getOrNull()
                        ?.asImageBitmap()
                }
        }
    Box(
        modifier.clip(RoundedCornerShape(8.dp)).background(Panel),
        contentAlignment = Alignment.Center,
    ) {
        cover?.let {
            Image(it, video.album, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } ?: Icon(Icons.Default.PlayArrow, "Video")
    }
}

@Composable
private fun DeviceFolders(
    single: Boolean,
    partial: Boolean,
    reselect: () -> Unit,
    back: () -> Unit,
    done: (List<Uri>) -> Unit,
) {
    val resolver = LocalContext.current.contentResolver
    var folders by remember { mutableStateOf<Map<String, List<LocalVideo>>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var album by remember { mutableStateOf<String?>(null) }
    val selected = remember { mutableStateListOf<Uri>() }
    LaunchedEffect(resolver) {
        try {
            folders =
                withContext(Dispatchers.IO) { listDeviceVideos(resolver).groupBy { it.folder } }
        } catch (e: Exception) {
            ensureActive()
            failed = true
        }
    }
    val items = folders?.get(album)
    fun up() {
        if (album != null) album = null else back()
    }
    Dialog(::up, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(color = Ink, modifier = Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().padding(horizontal = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(::up) { Icon(Icons.Default.KeyboardArrowLeft, "Back") }
                    Text(
                        items?.firstOrNull()?.album ?: "Device folders",
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                    )
                    if (!single)
                        TextButton({ done(selected.toList()) }, enabled = selected.isNotEmpty()) {
                            Text("Add (${selected.size})")
                        }
                }
                if (partial) TextButton(reselect) { Text("Limited access • Select more videos") }
                when {
                    failed -> Text("Cannot read videos. Go back to use Photos or Files.")
                    folders == null -> CircularProgressIndicator()
                    folders!!.isEmpty() ->
                        Text("No accessible videos. Go back to use Photos or Files.")
                    items == null ->
                        LazyColumn {
                            items(folders!!.values.toList(), key = { it.first().folder }) { group ->
                                Row(
                                    Modifier.fillMaxWidth()
                                        .clickable { album = group.first().folder }
                                        .padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Cover(group.first(), Modifier.size(72.dp))
                                    Column(Modifier.padding(start = 16.dp)) {
                                        Text(group.first().album)
                                        Text(group.size.toString(), color = Dim)
                                    }
                                }
                            }
                        }
                    else ->
                        LazyVerticalGrid(
                            GridCells.Adaptive(102.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            items(items, key = { it.uri.toString() }) { video ->
                                val rank = selected.indexOf(video.uri)
                                Box(
                                    Modifier.aspectRatio(1f).clickable {
                                        if (single) done(listOf(video.uri))
                                        else if (rank >= 0) selected.remove(video.uri)
                                        else selected.add(video.uri)
                                    }
                                ) {
                                    Cover(video, Modifier.fillMaxSize())
                                    Text(
                                        stamp(video.ms).substringBefore('.'),
                                        Modifier.align(Alignment.BottomStart)
                                            .background(Color.Black.copy(.65f))
                                            .padding(4.dp),
                                        fontSize = 11.sp,
                                    )
                                    if (rank >= 0)
                                        Text(
                                            (rank + 1).toString(),
                                            Modifier.align(Alignment.TopEnd)
                                                .background(Mint, RoundedCornerShape(6.dp))
                                                .padding(6.dp),
                                            color = Ink,
                                        )
                                }
                            }
                        }
                }
            }
        }
    }
}
