package com.yejing.artvault

import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers="zh-rCN-w362dp-h738dp-port-xhdpi")
class DoctorReportUi {
    @get:Rule val tmp = TemporaryFolder()
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private fun screenshot(name: String, dialog: Boolean = false) {
        ui.mainClock.advanceTimeBy(750)
        ui.waitForIdle()
        val bitmap = if (dialog) ui.runOnIdle {
            val view=checkNotNull(ShadowDialog.getLatestDialog()?.window?.decorView)
            android.graphics.Bitmap.createBitmap(view.width,view.height,android.graphics.Bitmap.Config.ARGB_8888)
                .also {view.draw(android.graphics.Canvas(it))}
        } else ui.onAllNodes(isRoot())[0].captureToImage().asAndroidBitmap()
        val folder = File(System.getProperty("gaocang.screens")!!).apply { mkdirs() }
        File(folder, "$name.png").outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun failedFileFocusAndBack() {
        val root = tmp.newFolder("vault")
        val live = File(root, "meta/artworks").apply { mkdirs() }
        val bad = File(live,"mxsyv6uh123.json").apply { writeText("\"\"") }
        val lib = Library(live,File(root,"thumbs"),File(root,"blobs"),false)
        val tax = Taxonomy(File(root,"meta/taxonomy.json")).load()
        val artists = ArtistBook.load(root)
        val tags = TagBook.load(root)
        val folders = FolderBook.load(root)
        var closed = 0
        var focused by mutableStateOf(true)
        ui.setContent {
            GaoCangTheme {
                DoctorScreen(root=root,lib=lib,focusFile=bad.name,autoOpen=focused,
                    onFocusHandled={focused=false},fromMerge=true,arts=emptyList(),
                    artists=artists,tags=tags,folders=folders,tax=tax,
                    onClose={closed++},onChanged={error("test vault changed")},onOpenArt={_,_->error("bad art navigated")})
            }
        }
        ui.waitUntil(15000) { ui.onAllNodesWithText("异常稿件文件").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("异常稿件文件").assertIsDisplayed()
        screenshot("failed-record", dialog = true)
        ui.onNodeWithText("关闭").performClick()
        ui.waitForIdle()
        ui.onNodeWithText("本次合并遇到的问题").assertIsDisplayed()
        screenshot("report")
        assertFalse(focused)
        assertEquals(0, closed)
        ui.onNodeWithText("重新体检").performClick()
        ui.waitUntil(15000) { ui.onAllNodesWithText("本次合并遇到的问题").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("异常稿件文件").assertDoesNotExist()
        ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.waitForIdle()
        assertEquals(1, closed)
        assertEquals("\"\"", bad.readText())
    }
}
