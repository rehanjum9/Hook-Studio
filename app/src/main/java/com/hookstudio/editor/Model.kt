package com.hookstudio.editor

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

fun uid() = UUID.randomUUID().toString()

fun stamp(ms: Long) =
    String.format(Locale.US, "%02d:%02d.%03d", ms / 60000, ms / 1000 % 60, ms % 1000)

fun safe(s: String) =
    s.replace(Regex("[^A-Za-z0-9_-]+"), "_").take(36).trim('_').ifEmpty { "Studio" }

data class Media(
    val path: String,
    val name: String,
    val ms: Long,
    val w: Int,
    val h: Int,
    val audio: Boolean,
    val alpha: Boolean = false,
    val green: Boolean = false,
)

// Position is measured in output widths/heights relative to the canvas centre.
data class Freeze(val timeUs: Long, val zoom: Float = 1f, val x: Float = 0f, val y: Float = 0f)

data class Clip(
    val media: Media,
    val start: Long = 0,
    val length: Long = media.ms - start,
    val volume: Float = 1f,
    val queued: Boolean = false,
    val freeze: Freeze? = null,
) {
    val end
        get() = start + length

    // Keep both edges independent, even when a short source fits within one step.
    private val minimum
        get() = minOf(100L, media.ms)

    private fun range(from: Long, to: Long) =
        copy(
            start = from,
            length = to - from,
            freeze = freeze?.takeIf { it.timeUs in from * 1000 until to * 1000 },
        )

    fun trimStart(ms: Long): Clip {
        val at = ms.coerceIn(0, end - minimum)
        return range(at, end)
    }

    fun trimEnd(ms: Long) = range(start, ms.coerceIn(start + minimum, media.ms))

    fun moveTo(ms: Long) = ms.coerceIn(0, media.ms - length).let { range(it, it + length) }
}

enum class Mode {
    Auto,
    Transparent,
    Green,
}

data class Preset(
    val media: Media,
    val name: String,
    val id: String = uid(),
    val mode: Mode = Mode.Auto,
    val x: Float = .5f,
    val y: Float = .5f,
    val scale: Float = 1f,
    val opacity: Float = 1f,
    val volume: Float = 1f,
    val color: String = "00FF00",
    val similarity: Float = .32f,
    val softness: Float = .12f,
    val spill: Float = .45f,
    val favorite: Boolean = false,
    val created: Long = System.currentTimeMillis(),
    val modified: Long = created,
) {
    val keyed
        get() = mode == Mode.Green || (mode == Mode.Auto && media.green && !media.alpha)

    fun validate() {
        require(media.ms > 0) { "Invalid preset duration" }
        require(name.isNotBlank()) { "Name your preset" }
        require(mode != Mode.Transparent || media.alpha) {
            "Use an RGBA animated PNG for transparency"
        }
        require(color.matches(Regex("[a-fA-F0-9]{6}"))) { "Enter a six-digit hex key color" }
    }
}

data class Options(
    val next: Boolean = true,
    val last: Boolean = true,
    val haptic: Boolean = true,
    val size: Int = 1080,
    val fps: Int = 30,
    val aspect: String = "9:16",
    val fit: String = "Fit",
    val quality: String = "High",
    val prefix: String = "HookStudio",
    val albums: Boolean = false,
    val retry: Boolean = false,
    val notify: Boolean = false,
    val reduced: Boolean = false,
    val hardware: Boolean = true,
) {
    fun dimensions(m: Media): Pair<Int, Int> {
        val ratio =
            when (aspect) {
                "9:16" -> 9.0 / 16
                "16:9" -> 16.0 / 9
                "4:5" -> .8
                "1:1" -> 1.0
                else -> m.w.toDouble() / m.h
            }
        val base = if (size == 0) minOf(m.w, m.h) else size
        fun even(n: Double) = (n / 2).roundToInt().coerceAtLeast(1) * 2
        return even(base * maxOf(1.0, ratio)) to even(base / minOf(1.0, ratio))
    }
}

enum class Status {
    Waiting,
    Preparing,
    Processing,
    Saving,
    Completed,
    Failed,
    Cancelled,
    Interrupted;

    val active
        get() = this == Preparing || this == Processing || this == Saving

    val pending
        get() = active || this == Waiting

    val retryable
        get() = this == Failed || this == Cancelled || this == Interrupted
}

data class Export(
    val clip: Clip,
    val preset: Preset,
    val options: Options,
    val id: String = uid(),
    val status: Status = Status.Waiting,
    val error: String = "",
    val uri: String = "",
    val tries: Int = 0,
    val created: Long = System.currentTimeMillis(),
) {
    val total
        get() = clip.length + preset.media.ms

    val filename
        get() =
            listOf(
                    safe(options.prefix),
                    safe(preset.name),
                    SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(created)),
                    id.take(8),
                )
                .joinToString("_") + ".mp4"

    fun failure(reason: String) =
        copy(
            status = if (options.retry && tries == 0) Status.Waiting else Status.Failed,
            tries = tries + 1,
            error = reason,
        )
}

data class Session(
    val clips: List<Clip> = emptyList(),
    val current: Int = 0,
    val presets: List<Preset> = emptyList(),
    val selected: String = "",
    val jobs: List<Export> = emptyList(),
    val paused: Boolean = false,
    val options: Options = Options(),
) {
    val clip
        get() = clips.getOrNull(current)

    val preset
        get() = presets.find { it.id == selected }

    val waiting
        get() = jobs.firstOrNull { it.status == Status.Waiting && !paused }

    fun enqueue(): Session {
        val c = requireNotNull(clip)
        val p = requireNotNull(preset)
        p.validate()
        val list = clips.toMutableList()
        list[current] = c.copy(queued = true)
        val next =
            if (options.next)
                ((current + 1 until list.size) + (0 until current)).firstOrNull { !list[it].queued }
                    ?: current
            else current
        return copy(clips = list, current = next, jobs = jobs + Export(c, p, options))
    }

    fun freshEditor() =
        copy(clips = emptyList(), current = 0, selected = if (options.last) selected else "")

    fun recover() =
        copy(
            selected = if (options.last) selected else "",
            jobs =
                jobs.map {
                    if (it.status.active)
                        it.copy(
                            status = Status.Interrupted,
                            error = "Stopped before completion. Check Gallery, then retry.",
                        )
                    else it
                },
        )
}
