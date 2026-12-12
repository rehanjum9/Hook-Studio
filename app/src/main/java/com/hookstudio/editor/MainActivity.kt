package com.hookstudio.editor

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.first

val Mint = Color(0xff00d4c5)
val Gold = Color(0xffffd54a)
val Dim = Color(0xffa1a1aa)
val Panel = Color(0xff1c1c1e)
val Ink = Color(0xff101010)
private val scheme =
    darkColorScheme(
        primary = Mint,
        onPrimary = Ink,
        background = Ink,
        surface = Panel,
        surfaceContainer = Panel,
        surfaceContainerHigh = Color(0xff252527),
        secondaryContainer = Color(0xff113635),
        onBackground = Color(0xfff5f5f5),
        onSurface = Color(0xfff5f5f5),
        error = Color(0xffff645c),
    )

@Composable
fun Primary(title: String, action: () -> Unit) {
    Button(action, Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(14.dp)) {
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

class MainActivity : ComponentActivity() {
    private val model: StudioModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (intent.getBooleanExtra("exports", false)) model.screen.value = 2
        setContent { MaterialTheme(colorScheme = scheme) { StudioApp(model) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra("exports", false)) model.screen.value = 2
    }

    override fun onStart() {
        super.onStart()
        Studio.visible.value = true
        if (Studio.ready.value && Studio.state.value.waiting != null) ExportService.start(this)
    }

    override fun onStop() {
        Studio.visible.value = false
        super.onStop()
    }
}

@Composable
fun StudioApp(vm: StudioModel) {
    val context = LocalContext.current
    val s by Studio.state.collectAsStateWithLifecycle()
    val ready by Studio.ready.collectAsStateWithLifecycle()
    val tab by vm.screen.collectAsStateWithLifecycle()
    val draft by vm.draft.collectAsStateWithLifecycle()
    val importing by vm.importing.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    val add = rememberLauncherForActivityResult(OpenMultipleDocuments()) { vm.import(it, false) }
    val overlay =
        rememberLauncherForActivityResult(OpenDocument()) {
            it?.let { vm.import(listOf(it), true) }
        }
    fun enqueue() {
        val now = Studio.state.value
        if (now.clip == null || now.preset == null) return
        Studio.edit { it.enqueue() }
        if (!now.paused) ExportService.start(context)
    }
    val permission =
        rememberLauncherForActivityResult(RequestPermission()) { granted ->
            if (granted || Build.VERSION.SDK_INT >= 33) enqueue()
            else
                Studio.messages.trySend(
                    "Allow storage access to save videos to Movies on Android 8–9."
                )
        }
    var asked by remember { mutableStateOf(false) }
    val queue: () -> Unit = {
        val permissionName =
            when {
                Build.VERSION.SDK_INT <= 28 -> Manifest.permission.WRITE_EXTERNAL_STORAGE
                Build.VERSION.SDK_INT >= 33 && !asked -> Manifest.permission.POST_NOTIFICATIONS
                else -> null
            }
        if (
            permissionName != null &&
                context.checkSelfPermission(permissionName) != PackageManager.PERMISSION_GRANTED
        ) {
            asked = true
            permission.launch(permissionName)
        } else enqueue()
    }
    val import: () -> Unit = { if (importing.isEmpty()) add.launch(arrayOf("video/*")) }
    val preset: () -> Unit = {
        if (importing.isEmpty()) overlay.launch(arrayOf("video/*", "image/png", "image/apng"))
    }
    LaunchedEffect(Unit) {
        Studio.ready.first { it }
        if (Studio.state.value.waiting != null) ExportService.start(context)
    }
    LaunchedEffect(Unit) { for (msg in Studio.messages) snack.showSnackbar(msg) }
    BackHandler(tab != 0) { vm.screen.value = 0 }
    val tabs = listOf("Editor", "Presets", "Exports", "Settings")
    val icons =
        listOf(Icons.Default.Edit, Icons.Default.List, Icons.Default.Send, Icons.Default.Settings)
    Scaffold(
        snackbarHost = { SnackbarHost(snack) },
        bottomBar = {
            NavigationBar(containerColor = Ink, tonalElevation = 0.dp) {
                tabs.forEachIndexed { i, label ->
                    NavigationBarItem(
                        tab == i,
                        { vm.screen.value = i },
                        icon = { Icon(icons[i], null) },
                        label = { Text(label) },
                        colors =
                            NavigationBarItemDefaults.colors(
                                selectedIconColor = Mint,
                                selectedTextColor = Mint,
                                unselectedIconColor = Dim,
                                unselectedTextColor = Dim,
                            ),
                    )
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).padding(horizontal = 16.dp).fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().height(50.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (tab == 0) "Hook Studio" else tabs[tab],
                    Modifier.weight(1f),
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Bold,
                )
                if (tab == 0 && ready) {
                    val n = s.jobs.count { it.status.pending }
                    TextButton({ vm.screen.value = 2 }) {
                        Text(
                            if (s.paused) "Paused • $n" else "Queue • $n",
                            color = if (n > 0) Mint else Dim,
                        )
                    }
                    IconButton(import) { Icon(Icons.Default.Add, "Import videos", tint = Mint) }
                }
            }
            if (importing.isNotEmpty()) {
                Text(importing, color = Dim, fontSize = 12.sp)
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            if (!ready) CircularProgressIndicator()
            else
                Crossfade(
                    tab,
                    Modifier.weight(1f),
                    animationSpec = tween(if (s.options.reduced) 0 else 140),
                    label = "Sections",
                ) {
                    when (it) {
                        0 -> Editor(s, vm, import, preset, queue)
                        1 -> Library(s, vm, preset)
                        2 -> Exports(s)
                        else -> Settings(s, importing.isEmpty())
                    }
                }
        }
    }
    draft?.let { PresetSheet(it, vm, s.options) }
}
