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
            when {
                // Ctrl+F 聚焦搜索框
                ctrl && ev.key == Key.F -> {
                    if (state.nav != DesktopNav.Gallery && state.nav != DesktopNav.ToClean && state.nav != DesktopNav.Starred) {
                        state.nav = DesktopNav.Gallery
                    }
                    runCatching { searchFocusRequester.requestFocus() }
                    true
                }
                // Ctrl+V 粘贴剪贴板图片入库
                ctrl && ev.key == Key.V && state.root != null && state.pendingImportFiles == null -> {
                    val files = DesktopOsActions.readClipboardImportFiles()
                    if (files.isNotEmpty()) {
                        state.pendingImportFiles = files
                        true
                    } else false
                }
                // Ctrl+Z 撤销
                ctrl && !shift && ev.key == Key.Z -> {
                    state.undoLatest()
                    true
                }
                // Ctrl+Y 或 Ctrl+Shift+Z 重做
                (ctrl && ev.key == Key.Y) || (ctrl && shift && ev.key == Key.Z) -> {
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
                // Esc 关闭灯箱或清空多选
                ev.key == Key.Escape -> {
                    when {
                        state.lightboxArtId != null -> { state.lightboxArtId = null; true }
                        state.selectedIds.isNotEmpty() -> { state.clearSelection(); true }
                        else -> false
                    }
                }
                // 灯箱内专用快捷键：← → 翻稿，↑ ↓ / 1..9 切版本，Space 关闭，S 星标
                state.lightboxArtId != null -> {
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
                // 网格中按 Space 打开灯箱
                ev.key == Key.Spacebar && state.focusedArt != null && state.pendingImportFiles == null && state.showVersionManagerFor == null -> {
                    val art = state.focusedArt!!
                    val pIdx = art.versions.indexOfFirst { it.isPrimary }.coerceAtLeast(0)
                    state.openLightbox(art.id, pIdx)
                    true
                }
                else -> false
            }
        },
    ) {
        // 注册 Windows 文件拖拽接收（从资源管理器/浏览器拖入图片直接打开入库工作台）
        DisposableEffect(window) {
            val dropTarget = DropTarget(window.contentPane, object : DropTargetAdapter() {
                override fun drop(dtde: DropTargetDropEvent) {
                    runCatching {
                        dtde.acceptDrop(DnDConstants.ACTION_COPY)
                        val t = dtde.transferable
                        if (t.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                            @Suppress("UNCHECKED_CAST")
                            val raw = t.getTransferData(DataFlavor.javaFileListFlavor) as? List<File>
                            val imgs = raw.orEmpty().flatMap { f ->
                                if (f.isDirectory) f.listFiles()?.filter(DesktopOsActions::isSupportedImage).orEmpty()
                                else listOf(f).filter(DesktopOsActions::isSupportedImage)
                            }
                            if (imgs.isNotEmpty() && state.root != null) {
                                state.pendingImportFiles = imgs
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
                DesktopSidebar(state)
                Box(Modifier.width(1.dp).fillMaxHeight().background(OutlineSoft))

                val isGridMode = state.nav == DesktopNav.Gallery || state.nav == DesktopNav.ToClean || state.nav == DesktopNav.Starred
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
                    Box(Modifier.width(1.dp).fillMaxHeight().background(OutlineSoft))
                    DesktopInspectorPane(state)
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
