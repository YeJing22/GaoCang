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

    @Test
    fun `formatDisplayMoney respects zero free commissions and masks all prices when hidden`() {
        assertEquals("未填", formatDisplayMoney(null, hidePrices = false))
        assertEquals("未填", formatDisplayMoney(null, hidePrices = true))
        assertEquals("无偿", formatDisplayMoney(0L, hidePrices = false))
        assertEquals("¥680", formatDisplayMoney(680L, hidePrices = false))
        assertEquals("¥****", formatDisplayMoney(0L, hidePrices = true))
        assertEquals("¥****", formatDisplayMoney(680L, hidePrices = true))
    }

    @Test
    fun `orderMatchCore parses Mihuashi JSON, raw cents API JSON, CSV and ranks nearby dates`() {
        val mhsJson = """
            [
              {"orderId":"m1","title":"中秋双人插画","artistName":"白露","artistHomepage":"www.mihuashi.com/users/1024","price_yuan":1280,"date":"2026-09-20"},
              {"orderId":"m2","title":"无偿赠图","artistName":"青鸟","price_yuan":0,"date":"2026-09-22"}
            ]
        """.trimIndent()
        val parsedJson = OrderMatchCore.parseExternalOrders(mhsJson)
        assertEquals(2, parsedJson.size)
        val m2 = parsedJson.first { it.orderId == "m2" }
        assertEquals(0L, m2.priceTotal)
        val m1 = parsedJson.first { it.orderId == "m1" }
        assertEquals(1280L, m1.priceTotal)
        assertEquals("https://www.mihuashi.com/users/1024", m1.artistHomepage)

        val rawApiJson = """
            {"data":{"projects":[{"serial_no":"P99","name":"Q版橱窗","painter":{"id":8899,"nickname":"星河"},"price_cents":15500,"completed_at":"2026-08-10T14:00:00+08:00"}]}}
        """.trimIndent()
        val apiOrders = OrderMatchCore.parseExternalOrders(rawApiJson)
        assertEquals(1, apiOrders.size)
        assertEquals(155L, apiOrders[0].priceTotal)
        assertEquals("星河", apiOrders[0].artistName)
        assertEquals("https://www.mihuashi.com/users/8899", apiOrders[0].artistHomepage)
        assertEquals("2026-08-10", Dates.datePart(apiOrders[0].date))

        val csv = """
            订单号,企划标题,画师昵称,总价,完稿日期
            C01,服设三视图,白露,¥980,2026年10月5日
        """.trimIndent()
        val csvOrders = OrderMatchCore.parseExternalOrders(csv)
        assertEquals(1, csvOrders.size)
        assertEquals(980L, csvOrders[0].priceTotal)
        assertEquals("2026-10-05", csvOrders[0].date)

        // 验证相近日期候选排序
        val vault = tmp.newFolder("order_rank_vault")
        VaultLocator.initVault(vault)
        val artists = ArtistBook.load(vault)
        val bailuId = artists.ensure("白露")
        val tags = TagBook.load(vault)
        val names = VaultNames(artists, tags)
        val tax = Taxonomy(null)

        val artExact = Art(
            id = "a_exact", title = "未命名", receivedAt = "2026-09-21", dateGuessed = true,
            artistId = bailuId, priceTotal = null, platform = "", versions = emptyList(),
        )
        val artCloseOther = Art(
            id = "a_other", title = "另一张", receivedAt = "2026-09-20", dateGuessed = true,
            artistId = null, priceTotal = null, platform = "", versions = emptyList(),
        )
        val artFar = Art(
            id = "a_far", title = "远期稿", receivedAt = "2026-11-15", dateGuessed = false,
            artistId = null, priceTotal = 500L, platform = "", versions = emptyList(),
        )

        val ranked7 = OrderMatchCore.rankCandidatesForOrder(
            order = m1,
            arts = listOf(artFar, artCloseOther, artExact),
            artists = artists,
            names = names,
            tax = tax,
            scope = OrderCandidateScope.Days7,
        )
        assertEquals(listOf("a_exact", "a_other"), ranked7.map { it.art.id })
        assertEquals("晚 1 天", OrderMatchCore.formatDayDelta(ranked7[0].dayDelta))
        assertEquals("同日", OrderMatchCore.formatDayDelta(ranked7[1].dayDelta))

        // 验证真实米画师「我的稿件」manuscript JSON 结构 + 同笔合作多节点合并 + 原图字节精确命中
        val realManuscriptJson = """
            {
              "manuscripts": [
                {
                  "id": 93138144,
                  "name": "34ac4114cdab1a1d479eb25527a58478.png",
                  "phase_name": "草稿/版型",
                  "size": 440466,
                  "created_at": "2026-11-24T18:19:53.000+08:00",
                  "work_relationship_id": 20748620,
                  "price": 136,
                  "painter": {"id": 856007, "name": "亦可天"},
                  "entity": {"id": 15262286, "name": "【试营】速吃欧风宝伴服", "entity_type": "StallOrder"}
                },
                {
                  "id": 93139999,
                  "name": "final.png",
                  "phase_name": "成图",
                  "size": 882100,
                  "created_at": "2026-11-26T20:00:00.000+08:00",
                  "work_relationship_id": 20748620,
                  "price": 136,
                  "painter": {"id": 856007, "name": "亦可天"},
                  "entity": {"id": 15262286, "name": "【试营】速吃欧风宝伴服", "entity_type": "StallOrder"}
                }
              ]
            }
        """.trimIndent()
        val msOrders = OrderMatchCore.parseExternalOrders(realManuscriptJson)
        assertEquals(1, msOrders.size)
        val merged = msOrders[0]
        assertEquals("【试营】速吃欧风宝伴服", merged.title)
        assertEquals("亦可天", merged.artistName)
        assertEquals("https://www.mihuashi.com/users/856007", merged.artistHomepage)
        assertEquals(136L, merged.priceTotal)
        assertEquals("2026-11-26", Dates.datePart(merged.date))
        // 草稿节点 440466 已被自动去噪，仅保留成图节点 882100 与节点名「成图」
        assertEquals(setOf(882100L), merged.fileSizes)
        assertEquals("成图", merged.phaseName)
        assertEquals(1, merged.finalFileCount)
        assertEquals(1, merged.filteredDraftCount)
        assertFalse(merged.draftOnly)

        // 即使日期相隔数月，只要原图字节数一致，也能在 Days7 视图里精准置顶命中
        val farExactArt = Art(
            id = "a_bytes", title = "未命名", receivedAt = "2026-01-01", dateGuessed = true,
            artistId = null, priceTotal = null, platform = "", versions = emptyList(),
        )
        val rankedByBytes = OrderMatchCore.rankCandidatesForOrder(
            order = merged,
            arts = listOf(artCloseOther, farExactArt),
            artists = artists,
            names = names,
            tax = tax,
            scope = OrderCandidateScope.Days7,
            blobSizesOf = { a -> if (a.id == "a_bytes") setOf(882100L) else setOf(12345L) },
        )
        assertEquals(listOf("a_bytes"), rankedByBytes.map { it.art.id })
        assertTrue(rankedByBytes[0].exactSizeMatch)

        // 验证「同一橱窗/企划只认定最后一个节点（如上色）」+「老版拆散的无金额子稿件自动归并回父订单」
        val multiPhaseAndOrphanJson = """
            [
              {"orderId":"mhs_20748620","title":"【试营】速吃欧风宝伴服","artistName":"亦可天","price_yuan":136,"date":"2026-11-26"},
              {"orderId":"mhs_ms_1001","title":"draft.png","artistName":"亦可天","price_yuan":null,"date":"2026-11-24 10:00:00","phaseName":"精草","fileSizes":[111111]},
              {"orderId":"mhs_ms_1002","title":"color1.png","artistName":"亦可天","price_yuan":null,"date":"2026-11-26 18:00:00","phaseName":"上色","fileSizes":[222222]},
              {"orderId":"mhs_ms_1003","title":"color2.png","artistName":"亦可天","price_yuan":null,"date":"2026-11-26 18:05:00","phaseName":"上色","fileSizes":[333333]},
              {"orderId":"mhs_rel_999","title":"自定义多阶段企划","artistName":"某画师","price_yuan":200,"date":"2026-11-20 10:00:00","phaseName":"第一阶段","fileSizes":[444444]},
              {"orderId":"mhs_rel_999","title":"自定义多阶段企划","artistName":"某画师","price_yuan":200,"date":"2026-11-22 15:00:00","phaseName":"上色","fileSizes":[555555]}
            ]
        """.trimIndent()
        val strictOrders = OrderMatchCore.parseExternalOrders(multiPhaseAndOrphanJson)
        assertEquals(2, strictOrders.size)
        val stallOrder = strictOrders.first { it.artistName == "亦可天" }
        assertEquals("【试营】速吃欧风宝伴服", stallOrder.title)
        assertEquals(136L, stallOrder.priceTotal)
        assertEquals("上色", stallOrder.phaseName)
        assertEquals(setOf(222222L, 333333L), stallOrder.fileSizes)
        assertEquals(1, stallOrder.filteredDraftCount)
        assertFalse(stallOrder.draftOnly)

        val customPhaseOrder = strictOrders.first { it.orderId == "mhs_rel_999" }
        assertEquals("上色", customPhaseOrder.phaseName)
        assertEquals(setOf(555555L), customPhaseOrder.fileSizes)
        assertEquals(1, customPhaseOrder.filteredDraftCount)

        // 验证跨批次 mergeOrders（先贴「我的订单」含价，再贴「我的稿件」含原图字节数）与 encodeExternalOrders 往返
        val batch1Orders = OrderMatchCore.parseExternalOrders(
            """[{"orderId":"mhs_ent_14794841","title":"【可定制款】互动贴纸","artistName":"搬砖板栗CHA","price_yuan":109,"date":"2026-10-28"}]"""
        )
        val batch2Manuscripts = OrderMatchCore.parseExternalOrders(
            """[{"orderId":"mhs_ms_9001","title":"final_sticker.png","artistName":"搬砖板栗CHA","price_yuan":null,"date":"2026-11-02 14:00:00","phaseName":"上色","fileSizes":[654321]}]"""
        )
        val crossMerged = OrderMatchCore.mergeOrders(batch1Orders, batch2Manuscripts)
        assertEquals(1, crossMerged.size)
        assertEquals(109L, crossMerged[0].priceTotal)
        assertEquals("【可定制款】互动贴纸", crossMerged[0].title)
        assertEquals(setOf(654321L), crossMerged[0].fileSizes)
        val roundTripped = OrderMatchCore.parseExternalOrders(OrderMatchCore.encodeExternalOrders(crossMerged))
        assertEquals(1, roundTripped.size)
        assertEquals(109L, roundTripped[0].priceTotal)
        assertEquals(setOf(654321L), roundTripped[0].fileSizes)

        // 验证：1) 下单时间(price=null)不覆盖完稿时间(price!=null)；2) 同画师同价同日 mhs_ent + mhs 合并去重；3) 散装无价多图自动聚类为 1 单并只留最后节点
        val realWorldStressJson = """
            [
              {"orderId":"mhs_ent_14794841","title":"【可定制款】互动贴纸","artistName":"搬砖板栗CHA","price_yuan":109,"date":"2026-10-28T15:48:56.000+08:00"},
              {"orderId":"mhs_ent_14794841","title":"【可定制款】互动贴纸","artistName":"搬砖板栗CHA","price_yuan":null,"date":"2026-10-27T14:02:11.000+08:00"},
              {"orderId":"mhs_20124224","title":"","artistName":"搬砖板栗CHA","price_yuan":109,"date":"2026-10-28T15:48:56.000+08:00"},
              {"orderId":"mhs_ms_89510200","title":"TQ36.png","artistName":"搬砖板栗CHA","price_yuan":null,"date":"2026-10-28T15:49:34.000+08:00","phaseName":"最终成稿","fileSizes":[225251]},
              {"orderId":"mhs_ms_28387878","title":"line.png","artistName":"露草柚","price_yuan":null,"date":"2025-03-02T01:35:17.000+08:00","phaseName":"线稿","fileSizes":[111]},
              {"orderId":"mhs_ms_28458798","title":"color.png","artistName":"露草柚","price_yuan":null,"date":"2025-03-03T03:08:11.000+08:00","phaseName":"上色","fileSizes":[222]},
              {"orderId":"mhs_ms_28659137","title":"final1.png","artistName":"露草柚","price_yuan":null,"date":"2025-03-06T02:14:48.000+08:00","phaseName":"最终成稿","fileSizes":[333]},
              {"orderId":"mhs_ms_28784028","title":"final2.png","artistName":"露草柚","price_yuan":null,"date":"2025-03-07T23:56:38.000+08:00","phaseName":"最终成稿","fileSizes":[444]}
            ]
        """.trimIndent()
        val stressed = OrderMatchCore.parseExternalOrders(realWorldStressJson)
        assertEquals(2, stressed.size)
        val chestnut = stressed.first { it.artistName == "搬砖板栗CHA" }
        assertEquals("【可定制款】互动贴纸", chestnut.title)
        assertEquals(109L, chestnut.priceTotal)
        assertEquals("2026-10-28", Dates.datePart(chestnut.date))
        assertEquals(setOf(225251L), chestnut.fileSizes)
        val yuzu = stressed.first { it.artistName == "露草柚" }
        assertEquals("最终成稿", yuzu.phaseName)
        assertEquals(setOf(333L, 444L), yuzu.fileSizes)
        assertEquals(2, yuzu.filteredDraftCount)

        // 验证多图配对金额分配（平摊模式与赠图模式）
        assertEquals(listOf<Long?>(100L, 100L, 100L), OrderMatchCore.computeMultiPairPrices(300L, 3, splitEvenly = true))
        assertEquals(listOf<Long?>(34L, 33L, 33L), OrderMatchCore.computeMultiPairPrices(100L, 3, splitEvenly = true))
        assertEquals(listOf<Long?>(300L, 0L, 0L), OrderMatchCore.computeMultiPairPrices(300L, 3, splitEvenly = false))
        assertEquals(listOf<Long?>(null, null), OrderMatchCore.computeMultiPairPrices(null, 2, splitEvenly = true))

        // 验证筛选画师 + 极简「待补标」(0标签)
        val tagBook = TagBook.load(tmp.newFolder("tag_gap_test"))
        val gStyle = tagBook.addGroup("风格")!!
        val gOutfit = tagBook.addGroup("服装")!!
        val t1 = tagBook.ensure("厚涂")!!.also { tagBook.setTagGroup(it, gStyle.id) }
        val t2 = tagBook.ensure("组合页")!!.also { tagBook.setTagGroup(it, gStyle.id) }
        val t3 = tagBook.ensure("校服")!!.also { tagBook.setTagGroup(it, gOutfit.id) }
        val t4 = tagBook.ensure("礼服")!!.also { tagBook.setTagGroup(it, gOutfit.id) }
        val tIllust = tagBook.ensure("插图")!!
        val tStand = tagBook.ensure("立绘")!!
        val names2 = VaultNames(artists, tagBook)
        val aNone = Art(id = "tg0", title = "无标", receivedAt = "2026-11-01", dateGuessed = false, artistId = bailuId, priceTotal = 100, platform = "米画师", tagIds = emptyList(), versions = emptyList())
        val aHalf = Art(id = "tg1", title = "自制免费", receivedAt = "2026-11-01", dateGuessed = false, artistId = null, selfMade = true, priceTotal = 0, platform = "", tagIds = listOf(t1, t2), versions = emptyList())
        val aFull = Art(id = "tg2", title = "已达标", receivedAt = "2026-11-01", dateGuessed = false, artistId = bailuId, priceTotal = 200, platform = "米画师", tagIds = listOf(t1, t3), versions = emptyList())
        assertTrue(aNone.matchesGap(Gap.NoTag))
        assertFalse(aHalf.matchesGap(Gap.NoTag))
        assertFalse(aFull.matchesGap(Gap.NoTag))
        assertEquals(
            setOf("tg0", "tg2"),
            Filter(artistId = bailuId).apply(listOf(aNone, aHalf, aFull), names2, tax).map { it.id }.toSet(),
        )
        assertEquals(
            listOf("tg1"),
            Filter(artistId = SELF_MADE_ARTIST).apply(listOf(aNone, aHalf, aFull), names2, tax).map { it.id },
        )

        // 验证按角色生效的标签分组 + 删除角色同步清引用
        val taxRoot = tmp.newFolder("role_tag_scope_test").apply { File(this, "meta/artworks").mkdirs() }
        val rTax = Taxonomy(File(taxRoot, "meta/taxonomy.json"))
        val w1 = rTax.addWorld("宝可梦")
        val rN = rTax.addRole("N", w1.id)
        val rRed = rTax.addRole("赤红", w1.id)
        val rPet = rTax.addRole("皮卡丘", w1.id).also { rTax.setPet(it.id, true) }
        val rTagBook = TagBook.load(taxRoot)
        val gExclusive = rTagBook.addGroup("N专属服设")!!
        assertTrue(rTagBook.setGroupRoles(gExclusive.id, listOf(rN.id)))
        rTagBook.ensure("BW王冠服")!!.also { rTagBook.setTagGroup(it, gExclusive.id) }
        val reloadedTags = TagBook.load(taxRoot)
        assertEquals(listOf(rN.id), reloadedTags.groupById(gExclusive.id)!!.roleIds)

        // 验证高级两级筛选规则引擎（组合页+服装正则、多有效角色不含附属、两级 OR 价格自查、版本名/非法正则安全）
        val vPrimary = Ver(id = "v1", blob = "abc", label = "成图", ext = "png", w = 100, h = 100, hasAlpha = false, isPrimary = true)
        val vAlt = Ver(id = "v2", blob = "def", label = "透明底", ext = "png", w = 100, h = 100, hasAlpha = true, isPrimary = false)
        val adv1 = Art(
            id = "adv1", title = "双人组合页少标服装", receivedAt = "2026-11-10", dateGuessed = false,
            artistId = bailuId, priceTotal = 50, platform = "米画师",
            roleIds = listOf(rN.id, rRed.id, rPet.id),
            tagIds = listOf(t2, t3, tIllust),
            versions = listOf(vPrimary, vAlt),
        )
        val adv2 = Art(
            id = "adv2", title = "无偿插图", receivedAt = "2026-11-10", dateGuessed = false,
            artistId = bailuId, priceTotal = 0, platform = "米画师",
            roleIds = listOf(rN.id, rPet.id),
            tagIds = listOf(tIllust, t3, t4),
            versions = listOf(vPrimary),
        )
        val adv3 = Art(
            id = "adv3", title = "疑似填错价立绘", receivedAt = "2026-11-10", dateGuessed = false,
            artistId = bailuId, priceTotal = 120, platform = "米画师",
            roleIds = listOf(rRed.id),
            tagIds = listOf(tStand),
            versions = listOf(vPrimary),
        )
        val advPool = listOf(adv1, adv2, adv3)

        // 1) 正则预览匹配「服」
        val (matchedNames, rxErr) = FilterRuleEngine.previewMatchingTags(
            FilterRule.TagCount(scope = TagScopeKind.Pattern, pattern = "服", useRegex = true),
            tagBook,
        )
        assertEquals(setOf("校服", "礼服"), matchedNames.toSet())
        assertEquals(null, rxErr)
        assertTrue(FilterRuleEngine.compileRegex("[unclosed").isFailure)

        // 2) 含「组合页」且 服装类(正则"服")数量 < 有效角色数(不含附属)
        val ruleComboUnderTagged = Filter(
            ruleGroups = listOf(
                FilterRuleGroup(
                    listOf(
                        FilterRule.TagCount(scope = TagScopeKind.Picked, tagNames = listOf("组合页"), op = NumOp.Gte, value = 1),
                        FilterRule.TagCount(scope = TagScopeKind.Pattern, pattern = "服", useRegex = true, op = NumOp.Lt, targetKind = TagCountTarget.ActiveRoles),
                    )
                )
            )
        )
        assertEquals(listOf("adv1"), ruleComboUnderTagged.apply(advPool, names2, rTax, tagBook = tagBook).map { it.id })

        // 3) 有效角色数 >= 2（adv2 虽然有 rN + rPet 共 2 角色，但 rPet 是附属角色，有效角色数仅为 1，不应命中）
        val ruleTwoActiveRoles = Filter(
            ruleGroups = listOf(
                FilterRuleGroup(listOf(FilterRule.RoleRule(RoleRuleKind.ActiveCount, op = NumOp.Gte, value = 2)))
            )
        )
        assertEquals(listOf("adv1"), ruleTwoActiveRoles.apply(advPool, names2, rTax, tagBook = tagBook).map { it.id })

        // 4) 两级 OR 价格自查：(含#插图 且 价格 1~99) OR (含#立绘 且 价格 1~149) -> adv2 是 ¥0 无偿稿，不应误报
        val rulePriceAudit = Filter(
            ruleGroups = listOf(
                FilterRuleGroup(
                    listOf(
                        FilterRule.TagCount(scope = TagScopeKind.Picked, tagNames = listOf("插图"), op = NumOp.Gte, value = 1),
                        FilterRule.PriceRule(PriceRuleKind.Compare, op = NumOp.Between, value = 1L, maxValue = 99L),
                    )
                ),
                FilterRuleGroup(
                    listOf(
                        FilterRule.TagCount(scope = TagScopeKind.Picked, tagNames = listOf("立绘"), op = NumOp.Gte, value = 1),
                        FilterRule.PriceRule(PriceRuleKind.Compare, op = NumOp.Between, value = 1L, maxValue = 149L),
                    )
                ),
            )
        )
        assertEquals(setOf("adv1", "adv3"), rulePriceAudit.apply(advPool, names2, rTax, tagBook = tagBook).map { it.id }.toSet())

        // 5) TextRule 版本名 + 非法正则安全返回 false
        val ruleHasTransparentVer = Filter(
            ruleGroups = listOf(FilterRuleGroup(listOf(FilterRule.TextRule(TextFieldKind.VersionLabel, TextOp.Contains, "透明底"))))
        )
        assertEquals(listOf("adv1"), ruleHasTransparentVer.apply(advPool, names2, rTax, tagBook = tagBook).map { it.id })
        val ruleBadRegex = Filter(
            ruleGroups = listOf(FilterRuleGroup(listOf(FilterRule.TextRule(TextFieldKind.Title, TextOp.RegexMatch, "[bad"))))
        )
        assertTrue(ruleBadRegex.apply(advPool, names2, rTax, tagBook = tagBook).isEmpty())

        // 5.5) TagMatch + 排除条件组 (AND NOT)：含角色N 且 服装分组=0，但排除(含角色赤红 且 含#公式服)
        val tOfficial = tagBook.ensure("公式服")!!
        val exc1 = Art(
            id = "exc1", title = "N单人缺服", receivedAt = "2026-11-11", dateGuessed = false,
            artistId = bailuId, priceTotal = 200, platform = "米画师",
            roleIds = listOf(rN.id), tagIds = listOf(tIllust), versions = listOf(vPrimary),
        )
        val exc2 = Art(
            id = "exc2", title = "N+赤红+公式服(应排除)", receivedAt = "2026-11-11", dateGuessed = false,
            artistId = bailuId, priceTotal = 200, platform = "米画师",
            roleIds = listOf(rN.id, rRed.id), tagIds = listOf(tOfficial), versions = listOf(vPrimary),
        )
        val exc3 = Art(
            id = "exc3", title = "N+赤红但无公式服(应保留)", receivedAt = "2026-11-11", dateGuessed = false,
            artistId = bailuId, priceTotal = 200, platform = "米画师",
            roleIds = listOf(rN.id, rRed.id), tagIds = listOf(tIllust), versions = listOf(vPrimary),
        )
        val ruleWithExclude = Filter(
            ruleGroups = listOf(
                FilterRuleGroup(
                    rules = listOf(
                        FilterRule.RoleRule(RoleRuleKind.IncludeAny, roleIds = listOf(rN.id)),
                        FilterRule.TagCount(scope = TagScopeKind.Group, groupId = gOutfit.id, op = NumOp.Eq, value = 0),
                    ),
                    exclude = false,
                ),
                FilterRuleGroup(
                    rules = listOf(
                        FilterRule.RoleRule(RoleRuleKind.IncludeAny, roleIds = listOf(rRed.id)),
                        FilterRule.TagMatch(TagMatchMode.IncludeAny, listOf("公式服")),
                    ),
                    exclude = true,
                ),
            )
        )
        assertEquals(
            setOf("exc1", "exc3"),
            ruleWithExclude.apply(listOf(exc1, exc2, exc3), names2, rTax, tagBook = tagBook).map { it.id }.toSet(),
        )
        // 纯排除组（0 个满足组 + 1 个排除组）：从全池中排除命中的项
        val pureExclude = Filter(
            ruleGroups = listOf(
                FilterRuleGroup(
                    rules = listOf(FilterRule.TagMatch(TagMatchMode.IncludeAny, listOf("公式服"))),
                    exclude = true,
                )
            )
        )
        assertEquals(
            setOf("exc1", "exc3"),
            pureExclude.apply(listOf(exc1, exc2, exc3), names2, rTax, tagBook = tagBook).map { it.id }.toSet(),
        )
        // TagMatch + exclude JSON 往返一致性
        val decodedExc = FilterRuleEngine.decodeGroups(FilterRuleEngine.encodeGroups(ruleWithExclude.ruleGroups))
        assertEquals(2, decodedExc.size)
        assertFalse(decodedExc[0].exclude)
        assertTrue(decodedExc[1].exclude)
        assertTrue(decodedExc[1].rules[1] is FilterRule.TagMatch)

        // 6) FilterPresetBook 随库同步持久化 + 旧本地预设自动迁移 + 重命名/删除
        val presetRoot = tmp.newFolder("preset_sync_test").apply { File(this, "meta").mkdirs() }
        val legacy = listOf(FilterPreset("价格自查", rulePriceAudit.copy(artistId = bailuId)))
        val pBook = FilterPresetBook.load(presetRoot, legacyPresets = legacy)
        assertTrue(File(presetRoot, "meta/filter_presets.json").isFile)
        val reloadedBook = FilterPresetBook.load(presetRoot)
        assertEquals(1, reloadedBook.all.size)
        assertEquals("价格自查", reloadedBook.all[0].name)
        assertEquals(bailuId, reloadedBook.all[0].filter.artistId)
        assertEquals(2, reloadedBook.all[0].filter.ruleGroups.size)
        assertTrue(reloadedBook.rename("价格自查", "价格核验"))
        assertEquals("价格核验", FilterPresetBook.load(presetRoot).all[0].name)
        assertTrue(reloadedBook.delete("价格核验"))
        assertTrue(FilterPresetBook.load(presetRoot).all.isEmpty())

        kotlinx.coroutines.runBlocking {
            EntityCommands.deleteRole(taxRoot, rTax, rN.id, reloadedTags)
        }
        assertTrue(reloadedTags.groupById(gExclusive.id)!!.roleIds.isEmpty())
        assertTrue(TagBook.load(taxRoot).groupById(gExclusive.id)!!.roleIds.isEmpty())

        // 验证多画师合作稿、自定义分账金额、删画师递补与合并画师份额累加
        val coRoot = tmp.newFolder("multi_artist_test").apply { File(this, "meta/artworks").mkdirs() }
        val coArtists = ArtistBook.load(coRoot)
        val coTags = TagBook.load(coRoot)
        val aA = coArtists.ensure("画师甲")!!
        val aB = coArtists.ensure("画师乙")!!
        val aC = coArtists.ensure("画师丙")!!
        val verArr = org.json.JSONArray().put(
            org.json.JSONObject()
                .put("id", "v1").put("blob", "0123456789abcdef").put("label", "成图")
                .put("ext", "png").put("w", 100).put("h", 100).put("has_alpha", false).put("is_primary", true)
        )
        val coForm = ImportForm(
            title = "三人合作插画",
            artists = listOf("画师甲", "画师乙", "画师丙"),
            artistPrices = mapOf("画师甲" to 180L, "画师乙" to 120L, "画师丙" to 0L),
            priceTotal = 300L,
            platform = "米画师",
        )
        val (resIds, resPrices) = resolveFormArtists(coForm, coArtists)
        val coObj = newArtJson("co1", coForm, resIds.firstOrNull(), emptyList(), "2026-12-01T10:00:00Z", 300L, verArr, resIds, resPrices)
        assertTrue(ArtworkCommands.commit(coRoot, "co1", coObj))

        val parsedCo = parseArt(File(coRoot, "meta/artworks/co1.json").readText())!!
        assertEquals(listOf(aA, aB, aC), parsedCo.allArtistIds)
        assertEquals(180L, parsedCo.artistShareFor(aA))
        assertEquals(120L, parsedCo.artistShareFor(aB))
        assertEquals(0L, parsedCo.artistShareFor(aC))

        val statsBefore = artistStats(listOf(parsedCo), coArtists).associateBy { it.id }
        assertEquals(180L, statsBefore.getValue(aA).spend)
        assertEquals(120L, statsBefore.getValue(aB).spend)
        assertEquals(0L, statsBefore.getValue(aC).spend)
        assertEquals(1, statsBefore.getValue(aC).pricedCount)

        val coNames = VaultNames(coArtists, coTags)
        assertEquals("画师甲 / 画师乙 / 画师丙", coNames.artistsText(parsedCo))
        assertEquals(listOf("co1"), Filter(artistId = aB).apply(listOf(parsedCo), coNames, rTax).map { it.id })

        // 合并画师乙 -> 画师甲：份额应累加为 300，合作人数缩减为 [甲, 丙]
        kotlinx.coroutines.runBlocking {
            EntityCommands.mergeArtist(coRoot, coArtists, aB, aA)
        }
        val afterMerge = parseArt(File(coRoot, "meta/artworks/co1.json").readText())!!
        assertEquals(listOf(aA, aC), afterMerge.allArtistIds)
        assertEquals(300L, afterMerge.artistShareFor(aA))
        assertEquals(0L, afterMerge.artistShareFor(aC))

        // 删除主画师甲：画师丙自动递补为单画师 artist_id，且清理冗余 artist_ids / artist_prices
        kotlinx.coroutines.runBlocking {
            EntityCommands.deleteArtist(coRoot, coArtists, aA)
        }
        val afterDelJson = org.json.JSONObject(File(coRoot, "meta/artworks/co1.json").readText())
        assertFalse(afterDelJson.has("artist_ids"))
        assertFalse(afterDelJson.has("artist_prices"))
        val afterDel = parseArt(afterDelJson.toString())!!
        assertEquals(listOf(aC), afterDel.allArtistIds)
        assertEquals(0L, afterDel.priceTotal)
        assertEquals(0L, afterDel.artistShareFor(aC))
    }

    @Test
    fun `setStarredBatch and setReferenceBatch update flags idempotently without bumping unchanged rev`() = runBlocking {
        val vault = tmp.newFolder("batch_flag_vault")
        val artDir = File(vault, "meta/artworks").apply { mkdirs() }
        fun seed(id: String, starred: Boolean = false) {
            val extra = if (starred) ""","starred":true""" else ""
            File(artDir, "$id.json").writeText(
                """{"id":"$id","title":"$id","rev":1$extra,"versions":[{"id":"v_$id","blob":"b_$id","label":"主图","ext":"png","w":100,"h":100,"has_alpha":false,"is_primary":true}]}"""
            )
        }
        seed("a1", starred = true)
        seed("a2", starred = false)
        seed("a3", starred = false)

        // 批量设星标：a1 已是星标不应重写（rev 保持 1），a2/a3 设为 true（rev 递增）
        assertEquals(3, ArtworkCommands.setStarredBatch(vault, listOf("a1", "a2", "a3", "a2"), true))
        val a1AfterStar = JSONObject(File(artDir, "a1.json").readText())
        val a2AfterStar = JSONObject(File(artDir, "a2.json").readText())
        assertEquals(1, a1AfterStar.getInt("rev"))
        assertTrue(a1AfterStar.optBoolean("starred", false))
        assertEquals(2, a2AfterStar.getInt("rev"))
        assertTrue(a2AfterStar.optBoolean("starred", false))

        // 批量设常用参考与取消星标互不干扰，且 false 会彻底移除键
        assertEquals(2, ArtworkCommands.setReferenceBatch(vault, listOf("a1", "a3"), true))
        assertEquals(3, ArtworkCommands.setStarredBatch(vault, listOf("a1", "a2", "a3"), false))
        val a1Final = JSONObject(File(artDir, "a1.json").readText())
        val a3Final = JSONObject(File(artDir, "a3.json").readText())
        assertFalse(a1Final.has("starred"))
        assertTrue(a1Final.optBoolean("reference", false))
        assertFalse(a3Final.has("starred"))
        assertTrue(a3Final.optBoolean("reference", false))

        assertEquals(2, ArtworkCommands.setReferenceBatch(vault, listOf("a1", "a3"), false))
        assertFalse(JSONObject(File(artDir, "a1.json").readText()).has("reference"))
    }
}
