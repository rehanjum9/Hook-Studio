package com.hookstudio.editor

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.*
import android.provider.MediaStore
import java.io.File
import kotlin.coroutines.resume
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

class ExportService : Service() {
    companion object {
        fun start(context: Context) {
            try {
                context.startForegroundService(Intent(context, ExportService::class.java))
            } catch (e: RuntimeException) {
                Studio.messages.trySend(
                    "Cannot start background export. Reopen Hook Studio and resume."
                )
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val manager by lazy { getSystemService(NotificationManager::class.java) }
    private var worker: Job? = null
    private var current: String? = null

    private fun notification(text: String, active: Boolean = true): Notification {
        val open =
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java).putExtra("exports", true),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        return Notification.Builder(this, "queue")
            .setSmallIcon(R.drawable.mark)
            .setContentTitle("Hook Studio")
            .setContentText(text)
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .setOngoing(active)
            .setAutoCancel(!active)
            .build()
    }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Studio.init(applicationContext)
        if (worker?.isActive == true) return START_NOT_STICKY
        manager.createNotificationChannel(
            NotificationChannel("queue", "Exports", NotificationManager.IMPORTANCE_LOW)
        )
        val n = notification("Preparing queue")
        try {
            when {
                Build.VERSION.SDK_INT >= 35 ->
                    startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING)
                Build.VERSION.SDK_INT >= 29 ->
                    startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
                else -> startForeground(1, n)
            }
        } catch (e: RuntimeException) {
            Studio.messages.trySend("Android restricted background work. Resume later.")
            stopSelf()
            return START_NOT_STICKY
        }
        worker =
            scope.launch {
                try {
                    Studio.ready.first { it }
                    val engine = Renderer(applicationContext)
                    var ran = false
                    while (isActive) {
                        val s = Studio.state.value
                        val job = s.waiting ?: break
                        current = job.id
                        ran = true
                        manager.notify(
                            1,
                            notification("Exporting • ${s.jobs.count{it.status.pending}} remaining"),
                        )
                        process(engine, job)
                        current = null
                    }
                    val s = Studio.state.value
                    if (ran && s.options.notify && s.jobs.none { it.status.pending })
                        manager.notify(
                            2,
                            notification(
                                "Queue finished • ${s.jobs.count{it.status==Status.Failed}} failed",
                                false,
                            ),
                        )
                } catch (e: Exception) {
                    if (e !is CancellationException)
                        Studio.messages.trySend(e.message ?: "Queue stopped")
                } finally {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        return START_NOT_STICKY
    }

    private suspend fun process(engine: RenderEngine, job: Export) = supervisorScope {
        val id = job.id
        val temp = File(cacheDir, "$id.part.mp4")
        fun stopped() = Studio.state.value.jobs.find { it.id == id }?.status == Status.Cancelled
        fun status(value: Status) =
            Studio.job(id) {
                if (it.status == Status.Cancelled) it else it.copy(status = value, error = "")
            }
        try {
            Studio.persisted(status(Status.Preparing))
            if (stopped()) return@supervisorScope
            status(Status.Processing)
            val render =
                async(Dispatchers.IO) {
                    engine.render(job, temp) { Studio.progress.value = id to it }
                }
            val watcher = launch {
                Studio.state.first { stopped() }
                render.cancel()
            }
            try {
                render.await()
            } finally {
                watcher.cancel()
            }
            if (stopped()) return@supervisorScope
            Studio.persisted(status(Status.Saving))
            val result = withContext(Dispatchers.IO) { publish(job, temp) }
            val published =
                Studio.job(id) { it.copy(status = Status.Completed, uri = result.toString()) }
            // Gallery has already committed this file. Never schedule an automatic
            // duplicate if only the history write times out.
            try {
                Studio.persisted(published)
            } catch (_: TimeoutCancellationException) {
                Studio.messages.trySend("Saved to Gallery. Could not update export history.")
            }
        } catch (e: Exception) {
            if (!stopped()) {
                if (e is CancellationException && e !is TimeoutCancellationException) {
                    status(Status.Interrupted)
                    throw e
                }
                Studio.job(id) {
                    it.failure(e.message ?: "Export failed. Check storage and codecs.")
                }
            }
        } finally {
            Studio.progress.value = null
            temp.delete()
        }
    }

    private suspend fun publish(job: Export, temp: File): Uri {
        val album = "Hook Studio" + if (job.options.albums) "/" + safe(job.preset.name) else ""
        if (Build.VERSION.SDK_INT >= 29) {
            val values =
                ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, job.filename)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/$album")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
            val uri =
                checkNotNull(
                    contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                )
            try {
                checkNotNull(contentResolver.openOutputStream(uri)).use { out ->
                    temp.inputStream().use { check(it.copyTo(out) == temp.length()) }
                }
                contentResolver.openFileDescriptor(uri, "r")!!.use {
                    check(it.statSize == temp.length())
                }
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                check(contentResolver.update(uri, values, null, null) == 1)
                return uri
            } catch (e: Exception) {
                contentResolver.delete(uri, null, null)
                throw e
            }
        }
        @Suppress("DEPRECATION")
        val folder =
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), album)
        folder.mkdirs()
        val target = File(folder, job.filename)
        val partial = File(folder, ".${job.id}.partial")
        try {
            temp.copyTo(partial, true)
            check(!target.exists() && partial.renameTo(target)) {
                "Cannot publish to Movies. Check space and access."
            }
        } finally {
            partial.delete()
        }
        return withTimeout(30000) {
            suspendCancellableCoroutine { cont ->
                MediaScannerConnection.scanFile(
                    this@ExportService,
                    arrayOf(target.path),
                    arrayOf("video/mp4"),
                ) { _, uri ->
                    if (uri != null) cont.resume(uri)
                    else
                        cont.resumeWith(
                            Result.failure(IllegalStateException("Gallery scan failed"))
                        )
                }
            }
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        Studio.edit { it.copy(paused = true) }
        scope.cancel()
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        current?.let { id ->
            Studio.job(id) { if (it.status.active) it.copy(status = Status.Interrupted) else it }
        }
        super.onDestroy()
    }
}
