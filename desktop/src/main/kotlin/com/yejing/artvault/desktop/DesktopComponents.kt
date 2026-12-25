package com.yejing.artvault.desktop

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.ScrollbarStyle
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.awt.Cursor
import java.io.File

/**
 * 全局文本输入焦点计数器：
 * 当任意 `DTextField` 处于聚焦态时，`isAnyTextFieldFocused == true`，
 * 顶层 `Window.onPreviewKeyEvent` 据此放行 `Space`、`S`、`1..9`、`Delete`、方向键，彻底杜绝打字误触灯箱或星标。
 */
object DesktopTextFocusTracker {
    var activeCount by mutableIntStateOf(0)
    val isEditingText: Boolean get() = activeCount > 0
}

@Composable
fun DChip(
    text: String,
    selected: Boolean = false,
    modifier: Modifier = Modifier,
    accentColor: Color = Accent,
    excluded: Boolean = false,
    onClick: () -> Unit,
) {
    val bg = when {
        excluded -> WarnC
        selected -> accentColor.copy(alpha = 0.18f)
        else -> CHigh
    }
    val fg = when {
        excluded -> Warn
        selected -> accentColor
        else -> OnMid
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .then(
                if (selected || excluded) Modifier.border(0.8.dp, if (excluded) Warn.copy(alpha = 0.45f) else accentColor.copy(alpha = 0.4f), RoundedCornerShape(999.dp))
                else Modifier
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = fg,
            fontSize = 11.5.sp,
            fontWeight = if (selected || excluded) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun DButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    danger: Boolean = false,
    enabled: Boolean = true,
    compact: Boolean = false,
    icon: DI? = null,
) {
    val bg = when {
        !enabled -> CHigh.copy(alpha = CHigh.alpha * 0.55f)
        danger -> WarnC
        primary -> Accent
        else -> CHigh
    }
    val fg = when {
        !enabled -> OnMid.copy(alpha = 0.66f)
        danger -> Warn
        primary -> OnAccent
        else -> Paper
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .then(
                if (primary) Modifier.border(0.8.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(999.dp))
                else if (danger) Modifier.border(0.8.dp, Warn.copy(alpha = 0.35f), RoundedCornerShape(999.dp))
                else Modifier
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = if (compact) 9.dp else 12.dp, vertical = if (compact) 5.dp else 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            DIcon(icon, fg, size = if (compact) 13.dp else 14.dp)
            Spacer(Modifier.width(if (compact) 4.dp else 6.dp))
        }
        Text(
            text = text,
            color = fg,
            fontSize = if (compact) 11.5.sp else 12.sp,
            fontWeight = if (primary) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun DIconButton(
    icon: DI,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = OnMid,
    bg: Color = Color.Transparent,
    size: Dp = 30.dp,
    iconSize: Dp = 16.dp,
    filled: Boolean = false,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(bg)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        DIcon(icon, tint, size = iconSize, filled = filled)
    }
}

@Composable
fun DCheckCircle(
    checked: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(if (checked) Accent else Ink60)
            .border(1.5.dp, if (checked) Accent else Color.White.copy(alpha = 0.85f), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (checked) {
            DIcon(DI.Check, OnAccent, size = size * 0.6f)
        }
    }
}

/**
 * 桌面端输入组件：
 * - 自动维护全局 `DesktopTextFocusTracker` 避免键盘单键冲突；
 * - 支持 `onCommit`（失焦 Blur、单行按 Enter、多行按 Ctrl+Enter 时触发即时自动落盘）。
 */
@Composable
fun DTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    minHeight: Dp = 32.dp,
    commitOnBlur: Boolean = false,
    onCommit: (() -> Unit)? = null,
) {
    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    var skipNextBlurCommit by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            if (focused) {
                DesktopTextFocusTracker.activeCount = (DesktopTextFocusTracker.activeCount - 1).coerceAtLeast(0)
            }
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (focused) GlassL2 else CHigh)
            .border(1.dp, if (focused) Accent.copy(alpha = 0.7f) else GlassLine, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart,
    ) {
        if (value.isEmpty()) {
            Text(placeholder, color = Muted, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = singleLine,
            textStyle = TextStyle(color = Paper, fontSize = 12.5.sp, lineHeight = 18.sp),
            cursorBrush = SolidColor(Accent),
            modifier = Modifier
                .fillMaxWidth()
                .then(if (!singleLine) Modifier.height(minHeight) else Modifier)
                .onFocusChanged { st ->
                    if (st.isFocused != focused) {
                        focused = st.isFocused
                        if (st.isFocused) {
                            DesktopTextFocusTracker.activeCount++
                        } else {
                            DesktopTextFocusTracker.activeCount = (DesktopTextFocusTracker.activeCount - 1).coerceAtLeast(0)
                            if (commitOnBlur && !skipNextBlurCommit) {
                                onCommit?.invoke()
                            }
                            skipNextBlurCommit = false
                        }
                    }
                }
                .onPreviewKeyEvent { ev ->
                    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when {
                        ev.key == Key.Escape -> {
                            skipNextBlurCommit = true
                            focusManager.clearFocus()
                            true
                        }
                        singleLine && (ev.key == Key.Enter || ev.key == Key.NumPadEnter) -> {
                            skipNextBlurCommit = true
                            onCommit?.invoke()
                            focusManager.clearFocus()
                            true
                        }
                        !singleLine && ev.isCtrlPressed && (ev.key == Key.Enter || ev.key == Key.NumPadEnter) -> {
                            skipNextBlurCommit = true
                            onCommit?.invoke()
                            focusManager.clearFocus()
                            true
                        }
                        else -> false
                    }
                },
        )
    }
}

/** 三栏可拖拽调节宽度的竖向分割条 */
@Composable
fun DVerticalSplitter(
    onDeltaDp: (Float) -> Unit,
    onDragFinished: () -> Unit = {},
) {
    val resizeCursor = remember { PointerIcon(Cursor(Cursor.E_RESIZE_CURSOR)) }
    Box(
        modifier = Modifier
            .width(5.dp)
            .fillMaxHeight()
            .pointerHoverIcon(resizeCursor)
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragEnd = onDragFinished,
                    onDragCancel = onDragFinished,
                ) { change, dragAmount ->
                    change.consume()
                    onDeltaDp(dragAmount / density)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.width(1.dp).fillMaxHeight().background(OutlineSoft))
    }
}

@Composable
fun DSectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = Muted,
        fontSize = 11.5.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = modifier.padding(top = 10.dp, bottom = 5.dp),
    )
}

