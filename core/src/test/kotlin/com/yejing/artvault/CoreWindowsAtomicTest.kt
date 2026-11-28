package com.yejing.artvault

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File

class CoreWindowsAtomicTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `writeJsonAtomic overwrites existing files cleanly on Windows NTFS`() {
        val dir = tmp.newFolder("atomic_test")
        val f = File(dir, "sample.json")
        assertTrue(writeJsonAtomic(f, JSONObject().put("title", "第一次")))
        assertEquals("第一次", JSONObject(f.readText()).getString("title"))

        // 在 Windows 上若用 File.renameTo，目标文件已存在时此处会失败
        assertTrue(writeJsonAtomic(f, JSONObject().put("title", "第二次覆盖")))
        assertEquals("第二次覆盖", JSONObject(f.readText()).getString("title"))
        // 不应残留任何 .tmp 文件
        assertTrue(dir.listFiles()?.none { it.name.endsWith(".tmp") } == true)
    }

    @Test
    fun `operationJournal custom journalRootResolver isolates undo files outside vault`() = runBlocking {
        val vault = tmp.newFolder("vault_iso")
        val localData = tmp.newFolder("pc_local_data")
        val prevResolver = OperationJournal.journalRootResolver
        try {
            OperationJournal.journalRootResolver = { localData }
            val artFile = File(vault, "meta/artworks/a1.json").apply {
                parentFile?.mkdirs()
                writeText("""{"id":"a1","title":"旧标题","versions":[{"id":"v1","blob":"b1","label":"带背景","ext":"png","w":10,"h":10,"has_alpha":false,"is_primary":true}]}""")
            }
            OperationJournal.run(vault, "art", "改标题") {
                val o = JSONObject(artFile.readText()).put("title", "新标题")
                assertTrue(ArtworkCommands.commit(vault, "a1", o))
            }
            // 稿仓内绝不能产生 .artvault 目录
            assertFalse(File(vault, ".artvault").exists())
            assertTrue(File(localData, "undo").listFiles()?.isNotEmpty() == true)
            assertEquals("新标题", parseArt(artFile.readText())?.title)

            // 撤销应还原回旧标题
            val undone = OperationJournal.undoLatest(vault)
            assertTrue(undone != null)
            assertEquals("旧标题", parseArt(artFile.readText())?.title)
        } finally {
            OperationJournal.journalRootResolver = prevResolver
        }
    }

    @Test
    fun `vaultImportCore splits price with remainder to first and deduplicates by knownBlobs`() {
        val vault = tmp.newFolder("import_core_vault")
        VaultLocator.initVault(vault)
        val artists = ArtistBook.load(vault)
        val tags = TagBook.load(vault)

        val (sha1, blob1) = storeStreamToBlob(vault, "png", ByteArrayInputStream("img-1".toByteArray()))
        val (sha2, blob2) = storeStreamToBlob(vault, "png", ByteArrayInputStream("img-2".toByteArray()))
        val (sha3, _) = storeStreamToBlob(vault, "png", ByteArrayInputStream("img-3".toByteArray()))
        assertTrue(blob1.isFile && blob2.isFile)

        val stored = listOf(
            StoredBlob(sha1, "png", 800, 600, false, "a.png"),
            StoredBlob(sha2, "png", 800, 600, true, "b.png"),
            StoredBlob(sha3, "png", 800, 600, false, "c.png"),
        )
        val res = commitStoredAsSeparateArts(
            root = vault,
            stored = stored,
            form = ImportForm(title = "测试", artist = "画师甲", priceTotal = 100L, tags = listOf("立绘")),
            artists = artists,
            tags = tags,
            knownBlobs = setOf(sha3),
        )
        assertEquals(2, res.done)
        assertEquals(1, res.skipped)
        val prices = res.createdIds.mapNotNull { id ->
            parseArt(File(vault, "meta/artworks/$id.json").readText())?.priceTotal
        }
        assertEquals(listOf(50L, 50L), prices)
    }
}
