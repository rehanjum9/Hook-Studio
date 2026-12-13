package com.hookstudio.editor

import java.io.File
import java.nio.file.Files
import kotlin.math.abs
import org.junit.*

class MediaTest {
    private fun run(vararg args: String): ByteArray {
        val p = ProcessBuilder(*args).redirectError(ProcessBuilder.Redirect.INHERIT).start()
        val bytes = p.inputStream.readBytes()
        check(p.waitFor() == 0) { args.joinToString(" ") }
        return bytes
    }

    @Test
    fun inspectRealExports() {
        Assume.assumeTrue(System.getenv("MEDIA_TESTS") == "1")
        val dir = Files.createTempDirectory("studio").toFile()
        try {
            val input = File(dir, "input.mp4").path
            val key = File(dir, "key.mp4").path
            val alpha = File(dir, "alpha.png").path
            val output = File(dir, "out.mp4").path
            // At t=4 source changes to white. Hook [1,4) ends on blue.
            fun generate(v: String, hz: Int, path: String) {
                run(
                    "ffmpeg",
                    "-loglevel",
                    "error",
                    "-f",
                    "lavfi",
                    "-i",
                    v,
                    "-f",
                    "lavfi",
                    "-i",
                    "sine=frequency=$hz:duration=6",
                    "-shortest",
                    "-c:v",
                    "libx264",
                    "-pix_fmt",
                    "yuv420p",
                    path,
                )
            }
            generate(
                "color=red:s=160x160:r=30:d=6,drawbox=c=blue:t=fill:enable='between(t,3,3.99)',drawbox=c=white:t=fill:enable='gte(t,4)'",
                440,
                input,
            )
            generate(
                "color=lime:s=160x160:r=30:d=2,drawbox=x=60:y=60:w=40:h=40:c=red:t=fill",
                880,
                key,
            )
            run(
                "ffmpeg",
                "-loglevel",
                "error",
                "-f",
                "lavfi",
                "-i",
                "color=red@0:s=160x160:r=10:d=2,format=rgba,drawbox=x=60:y=60:w=40:h=40:c=red@0.5:t=fill:replace=1:enable='lt(t,1)'",
                "-f",
                "apng",
                alpha,
            )
            val m = Media(input, "test", 6000, 160, 160, true)
            val clip = Clip(m, 1000, 3000)
            for (png in listOf(false, true)) {
                val p =
                    Preset(
                        m.copy(
                            path = if (png) alpha else key,
                            ms = 2000,
                            alpha = png,
                            green = !png,
                            audio = !png,
                        ),
                        "Test",
                    )
                val job = Export(clip, p, Options(size = 160, aspect = "1:1"))
                run("ffmpeg", *Graph.command(job, output).toTypedArray())
                val info =
                    String(
                        run(
                            "ffprobe",
                            "-v",
                            "error",
                            "-show_entries",
                            "stream=width,height,duration,nb_frames,codec_name",
                            "-of",
                            "default",
                            output,
                        )
                    )
                check(
                    listOf(
                            "width=160",
                            "height=160",
                            "nb_frames=150",
                            "duration=5.000000",
                            "codec_name=aac",
                            "codec_name=h264",
                        )
                        .all { it in info }
                ) {
                    info
                }
                val video =
                    run(
                        "ffmpeg",
                        "-loglevel",
                        "error",
                        "-i",
                        output,
                        "-pix_fmt",
                        "rgb24",
                        "-f",
                        "rawvideo",
                        "-",
                    )
                fun pixel(frame: Int, pos: Int): List<Int> =
                    (0..2).map { video[(frame * 160 * 160 + pos * 161) * 3 + it].toInt() and 255 }
                check(pixel(0, 10)[0] > 200)
                check(pixel(89, 80)[2] > 200)
                for (i in 90..149) check(pixel(i, 10)[2] > 200 && pixel(i, 10)[0] < 30) {
                    "$i: " + pixel(i, 10)
                }
                if (png) {
                    check(pixel(95, 80)[0] in 90..165 && pixel(95, 80)[2] in 90..165) {
                        pixel(95, 80)
                    }
                    check(pixel(130, 80)[2] > 200)
                } else for (i in 90..149) check(pixel(i, 80)[0] > 200) { "$i: " + pixel(i, 80) }
                val audio =
                    run(
                        "ffmpeg",
                        "-loglevel",
                        "error",
                        "-i",
                        output,
                        "-ac",
                        "1",
                        "-ar",
                        "48000",
                        "-f",
                        "s16le",
                        "-",
                    )
                // Measure one second inside each segment. Including the edit point
                // counts AAC transition ringing as extra zero crossings on some encoders.
                fun crossings(startMs: Int): Int {
                    val first = 48 * startMs
                    fun negative(i: Int) = audio[2 * i + 1] < 0
                    return (first until first + 48000).count { negative(it) && !negative(it + 1) }
                }
                check(abs(crossings(1000) - 440) < 5)
                check(abs(crossings(3500) - (if (png) 0 else 880)) < 8) { crossings(3500) }
                run("ffmpeg", *Graph.command(job, output, true).toTypedArray())
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun customStillOnlyReframesTheHold() {
        Assume.assumeTrue(System.getenv("MEDIA_TESTS") == "1")
        val dir = Files.createTempDirectory("still").toFile()
        try {
            val input = File(dir, "input.mp4").path
            val out = File(dir, "out.mp4").path
            // Only sample 13 is red. Choose this exact B-frame, leaving the blue hook intact.
            run(
                "ffmpeg",
                "-loglevel",
                "error",
                "-f",
                "lavfi",
                "-i",
                "color=blue:s=128x128:r=30:d=2,drawbox=c=red:t=fill:enable='eq(n,13)'",
                "-c:v",
                "libx264",
                input,
            )
            val media = Media(input, "sample", 2000, 128, 128, false)
            val layer = Preset(media, "small", scale = .25f)
            val frame = Freeze(433333, 1.25f, .25f, -.375f)
            val job =
                Export(
                    Clip(media, 200, 1000, freeze = frame),
                    layer,
                    Options(size = 128, aspect = "1:1"),
                )
            run("ffmpeg", *Graph.command(job, out).toTypedArray())
            val rgb =
                run(
                    "ffmpeg",
                    "-loglevel",
                    "error",
                    "-i",
                    out,
                    "-pix_fmt",
                    "rgb24",
                    "-f",
                    "rawvideo",
                    "-",
                )
            check(rgb.size == 90 * 128 * 128 * 3)
            fun pixel(n: Int, x: Int, y: Int): List<Int> =
                (0..2).map { rgb[((n * 128 + y) * 128 + x) * 3 + it].toInt() and 255 }
            check(pixel(29, 4, 116)[2] > 200)
            for (n in 30..89) {
                check(pixel(n, 32, 32)[0] > 200) { "Wrong selected frame $n " + pixel(n, 32, 32) }
                check(pixel(n, 4, 32).all { it < 30 })
                check(pixel(n, 32, 116).all { it < 30 })
                if (n != 43) check(pixel(n, 64, 64)[2] > 200) { "Preset shifted with still at $n" }
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun variableRateBoundaryAndSilentTracks() {
        Assume.assumeTrue(System.getenv("MEDIA_TESTS") == "1")
        val dir = Files.createTempDirectory("vfr").toFile()
        try {
            // First input frame after the seek is late. White begins exactly at the exclusive
            // end. At 25 fps a 3.1 s selection rounds up by half a frame.
            val input = File(dir, "vfr.mp4").path
            run(
                "ffmpeg",
                "-loglevel",
                "error",
                "-f",
                "lavfi",
                "-i",
                "color=blue:s=64x64:r=60:d=5,drawbox=c=white:t=fill:enable='gte(t,4.2)',select='if(lt(t,2),not(mod(n,30)),1)'",
                "-fps_mode",
                "vfr",
                "-an",
                "-c:v",
                "libx264",
                input,
            )
            val m = Media(input, "vfr", 5000, 64, 64, false)
            val clip = Clip(m, start = 1100, length = 3100)
            val preset = Preset(m, "hidden", opacity = 0f)
            for ((rate, count) in listOf(24 to 74, 25 to 78, 60 to 186)) {
                val output = File(dir, "out$rate.mp4").path
                val job = Export(clip, preset, Options(size = 64, aspect = "1:1", fps = rate))
                run("ffmpeg", *Graph.command(job, output).toTypedArray())
                val bytes =
                    run(
                        "ffmpeg",
                        "-loglevel",
                        "error",
                        "-i",
                        output,
                        "-vf",
                        "scale=1:1",
                        "-pix_fmt",
                        "rgb24",
                        "-f",
                        "rawvideo",
                        "-",
                    )
                check(bytes.size == (count + 5 * rate) * 3) {
                    "Wrong frame count at $rate: ${bytes.size/3}"
                }
                for (frame in count - 1 until count + 5 * rate) {
                    check(
                        (bytes[frame * 3].toInt() and 255) < 25 &&
                            (bytes[frame * 3 + 2].toInt() and 255) > 200
                    ) {
                        "Post-cut frame at $frame for $rate FPS"
                    }
                }
                val audio =
                    run(
                        "ffmpeg",
                        "-loglevel",
                        "error",
                        "-i",
                        output,
                        "-ac",
                        "1",
                        "-ar",
                        "48000",
                        "-f",
                        "s16le",
                        "-",
                    )
                check(audio.size >= 8 * 96000 && audio.all { it.toInt() == 0 })
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun fullPresetAndLastSelectedFrame() {
        Assume.assumeTrue(System.getenv("MEDIA_TESTS") == "1")
        val dir = Files.createTempDirectory("boundary").toFile()
        try {
            val source = File(dir, "hook.mp4").path
            val layer = File(dir, "layer.mp4").path
            val out = File(dir, "out.mp4").path
            fun make(vararg args: String) =
                run("ffmpeg", "-loglevel", "error", "-y", "-f", "lavfi", "-i", *args)
            // One blue frame immediately before the white post-cut region at 1.1 s.
            make(
                "color=red:s=64x64:r=60:d=2,drawbox=c=blue:t=fill:enable='eq(n,65)',drawbox=c=white:t=fill:enable='gte(n,66)'",
                "-c:v",
                "libx264",
                source,
            )
            val m = Media(source, "short", 2000, 64, 64, false)
            val hook = Clip(m).trimStart(200).trimEnd(1100)
            for (ms in listOf(7000L, 8339L, 9000L, 10000L)) {
                val sec = ms / 1000.0
                make(
                    "color=yellow:s=64x64:r=30:d=$sec,drawbox=c=red:t=fill:enable='gte(t,${sec-.2})'",
                    "-f",
                    "lavfi",
                    "-i",
                    "sine=frequency=880:duration=$sec",
                    "-c:v",
                    "libx264",
                    "-c:a",
                    "aac",
                    layer,
                )
                val p = Preset(m.copy(path = layer, ms = ms, audio = true), "full", scale = .5f)
                val job = Export(hook, p, Options(size = 64, aspect = "1:1", fps = 25))
                run("ffmpeg", *Graph.command(job, out).toTypedArray())
                val rgb =
                    run(
                        "ffmpeg",
                        "-loglevel",
                        "error",
                        "-i",
                        out,
                        "-pix_fmt",
                        "rgb24",
                        "-f",
                        "rawvideo",
                        "-",
                    )
                val frames = 23 + (ms * 25 + 999).toInt() / 1000
                check(rgb.size == frames * 64 * 64 * 3) { "Duration $ms: ${rgb.size/12288} frames" }
                for (i in 22 until frames) {
                    val off = i * 12288
                    check((rgb[off + 2].toInt() and 255) > 200 && (rgb[off].toInt() and 255) < 25) {
                        "Lost last selected frame at $i"
                    }
                }
                val center = (frames - 1) * 12288 + 32 * 65 * 3
                check(
                    (rgb[center].toInt() and 255) > 200 && (rgb[center + 1].toInt() and 255) < 30
                ) {
                    "Missing end of preset"
                }
                val audio =
                    run(
                        "ffmpeg",
                        "-loglevel",
                        "error",
                        "-i",
                        out,
                        "-ac",
                        "1",
                        "-ar",
                        "48000",
                        "-f",
                        "s16le",
                        "-",
                    )
                val end = (920 + ms.toInt()) * 96
                check(
                    audio.size >= end - 96 &&
                        audio.sliceArray(end - 9600 until end - 960).any { it.toInt() != 0 }
                ) {
                    "Missing preset audio"
                }
            }
        } finally {
            dir.deleteRecursively()
        }
    }
}
