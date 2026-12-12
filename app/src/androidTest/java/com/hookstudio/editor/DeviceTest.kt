package com.hookstudio.editor

import android.content.Context
import android.media.MediaMetadataRetriever
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.*
import java.io.File

class DeviceTest {
    @get:Rule val compose=createAndroidComposeRule<MainActivity>()

    private fun fixture(context:Context,name:String):File {
        val file=File(context.cacheDir,name)
        InstrumentationRegistry.getInstrumentation().context.assets.open(name).use { src ->
            file.outputStream().use { src.copyTo(it) }
        }
        return file
    }
    @Test fun nativeDecodeAndRender() = runBlocking {
        val ctx=compose.activity
        val engine=Renderer(ctx)
        val m=engine.inspect(fixture(ctx,"hook.mp4"),"hook",false)
        val p=engine.inspect(fixture(ctx,"overlay.png"),"overlay",true)
        Assert.assertTrue(p.alpha)
        val target=File(ctx.cacheDir,"smoke.mp4")
        engine.render(Export(Clip(m),Preset(p,"device"),Options(size=160,aspect="1:1")),target) {}
        val r=MediaMetadataRetriever()
        try {
            r.setDataSource(target.path)
            Assert.assertEquals("12000",r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION))
        } finally { r.release() }
    }

    @Test fun dragQueueAdvanceAndPersistSettings() {
        compose.waitUntil(10000) {Studio.ready.value}
        val before=Studio.state.value
        val ctx=compose.activity
        val m=Media(fixture(ctx,"hook.mp4").path,"hook",6000,160,160,false)
        val other=m.copy(path=fixture(ctx,"hook.mp4").copyTo(File(ctx.cacheDir,"second.mp4"),true).path)
        val p=Preset(m,"Sample")
        try {
            Studio.edit {Session(listOf(Clip(m),Clip(other)),presets=listOf(p),selected=p.id,paused=true)}
            compose.onNodeWithTag("Hook selection").performTouchInput { swipe(center,center+androidx.compose.ui.geometry.Offset(85f,0f),500) }
            compose.waitUntil(5000) { Studio.state.value.clip!!.start>0 }
            compose.onNodeWithTag("Duration").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) {it(3500f)}
            compose.onNodeWithText("Add to Export Queue").performClick()
            compose.waitUntil(5000) {Studio.state.value.current==1}
            Assert.assertEquals(3500,Studio.state.value.jobs.single().clip.length)
            compose.onNodeWithText("Settings").performClick()
            compose.onNodeWithText("720p").performScrollTo().performClick()
            compose.waitUntil(5000) { Studio.state.value.options.size==720 }
        } finally { Studio.edit { before } }
    }
}
