package com.yejing.artvault.desktop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.nio.file.FileSystems
import java.nio.file.Path
import java.nio.file.StandardWatchEventKinds.ENTRY_CREATE
import java.nio.file.StandardWatchEventKinds.ENTRY_DELETE
import java.nio.file.StandardWatchEventKinds.ENTRY_MODIFY
import java.nio.file.StandardWatchEventKinds.OVERFLOW
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * 基于 Java NIO [WatchService] 的外部同步监听器（适配 Syncthing 后台同步）。
 *
 * - 监听 `meta/`、`meta/artworks/`、`meta/artists/`；
 * - 自动忽略 `.tmp` 与 `.syncthing.*` 临时文件；
 * - 本机自身写盘通过 [markLocalWrite] 抑制 800ms，避免与局部增量刷新重复；
 * - 外部批量同步合并到 400ms 防抖窗口后触发一次无感刷新。
 */
object VaultWatcher {

    private val lastLocalWriteMs = AtomicLong(0L)

    fun markLocalWrite() {
        lastLocalWriteMs.set(System.currentTimeMillis())
    }

    fun watch(root: File): Flow<Long> = callbackFlow {
        val service = runCatching { FileSystems.getDefault().newWatchService() }.getOrNull()
        if (service == null) {
            close()
            return@callbackFlow
        }

        val dirs = listOf(
            File(root, "meta"),
            File(root, "meta/artworks"),
            File(root, "meta/artists"),
        )
        dirs.forEach { d ->
            if (d.isDirectory) {
                runCatching {
                    d.toPath().register(service, ENTRY_CREATE, ENTRY_MODIFY, ENTRY_DELETE)
                }
            }
        }

        val job = launch(Dispatchers.IO) {
            var pending = false
            var lastEventMs = 0L
            while (isActive) {
                val key = runCatching { service.poll(200, TimeUnit.MILLISECONDS) }.getOrNull()
                if (key != null) {
                    var relevant = false
                    for (ev in key.pollEvents()) {
                        if (ev.kind() == OVERFLOW) {
                            relevant = true
                            continue
                        }
                        val name = (ev.context() as? Path)?.fileName?.toString().orEmpty()
                        if (name.isBlank()) continue
                        if (name.endsWith(".tmp") || name.startsWith(".syncthing") || name.startsWith("~")) continue
                        if (name.endsWith(".json")) {
                            relevant = true
                        }
                    }
                    key.reset()
                    if (relevant) {
                        val now = System.currentTimeMillis()
                        if (now - lastLocalWriteMs.get() > 800L) {
                            pending = true
                            lastEventMs = now
                        }
                    }
                }
                if (pending && System.currentTimeMillis() - lastEventMs >= 400L) {
                    pending = false
                    trySend(System.currentTimeMillis())
                }
                if (key == null && !pending) delay(50)
            }
        }

        awaitClose {
            job.cancel()
            runCatching { service.close() }
        }
    }.conflate()
}
