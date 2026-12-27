package com.yejing.artvault

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import kotlinx.coroutines.runBlocking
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
import org.robolectric.shadows.ShadowDialog
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipFile

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="zh-rCN-w362dp-h738dp-port-xhdpi",shadows=[TestVaultAccess::class])
class DoctorRescueUi {
    @get:Rule(order=0) val tmp=TemporaryFolder()
    private lateinit var root: File
    private val ctx get()=RuntimeEnvironment.getApplication()
    private val key get()=sha256OfStream(root.absolutePath.byteInputStream())
    private val prefs get()=Prefs(ctx)
    private val id="01KCR8MSJTAGDS2Z3A1QV08N2N"
    private val record get()=File(root,"meta/artworks/$id.json")
    private val healthy get()=File(root,"meta/artworks/other.json")
    private val guard get()=VaultBackups(root,ctx.noBackupFilesDir)
    private val hashes=mutableListOf<String>()
    private var prefix="narrow"
    private lateinit var healthyText:String
    private lateinit var originalText:String
    private fun seedImage(n:Int): JSONObject {
        val pic=Bitmap.createBitmap(160,200,Bitmap.Config.ARGB_8888)
        pic.eraseColor(if(n==1) 0xffd5dcba.toInt() else 0xffbfd8dc.toInt())
        val canvas=Canvas(pic)
        val paint=Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color=if(n==1) 0xffd08a4d.toInt() else 0xff6575a4.toInt()
        canvas.drawCircle(if(n==1) 88f else 72f,78f,52f,paint)
        paint.color=if(n==1) 0xff80865c.toInt() else 0xff3e6a72.toInt()
        canvas.drawRoundRect(9f,118f,151f,186f,16f,16f,paint)
        val bytes=ByteArrayOutputStream().use { out ->
            check(pic.compress(Bitmap.CompressFormat.PNG,100,out))
            out.toByteArray()
        }
        pic.recycle()
        val sha=sha256OfStream(bytes.inputStream())
        hashes+=sha
        File(root,"blobs/${sha.take(2)}/$sha.png").apply { checkNotNull(parentFile).mkdirs();writeBytes(bytes) }
        File(root,"thumbs/$sha.w640.webp").writeBytes(bytes)
        return JSONObject().put("id","version$n").put("blob",sha).put("ext","png")
            .put("label",if (n==1) "带背景" else "透明底")
            .put("w",160).put("h",200).put("sort",n-1).put("is_primary",n==1)
    }
    @get:Rule(order=1) val caseName=org.junit.rules.TestName()
    @get:Rule(order=2) val setup:ExternalResource=object:ExternalResource() {
        override fun before() {
            RuntimeEnvironment.setFontScale(if (caseName.methodName.startsWith("large")) 1.45f else 1f)
            root=tmp.newFolder("演练稿库")
            check(VaultLocator.initVault(root))
            with(prefs) {
                seenPicker=true; vaultPath=root.absolutePath; showCardTitle=true;setAutomaticBackup(key,false)
                hidePrices=caseName.methodName.startsWith("hidden")
            }
            val one=seedImage(1)
            val two=seedImage(2)
            check(hashes.distinct().size==2)
            originalText=JSONObject().put("id",id).put("title","晨光与晚风").put("rev",7)
                .put("received_at","2026-10-03").put("price_total",0).put("artist_id",JSONObject.NULL)
                .put("tag_ids",JSONArray()).put("character_ids",JSONArray()).put("note","测试备注")
                .put("external_unknown","未知字段仍需保留").put("versions",JSONArray().put(one).put(two)).toString(2)
            record.writeText(originalText)
            healthyText=JSONObject().put("id","other").put("title","独立稿件").put("rev",2)
                .put("received_at","2026-10-02").put("versions",JSONArray().put(JSONObject(one.toString()).put("id","other-primary"))).toString()
            healthy.writeText(healthyText)
            checkOriginals()
        }
    }
    @get:Rule(order=3) val ui=createAndroidComposeRule<MainActivity>()
    private fun checkOriginals() {
        assertEquals(healthyText,healthy.readText())
        for (sha in hashes) assertEquals(sha,fileDigest(File(root,"blobs/${sha.take(2)}/$sha.png")))
    }
    private fun settle() { ui.mainClock.advanceTimeBy(750); ui.waitForIdle() }
    private fun back() { ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() };settle() }
    private fun nodes(text:String,part:Boolean=false) = ui.onAllNodesWithText(text,substring=part)
    private fun waitFor(text:String, part:Boolean=false) {
        try {
            ui.waitUntil(11000){nodes(text,part).fetchSemanticsNodes().isNotEmpty()}
            settle()
        } catch(e:Throwable) {
            println("Cannot find $text\n"+ui.onAllNodes(isRoot()).printToString(maxDepth=10))
            screenshot("failure")
            throw e
        }
    }
    private fun click(text:String,part:Boolean=false,scroll:Boolean=false) {
        waitFor(text,part)
        val node=nodes(text,part).onLast()
        if (scroll) {node.performScrollTo();settle()}
        node.assertIsDisplayed().performTouchInput{click()}
        settle()
    }
    private fun screenshot(name:String,dialog:Boolean=false){
        settle()
        val pic=if(dialog) ui.runOnIdle {
            val decor=checkNotNull(ShadowDialog.getLatestDialog()?.window?.decorView)
            Bitmap.createBitmap(decor.width,decor.height,Bitmap.Config.ARGB_8888)
                .also { decor.draw(Canvas(it)) }
        } else ui.onAllNodes(isRoot())[0].captureToImage().asAndroidBitmap()
        val target = File(System.getProperty("gaocang.screens")!!).apply{ mkdirs() }
        File(target,"$prefix-$name.png").outputStream().use{pic.compress(Bitmap.CompressFormat.PNG,100,it)}
    }
    private fun openMaintenance(){
        click("我的")
        click("维护与清理",scroll=true)
        waitFor("元数据备份")
        screenshot("maintenance")
        click("元数据备份",scroll=true)
        waitFor("立即手动备份")
        screenshot("backup-before")
    }
    private fun backupFromPage(){
        click("立即手动备份")
        waitFor("已保存到稿库", true)
        waitFor("备份记录 · 1 份")
        screenshot("backup-complete")
        val file=checkNotNull(guard.manualDirectory.listFiles()?.singleOrNull {it.extension=="zip"})
        ZipFile(file).use { zip ->
            val member=checkNotNull(zip.getEntry("meta/artworks/$id.json"))
            assertArrayEquals(originalText.toByteArray(),zip.getInputStream(member).readBytes())
            assertTrue(zip.entries().asSequence().none{it.name.startsWith("blobs/")||it.name.startsWith("thumbs/")})
        }
        checkOriginals()
    }
    @Test @Config(qualifiers="zh-rCN-w360dp-h710dp-port-xhdpi")
    fun largeFontBackupAndRestore(){
        prefix="large-font"
        assertEquals(1.45f,ui.activity.resources.configuration.fontScale,0.01f)
        openRecovery()
        confirmRecovery()
        click("重新体检")
        waitFor("全部通过")
        screenshot("passed")
        checkOriginals()
    }
    @Test @Config(qualifiers="zh-rCN-w360dp-h710dp-port-xhdpi")
    fun largeFontTouchesLastBackupRecordAfterProgrammaticScroll(){
        prefix="large-list"
        openMaintenance()
        backupFromPage()
        nodes("手动备份").onLast().performScrollTo()
        screenshot("after-scroll")
        click("手动备份")
        waitFor("校验备份")
        screenshot("item-dialog",dialog=true)
        click("校验备份")
        waitFor("备份内容与保存时一致",true)
        assertEquals(originalText,record.readText())
    }
    private fun openRecovery(){
        openMaintenance()
        backupFromPage()
        record.writeText("\"\"")
        click("到稿库体检查找可恢复记录 ›",scroll=true)
        waitFor("稿件记录无法解析")
        screenshot("broken-report")
        click("$id.json",part=true,scroll=true)
        waitFor("异常稿件文件")
        screenshot("issue-dialog",dialog=true)
        if (prefix=="large-font") {
            nodes("打开所在文件夹").onLast().performScrollTo()
            screenshot("issue-bottom",dialog=true)
            nodes("打开所在文件夹").onLast().assertIsDisplayed()
        }
        click("查找可恢复记录",scroll=true)
        waitFor("核对 ›")
        nodes("稿件记录无法解析").assertCountEquals(0)
        screenshot("candidates")
        click("元数据备份 · 手动备份",scroll=true)
        waitFor("核对恢复内容")
        screenshot("preview")
        if (prefs.hidePrices) {
            nodes("¥0").assertCountEquals(0)
            nodes("金额已隐藏").onLast().assertExists()
        } else nodes("¥0").onLast().assertExists()
        nodes("测试备注").onLast().assertExists()
        ui.onAllNodes(isRoot())[0].performTouchInput { swipeUp(startY=height*0.74f,endY=height*0.15f) }
        screenshot("preview-bottom")
        assertEquals("\"\"",record.readText())
        click("恢复这份记录")
        waitFor("确认替换这份异常记录？")
        screenshot("confirm",dialog=true)
        assertEquals("\"\"",record.readText())
    }
    @Test fun hiddenAmountsAndCancelledConfirmationDoNotChangeRecords(){
        prefix="hidden"
        openRecovery()
        click("取消")
        assertEquals("\"\"",record.readText())
        back()
        waitFor("稿件救援")
        // 返回候选页会重新异步核对来源，忙碌遮罩按约定吞掉返回键。
        waitFor("返回体检")
        nodes("返回体检").onLast().assertIsEnabled()
        back()
        ui.waitUntil(10000) { nodes("稿件救援").fetchSemanticsNodes().isEmpty() }
        waitFor("稿件记录无法解析")
        assertEquals("\"\"",record.readText())
        checkOriginals()
    }
    @Test fun automaticBackupWhenEnabledProducesPrivateSnapshotOnly(){
        prefix="auto-on"
        openMaintenance()
        assertFalse(prefs.automaticBackup(key))
        click("自动备份")
        ui.mainClock.advanceTimeBy(4500)
        waitFor("最近一次",part=true)
        screenshot("completed")
        val list=runBlocking{guard.list()}
        val auto=list.copies.single {it.kind==BackupKind.AUTO}
        assertTrue(auto.file.canonicalFile.toPath().startsWith(ctx.noBackupFilesDir.canonicalFile.toPath()))
        assertTrue(guard.manualDirectory.listFiles().orEmpty().isEmpty())
        runBlocking {guard.verify(auto)}
        assertEquals(originalText,record.readText())
        checkOriginals()
    }
    @Test fun exportPrivateSnapshotKeepsExactMetadataAndCreatesNoRollbackPermission() {
        prefix = "export"
        openMaintenance()
        click("自动备份")
        ui.mainClock.advanceTimeBy(4500)
        waitFor("最近一次", part = true)
        waitFor("备份记录 · 1 份")
        val original = runBlocking { guard.list().copies.single() }
        assertTrue(guard.manualDirectory.listFiles().isNullOrEmpty())
        click("自动备份", scroll = true)
        click("另存到稿库", scroll = true)
        waitFor("已另存到", part = true)
        val exported = runBlocking { guard.list().copies.single { it.kind == BackupKind.EXPORT } }
        assertArrayEquals(original.file.readBytes(), exported.file.readBytes())
        assertFalse(runBlocking { ArtworkRescue(guard, ctx.cacheDir).canUndo(exported) })
        checkOriginals()
    }
    @Test fun externalChangeBetweenConfirmationAndRecoveryStopsReplacement(){
        prefix="changed"
        openRecovery()
        val trusted=JSONObject(originalText).put("title","新同步到的内容").put("rev",25).toString()
        record.writeText(trusted)
        click("确认恢复")
        waitFor("体检后文件已变化",true)
        screenshot("write-blocked")
        assertEquals(trusted,record.readText())
        assertTrue(runBlocking{guard.list().copies.none{it.kind==BackupKind.BEFORE}})
        nodes("恢复这份记录").assertCountEquals(0)
        click("重新体检")
        waitFor("全部通过")
        assertEquals(trusted,record.readText())
        checkOriginals()
    }
    @Test fun externalChangeAfterRecoveryDisablesUndo(){
        prefix="undo-blocked"
        openRecovery()
        confirmRecovery()
        click("重新体检")
        waitFor("全部通过")
        back()
        waitFor("立即手动备份")
        val fresh=JSONObject(record.readText()).put("title","另有修改").toString()
        record.writeText(fresh)
        click("恢复前备份",scroll=true)
        waitFor("稿件与恢复时不同",true)
        screenshot("not-undoable",dialog=true)
        nodes("撤回这次恢复").assertCountEquals(0)
        assertEquals(fresh,record.readText())
        checkOriginals()
    }
    private fun confirmRecovery(){
        click("确认恢复")
        waitFor("稿件已恢复并核验")
        screenshot("restored")
        checkOriginals()
        val restored=JSONObject(record.readText())
        assertEquals("未知字段仍需保留",restored.getString("external_unknown"))
        assertEquals(0,restored.getInt("price_total"))
        assertEquals(listOf("version1","version2"),checkNotNull(parseArt(record.readText())).versions.map{it.id})
        assertTrue(runBlocking{guard.list().copies.any{it.kind==BackupKind.BEFORE}})
    }
    @Test fun verifyManualBackupToggleAndCancel(){
        openMaintenance()
        backupFromPage()
        click("手动备份",scroll=true)
        waitFor("校验备份")
        screenshot("verify-dialog",dialog=true)
        click("校验备份")
        waitFor("备份内容与保存时一致",true)
        screenshot("verified")
        assertFalse(prefs.automaticBackup(key))
        click("自动备份",scroll=true)
        assertTrue(prefs.automaticBackup(key))
        screenshot("automatic-on")
        click("自动备份",scroll=true)
        assertFalse(prefs.automaticBackup(key))
        back()
        waitFor("空间与维护")
        click("元数据备份",scroll=true)
        waitFor("立即手动备份")
        assertFalse(prefs.automaticBackup(key))
        assertEquals(originalText,record.readText())
        checkOriginals()
    }
    @Test fun restoreThenRescanThenUndoFromBackup(){
        openRecovery()
        confirmRecovery()
        click("重新体检")
        waitFor("全部通过")
        screenshot("passed")
        back()
        waitFor("立即手动备份")
        click("恢复前备份",scroll=true)
        val available=runBlocking {
            val b=guard.list().copies.first { it.kind==BackupKind.BEFORE }
            ArtworkRescue(guard,ctx.cacheDir).canUndo(b)
        }
        assertTrue(available)
        screenshot("before-undo-dialog",dialog=true)
        click("撤回这次恢复")
        waitFor("确认撤回")
        screenshot("undo-confirm",dialog=true)
        click("确认撤回")
        waitFor("已撤回，原异常记录已还原",true)
        screenshot("reverted")
        assertEquals("\"\"",record.readText())
        checkOriginals()
        assertTrue(runBlocking{guard.list().copies.any{it.kind==BackupKind.UNDO}})
    }
    @Test @Config(qualifiers="zh-rCN-w320dp-h640dp-port-xhdpi")
    fun smallWindowCancelThenRestoreThenUndoImmediately(){
        prefix="small"
        openRecovery()
        click("取消")
        assertEquals("\"\"",record.readText())
        click("恢复这份记录")
        confirmRecovery()
        click("撤回这次恢复",scroll=true)
        click("确认撤回")
        ui.waitUntil(12000) { nodes("恢复完成").fetchSemanticsNodes().isEmpty() }
        waitFor("稿件记录无法解析")
        screenshot("reverted")
        assertEquals("\"\"",record.readText())
        checkOriginals()
    }
}
