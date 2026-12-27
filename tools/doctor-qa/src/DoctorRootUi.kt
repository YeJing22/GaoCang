package com.yejing.artvault

import android.graphics.Bitmap
import android.content.ClipboardManager
import android.os.Environment
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import java.io.File

@Implements(Environment::class)
class TestVaultAccess : org.robolectric.shadows.ShadowEnvironment() {
    companion object {
        @JvmStatic @Implementation fun isExternalStorageManager() = true
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="zh-rCN-w362dp-h738dp-port-xhdpi",shadows=[TestVaultAccess::class])
class DoctorRootUi {
    @get:Rule(order=0) val tmp = TemporaryFolder()
    private lateinit var root: File
    private val bad get() = File(root,"meta/artworks/mxsyv6uh123.json")
    private fun snapshot() = File(root,"meta/artworks").listFiles()!!.filter { it.extension=="json" }.associate { it.name to it.readText() }
    private fun seed(id: String, title: String, date: String, color: Int) {
        val thumb = File(root,"thumbs/ab$id.w640.webp")
        val blob = File(root,"blobs/ab/ab$id.png")
        checkNotNull(blob.parentFile).mkdirs()
        checkNotNull(thumb.parentFile).mkdirs()
        val pic = Bitmap.createBitmap(32,48,Bitmap.Config.ARGB_8888).apply {eraseColor(color)}
        blob.outputStream().use { check(pic.compress(Bitmap.CompressFormat.PNG,100,it)) }
        blob.copyTo(thumb)
        pic.recycle()
        val v = JSONObject().put("id","v$id").put("blob","ab$id").put("ext","png")
            .put("w",32).put("h",48).put("is_primary",true)
        val raw = JSONObject().put("id",id).put("rev",1).put("title",title).put("received_at",date)
            .put("versions",JSONArray().put(v)).put("note","private-note-$id")
        File(root,"meta/artworks/$id.json").writeText(raw.toString())
    }
    @get:Rule(order=1) val setup: ExternalResource = object:ExternalResource() {
        override fun before() {
            root=tmp.newFolder("temporary-vault")
            check(VaultLocator.initVault(root))
            val ctx=RuntimeEnvironment.getApplication()
            with(Prefs(ctx)) { seenPicker=true; vaultPath=root.absolutePath;showCardTitle=true }
            seed("A","晨光","2026-03-03",0xff8a7858.toInt())
            seed("B","晚风","2026-03-02",0xff657885.toInt())
            bad.writeText("\"\"")
        }
    }
    @get:Rule(order=2) val ui=createAndroidComposeRule<MainActivity>()

