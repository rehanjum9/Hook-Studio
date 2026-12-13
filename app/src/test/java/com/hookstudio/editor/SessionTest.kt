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
    fun frameSelectionSurvivesQueueAndValidTrims() {
        val frame = Freeze(2500000L, 1.4f, .1f, -.23f)
        val chosen = c.copy(freeze = frame)
        assertEquals(frame, chosen.trimStart(2500).freeze)
        assertEquals(frame, chosen.trimEnd(2501).freeze)
        assertNull(chosen.trimEnd(2500).freeze)
        assertNull(chosen.trimStart(2501).freeze)
        assertNull(chosen.trimEnd(3000).moveTo(4000).freeze)
        val job = s.copy(clips = listOf(chosen)).enqueue().freshEditor()
        val gson = Gson()
        assertEquals(
            frame,
            gson.fromJson(gson.toJson(job), Session::class.java).jobs.single().clip.freeze,
        )
        assertNull(gson.fromJson(gson.toJson(c), Clip::class.java).freeze)
    }

    @Test
    fun fullImportAndIndependentEdges() {
        assertEquals(8050L, c.length)
        assertEquals(1700L, Clip(video.copy(ms = 1700)).length)
        val cut = c.trimEnd(4700).trimStart(2200)
        assertEquals(2500L, cut.length)
        assertEquals(4700L, cut.end)
        assertEquals(100L, cut.trimStart(9000).length)
        assertEquals(100L, cut.trimEnd(0).length)
        assertEquals(8050L, cut.trimEnd(9999).end)
        assertEquals(0L, cut.moveTo(-5).start)
        assertEquals(5550L, cut.moveTo(9999).start)
        assertEquals(10550L, Export(cut, p, Options()).total)
        assertEquals(8050L, s.copy(clips = listOf(cut, c)).enqueue().clip!!.length)
    }

    @Test
    fun freshEditorLeavesEveryJobAndPresetIntact() {
        val jobs = Status.entries.map { Export(c, p, s.options, status = it) }
        val before = s.copy(current = 1, jobs = jobs)
        val after = before.freshEditor()
        assertNull(after.clip)
        assertTrue(after.clips.isEmpty())
        assertEquals(0, after.current)
        assertEquals(before.jobs, after.jobs)
        assertEquals(before.options, after.options)
        assertEquals(p, after.preset)
        assertEquals(p, after.waiting!!.preset)
    }

    @Test
    fun oldSessionImportsIgnoreRemovedDurationSettings() {
        val gson = Gson()
        val json =
            gson
                .toJson(s.enqueue())
                .replace("\"next\":true", "\"remember\":true,\"duration\":3000,\"next\":true")
                .replace("\"favorite\":false", "\"loop\":true,\"favorite\":false")
        val old = gson.fromJson(json, Session::class.java).recover().freshEditor()
        assertEquals(8050L, old.jobs.single().clip.length)
        assertEquals(p, old.preset)
        assertNull(old.clip)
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
