package com.hookstudio.editor

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.*

class DeviceTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun fixture(context: Context, name: String): File {
        val file = File(context.cacheDir, name)
        InstrumentationRegistry.getInstrumentation().context.assets.open(name).use { src ->
            file.outputStream().use { src.copyTo(it) }
        }
        return file
    }

    @Test
    fun nativeDecodeAndRender() = runBlocking {
        val ctx = compose.activity
        val engine = Renderer(ctx)
        val m = engine.inspect(fixture(ctx, "hook.mp4"), "hook", false)
        val p = engine.inspect(fixture(ctx, "overlay.png"), "overlay", true)
        Assert.assertTrue(p.alpha)
        val target = File(ctx.cacheDir, "smoke.mp4")
        engine.render(
            Export(Clip(m), Preset(p, "device"), Options(size = 160, aspect = "1:1")),
            target,
        ) {}
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(target.path)
            // Android may include one AAC packet of encoder delay in movie duration.
            val duration =
                r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
            Assert.assertTrue(
                "Movie duration $duration ms",
                kotlin.math.abs(duration - 12000L) <= 22,
            )
        } finally {
            r.release()
        }
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(target.path)
            val tracks =
                (0 until extractor.trackCount).map {
                    extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)
                }
            Assert.assertTrue("Missing AAC", "audio/mp4a-latm" in tracks)
            extractor.selectTrack(tracks.indexOf("video/avc"))
            val times = mutableListOf<Long>()
            while (extractor.sampleTime >= 0) {
                times.add(extractor.sampleTime)
                if (!extractor.advance()) break
            }
            // AVC may use B-frames. Inspect presentation order, not decode order.
            times.sort()
            Assert.assertEquals("Video samples", 360, times.size)
            Assert.assertTrue("Video start ${times.first()} us", times.first() in 0..33334L)
            times.forEachIndexed { i, time ->
                Assert.assertEquals(
                    "Frame $i",
                    i * 1_000_000.0 / 30,
                    (time - times.first()).toDouble(),
                    2.0,
                )
            }
            Assert.assertEquals("Freeze frame count", 240, times.drop(120).size)
            Assert.assertEquals(
                "Freeze starts at 4 seconds",
                4_000_000L,
                times[120] - times.first(),
            )
        } finally {
            extractor.release()
        }
    }

    @Test
    fun exportServicePublishesReadableGalleryVideo() = runBlocking {
        Assume.assumeTrue(android.os.Build.VERSION.SDK_INT >= 29)
        withTimeout(10000) { Studio.ready.first { it } }
        val before = Studio.state.value
        val ctx = compose.activity
        val engine = Renderer(ctx)
        val source = engine.inspect(fixture(ctx, "hook.mp4"), "hook", false)
        val layer = engine.inspect(fixture(ctx, "overlay.png"), "layer", true)
        val job = Export(Clip(source), Preset(layer, "device"), Options(size = 160, aspect = "1:1"))
        try {
            Studio.edit { Session(jobs = listOf(job)) }
            ExportService.start(ctx)
            val result =
                withTimeout(120000) {
                    Studio.state.first { !it.jobs.single().status.pending }.jobs.single()
                }
            Assert.assertEquals(result.error, Status.Completed, result.status)
            val uri = Uri.parse(result.uri)
            try {
                ctx.contentResolver.openFileDescriptor(uri, "r")!!.use {
                    Assert.assertTrue(it.statSize > 1000L)
                }
            } finally {
                ctx.contentResolver.delete(uri, null, null)
            }
        } finally {
            Studio.edit { before }
        }
    }

    @Test
    fun dragQueueAdvanceAndPersistSettings() {
        compose.waitUntil(10000) { Studio.ready.value }
        val before = Studio.state.value
        val ctx = compose.activity
        val m = Media(fixture(ctx, "hook.mp4").path, "hook", 6000, 160, 160, false)
        val other =
            m.copy(
                path = fixture(ctx, "hook.mp4").copyTo(File(ctx.cacheDir, "second.mp4"), true).path
            )
        val p = Preset(m, "Sample")
        try {
            Studio.edit {
                Session(
                    listOf(Clip(m), Clip(other)),
                    presets = listOf(p),
                    selected = p.id,
                    paused = true,
                )
            }
            compose.onNodeWithTag("Hook selection").performTouchInput {
                swipe(center, center + androidx.compose.ui.geometry.Offset(85f, 0f), 500)
            }
            compose.waitUntil(5000) { Studio.state.value.clip!!.start > 0 }
            compose.onNodeWithTag("Duration").performSemanticsAction(
                androidx.compose.ui.semantics.SemanticsActions.SetProgress
            ) {
                it(3500f)
            }
            compose.onNodeWithText("Add to Export Queue").performClick()
            compose.waitUntil(5000) { Studio.state.value.current == 1 }
            Assert.assertEquals(3500, Studio.state.value.jobs.single().clip.length)
            compose.onNodeWithText("Settings").performClick()
            compose.onNodeWithText("720p").performScrollTo().performClick()
            compose.waitUntil(5000) { Studio.state.value.options.size == 720 }
        } finally {
            Studio.edit { before }
        }
    }
}
