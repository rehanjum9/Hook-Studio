package com.hookstudio.editor

import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Test

class SessionTest {
    private val video = Media("a", "video", 8050, 1080, 1920, true)
    private val c = Clip(video)
    private val p = Preset(video, "My / page?")
    private val s =
        Session(
            clips = listOf(c, c.copy(media = video.copy(path = "b"))),
            presets = listOf(p),
            selected = p.id,
        )

    @Test
    fun boundsAndRounding() {
        assertEquals(3000, c.select(duration = 1200).length)
        assertEquals(6000, c.select(duration = 9000).length)
        assertEquals(4400, c.select(duration = 4352).length)
        assertEquals(3000, Clip(video.copy(ms = 3090)).select().length)
        assertThrows(IllegalArgumentException::class.java) { Clip(video.copy(ms = 2999)).select() }
    }

    @Test
    fun dragAndResize() {
        assertEquals(1500L, c.drag(72f, 48f).start)
        assertEquals(0L, c.drag(-40f, 48f).start)
        val last = c.drag(1200f, 48f)
        assertEquals(video.ms, last.end)
        assertEquals(4000, last.length)
        assertEquals(2050L, last.select(duration = 6000).start)
        assertEquals(14000, last.select(duration = 6000).total)
    }

    @Test
    fun rejectFalseAlpha() {
        assertThrows(IllegalArgumentException::class.java) {
            p.copy(mode = Mode.Transparent).validate()
        }
        assertThrows(IllegalArgumentException::class.java) { p.copy(color = "00:ff").validate() }
        p.copy(media = video.copy(alpha = true), mode = Mode.Transparent).validate()
    }

    @Test
    fun durableSnapshot() {
        val next = s.enqueue()
        assertEquals(1, next.current)
        assertEquals(p, next.preset)
        val changed = next.copy(presets = listOf(p.copy(name = "other"))).enqueue()
        val gson = Gson()
        val restored = gson.fromJson(gson.toJson(changed), Session::class.java)
        assertEquals(changed, restored)
        assertEquals("a", restored.waiting!!.clip.media.path)
        assertEquals(p, restored.waiting!!.preset)
        assertNull(restored.copy(paused = true).waiting)
        assertEquals(1080 to 1920, restored.options.dimensions(video))
    }

    @Test
    fun recoveryAndRetry() {
        val job =
            s.enqueue().waiting!!.copy(status = Status.Processing, options = Options(retry = true))
        val recovered = s.copy(jobs = listOf(job)).recover()
        assertEquals(Status.Interrupted, recovered.jobs.single().status)
        assertEquals(Status.Waiting, job.failure("io").status)
        assertEquals(Status.Failed, job.failure("io").failure("again").status)
        assertEquals(Status.Failed, job.copy(options = Options()).failure("io").status)
    }

    @Test
    fun filenames() {
        val a = s.enqueue().waiting!!
        assertTrue(a.filename.startsWith("HookStudio_My_page_"))
        assertTrue(a.filename.endsWith(".mp4"))
        assertNotEquals(a.filename, s.enqueue().waiting!!.filename)
    }
}