    private fun settle() { ui.mainClock.advanceTimeBy(700);ui.waitForIdle() }
    private fun waitFor(text:String) {
        try {
            ui.waitUntil(18000){ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()}
        } catch(e:Throwable) {
            println("waiting for "+text+"\n"+ui.onAllNodes(isRoot()).printToString(maxDepth=9))
            throw e
        }
        settle()
    }
    private fun click(text:String) {
        waitFor(text)
        ui.onAllNodesWithText(text).onLast().performClick()
        settle()
    }
    private fun back() {ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() };settle()}
    private fun screenshot(name:String) {
        settle()
        val bitmap=ui.onAllNodes(isRoot())[0].captureToImage().asAndroidBitmap()
        val target = File(System.getProperty("gaocang.screens")!!).apply{ mkdirs() }
        File(target,"$name.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
    }
    private fun openDoctorFromMerge(closeFile: Boolean = true) {
        waitFor("晨光")
        ui.onNodeWithText("晨光").performTouchInput { longClick() }
        settle()
        click("全选")
        click("合并")
        waitFor("全库体检并定位文件")
        click("2 · 1 版")
        waitFor("主 · 2")
        waitFor("全库体检并定位文件")
        screenshot("before-check")
        click("全库体检并定位文件")
        waitFor("异常稿件文件")
        if (!closeFile) return
        ui.onAllNodesWithText("关闭").onLast().performClick()
        settle()
        waitFor("本次合并遇到的问题")
        screenshot("report-from-merge")
    }
    @Test fun recoverUnselectedFileAndResumeSecondPrimaryWithoutWritingMerge() {
        val source = File(root, "blobs/ab/abA.png")
        val sha = fileDigest(source)
        val blob = File(root, "blobs/${sha.take(2)}/$sha.png")
        checkNotNull(blob.parentFile).mkdirs()
        source.copyTo(blob)
        source.copyTo(File(root, "thumbs/$sha.w640.webp"))
        val payload = JSONObject(File(root, "meta/artworks/A.json").readText())
            .put("id", bad.nameWithoutExtension).put("title", "独立稿件").put("price_total", 0)
        payload.getJSONArray("versions").getJSONObject(0).put("blob", sha)
        bad.writeText(JSONObject.quote(payload.toString()))
        val before = snapshot()
        openDoctorFromMerge(closeFile = false)
        click("查找可恢复记录")
        click("文件内的完整记录 · 从文件内解出")
        click("恢复这份记录")
        assertEquals(before, snapshot())
        click("确认恢复")
        waitFor("稿件已恢复并核验")
        click("重新体检")
        waitFor("全部通过")
        click("返回合并预览 ›")
        waitFor("合并 2 件")
        ui.onNodeWithText("主 · 2").assertExists()
        ui.onNodeWithText("合并 2 件").assertIsEnabled()
        screenshot("rescue-and-resume")
        assertEquals("独立稿件", JSONObject(bad.readText()).getString("title"))
        assertEquals(sha, fileDigest(blob))
        assertEquals(before - bad.name, snapshot() - bad.name)
        assertTrue(OperationJournal.history(root).isEmpty())
    }
    @Test fun selectionOrderAndPrimarySurviveDoctorRoundTrip() {
        val before = snapshot()
        openDoctorFromMerge()
        click("复制诊断信息")
        val text=ui.runOnIdle {
            ui.activity.getSystemService(ClipboardManager::class.java)!!.primaryClip!!.getItemAt(0).text.toString()
        }
        assertTrue("missing code", "GC-1001" in text)
        assertTrue("missing filename",bad.name in text)
        assertFalse("private report", listOf("private-note",root.absolutePath,"晨光","晚风").any { it in text })
        back()
        waitFor("全库体检并定位文件")
        ui.onNodeWithText("主 · 2").assertExists()
        screenshot("after-check")
        back()
        waitFor("已选 2 件 · 2 版")
        back()
        ui.onNodeWithText("全选").assertDoesNotExist()
        assertEquals(before,snapshot())
    }
    @Test fun explicitExitFromDoctorDoesNotReopenMergeOrClearUnderlyingSelection() {
        val before=snapshot()
        openDoctorFromMerge()
        click("退出合并")
        waitFor("已选 2 件 · 2 版")
        ui.onNodeWithText("合并为一件").assertDoesNotExist()
        back()
        ui.onNodeWithText("全选").assertDoesNotExist()
        assertEquals(before,snapshot())
    }
    @Test fun homeHealthNoticeAndBackDoNotOpenMerge() {
        val before=snapshot()
        waitFor("有 1 份稿件记录未能读取")
        screenshot("home-health")
        click("去体检 ›")
        waitFor("复制诊断信息")
        ui.onNodeWithText("异常稿件文件").assertDoesNotExist()
        ui.onNodeWithText("返回合并预览 ›").assertDoesNotExist()
        back()
        waitFor("晨光")
        ui.onNodeWithText("合并为一件").assertDoesNotExist()
        assertEquals(before,snapshot())
    }
    @Test fun returningAfterExternalRepairRebuildsPreviewWithoutCommitting() {
        openDoctorFromMerge()
        check(bad.renameTo(File(tmp.root,"outside-vault.json")))
        val before = snapshot()
        click("重新体检")
        waitFor("全部通过")
        click("返回合并预览 ›")
        waitFor("合并 2 件")
        ui.onNodeWithText("合并 2 件").assertIsEnabled()
        ui.onNodeWithText("主 · 2").assertExists()
        screenshot("new-preview")
        assertEquals(before,snapshot())
    }
    @Test fun missingSelectionCancelsResumeRatherThanMergingRemainingArt() {
        openDoctorFromMerge()
        check(File(root,"meta/artworks/B.json").renameTo(File(tmp.root,"old-B.json")))
        val before = snapshot()
        click("返回合并预览 ›")
        waitFor("晨光")
        ui.waitUntil(15000){ui.onAllNodesWithText("晚风").fetchSemanticsNodes().isEmpty()}
        settle()
        ui.onNodeWithText("合并为一件").assertDoesNotExist()
        assertEquals(before,snapshot())
    }
}
