package com.hookstudio.editor

import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.AtomicFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.gson.Gson
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*

// One writer for the activity and service. Superseded slider changes can be coalesced.
object Studio {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val changes = Channel<Pair<Long, Session>>(Channel.CONFLATED)
    private var revision = 0L
    private val saved = MutableStateFlow(0L)
    val state = MutableStateFlow(Session())
    val ready = MutableStateFlow(false)
    val progress = MutableStateFlow<Pair<String, Float>?>(null)
    val messages = Channel<String>(Channel.UNLIMITED)
    private var freshOnLoad = false
    private var started = false

    @Synchronized
    fun init(context: Context, newTask: Boolean = false) {
        // A foreground export may outlive the activity and keep this process alive.
        if (newTask) {
            if (ready.value) edit { it.freshEditor() } else freshOnLoad = true
        }
        if (started) return
        started = true
        val file = AtomicFile(File(context.filesDir, "studio.json"))
        scope.launch {
            val gson = Gson()
            if (file.baseFile.exists() || File(file.baseFile.path + ".bak").exists()) {
                try {
                    state.value =
                        gson.fromJson(String(file.readFully()), Session::class.java).recover()
                } catch (e: Exception) {
                    messages.send("Could not read session. Back up app data before retrying.")
                    return@launch
                }
            }
            synchronized(this@Studio) {
                if (freshOnLoad) {
                    val loaded = state.value
                    val clean = loaded.freshEditor()
                    if (loaded != clean) {
                        state.value = clean
                        changes.trySend(++revision to clean)
                    }
                }
                ready.value = true
            }
            for ((n, s) in changes) {
                try {
                    val stream = file.startWrite()
                    try {
                        stream.write(gson.toJson(s).toByteArray())
                        file.finishWrite(stream)
                    } catch (e: Exception) {
                        file.failWrite(stream)
                        throw e
                    }
                    saved.value = n
                } catch (e: Exception) {
                    messages.trySend("Cannot save session. Free storage space and try again.")
                }
            }
        }
    }

    @Synchronized
    fun edit(f: (Session) -> Session): Long {
        check(ready.value)
        val s = f(state.value)
        state.value = s
        changes.trySend(++revision to s)
        return revision
    }

    suspend fun persisted(n: Long) = withTimeout(15000) { saved.first { it >= n } }

    fun job(id: String, f: (Export) -> Export) = edit { s ->
        s.copy(jobs = s.jobs.map { if (it.id == id) f(it) else it })
    }
}

class StudioModel(app: Application) : AndroidViewModel(app) {
    val engine = Renderer(app)
    val draft = MutableStateFlow<Preset?>(null)
    val importing = MutableStateFlow("")
    val screen = MutableStateFlow(0)

    init {
        Studio.init(app)
    }

    fun changeClip(f: (Clip) -> Clip) {
        Studio.edit { s ->
            s.copy(clips = s.clips.mapIndexed { i, c -> if (i == s.current) f(c) else c })
        }
    }

    fun import(uris: List<Uri>, overlay: Boolean) {
        if (uris.isEmpty() || importing.value.isNotEmpty()) return
        val context = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            try {
                uris.forEachIndexed { i, uri ->
                    importing.value = "Checking ${i+1} of ${uris.size}"
                    val file = File(context.filesDir, uid())
                    try {
                        val resolver = context.contentResolver
                        val name =
                            resolver
                                .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                                ?.use { if (it.moveToFirst()) it.getString(0) else null }
                                ?.take(128) ?: "Video"
                        require(uri.scheme == "content")
                        requireNotNull(resolver.openInputStream(uri)).use { input ->
                            file.outputStream().use { out ->
                                val buf = ByteArray(256 * 1024)
                                while (true) {
                                    ensureActive()
                                    val count = input.read(buf)
                                    if (count < 0) break
                                    require(file.usableSpace > 128L * 1024 * 1024) {
                                        "Free more storage before importing"
                                    }
                                    out.write(buf, 0, count)
                                }
                            }
                        }
                        val media = engine.inspect(file, name, overlay)
                        if (overlay) draft.value = Preset(media, name.substringBeforeLast('.'))
                        else
                            Studio.edit { s ->
                                ensureActive()
                                val clip = Clip(media)
                                s.copy(
                                    clips = s.clips + clip,
                                    current =
                                        if (s.clips.all { it.queued }) s.clips.size else s.current,
                                )
                            }
                    } catch (e: Exception) {
                        file.delete()
                        File(file.path + ".png").delete()
                        if (e is CancellationException) throw e
                        Studio.messages.trySend(
                            "Skipped item ${i+1} • ${e.message ?: "Unsupported video"}"
                        )
                    }
                }
            } finally {
                importing.value = ""
            }
        }
    }
}
