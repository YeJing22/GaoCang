package com.yejing.artvault

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class OcrCacheTest {
    @Test fun failuresRemainRetryableButSuccessWithoutTextIsFinal() = runBlocking {
        val cache = OcrCache()
        assertFalse(cache.scan("image", true) { error("decode") })
        assertTrue(cache.needs("image", true))
        assertTrue(cache.scan("image", true) { "" })
        assertFalse(cache.needs("image", true))
        assertEquals("", cache.text("image"))
        val loaded = OcrCache(cache.json())
        assertFalse(loaded.needs("image", true))
        val cancelled = runCatching { loaded.scan("other", true) { throw CancellationException() } }.exceptionOrNull()
        assertTrue(cancelled is CancellationException)
        assertTrue(loaded.needs("other", true))
    }

    @Test fun arrivingOriginalUpgradesOnlyTheThumbnailAndRetainsPriorTextOnFailure() = runBlocking {
        val cache = OcrCache(JSONObject().put("legacy", "保留旧结果"))
        assertEquals("保留旧结果", cache.text("legacy"))
        assertTrue(cache.needs("legacy", true))
        assertTrue(cache.scan("image", false) { "粗略文字" })
        val loaded = OcrCache(cache.json())
        assertFalse(loaded.needs("image", false))
        assertTrue(loaded.needs("image", true))
        assertFalse(loaded.scan("image", true) { error("unreadable original") })
        assertEquals("粗略文字", loaded.text("image"))
        assertTrue(loaded.needs("image", true))
        assertTrue(loaded.scan("image", true) { "原稿文字" })
        assertFalse(loaded.needs("image", false))
        assertFalse(loaded.needs("image", true))
        assertEquals("原稿文字", loaded.text("image"))
    }
}
