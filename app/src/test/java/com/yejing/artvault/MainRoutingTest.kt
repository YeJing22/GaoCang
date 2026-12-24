package com.yejing.artvault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MainRoutingTest {
    @get:Rule val temp = TemporaryFolder()

    private fun art(
        id: String,
        kind: ArtKind = ArtKind.Artwork,
        starred: Boolean = false,
        reference: Boolean = false,
    ) = Art(
        id = id,
        title = id,
        kind = kind,
        starred = starred,
        reference = reference,
        receivedAt = "2026-06-01",
        priceTotal = null,
        platform = "",
        versions = emptyList(),
    )

    @Test fun missingChosenVaultDoesNotSilentlySwitchToAnAutomaticallyDiscoveredOne() {
        val last = temp.newFolder("saved")
        val candidate = temp.newFolder("found")
        assertNull(selectedVault(last.absolutePath, true) { error("must not auto-select") })
        assertNull(selectedVault(null, false) { error("storage permission not granted") })
        assertEquals(candidate, selectedVault(null, true) { candidate })
        assertTrue(last.resolve("meta/artworks").mkdirs())
        assertEquals(last, selectedVault(last.absolutePath, true) { candidate })
    }

    @Test fun routerGivesTheVisibleLayerPriorityAndLeavesLocalGuardsIntact() {
        val home = AppRouter(0, null, null, null, reviewing = false, picking = false)
        assertEquals(AppRouter.Layer.System, home.backLayer())
        assertEquals(AppRouter.Layer.Pick, home.copy(picking = true).backLayer())
        val review = home.copy(tab = 2, reviewing = true, picking = true)
        assertEquals(AppRouter.Layer.Review, review.backLayer())
        assertEquals(AppRouter.Layer.Home, review.copy(reviewing = false).backLayer())
        val folder = FolderSnap("folder", false, "opened", GridSession())
        assertEquals(AppRouter.Layer.FolderDetail, review.copy(folder = folder).backLayer())
        assertEquals(AppRouter.Layer.Folder, review.copy(folder = folder.copy(openArtId = null)).backLayer())
        for (screen in listOf(OverlaySnap.Similar, OverlaySnap.Media, OverlaySnap.Detail("a"),
                OverlaySnap.LinkPicker(listOf("held")), OverlaySnap.Assign(emptyList()), OverlaySnap.Edit("b"))) {
            val route = review.copy(overlay = screen, folder = folder)
            assertTrue(route.overlayOpen)
            assertEquals(AppRouter.Layer.Screen, route.backLayer())
            assertEquals(AppRouter.Layer.Dialog, route.copy(dialog = AppRouter.Dialog.Delete).backLayer())
        }
    }

    @Test fun homeScopeRespectsExplicitArtworkOverrideAndKeepsShowcaseDefault() {
        val comm = art("c1", ArtKind.Artwork)
        val starSub = art("s1", ArtKind.NonArt, starred = true)
        val plainSub = art("n1", ArtKind.NonArt, starred = false)
        val refSub = art("r1", ArtKind.NonArt, reference = true)
        val all = listOf(comm, starSub, plainSub, refSub)
        val root = temp.newFolder()
        val tax = Taxonomy(java.io.File(root, "meta/taxonomy.json"))
        val names = VaultNames(ArtistBook.load(root), TagBook.load(root))

        // 默认展厅（未显式指定类型）：包含普通稿件 + 星标副库
        val (showcaseSrc, showcaseFilter) = resolveHomeSourceAndFilter(all, all, GalleryScope.Showcase, Filter())
        assertEquals(setOf("c1", "s1"), showcaseFilter.apply(showcaseSrc, names, tax).mapTo(hashSetOf()) { it.id })
        assertFalse(Filter().hasExplicitKind)

        // 在展厅下显式筛选「仅稿件」：必须排除星标副库
        val explicitArt = Filter(kind = KindFilter.Artwork, explicitKind = true)
        assertTrue(explicitArt.hasExplicitKind)
        assertEquals(1, explicitArt.condCount)
        val (artSrc, artFilter) = resolveHomeSourceAndFilter(all, all, GalleryScope.Showcase, explicitArt)
        assertEquals(setOf("c1"), artFilter.apply(artSrc, names, tax).mapTo(hashSetOf()) { it.id })

        // 副库视角：仅非稿件
        val (subSrc, subFilter) = resolveHomeSourceAndFilter(all, all, GalleryScope.SubLibrary, Filter())
        assertEquals(setOf("s1", "n1", "r1"), subFilter.apply(subSrc, names, tax).mapTo(hashSetOf()) { it.id })

        // 参考视角：仅参考
        val (refSrc, refFilter) = resolveHomeSourceAndFilter(all, all, GalleryScope.Reference, Filter())
        assertEquals(setOf("r1"), refFilter.apply(refSrc, names, tax).mapTo(hashSetOf()) { it.id })
    }

    @Test fun folderLockedKindHandlesCustomNonArtAndUnsortedBuckets() {
        val root = temp.newFolder()
        val folders = FolderBook.load(root)
        val artFolderId = folders.ensure("原创")!!
        val customNonArtId = folders.ensureNonArt("企划别人给的")!!

        // 自定义非稿件分类锁 All
        assertEquals(KindFilter.All, folderLockedKind(customNonArtId, nonArt = true, folders = folders))
        assertEquals(KindFilter.All, folderLockedKind(customNonArtId, nonArt = false, folders = folders))
        // 副库未分类锁 NonArt；稿库未分类锁 Artwork
        assertEquals(KindFilter.NonArt, folderLockedKind(null, nonArt = true, folders = folders))
        assertEquals(KindFilter.Artwork, folderLockedKind(null, nonArt = false, folders = folders))
        // 普通稿件文件夹不锁
        assertNull(folderLockedKind(artFolderId, nonArt = false, folders = folders))
    }
}
