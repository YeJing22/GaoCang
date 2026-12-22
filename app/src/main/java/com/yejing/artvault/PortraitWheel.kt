package com.yejing.artvault

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import java.util.UUID

internal enum class PortraitPeriod(val title: String) {
    Manual("手动"), Day("每天"), Week("每周"), Launch("每次启动");

    fun tick(day: LocalDate, process: String): String = when (this) {
        Manual -> ""
        Day -> day.toString()
        Week -> day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString()
        Launch -> process
    }
}

/** 单角色头像轮换状态快照。selection 为 null 表示回退到库内原头像。 */
internal data class PortraitWheel(
    val files: List<String> = emptyList(),
    val selection: String? = null,
    val period: PortraitPeriod = PortraitPeriod.Manual,
    val pinned: Boolean = false,
    val tick: String = "",
) {
    fun pick(name: String?) = copy(selection = name?.takeIf { it in files })
    fun add(name: String) = copy(files = (files + name).distinct(), selection = name)
    fun next(): PortraitWheel = if (files.isEmpty()) pick(null)
    else pick(files[(files.indexOf(selection) + 1) % files.size])

    fun remove(name: String): PortraitWheel {
        val rest = files - name
        if (selection != name) return copy(files = rest)
        val replacement = if (rest.isEmpty()) null else rest[files.indexOf(name).coerceAtLeast(0) % rest.size]
        return copy(files = rest, selection = replacement, pinned = false)
    }

    fun refresh(day: LocalDate, session: String, advance: Boolean = true): PortraitWheel {
        val key = period.tick(day, session)
        if (key == tick) return this
        val changed = if (advance && !pinned && tick.isNotBlank() && period != PortraitPeriod.Manual) next() else this
        return changed.copy(tick = key)
    }
}

internal class PortraitStore(base: File, vault: File) {
    private fun key(text: String) = UUID.nameUUIDFromBytes(text.toByteArray()).toString()
    private val root = File(base, "portraits/" + key(vault.absolutePath))
    private fun dir(role: String) = File(root, key(role))
    private fun record(role: String) = File(dir(role), "rotation.json")
    fun candidate(role: String) = File(dir(role), "${UUID.randomUUID()}.webp")
    fun file(role: String, name: String): File {
        require(NAME.matches(name))
        return File(dir(role), name)
    }

    fun load(role: String): PortraitWheel {
        val meta = record(role)
        if (!meta.isFile) return PortraitWheel()
        val json = JSONObject(meta.readText())
        val files = json.strList("files").distinct().filter { NAME.matches(it) && file(role, it).isFile }
        val chosen = json.strOrNull("selected")
        return PortraitWheel(
            files = files,
            selection = chosen?.takeIf { it in files },
            period = PortraitPeriod.entries.find { it.name == json.strOrNull("period") } ?: PortraitPeriod.Manual,
            pinned = json.optBoolean("pinned"),
            tick = json.strOrNull("tick").orEmpty(),
        )
    }

    fun save(role: String, state: PortraitWheel): Boolean {
        if (state.files.any { !NAME.matches(it) || !file(role, it).isFile }) return false
        return writeJsonAtomic(
            record(role),
            JSONObject().apply {
                put("files", JSONArray(state.files))
                put("selected", state.selection ?: JSONObject.NULL)
                put("period", state.period.name)
                put("pinned", state.pinned)
                put("tick", state.tick)
            },
        )
    }

    companion object {
        private val NAME = Regex("[A-Fa-f0-9-]{36}[.]webp")
        val launch = UUID.randomUUID().toString()
    }
}
