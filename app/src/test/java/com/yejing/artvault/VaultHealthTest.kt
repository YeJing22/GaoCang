package com.yejing.artvault

import java.io.File
import java.time.LocalDateTime
import org.junit.Assert.*
import org.junit.Test

class VaultHealthTest {
    @Test fun reopensSamePrimaryWithoutReorderingAndRejectsMissingOrWrongVault() {
        val root = File("original")
        val draft = MergeDraft(root, listOf("a", "b", "c"), "b", BatchSource.Artist)
        val latest = listOf("c", "b", "a").map {
            checkNotNull(parseArt("""{"id":"$it","title":"updated","versions":[{"blob":"abc"}]}"""))
        }.associateBy { it.id }
        val selection = checkNotNull(draft.resolve(root, latest))
        assertEquals(draft.ids, selection.map { it.id })
        assertEquals("b", draft.primaryId)
        assertEquals("updated", selection[1].title)
        assertNull(draft.resolve(File("other"), latest))
        assertNull(draft.resolve(root, latest - "c"))
        assertNull(draft.copy(primaryId = "deleted").resolve(root, latest))
        assertNull(draft.copy(ids = listOf("b", "b")).resolve(root, latest))
    }

    @Test fun feedbackOnlyIncludesCurrentOperationAndCounts() {
        val event = DiagnosticEvent("合并预览", VaultProblem.ART_JSON, "未开始写入",
            IllegalStateException("私密内容").diagnosticTrace(), "mxsyv6uh123.json", 2, 6,
            LocalDateTime.of(2026, 12, 27, 14, 35, 6))
        val report = HealthReport("私密路径", 371, 1095, listOf(
            HealthIssue("资料未能核验", "私密备注", artworkFileName = "私密路径.json"),
            HealthIssue("版本尺寸不符", "私密稿件名"),
        ))
        val text = feedbackText("稿仓 v0.4.0beta · API 35", event, report)
        listOf("v0.4.0beta", "GC-1001", "mxsyv6uh123.json", "14:35:06", "2 件", "6 个版本",
            "371", "1095", "GC-1301", "未开始写入", "IllegalStateException").forEach { assertTrue(it, it in text) }
        assertFalse("私密" in text)
        assertFalse("合并" in feedbackText("test", null, report))
    }

    @Test fun normalGalleryIsQuietAndUsesExistingFileMarks() {
        val ids = setOf("a")
        val stamp = VaultStamp(mapOf("a" to "1"), emptyMap(), emptyMap())
        assertNull(vaultHealth(stamp, ids, null, null).notice)
        assertNull(vaultHealth(stamp, ids, 1 to false, null).notice)
        assertNotNull(vaultHealth(stamp, ids, 1 to true, null).notice)
        assertEquals(1, vaultHealth(stamp, emptySet(), null, null).unreadable)
        val conflict = stamp.copy(artworks = stamp.artworks + ("a.sync-conflict-x" to "1"))
        assertTrue(vaultHealth(conflict, ids, null, null).conflicts)
        assertEquals(0, vaultHealth(conflict, ids, null, null).unreadable)
    }
}
