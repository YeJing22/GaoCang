package com.yejing.artvault

/**
 * 写盘方登记「这条稿变了」，刷新时只重读这几条。
 *
 * 为什么不让调用方传：`ArtworkCommands.commit()` 是稿件 JSON 的唯一写入口，
 * 在那一处 mark 就不会漏（13 个 onChanged 调用点谁也记不住）。
 * 空集合 = 没人登记 → 调用方退回全量重读（冷启动、外部改动、演示库都走这条）。
 */
object VaultChanges {

    private val ids = LinkedHashSet<String>()

    /**
     * 「只改了星标」的稿件。
     *
     * 星标不算「编辑」：它不该产生撤销记录，也不该把「上次修改」的指针挪到这件稿上
     * （2026-11-24 用户要求）。但 `commit()` 是唯一写入口、必然会 `mark()`，
     * 所以这里再单独记一份，刷新时据此把星标改动从「上次修改」的候选里剔掉。
     */
    private val starOnly = LinkedHashSet<String>()

    @Synchronized
    fun mark(id: String) {
        if (id.isNotBlank()) ids += id
    }

    @Synchronized
    fun markStarOnly(id: String) {
        if (id.isNotBlank()) starOnly += id
    }

    @Synchronized
    fun drain(): Set<String> =
        if (ids.isEmpty()) emptySet() else HashSet(ids).also { ids.clear() }

    @Synchronized
    fun drainStarOnly(): Set<String> =
        if (starOnly.isEmpty()) emptySet() else HashSet(starOnly).also { starOnly.clear() }
}
