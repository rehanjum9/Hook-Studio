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
                        loop = !png,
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
                            "nb_frames=330",
                            "duration=11.000000",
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
                for (i in 90..329) check(pixel(i, 10)[2] > 200 && pixel(i, 10)[0] < 30) {
                    "$i: " + pixel(i, 10)
                }
                if (png) {
                    check(pixel(95, 80)[0] in 90..165 && pixel(95, 80)[2] in 90..165) {
                        pixel(95, 80)
                    }
                    check(pixel(130, 80)[2] > 200)
                } else for (i in 90..329) check(pixel(i, 80)[0] > 200) { "$i: " + pixel(i, 80) }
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
                fun crossings(s: Int): Int {
                    fun negative(i: Int) = audio[2 * i + 1] < 0
                    return (48000 * s until 48000 * (s + 1)).count {
                        negative(it) && !negative(it + 1)
                    }
                }
                check(abs(crossings(1) - 440) < 5)
                check(abs(crossings(6) - (if (png) 0 else 880)) < 8) { crossings(6) }
                run("ffmpeg", *Graph.command(job, output, true).toTypedArray())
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
                check(bytes.size == (count + 8 * rate) * 3) {
                    "Wrong frame count at $rate: ${bytes.size/3}"
                }
                for (frame in count - 1 until count + 8 * rate) {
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
                check(audio.size >= 11 * 96000 && audio.all { it.toInt() == 0 })
            }
        } finally {
            dir.deleteRecursively()
        }
    }
}
