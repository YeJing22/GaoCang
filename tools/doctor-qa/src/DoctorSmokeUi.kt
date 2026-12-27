package com.yejing.artvault
import android.os.Build
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import java.io.File
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers="zh-rCN-w362dp-h738dp-port-xhdpi")
class DoctorSmokeUi {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    @Test fun smoke() {
        assertEquals(35, Build.VERSION.SDK_INT)
        ui.setContent { GaoCangTheme { Text("稿仓测试") } }
        ui.onNodeWithText("稿仓测试").assertIsDisplayed()
    }
    @Test fun chooserGrantsOnlyOneTemporaryReadOnlyUri() {
        var requested: Intent?=null
        val ctx=object: ContextWrapper(ui.activity) {
            override fun startActivity(intent:Intent) { requested=intent }
        }
        val subdir=File(ctx.cacheDir,"issue-shares/test").apply { mkdirs() }
        val sample=File(subdir, "test1234567.json").apply { writeBytes(byteArrayOf(0,-1,7)) }
        // AndroidX FileProvider checks canonicalPath.startsWith(root + "/"), even on Windows.
        // Use an Android-form relative path in the input only. The provider and intents are real.
        val file = if (File.separatorChar == '/') sample else object : File(sample.path) {
            override fun getCanonicalPath() = subdir.parentFile!!.canonicalPath + "/test/" + sample.name
        }
        shareIssueCopy(ctx, file)
        val chooser=checkNotNull(requested)
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        val send=checkNotNull(chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java))
        assertEquals(Intent.ACTION_SEND,send.action)
        assertEquals("application/json",send.type)
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION,send.flags)
        assertEquals(1,send.clipData?.itemCount)
        val uri=checkNotNull(send.getParcelableExtra(Intent.EXTRA_STREAM,Uri::class.java))
        assertEquals("content",uri.scheme)
        assertEquals(ctx.packageName+".issuefiles",uri.authority)
        assertEquals(uri,send.clipData!!.getItemAt(0).uri)
        assertFalse(uri.toString().contains(ctx.cacheDir.absolutePath))
        assertEquals(listOf("record", "test", sample.name), uri.pathSegments)
        if (File.separatorChar == '/') {
            assertArrayEquals(sample.readBytes(),ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() })
        }
    }
}
