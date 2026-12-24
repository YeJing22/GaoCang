package com.yejing.artvault.desktop

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.yejing.artvault.checkForbiddenScanSource
import org.jetbrains.skia.Image
import java.awt.datatransfer.DataFlavor
import java.awt.dnd.DnDConstants
import java.awt.dnd.DropTarget
import java.awt.dnd.DropTargetAdapter
import java.awt.dnd.DropTargetDropEvent
import java.io.File
import kotlin.math.roundToInt

fun main() = application {
    DesktopOsActions.initLookAndFeel()
    val prefs = remember { DesktopPrefs() }
    val scope = rememberCoroutineScope()
    val state = remember { DesktopVaultState(prefs, scope) }
    val searchFocusRequester = remember { FocusRequester() }

    val windowState = rememberWindowState(
        size = DpSize(prefs.windowWidth.dp, prefs.windowHeight.dp),
    )

    val appIcon = remember {
        runCatching {
            val stream = DesktopVaultState::class.java.getResourceAsStream("/gaocang.png")
            stream?.use { BitmapPainter(Image.makeFromEncoded(it.readBytes()).toComposeImageBitmap()) }
        }.getOrNull()
    }

    val hasModalOpen: Boolean =
        state.pendingImportFiles != null ||
            state.pendingScanFolder != null ||
            state.showVersionManagerFor != null ||
            state.showMergeDialog ||
            state.showLinkDialogFor != null ||
            state.showLinkPairFor != null ||
            state.showDeleteConfirmFor != null ||
            state.activeRoleDetailId != null ||
            state.showCommandPalette ||
            state.showAdvancedFilterDialog ||
            state.scopingTagGroupId != null ||
            state.pendingConfirm != null ||
            state.expandedVersionsArtId != null ||
            state.posterTarget != null

    Window(
        onCloseRequest = {
            prefs.windowWidth = windowState.size.width.value.toInt()
            prefs.windowHeight = windowState.size.height.value.toInt()
            exitApplication()
        },
        state = windowState,
        title = state.root?.let { "稿仓 GaoCang · ${it.name}" } ?: "稿仓 GaoCang · 桌面版",
        icon = appIcon,
        onPreviewKeyEvent = { ev ->
            if (ev.type != KeyEventType.KeyDown) return@Window false
            val ctrl = ev.isCtrlPressed
            val shift = ev.isShiftPressed
            val typing = DesktopTextFocusTracker.isEditingText

            when {
                // Ctrl+K 快速跳转命令面板（任何状态下可用）
                ctrl && ev.key == Key.K && state.root != null -> {
                    state.showCommandPalette = !state.showCommandPalette
                    true
                }
                // Ctrl+T 新建画布工作台标签页
                ctrl && ev.key == Key.T && state.root != null && !hasModalOpen -> {
                    state.openNewGalleryTab()
                    true
                }
                // Ctrl+W 关闭当前工作台标签页（至少保留 1 个画布页）
                ctrl && ev.key == Key.W && state.root != null && !hasModalOpen && state.lightboxArtId == null && state.dualComparePair == null -> {
                    if (state.canCloseTab(state.activeTabId)) {
                        state.closeTab(state.activeTabId)
                    }
                    true
                }
                // Ctrl+Tab / Ctrl+Shift+Tab 轮切工作台标签页
                ctrl && ev.key == Key.Tab && state.root != null && !hasModalOpen -> {
                    state.cycleTab(if (shift) -1 else 1)
                    true
                }
                // Ctrl+F 聚焦搜索框
                ctrl && ev.key == Key.F && state.root != null -> {
                    if (!state.nav.isGridWorkspace) {
                        state.nav = DesktopNav.Gallery
                    }
                    runCatching { searchFocusRequester.requestFocus() }
                    true
                }
                // 非输入框聚焦时：Ctrl+A 全选当前筛选结果
                !typing && ctrl && ev.key == Key.A && state.nav.isGridWorkspace && !hasModalOpen && state.lightboxArtId == null && state.dualComparePair == null -> {
                    state.selectAllVisible()
                    true
                }
                // 非输入框聚焦时：Ctrl+C 复制选中稿件带干净文件名的原图到系统剪贴板（微信/QQ/PS/资源管理器可直接粘贴）
                !typing && ctrl && ev.key == Key.C && state.nav.isGridWorkspace && !hasModalOpen && state.selectedIds.isNotEmpty() -> {
                    val picked = state.arts.filter { it.id in state.selectedIds }
                    val n = DesktopOsActions.copyArtsToClipboard(picked, state.lib)
                    if (n > 0) state.showToast("已复制 $n 个原图文件到剪贴板（可直接 Ctrl+V 发至微信/QQ/PS）")
                    true
                }
                // 非输入框聚焦时：Ctrl+V 粘贴剪贴板图片入库
                !typing && ctrl && ev.key == Key.V && state.root != null && !hasModalOpen -> {
                    val files = DesktopOsActions.readClipboardImportFiles()
                    if (files.isNotEmpty()) {
                        state.pendingImportFiles = files
                        true
                    } else false
                }
                // 非输入框聚焦时：Ctrl+Z 撤销 / Ctrl+Y 重做
                !typing && ctrl && !shift && ev.key == Key.Z -> {
                    state.undoLatest()
                    true
                }
                !typing && ((ctrl && ev.key == Key.Y) || (ctrl && shift && ev.key == Key.Z)) -> {
                    state.redoLatest()
                    true
                }
                // Ctrl+Shift+R 在资源管理器中定位原图
                ctrl && shift && ev.key == Key.R -> {
                    val art = state.focusedArt
                    val f = art?.primary?.let { state.lib?.image(it) }
                    if (f != null) DesktopOsActions.revealInExplorer(f)
                    true
                }
                // Esc：优先关闭最上层弹窗 / 面板 / 灯箱；多选模式下绝不误清已选内容
                !typing && ev.key == Key.Escape -> {
                    when {
                        state.pendingConfirm != null -> { state.pendingConfirm = null; true }
                        state.showDeleteConfirmFor != null -> { state.showDeleteConfirmFor = null; true }
                        state.showVersionManagerFor != null -> { state.showVersionManagerFor = null; true }
                        state.showMergeDialog -> { state.closeMergeDialog(); true }
                        state.showLinkPairFor != null -> { state.showLinkPairFor = null; true }
                        state.showLinkDialogFor != null -> { state.showLinkDialogFor = null; true }
                        state.showAdvancedFilterDialog -> { state.showAdvancedFilterDialog = false; true }
                        state.scopingTagGroupId != null -> { state.scopingTagGroupId = null; true }
                        state.pendingImportFiles != null -> { state.pendingImportFiles = null; true }
                        state.pendingScanFolder != null -> { state.pendingScanFolder = null; true }
                        state.activeRoleDetailId != null -> { state.activeRoleDetailId = null; true }
                        state.posterTarget != null -> { state.posterTarget = null; true }
                        state.expandedVersionsArtId != null -> { state.expandedVersionsArtId = null; true }
                        state.showCommandPalette -> { state.showCommandPalette = false; true }
                        state.dualComparePair != null -> { state.dualComparePair = null; true }
                        state.lightboxArtId != null -> { state.lightboxArtId = null; true }
                        state.isMultiSelectLocked -> {
                            state.requestExitMultiSelect()
                            true
                        }
                        state.selectedIds.isNotEmpty() -> { state.clearSelection(); true }
                        else -> false
                    }
                }
                // 灯箱内专用快捷键：← → 翻稿，↑ ↓ / 1..9 切版本，Space 关闭，S 星标
                !typing && state.lightboxArtId != null -> {
                    val art = state.arts.firstOrNull { it.id == state.lightboxArtId }
                    when (ev.key) {
                        Key.Spacebar -> { state.lightboxArtId = null; true }
                        Key.DirectionLeft -> { state.navigateLightbox(-1); true }
                        Key.DirectionRight -> { state.navigateLightbox(1); true }
                        Key.DirectionUp -> {
                            if (art != null && art.versions.isNotEmpty()) {
                                state.lightboxVersionIdx = (state.lightboxVersionIdx - 1).coerceAtLeast(0)
                            }
                            true
                        }
                        Key.DirectionDown -> {
                            if (art != null && art.versions.isNotEmpty()) {
                                state.lightboxVersionIdx = (state.lightboxVersionIdx + 1).coerceAtMost(art.versions.lastIndex)
                            }
                            true
                        }
                        Key.S -> { art?.let(state::toggleStar); true }
                        Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven, Key.Eight, Key.Nine -> {
                            val num = when (ev.key) {
                                Key.One -> 0; Key.Two -> 1; Key.Three -> 2; Key.Four -> 3; Key.Five -> 4
                                Key.Six -> 5; Key.Seven -> 6; Key.Eight -> 7; else -> 8
                            }
                            if (art != null && num in art.versions.indices) {
                                state.lightboxVersionIdx = num
                            }
                            true
                        }
                        else -> false
                    }
                }
                // 网格/对账台非编辑态快捷键：I 键快速唤起或收起右侧检查器
                !typing && !hasModalOpen && state.dualComparePair == null && state.nav == DesktopNav.OrderMatcher && ev.key == Key.I -> {
                    state.toggleInspector()
                    true
                }
                // 网格非编辑态快捷键：Space 开灯箱，C 双图并排对照，S 切星标，Delete 移入回收站，方向键游走/Shift连选
                !typing && !hasModalOpen && state.dualComparePair == null && state.nav.isGridWorkspace -> {
                    when (ev.key) {
                        Key.Spacebar -> {
                            val art = state.focusedArt ?: return@Window false
                            val pIdx = art.versions.indexOfFirst { it.isPrimary }.coerceAtLeast(0)
                            state.openLightbox(art.id, pIdx)
                            true
                        }
                        Key.C -> {
                            val sel = state.selectedIds.toList()
                            when {
                                sel.size >= 2 -> { state.openDualCompare(sel[0], sel[1]); true }
                                sel.size == 1 -> { state.openDualCompare(sel[0]); true }
                                else -> false
                            }
                        }
                        Key.I -> {
                            state.toggleInspector()
                            true
                        }
                        Key.S -> {
                            val art = state.focusedArt ?: return@Window false
                            state.toggleStar(art)
                            true
                        }
                        Key.Delete, Key.Backspace -> {
                            if (state.selectedIds.isNotEmpty()) {
                                state.showDeleteConfirmFor = state.selectedIds.toList()
                                true
                            } else false
                        }
                        Key.DirectionLeft -> { state.moveGridSelectionByKey(-1, shift); true }
                        Key.DirectionRight -> { state.moveGridSelectionByKey(1, shift); true }
                        Key.DirectionUp -> { state.moveGridSelectionByKey(-state.gridColumns, shift); true }
                        Key.DirectionDown -> { state.moveGridSelectionByKey(state.gridColumns, shift); true }
                        else -> false
                    }
                }
                else -> false
            }
        },
    ) {
        // 注册 Windows 文件/文件夹拖拽接收：拖入文件夹直接唤起递归批量扫描工作台，拖入图片打开入库工作台
        DisposableEffect(window) {
            val dropTarget = DropTarget(window.contentPane, object : DropTargetAdapter() {
                override fun drop(dtde: DropTargetDropEvent) {
                    runCatching {
                        dtde.acceptDrop(DnDConstants.ACTION_COPY)
                        val t = dtde.transferable
                        if (t.isDataFlavorSupported(DataFlavor.javaFileListFlavor) && state.root != null) {
                            @Suppress("UNCHECKED_CAST")
                            val raw = (t.getTransferData(DataFlavor.javaFileListFlavor) as? List<File>).orEmpty()
                            val dirs = raw.filter { it.isDirectory }
                            val imgs = raw.filter(DesktopOsActions::isSupportedImage)
                            when {
                                dirs.size == 1 && imgs.isEmpty() -> {
                                    val dir = dirs.first()
                                    val blockMsg = checkForbiddenScanSource(dir, state.root)
                                    if (blockMsg != null) {
                                        state.showToast(blockMsg)
                                    } else {
                                        state.pendingScanFolder = dir
                                    }
                                }
                                else -> {
                                    val allImgs = imgs + dirs.flatMap { d ->
                                        d.walkTopDown().maxDepth(4).filter(DesktopOsActions::isSupportedImage).toList()
                                    }
                                    if (allImgs.isNotEmpty()) {
                                        state.pendingImportFiles = allImgs
                                    }
                                }
                            }
                        }
                        dtde.dropComplete(true)
                    }
                }
            })
            val dragRecognizers = DesktopOsActions.attachExternalFileDragSource(
                rootComponent = window.contentPane,
                shouldStartOsDrag = { isAltDown ->
                    if ((isAltDown || state.externalDragHandleArmed) && state.root != null && state.selectedIds.isNotEmpty()) {
                        state.externalDragHandleArmed = false
                        val picked = state.arts.filter { it.id in state.selectedIds }
                        DesktopOsActions.prepareNamedExportFiles(picked, state.lib)
                    } else emptyList()
                },
                onDragStarted = { count ->
                    state.showToast("正在向外拖出 $count 个原图文件…")
                },
            )
            onDispose {
                dropTarget.isActive = false
                dragRecognizers.forEach { it.component = null }
            }
        }

        // 启动 Syncthing 外部同步监听
        LaunchedEffect(state.root) {
            val r = state.root ?: return@LaunchedEffect
            VaultWatcher.watch(r).collect {
                state.refreshExternalSync()
            }
        }

        val baseDensity = LocalDensity.current
        CompositionLocalProvider(
            LocalDensity provides Density(
                density = baseDensity.density * state.uiScale,
                fontScale = baseDensity.fontScale * state.uiScale,
            )
        ) {
            GaoCangDesktopTheme {
                DesktopRootContent(state, searchFocusRequester)
            }
        }
    }

    // 独立置顶悬浮参考贴图小窗群（Always-on-Top）
    state.pinnedWindows.forEach { item ->
        key(item.key) {
            DesktopPinnedArtWindow(
                state = state,
                item = item,
                onClose = { state.pinnedWindows.remove(item) },
            )
        }
    }
}

