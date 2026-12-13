package com.hookstudio.editor

import kotlin.math.roundToInt
import kotlin.math.roundToLong

// Kept Android-free so the exact argument list can be tested on a host FFmpeg.
object Graph {
    // A frame chosen in the editor is decoded with the same accurate input seek for
    // the still preview and export. Allow for time-base rounding at a sample boundary.
    fun stillInput(media: Media, frame: Freeze) =
        listOf(
            "-threads",
            "2",
            "-ss",
            "${(frame.timeUs - 100).coerceAtLeast(0)}us",
            "-i",
            media.path,
        )

    data class Placement(val left: Int, val top: Int, val width: Int, val height: Int)

    fun placement(m: Media, opt: Options, f: Freeze): Placement {
        val (w, h) = opt.dimensions(m)
        val sx = w.toDouble() / m.w
        val sy = h.toDouble() / m.h
        val scale =
            (if (opt.fit == "Fit") minOf(sx, sy) else maxOf(sx, sy)) * f.zoom.coerceIn(.5f, 3f)
        fun even(d: Double) = (d / 2).roundToInt() * 2
        val width = even(m.w * scale).coerceAtLeast(2)
        val height = even(m.h * scale).coerceAtLeast(2)
        fun edge(canvas: Int, side: Int, offset: Float) =
            even((canvas - side) * .5 + canvas * offset.toDouble()).coerceIn(2 - side, canvas - 2)
        return Placement(edge(w, width, f.x), edge(h, height, f.y), width, height)
    }

    // Crop the visible region before enlarging it, bounding intermediate allocation
    // even when a landscape still fills a portrait canvas at maximum zoom.
    fun stillFilter(m: Media, opt: Options, f: Freeze): String {
        val (w, h) = opt.dimensions(m)
        val (x, y, sw, sh) = placement(m, opt, f)
        val left = maxOf(0, x)
        val top = maxOf(0, y)
        val width = minOf(w, x + sw) - left
        val height = minOf(h, y + sh) - top
        val cw = maxOf(1, (width.toDouble() * m.w / sw).roundToInt())
        val ch = maxOf(1, (height.toDouble() * m.h / sh).roundToInt())
        val cx = ((left - x).toDouble() * m.w / sw).roundToInt().coerceIn(0, m.w - cw)
        val cy = ((top - y).toDouble() * m.h / sh).roundToInt().coerceIn(0, m.h - ch)
        return "crop=$cw:$ch:$cx:$cy:exact=1,scale=$width:$height,format=yuv420p,pad=$w:$h:$left:$top:black,setsar=1"
    }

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
        val frames =
            if (preview) 0L else (clip.length * fps / 1000.0).roundToLong().coerceAtLeast(1)
        val sec = frames.toDouble() / fps
        // Round video outward to cover the last partial frame. Keep exact audio duration.
        val tailSeconds = p.media.ms / 1000.0
        val total = frames + (p.media.ms * fps + 999) / 1000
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
        args += listOf("-threads", "2", "-i", p.media.path)
        val overlay = if (preview) 0 else 1
        val fit =
            if (opt.fit == "Fit")
                "scale=$w:$h:force_original_aspect_ratio=decrease:force_divisible_by=2,pad=$w:$h:(ow-iw)/2:(oh-ih)/2"
            else "scale=$w:$h:force_original_aspect_ratio=increase:force_divisible_by=2,crop=$w:$h"
        // Trim on input PTS before padding. No post-cut frame reaches the rate converter.
        val base =
            if (preview) "color=c=0x394252:s=${w}x$h:r=$fps"
            else
            // When downsampling, map the last in-range source frame into the last
            // hook tick, even if its timestamp would round past that tick.
            "[0:v:0]trim=end=${clip.length/1000.0},setpts='min(PTS,ceil(${frames-1}/$fps/TB))'," +
                    "$fit,setsar=1,fps=$fps:start_time=0:round=down:eof_action=pass,tpad=stop_mode=clone:stop=$total"
        val (ow, oh) = overlaySize(p, w, h)
        require(ow.toLong() * oh <= 16777216) { "Reduce overlay scale" }
        val graph = mutableListOf<String>()
        val frame = clip.freeze?.takeUnless { preview }
        val baseFilter = "$base,trim=end_frame=$total,setpts=N,format=yuv420p"
        if (frame != null) {
            require(frame.timeUs in clip.start * 1000 until clip.end * 1000)
            args += stillInput(clip.media, frame)
            graph += "$baseFilter[moving]"
            graph +=
                "[2:v:0]trim=end_frame=1,setpts=PTS-STARTPTS,${stillFilter(clip.media,opt,frame)}[still]"
            graph +=
                "[moving][still]overlay=enable='gte(n,$frames)':eof_action=repeat:shortest=0[bg]"
        } else graph += "$baseFilter[bg]"
        graph +=
            listOf(
                "[$overlay:v:0]trim=duration=$tailSeconds,setpts=PTS-STARTPTS,format=rgba${key(p)},scale=$ow:$oh,setsar=1," +
                    "colorchannelmixer=aa=${p.opacity},format=yuva420p,setpts=PTS+round($sec/TB)[fg]",
                "[bg][fg]overlay=x=(W-w)*${p.x}:y=(H-h)*${p.y}:enable='gte(n,$frames)':eof_action=repeat:shortest=0,format=yuv420p[v]",
            )
        fun audio(input: Int, exists: Boolean, seconds: Double, volume: Float, label: String) {
            val source =
                if (exists)
                    "[$input:a:0]aresample=48000:async=1:first_pts=0" +
                        if (label == "hook") ",atrim=end_sample=${clip.length*48}" else ""
                else "anullsrc=r=48000:cl=stereo"
            val samples = (seconds * 48000).roundToLong()
            graph +=
                "$source,aformat=sample_fmts=fltp:channel_layouts=stereo,volume=$volume,apad,atrim=end_sample=$samples,asetpts=N/SR/TB[$label]"
        }
        if (!preview) audio(0, clip.media.audio, sec, clip.volume, "hook")
        audio(overlay, p.media.audio, tailSeconds, p.volume, if (preview) "a" else "tail")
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
                (total.toDouble() / fps).toString(),
                output,
            )
    }
}
