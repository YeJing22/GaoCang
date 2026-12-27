package com.yejing.artvault

import java.io.File

/** 按稿库交接一次完整的刷新请求，标记类操作不抢占「上次修改」。 */
data class VaultDelta(val ids: Set<String> = emptySet(), val flagsOnly: Set<String> = emptySet(), val fullReload: Boolean = false)

object VaultChanges {
    private val pending = linkedMapOf<String, MutableMap<String, Boolean>>()
    private val recheck = hashSetOf<String>()

    @Synchronized
    internal fun afterRescue(root: File, id: String) {
        mark(root, id)
        recheck.add(root.absolutePath)
    }

    @Synchronized
    fun mark(root: File, id: String, flagsOnly: Boolean = false) {
        if (id.isBlank()) return
        val flags = pending.getOrPut(root.absolutePath) { linkedMapOf() }
        flags[id] = flagsOnly && flags[id] != false
    }

    @Synchronized
    fun take(root: File?): VaultDelta {
        val delta = pending.remove(root?.absolutePath) ?: return VaultDelta()
        return VaultDelta(delta.keys.toSet(), delta.filterValues { it }.keys, recheck.remove(root?.absolutePath))
    }
}
