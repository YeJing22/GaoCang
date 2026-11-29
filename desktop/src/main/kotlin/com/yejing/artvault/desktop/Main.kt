package com.yejing.artvault.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.unit.DpSize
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
            state.showDeleteConfirmFor != null ||
            state.activeRoleDetailId != null ||
            state.showCommandPalette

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
                // Ctrl+F 聚焦搜索框
                ctrl && ev.key == Key.F && state.root != null -> {
                    if (!state.nav.isGridWorkspace) {
                        state.nav = DesktopNav.Gallery
                    }
                    runCatching { searchFocusRequester.requestFocus() }
                    true
                }
                // 非输入框聚焦时：Ctrl+A 全选当前筛选结果
                !typing && ctrl && ev.key == Key.A && state.nav.isGridWorkspace && !hasModalOpen && state.lightboxArtId == null -> {
                    state.selectAllVisible()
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
                // Esc：优先关闭命令面板 / 灯箱 / 清空多选（输入框聚焦时由 DTextField 自己清焦点）
                !typing && ev.key == Key.Escape -> {
                    when {
                        state.showCommandPalette -> { state.showCommandPalette = false; true }
                        state.lightboxArtId != null -> { state.lightboxArtId = null; true }
                        state.selectedIds.isNotEmpty() || state.multiSelectMode -> { state.clearSelection(); true }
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
                // 网格非编辑态快捷键：Space 开灯箱，S 切星标，Delete 移入回收站，方向键游走/Shift连选
                !typing && !hasModalOpen && state.nav.isGridWorkspace -> {
                    when (ev.key) {
                        Key.Spacebar -> {
                            val art = state.focusedArt ?: return@Window false
                            val pIdx = art.versions.indexOfFirst { it.isPrimary }.coerceAtLeast(0)
                            state.openLightbox(art.id, pIdx)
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
            onDispose { dropTarget.isActive = false }
        }

        // 启动 Syncthing 外部同步监听
        LaunchedEffect(state.root) {
            val r = state.root ?: return@LaunchedEffect
            VaultWatcher.watch(r).collect {
                state.refreshExternalSync()
            }
        }

        GaoCangDesktopTheme {
            DesktopRootContent(state, searchFocusRequester)
        }
    }
}

@Composable
private fun DesktopRootContent(
    state: DesktopVaultState,
    searchFocusRequester: FocusRequester,
) {
    Box(Modifier.fillMaxSize().background(Ink)) {
        if (state.root == null) {
            VaultWelcomeScreen(
                recentVaults = state.prefs.recentVaults,
                onOpenDir = { state.openVault(it) },
                onCreateDir = { state.createAndOpenVault(it) },
            )
        } else {
            Row(Modifier.fillMaxSize()) {
                DesktopSidebar(state, modifier = Modifier.width(state.sidebarWidthDp.dp))
                DVerticalSplitter(
                    onDeltaDp = { state.updateSidebarWidth(it, persist = false) },
                    onDragFinished = { state.updateSidebarWidth(0f, persist = true) },
                )

                val isGridMode = state.nav.isGridWorkspace
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    when (state.nav) {
                        DesktopNav.Gallery, DesktopNav.ToClean, DesktopNav.Starred ->
                            DesktopGridPane(state, searchFocusRequester)
                        DesktopNav.Worlds -> DesktopWorldsRolesView(state)
                        DesktopNav.RoleGraph -> DesktopRoleGraphView(state)
                        DesktopNav.Artists -> DesktopArtistsView(state)
                        DesktopNav.Tags -> DesktopTagsView(state)
                        DesktopNav.Folders -> DesktopFoldersView(state)
                        DesktopNav.Stats -> DesktopStatsView(state)
                        DesktopNav.Similar -> DesktopSimilarView(state)
                        DesktopNav.Doctor -> DesktopDoctorView(state)
                        DesktopNav.Trash -> DesktopTrashView(state)
                        DesktopNav.History -> DesktopHistoryView(state)
                    }
                }

                if (isGridMode && state.inspectorOpen) {
                    DVerticalSplitter(
                        onDeltaDp = { state.updateInspectorWidth(it, persist = false) },
                        onDragFinished = { state.updateInspectorWidth(0f, persist = true) },
                    )
                    DesktopInspectorPane(state, modifier = Modifier.width(state.inspectorWidthDp.dp))
                }
            }
        }

        // 全窗口大图灯箱
        if (state.lightboxArtId != null) {
            DesktopLightbox(state)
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
            DesktopMergeDialog(state) { state.showMergeDialog = false }
        }
        state.showLinkDialogFor?.let { ids ->
            DesktopLinkPickerDialog(state, ids) { state.showLinkDialogFor = null }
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
                    CircularProgressIndicator(color = Accent, strokeWidth = 2.5.dp, modifier = Modifier.width(20.dp))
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
