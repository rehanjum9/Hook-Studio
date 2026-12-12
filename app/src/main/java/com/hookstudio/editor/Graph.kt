package com.hookstudio.editor

import kotlin.math.roundToInt

// Kept Android-free so the exact argument list can be tested on a host FFmpeg.
object Graph {
    fun overlaySize(p: Preset, w: Int, h: Int): Pair<Int, Int> {
        val factor = minOf(w.toDouble() / p.media.w, h.toDouble() / p.media.h) * p.scale
        return maxOf(2, (factor * p.media.w).roundToInt()) to
            maxOf(2, (factor * p.media.h).roundToInt())
    }

    fun key(p: Preset): String {
        p.validate()
        return if (!p.keyed) ""
        else
            ",colorkey=0x${p.color}:${p.similarity}:${p.softness},despill=green:mix=${p.spill}:green=-1"
    }

    fun command(
        job: Export,
        output: String,
        preview: Boolean = false,
        hardware: String? = null,
    ): List<String> {
        val (clip, p, opt) = job
        val (w, h) = opt.dimensions(clip.media)
        require(w <= 4096 && h <= 4096 && w.toLong() * h <= 8847360) {
            "Choose a smaller resolution"
        }
        val fps = opt.fps
        val frames = if (preview) 0 else (clip.length * fps / 1000.0).roundToInt()
        val sec = frames.toDouble() / fps
        val total = frames + 8 * fps
        val args =
            mutableListOf(
                "-hide_banner",
                "-loglevel",
                "error",
                "-nostdin",
                "-y",
                "-progress",
                "pipe:1",
                "-filter_complex_threads",
                "2",
                "-threads",
                "2",
            )
        if (!preview) args += listOf("-ss", (clip.start / 1000.0).toString(), "-i", clip.media.path)
        if (p.loop && p.media.ms < 8000) args += listOf("-stream_loop", "-1")
        args += listOf("-threads", "2", "-i", p.media.path)
        val overlay = if (preview) 0 else 1
        val fit =
            if (opt.fit == "Fit")
                "scale=$w:$h:force_original_aspect_ratio=decrease:force_divisible_by=2,pad=$w:$h:(ow-iw)/2:(oh-ih)/2"
            else "scale=$w:$h:force_original_aspect_ratio=increase:force_divisible_by=2,crop=$w:$h"
        // Trim on input PTS before padding. No post-cut frame reaches the rate converter.
        val base =
            if (preview) "color=c=0x394252:s=${w}x$h:r=$fps:d=8"
            else
                "[0:v:0]trim=end=${clip.length/1000.0},$fit,setsar=1,tpad=stop_mode=clone:stop_duration=9,fps=$fps:start_time=0:round=down,trim=end_frame=$frames,tpad=stop_mode=clone:stop=${8*fps}"
        val (ow, oh) = overlaySize(p, w, h)
        require(ow.toLong() * oh <= 16777216) { "Reduce overlay scale" }
        val graph =
            mutableListOf(
                "$base,trim=end_frame=$total,setpts=N,format=yuv420p[bg]",
                "[$overlay:v:0]trim=duration=8,setpts=PTS-STARTPTS,format=rgba${key(p)},scale=$ow:$oh,setsar=1," +
                    "colorchannelmixer=aa=${p.opacity},format=yuva420p,setpts=PTS+$sec/TB[fg]",
                "[bg][fg]overlay=x=(W-w)*${p.x}:y=(H-h)*${p.y}:enable='gte(n,$frames)':eof_action=repeat:shortest=0,format=yuv420p[v]",
            )
        fun audio(input: Int, exists: Boolean, seconds: Double, volume: Float, label: String) {
            val source =
                if (exists) "[$input:a:0]aresample=48000:async=1:first_pts=0"
                else "anullsrc=r=48000:cl=stereo"
            val samples = (seconds * 48000).roundToInt()
            graph +=
                "$source,aformat=sample_fmts=fltp:channel_layouts=stereo,volume=$volume,apad,atrim=end_sample=$samples,asetpts=N/SR/TB[$label]"
        }
        if (!preview) audio(0, clip.media.audio, sec, clip.volume, "hook")
        audio(overlay, p.media.audio, 8.0, p.volume, if (preview) "a" else "tail")
        if (!preview) graph += "[hook][tail]concat=n=2:v=0:a=1[a]"
        val crf =
            when (opt.quality) {
                "Standard" -> "24"
                "High" -> "20"
                else -> "17"
            }
        val factor =
            when (opt.quality) {
                "Standard" -> .085
                "High" -> .14
                else -> .22
            }
        val bitrate = (w * h * fps * factor).roundToInt().coerceIn(800_000, 60_000_000)
        val codec =
            if (hardware == null)
                listOf("-c:v", "libx264", "-threads", "2", "-preset", "veryfast", "-crf", crf)
            else
                listOf(
                    "-c:v",
                    "h264_mediacodec",
                    "-ndk_codec",
                    "1",
                    "-codec_name",
                    hardware,
                    "-pix_fmt",
                    "nv12",
                    "-b:v",
                    bitrate.toString(),
                    "-bf",
                    "0",
                    "-g",
                    (2 * fps).toString(),
                )
        return args +
            listOf("-filter_complex", graph.joinToString(";"), "-map", "[v]", "-map", "[a]") +
            codec +
            listOf(
                // tpad may emit a final clone with duration 0. The muxer needs one full tick.
                "-r",
                fps.toString(),
                "-fps_mode",
                "cfr",
                "-c:a",
                "aac",
                "-b:a",
                "160k",
                "-movflags",
                "+faststart",
                "-t",
                (sec + 8).toString(),
                output,
            )
    }
}
