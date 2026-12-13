package com.hookstudio.editor

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaMetadataRetriever
import android.os.Build
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.abs
import kotlinx.coroutines.*

interface RenderEngine {
    suspend fun render(job: Export, file: File, progress: (Float) -> Unit)
}

class Renderer(context: Context) : RenderEngine {
    private val binary = File(context.applicationInfo.nativeLibraryDir, "libhook.so")
    private val cache = context.cacheDir

    private suspend fun execute(args: List<String>, onTime: (Long) -> Unit = {}) =
        withContext(Dispatchers.IO) {
            check(binary.canExecute()) { "Install the full APK for a supported 64-bit device" }
            val process =
                ProcessBuilder(listOf(binary.path) + args).redirectErrorStream(true).start()
            // The pipe read can block even when its coroutine is cancelled.
            val guard = launch {
                try {
                    awaitCancellation()
                } finally {
                    process.destroyForcibly()
                }
            }
            try {
                var error = ""
                process.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach {
                        if (it.startsWith("out_time_us="))
                            it.substringAfter('=').toLongOrNull()?.let(onTime)
                        else if (!it.contains('=') && it.isNotBlank() && error.isEmpty())
                            error = it.take(200)
                    }
                }
                ensureActive()
                check(process.waitFor() == 0) {
                    error.ifEmpty { "Decode failed. Try H.264/AAC MP4 or RGBA APNG." }
                }
            } finally {
                guard.cancel()
                process.destroy()
            }
        }

    override suspend fun render(job: Export, file: File, progress: (Float) -> Unit) {
        require(file.parentFile!!.usableSpace > 128L * 1024 * 1024) {
            "Free space for video and gallery copy"
        }
        suspend fun attempt(name: String?) {
            execute(Graph.command(job, file.path, hardware = name)) {
                progress((it / (1000f * job.total)).coerceIn(0f, 1f))
            }
            validate(file, job)
        }
        val codec = hardwareEncoder(job)
        if (codec != null) {
            try {
                withTimeout(maxOf(180_000L, job.total * 3)) { attempt(codec) }
                return
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                // Some vendors advertise unsupported input layouts. Re-render from the original.
                file.delete()
                progress(0f)
            }
        }
        attempt(null)
    }

    private fun hardwareEncoder(job: Export): String? {
        if (Build.VERSION.SDK_INT < 29 || !job.options.hardware) return null
        val (w, h) = job.options.dimensions(job.clip.media)
        return runCatching {
                MediaCodecList(MediaCodecList.REGULAR_CODECS)
                    .codecInfos
                    .firstOrNull { codec ->
                        if (
                            !codec.isEncoder ||
                                !codec.isHardwareAccelerated ||
                                "video/avc" !in codec.supportedTypes
                        )
                            return@firstOrNull false
                        val caps = codec.getCapabilitiesForType("video/avc")
                        MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar in
                            caps.colorFormats &&
                            caps.videoCapabilities?.areSizeAndRateSupported(
                                w,
                                h,
                                job.options.fps.toDouble(),
                            ) == true
                    }
                    ?.name
            }
            .getOrNull()
    }

    suspend fun preview(p: Preset, opt: Options, file: File) {
        val sample = Export(Clip(p.media), p, opt.copy(size = 288, fps = 24, quality = "Standard"))
        execute(Graph.command(sample, file.path, true))
    }

    suspend fun still(media: Media, timeUs: Long) =
        withContext(Dispatchers.IO) {
            val temp = File.createTempFile("still", ".png", cache)
            try {
                execute(
                    listOf("-nostdin", "-loglevel", "error", "-y") +
                        Graph.stillInput(media, Freeze(timeUs)) +
                        listOf(
                            "-frames:v",
                            "1",
                            "-vf",
                            "scale=800:800:force_original_aspect_ratio=decrease,format=rgba",
                            "-threads",
                            "1",
                            "-update",
                            "1",
                            temp.path,
                        )
                )
                requireNotNull(BitmapFactory.decodeFile(temp.path)) { "Frame unavailable" }
            } finally {
                temp.delete()
            }
        }

    suspend fun poster(p: Preset): android.graphics.Bitmap {
        val temp = File.createTempFile("key", ".png", cache)
        try {
            frame(File(p.media.path), temp, Graph.key(p))
            return requireNotNull(BitmapFactory.decodeFile(temp.path))
        } finally {
            temp.delete()
        }
    }

    private suspend fun frame(input: File, output: File, key: String = "", time: Long = 0) {
        execute(
            listOf(
                "-nostdin",
                "-loglevel",
                "error",
                "-y",
                "-threads",
                "2",
                "-i",
                input.path,
                "-ss",
                (time / 1000.0).toString(),
                "-frames:v",
                "1",
                "-vf",
                "scale=320:320:force_original_aspect_ratio=decrease,format=rgba$key",
                "-threads",
                "1",
                "-update",
                "1",
                output.path,
            )
        )
        check(output.length() > 0) { "No readable video frame" }
    }

    suspend fun inspect(file: File, name: String, overlay: Boolean): Media {
        val png = pngInfo(file, name)
        require(overlay || png == null) { "Choose a video for the hook" }
        val m = png ?: metadata(file, name)
        require(m.w > 0 && m.h > 0 && m.w.toLong() * m.h <= 33554432 && m.ms > 0) {
            "Invalid dimensions or duration"
        }
        val thumb = File(file.path + ".png")
        frame(file, thumb)
        if (!overlay || m.alpha) return m
        var votes = 0
        val times = listOf(0L, m.ms / 3, m.ms * 2 / 3)
        for (t in times) {
            val f = if (t == 0L) thumb else File.createTempFile("sample", ".png", cache)
            try {
                if (t > 0) frame(file, f, time = t)
                val b = requireNotNull(BitmapFactory.decodeFile(f.path))
                var green = 0
                for (i in 0..19) for (j in 0..19) {
                    val pixel = b.getPixel(i * b.width / 20, j * b.height / 20)
                    if (Color.green(pixel) > maxOf(Color.red(pixel), Color.blue(pixel)) + 55)
                        green++
                }
                if (green > 110) votes++
                b.recycle()
            } finally {
                if (f != thumb) f.delete()
            }
        }
        return m.copy(green = votes >= 2)
    }

    private fun metadata(file: File, name: String): Media {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(file.path)
            fun number(k: Int) = r.extractMetadata(k)?.toIntOrNull() ?: 0
            val swap = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) % 180 != 0
            val w = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            val h = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            return Media(
                file.path,
                name,
                r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                    ?: 0,
                if (swap) h else w,
                if (swap) w else h,
                r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes",
            )
        } finally {
            r.release()
        }
    }

    private fun validate(file: File, job: Export) {
        val m = metadata(file, file.name)
        check(
            m.audio &&
                abs(m.ms - job.total) < 100 &&
                (m.w to m.h) == job.options.dimensions(job.clip.media)
        ) {
            "Incomplete MP4. Check storage or try a different input."
        }
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(file.path)
            checkNotNull(
                    r.getFrameAtTime((m.ms - 100) * 1000, MediaMetadataRetriever.OPTION_CLOSEST)
                )
                .recycle()
        } finally {
            r.release()
        }
    }

    // Only opt into alpha for a PNG color type with an explicit alpha channel.
    // Read frame delays without inflating image data or trusting chunk lengths.
    private fun pngInfo(file: File, name: String): Media? =
        RandomAccessFile(file, "r").use { f ->
            if (f.readLong() != 0x89504E470D0A1A0AuL.toLong()) return@use null
            f.seek(16)
            val w = f.readInt()
            val h = f.readInt()
            f.skipBytes(1)
            require(f.readUnsignedByte() in setOf(4, 6)) { "Convert to RGBA PNG or APNG" }
            f.seek(8)
            var ms = 0.0
            while (f.filePointer + 12 <= f.length()) {
                val size = f.readInt()
                val type = f.readInt()
                val end = f.filePointer + size + 4
                require(size >= 0 && end <= f.length()) { "Damaged PNG" }
                if (type == 0x6663544c && size == 26) {
                    f.skipBytes(20)
                    val n = f.readUnsignedShort()
                    val d = f.readUnsignedShort()
                    ms += 1000.0 * n / (if (d == 0) 100 else d)
                }
                f.seek(end)
            }
            Media(file.path, name, if (ms > 0) ms.toLong() else 8000, w, h, false, alpha = true)
        }
}