@Composable
fun DEmptyState(
    title: String,
    subtitle: String = "",
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
            Text(title, color = Paper, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(subtitle, color = Muted, fontSize = 12.5.sp)
            }
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(14.dp))
                DButton(actionLabel, onClick = onAction, primary = true)
            }
        }
    }
}

@Composable
fun VaultWelcomeScreen(
    recentVaults: List<String>,
    onOpenDir: (File) -> Unit,
    onCreateDir: (File) -> Unit,
) {
    Box(Modifier.fillMaxSize().background(Ink), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(CardBg)
                .border(1.dp, Outline, RoundedCornerShape(18.dp))
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("稿仓 GaoCang · 桌面版", color = Paper, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text(
                "离线约稿收藏与整理工具 · 与 Android 端共享开放目录结构与 Syncthing 同步",
                color = OnMid,
                fontSize = 13.sp,
            )
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                DButton(
                    text = "打开已有稿仓",
                    icon = DI.FolderOpen,
                    primary = true,
                    onClick = {
                        DesktopOsActions.pickDirectory("选择已有稿仓根目录（包含 meta/artworks）")?.let(onOpenDir)
                    },
                )
                DButton(
                    text = "新建空白稿仓",
                    icon = DI.Plus,
                    onClick = {
                        DesktopOsActions.pickDirectory("选择空目录以初始化新稿仓")?.let(onCreateDir)
                    },
                )
            }
            if (recentVaults.isNotEmpty()) {
                Spacer(Modifier.height(24.dp))
                Column(Modifier.fillMaxWidth()) {
                    Text("最近打开的稿仓", color = Muted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(8.dp))
                    recentVaults.forEach { path ->
                        val f = File(path)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 3.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(CHigh)
                                .clickable { onOpenDir(f) }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            DIcon(DI.Folder, Accent, size = 16.dp)
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(f.name.ifBlank { path }, color = Paper, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                Text(path, color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 统一液态玻璃风格可拖拽滚动条样式 */
@Composable
fun dScrollbarStyle(): ScrollbarStyle = ScrollbarStyle(
    minimalHeight = 36.dp,
    thickness = 8.dp,
    shape = RoundedCornerShape(999.dp),
    hoverDurationMillis = 180,
    unhoverColor = OnMid.copy(alpha = 0.28f),
    hoverColor = Accent.copy(alpha = 0.80f),
)

@Composable
fun DVerticalScrollbar(state: LazyListState, modifier: Modifier = Modifier) {
    VerticalScrollbar(
        adapter = rememberScrollbarAdapter(state),
        modifier = modifier,
        style = dScrollbarStyle(),
    )
}

@Composable
fun DVerticalScrollbar(state: LazyGridState, modifier: Modifier = Modifier) {
    VerticalScrollbar(
        adapter = rememberScrollbarAdapter(state),
        modifier = modifier,
        style = dScrollbarStyle(),
    )
}

@Composable
fun DVerticalScrollbar(state: ScrollState, modifier: Modifier = Modifier) {
    VerticalScrollbar(
        adapter = rememberScrollbarAdapter(state),
        modifier = modifier,
        style = dScrollbarStyle(),
    )
}
