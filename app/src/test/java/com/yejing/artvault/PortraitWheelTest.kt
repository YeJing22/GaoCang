package com.yejing.artvault

import com.yejing.artvault.browse.pickRole
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate

class PortraitWheelTest {
    @get:Rule val dir = TemporaryFolder()
    private val sunday = LocalDate.of(2026, 12, 20)
    private fun wheel(period: PortraitPeriod) =
        PortraitWheel(listOf("a", "b", "c"), "b", period).refresh(sunday, "first")

    @Test fun dailyAndWeeklyUseLocalCalendarAndNotActivityRecreation() {
        val daily = wheel(PortraitPeriod.Day)
        assertEquals("b", daily.refresh(sunday, "again").selection)
        val tomorrow = daily.refresh(sunday.plusDays(1), "again")
        assertEquals("c", tomorrow.selection)
        assertEquals("a", tomorrow.next().selection)
        val monday = wheel(PortraitPeriod.Week).refresh(sunday.plusDays(1), "first")
        assertEquals("c", monday.selection)
        assertEquals(monday, monday.refresh(sunday.plusDays(7), "first"))
        assertEquals("a", monday.refresh(sunday.plusDays(8), "first").selection)
    }

    @Test fun fixedManualAndLaunchRemainUnderUserControl() {
        val launch = wheel(PortraitPeriod.Launch)
        assertEquals(launch, launch.refresh(sunday.plusDays(2), "first"))
        assertEquals("c", launch.refresh(sunday, "second").selection)
        val held = launch.copy(pinned = true).refresh(sunday, "second")
        assertEquals("b", held.selection)
        assertEquals("b", held.copy(pinned = false).refresh(sunday, "second").selection)
        assertEquals("c", held.next().selection)
        val manual = wheel(PortraitPeriod.Manual)
        assertEquals(manual, manual.refresh(sunday.plusDays(10), "third"))
        assertEquals("c", manual.remove("b").selection)
        assertNull(manual.remove("b").remove("c").remove("a").selection)
        assertEquals("b", manual.remove("a").selection)
        assertEquals("a", manual.pick(null).next().selection)
    }

    @Test fun rotationIsIsolatedByVaultAndRoleAndFailedWritesKeepOldChoice() {
        val storage = dir.newFolder()
        val root = dir.newFolder()
        val store = PortraitStore(storage, root)
        val candidate = store.candidate("r")
        candidate.parentFile!!.mkdirs()
        candidate.writeText("portrait")
        val saved = PortraitWheel().add(candidate.name)
        assertTrue(store.save("r", saved))
        assertEquals(saved, PortraitStore(storage, root).load("r"))
        assertEquals(PortraitWheel(), PortraitStore(storage, dir.newFolder()).load("r"))
        assertEquals(PortraitWheel(), store.load("other"))
        assertFalse(store.save("r", saved.add("../oops.webp")))
        assertEquals(saved, store.load("r"))
        assertEquals(0, root.listFiles()!!.size)
        assertTrue(store.save("r", saved.pick(null)))
        assertNull(store.load("r").selection)
    }

    @Test fun excludedAndIncludedRolesNeverOverlap() {
        val pet = Role("p", "pet", null, pet = true)
        val include = Filter(excludePets = true).pickRole(pet, false)
        assertFalse(include.excludePets)
        assertEquals(setOf("p"), include.roleIds)
        val exclude = include.pickRole(pet, true)
        assertTrue(exclude.roleIds.isEmpty())
        assertEquals(setOf("p"), exclude.excludedRoleIds)
    }
}
