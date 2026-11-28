package com.yejing.artvault.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File

@Composable
fun DChip(
    text: String,
    selected: Boolean = false,
    modifier: Modifier = Modifier,
    accentColor: Color = Accent,
    onClick: () -> Unit,
) {
    val bg = if (selected) AccentC else CardBg
    val border = if (selected) accentColor else Outline
    val fg = if (selected) accentColor else OnMid
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = fg,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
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
    icon: DI? = null,
) {
    val bg = when {
        !enabled -> CHigh.copy(alpha = 0.5f)
        danger -> WarnC
        primary -> Accent
        else -> CardBg
    }
    val fg = when {
        !enabled -> Muted
        danger -> Warn
        primary -> OnAccent
        else -> Paper
    }
    val border = when {
        danger -> Warn.copy(alpha = 0.5f)
        primary -> Accent
        else -> Outline
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            DIcon(icon, fg, size = 14.dp)
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = text,
            color = fg,
            fontSize = 12.5.sp,
            fontWeight = if (primary) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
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
            .clip(RoundedCornerShape(7.dp))
            .background(bg)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        DIcon(icon, tint, size = iconSize, filled = filled)
    }
}

@Composable
fun DTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    minHeight: Dp = 32.dp,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(CardBg)
            .border(1.dp, Outline, RoundedCornerShape(8.dp))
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
            modifier = Modifier.fillMaxWidth().then(if (!singleLine) Modifier.height(minHeight) else Modifier),
        )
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
