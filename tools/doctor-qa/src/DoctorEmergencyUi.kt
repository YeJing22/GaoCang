package com.yejing.artvault

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.util.zip.ZipFile

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="zh-rCN-w320dp-h640dp-port-xhdpi",shadows=[TestVaultAccess::class])
class DoctorEmergencyUi {
    @get:Rule(order=0) val tmp=TemporaryFolder()
    private lateinit var root:File
    private val journal get()=File(root,".artvault/journal/partial.json")
    private val record get()=File(root,"meta/artworks/unreadable.json")
    @get:Rule(order=1) val setup:ExternalResource=object:ExternalResource() {
        override fun before() {
            root=tmp.newFolder("测试库")
            check(VaultLocator.initVault(root))
            record.writeBytes(byteArrayOf(0,-1,2,3))
            journal.apply{ checkNotNull(parentFile).mkdirs(); writeText("{bad") }
            with(Prefs(RuntimeEnvironment.getApplication())) { seenPicker=true;vaultPath=root.absolutePath }
        }
    }
    @get:Rule(order=2) val ui=createAndroidComposeRule<MainActivity>()

    private fun settle(){ ui.mainClock.advanceTimeBy(750);ui.waitForIdle() }
    private fun waitFor(s:String){
        try { ui.waitUntil(12000) { ui.onAllNodesWithText(s,substring=true).fetchSemanticsNodes().isNotEmpty() } }
        catch(e:Throwable) { println(ui.onAllNodes(isRoot()).printToString(maxDepth=9)); throw e }
        settle()
    }
    private fun screenshot(name:String){
        val pic=ui.runOnIdle {
            val view=checkNotNull(ShadowDialog.getLatestDialog()?.window?.decorView)
            Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
        }
        val folder=File(System.getProperty("gaocang.screens")!!).apply{mkdirs()}
        File(folder,"$name.png").outputStream().use { pic.compress(Bitmap.CompressFormat.PNG,100,it) }
    }
    @Test fun blockedJournalAllowsOnlyEmergencyBackup(){
        waitFor("GC-5001")
        screenshot("emergency")
        ui.onNodeWithText("先备份元数据").performScrollTo().assertIsDisplayed().performTouchInput { click() }
        waitFor("已备份到")
        screenshot("emergency-saved")
        val archive=File(root,"稿仓备份").listFiles()!!.single{it.extension=="zip"}
        ZipFile(archive).use { zip ->
            val entry=checkNotNull(zip.getEntry("meta/artworks/unreadable.json"))
            assertArrayEquals(byteArrayOf(0,-1,2,3),zip.getInputStream(entry).readBytes())
            assertTrue(zip.entries().asSequence().none{it.name.startsWith(".artvault/")})
        }
        ui.onNodeWithText("重试恢复").performTouchInput{click()}
        settle()
        waitFor("GC-5001")
        assertEquals("{bad",journal.readText())
        assertArrayEquals(byteArrayOf(0,-1,2,3),record.readBytes())
        assertTrue(OperationJournal.isBlocked(root))
        ui.onNodeWithText("展厅").assertDoesNotExist()
    }
}