@Composable
private fun DesktopRootContent(
    state: DesktopVaultState,
    searchFocusRequester: FocusRequester,
) {
    val ambientArt = state.focusedArt ?: state.arts.firstOrNull()
    val ambientThumb = remember(ambientArt?.primary?.blob, state.lib) {
        ambientArt?.primary?.let { v -> state.lib?.thumb(v)?.takeIf { it.isFile } ?: state.lib?.blob(v) }
    }

    Box(Modifier.fillMaxSize()) {
        // L0 环境层：选中稿件主图大半径模糊氛围光（零滚屏开销，切图 420ms 平滑淡入）
        AmbientBackdrop(
            thumbFile = ambientThumb,
            isDark = state.isDarkTheme,
            accent = Accent,
            modifier = Modifier.fillMaxSize(),
        )

        if (state.root == null) {
            VaultWelcomeScreen(
                recentVaults = state.prefs.recentVaults,
                onOpenDir = { state.openVault(it) },
                onCreateDir = { state.createAndOpenVault(it) },
            )
        } else {
            Row(Modifier.fillMaxSize().padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.sidebarCollapsed) {
                    DesktopSidebar(state, modifier = Modifier.width(64.dp))
                } else {
                    DesktopSidebar(state, modifier = Modifier.width(state.sidebarWidthDp.dp))
                    DVerticalSplitter(
                        onDeltaDp = { state.updateSidebarWidth(it, persist = false) },
                        onDragFinished = { state.updateSidebarWidth(0f, persist = true) },
                    )
                }

                val isGridMode = state.nav.isGridWorkspace
                val showInspector = (isGridMode || state.nav == DesktopNav.OrderMatcher) && state.inspectorOpen
                androidx.compose.foundation.layout.Column(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    DesktopWorkspaceTabBar(state)
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        key(state.activeTabId) {
                            when (state.nav) {
                                DesktopNav.Gallery, DesktopNav.ToClean, DesktopNav.Starred ->
                                    DesktopGridPane(state, searchFocusRequester)
                                DesktopNav.OrderMatcher -> DesktopOrderMatcherView(state)
                                DesktopNav.Worlds -> DesktopWorldsRolesView(state)
                                DesktopNav.RoleGraph -> DesktopRoleGraphView(state)
                                DesktopNav.Artists -> DesktopArtistsView(state)
                                DesktopNav.Tags -> DesktopTagsView(state)
                                DesktopNav.Folders -> DesktopFoldersView(state)
                                DesktopNav.Stats -> DesktopStatsView(state)
                                DesktopNav.Similar -> DesktopSimilarView(state)
                                DesktopNav.Doctor -> DesktopDoctorView(state)
                                DesktopNav.Quarantine -> DesktopQuarantineView(state)
                                DesktopNav.Trash -> DesktopTrashView(state)
                                DesktopNav.History -> DesktopHistoryView(state)
                            }
                        }

                        // 右侧液态玻璃浮层检查器：悬浮于主画布右侧上方，展开/收起绝不挤压重排中央网格，保留左缘拖拽调宽
                        if (showInspector) {
                            Row(
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .fillMaxHeight()
                                    .padding(top = if (isGridMode) 64.dp else 68.dp, end = 12.dp, bottom = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                DVerticalSplitter(
                                    onDeltaDp = { state.updateInspectorWidth(it, persist = false) },
                                    onDragFinished = { state.updateInspectorWidth(0f, persist = true) },
                                )
                                DesktopInspectorPane(state, modifier = Modifier.width(state.inspectorWidthDp.dp))
                            }
                        }
                    }
                }
            }
        }

        // 全窗口大图灯箱与双图并排审稿台
        if (state.lightboxArtId != null) {
            DesktopLightbox(state)
        }
        if (state.dualComparePair != null) {
            DesktopDualCompareOverlay(state)
        }
        state.expandedVersionsArtId?.let { eid ->
            val expArt = state.arts.firstOrNull { it.id == eid }
            if (expArt != null) {
                DesktopVersionExpandOverlay(
                    art = expArt,
                    state = state,
                    onDismiss = { state.expandedVersionsArtId = null },
                )
            }
        }
        state.posterTarget?.let { (pArts, pFilter) ->
            DesktopPosterOverlay(
                arts = pArts,
                filter = pFilter,
                state = state,
                onDismiss = { state.posterTarget = null },
            )
        }

        // Pixcall 风格跨栏拖拽归档悬浮叠卡指示器（L2 玻璃胶囊）
        if (state.draggingArtIds.isNotEmpty()) {
            val target = state.hoveredDropTarget
            val pos = state.dragCursorInWindow
            Row(
                modifier = Modifier
                    .offset { IntOffset(pos.x.roundToInt() + 14, pos.y.roundToInt() + 12) }
                    .glassSurface(level = 2, shape = RoundedCornerShape(999.dp), highlighted = target != null)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = if (target != null) {
                        "✓ 松手将 ${state.draggingArtIds.size} 件${target.label}"
                    } else {
                        "🖼️ 拖动 ${state.draggingArtIds.size} 件 · 移至左侧文件夹/世界观/角色/标签即可归类"
                    },
                    color = if (target != null) Accent else Paper,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        // 模态弹窗
        state.pendingImportFiles?.let { files ->
            DesktopImportDialog(state, files) { state.pendingImportFiles = null }
        }
        state.pendingScanFolder?.let { srcDir ->
            DesktopFolderScanDialog(state, srcDir) { state.pendingScanFolder = null }
        }
        state.showVersionManagerFor?.let { artId ->
            DesktopVersionManagerDialog(state, artId) { state.showVersionManagerFor = null }
        }
        if (state.showMergeDialog) {
            DesktopMergeDialog(state) { state.closeMergeDialog() }
        }
        state.showLinkDialogFor?.let { ids ->
            DesktopLinkPickerDialog(state, ids) { state.showLinkDialogFor = null }
        }
        state.showLinkPairFor?.let { (idA, idB) ->
            DesktopLinkPairDialog(state, idA, idB) { state.showLinkPairFor = null }
        }
        state.showDeleteConfirmFor?.let { ids ->
            DesktopDeleteConfirmDialog(
                count = ids.size,
                onDismiss = { state.showDeleteConfirmFor = null },
                onConfirm = { state.deleteArtSlots(ids) },
            )
        }
        state.activeRoleDetailId?.let { roleId ->
            DesktopRoleDetailDialog(state, roleId) { state.activeRoleDetailId = null }
        }
        if (state.showCommandPalette) {
            DesktopCommandPaletteDialog(state) { state.showCommandPalette = false }
        }
        if (state.showAdvancedFilterDialog) {
            DesktopAdvancedFilterDialog(state) { state.showAdvancedFilterDialog = false }
        }
        state.scopingTagGroupId?.let { gid ->
            val grp = state.tags.groupById(gid)
            if (grp != null) {
                DesktopTagGroupRoleScopeDialog(state, grp) { state.scopingTagGroupId = null }
            } else {
                state.scopingTagGroupId = null
            }
        }
        state.pendingConfirm?.let { req ->
            androidx.compose.ui.window.Dialog(onDismissRequest = { state.pendingConfirm = null }) {
                val remainState = remember(req) { androidx.compose.runtime.mutableIntStateOf(req.countdownSeconds) }
                LaunchedEffect(req) {
                    var s = req.countdownSeconds
                    while (s > 0) {
                        kotlinx.coroutines.delay(1000L)
                        s -= 1
                        remainState.intValue = s
                    }
                }
                val remainSec = remainState.intValue
                androidx.compose.foundation.layout.Column(
                    modifier = Modifier
                        .width(440.dp)
                        .glassModalSurface(shape = RoundedCornerShape(18.dp), highlighted = req.danger)
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(req.title, color = if (req.danger) Warn else Paper, fontSize = 15.5.sp, fontWeight = FontWeight.Bold)
                    Text(req.message, color = OnMid, fontSize = 12.5.sp, lineHeight = 19.sp,
                        modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()))
                    Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                        DButton("取消", onClick = { state.pendingConfirm = null })
                        Spacer(Modifier.width(8.dp))
                        DButton(
                            text = if (remainSec > 0) "${req.confirmLabel} (${remainSec}s)" else req.confirmLabel,
                            primary = !req.danger,
                            danger = req.danger,
                            enabled = remainSec <= 0,
                            onClick = {
                                val action = req.onConfirm
                                state.pendingConfirm = null
                                action()
                            },
                        )
                    }
                }
            }
        }

        // 批量忙碌遮罩
        state.busyText?.let { msg ->
            Box(
                modifier = Modifier.fillMaxSize().background(Scrim),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(CardBg)
                        .border(1.dp, Outline, RoundedCornerShape(12.dp))
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(color = Accent, strokeWidth = 2.5.dp, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(msg, color = Paper, fontSize = 13.sp)
                }
            }
        }

        // 底部轻提示 Toast
        state.toastText?.let { msg ->
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 24.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xE61F2430))
                    .border(1.dp, Accent.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 16.dp, vertical = 9.dp),
            ) {
                Text(msg, color = Color.White, fontSize = 12.5.sp)
            }
        }
    }
}
