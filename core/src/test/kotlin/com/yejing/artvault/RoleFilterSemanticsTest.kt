package com.yejing.artvault

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RoleFilterSemanticsTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun art(
        id: String,
        roles: List<String>,
        kind: ArtKind = ArtKind.Artwork,
        starred: Boolean = false,
    ) = Art(
        id = id,
        title = id,
        receivedAt = "2026-12-01",
        priceTotal = null,
        platform = "",
        roleIds = roles,
        versions = listOf(Ver("v1", "blob", "原图", "png", 100, 100, false, true)),
        kind = kind,
        starred = starred,
    )

    private fun fixture(): Triple<Taxonomy, VaultNames, Map<String, String>> {
        val root = tmp.newFolder()
        val tax = Taxonomy(File(root, "meta/taxonomy.json")).load()
        val w = tax.addWorld("主世界")
        val a = tax.addRole("甲", w.id)
        val b = tax.addRole("乙", w.id)
        val c = tax.addRole("丙", w.id)
        val p1 = tax.addRole("宠物1", w.id).also { tax.setPet(it.id, true) }
        val names = VaultNames(ArtistBook.load(root), TagBook.load(root))
        return Triple(tax, names, mapOf("a" to a.id, "b" to b.id, "c" to c.id, "p1" to p1.id))
    }

    private fun buildSample(m: Map<String, String>): List<Art> {
        val a = m.getValue("a")
        val b = m.getValue("b")
        val c = m.getValue("c")
        val p1 = m.getValue("p1")
        return listOf(
            art("a_only", listOf(a)),
            art("b_only", listOf(b)),
            art("ab_plain", listOf(a, b)),
            art("ab_pet", listOf(a, b, p1)),
            art("abc_three", listOf(a, b, c)),
            art("pet_only", listOf(p1)),
            art("ab_gift_star", listOf(a, b), kind = ArtKind.NonArt, starred = true),
            art("ab_gift_plain", listOf(a, b), kind = ArtKind.NonArt, starred = false),
        )
    }

    @Test
    fun `or and only and excludePets match documented semantics`() {
        val (tax, names, m) = fixture()
        val sample = buildSample(m)
        val a = m.getValue("a")
        val b = m.getValue("b")
        val c = m.getValue("c")
        fun ids(f: Filter) = f.apply(sample, names, tax).mapTo(linkedSetOf()) { it.id }

        assertEquals(
            setOf("a_only", "b_only", "ab_plain", "ab_pet", "abc_three"),
            ids(Filter(roleIds = setOf(a, b), roleMode = RoleMode.Or)),
        )
        assertEquals(
            setOf("ab_plain", "ab_pet", "abc_three"),
            ids(Filter(roleIds = setOf(a, b), roleMode = RoleMode.And)),
        )
        assertEquals(
            setOf("ab_plain", "ab_pet"),
            ids(Filter(roleIds = setOf(a, b), roleMode = RoleMode.Only)),
        )
        assertEquals(
            setOf("ab_plain"),
            ids(Filter(roleIds = setOf(a, b), roleMode = RoleMode.Only, excludePets = true)),
        )
        assertEquals(
            setOf("ab_plain", "ab_pet"),
            ids(Filter(roleIds = setOf(a, b), excludedRoleIds = setOf(c), roleMode = RoleMode.And)),
        )
    }

    @Test
    fun `selecting only pet with Only mode does not restrict main roles`() {
        val (tax, names, m) = fixture()
        val sample = buildSample(m)
        val p1 = m.getValue("p1")
        val res = Filter(roleIds = setOf(p1), roleMode = RoleMode.Only)
            .apply(sample, names, tax)
            .mapTo(linkedSetOf()) { it.id }
        assertEquals(setOf("ab_pet", "pet_only"), res)
    }

    @Test
    fun `requireAnyPet filters artworks with at least one pet and survives preset round-trip`() {
        val (tax, names, m) = fixture()
        val sample = buildSample(m)
        val a = m.getValue("a")
        val b = m.getValue("b")
        fun ids(f: Filter) = f.apply(sample, names, tax).mapTo(linkedSetOf()) { it.id }

        assertEquals(setOf("ab_pet", "pet_only"), ids(Filter(requireAnyPet = true)))
        assertEquals(
            setOf("ab_pet"),
            ids(Filter(roleIds = setOf(a, b), roleMode = RoleMode.Only, requireAnyPet = true)),
        )
        assertEquals(
            setOf("ab_pet"),
            ids(Filter(roleIds = setOf(a), roleMode = RoleMode.And, requireAnyPet = true)),
        )

        val encoded = FilterPresets.encode(listOf(FilterPreset("含附属测试", Filter(roleIds = setOf(a), requireAnyPet = true))))
        val decoded = FilterPresets.decode(encoded)
        assertEquals(1, decoded.size)
        assertEquals(true, decoded.single().filter.requireAnyPet)
    }

    @Test
    fun `showcase scope includes artworks plus starred non-art`() {
        val (tax, names, m) = fixture()
        val sample = buildSample(m)
        val a = m.getValue("a")
        val b = m.getValue("b")
        fun ids(f: Filter) = f.apply(sample, names, tax).mapTo(linkedSetOf()) { it.id }

        assertEquals(
            setOf("ab_plain", "ab_pet", "abc_three", "ab_gift_star"),
            ids(Filter(roleIds = setOf(a, b), roleMode = RoleMode.And, kind = KindFilter.Showcase)),
        )
        assertEquals(
            setOf("ab_plain", "ab_pet", "abc_three", "ab_gift_star", "ab_gift_plain"),
            ids(Filter(roleIds = setOf(a, b), roleMode = RoleMode.And, kind = KindFilter.All)),
        )
    }
}
