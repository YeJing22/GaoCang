package com.yejing.artvault

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.GIcon
import java.io.File

/**
 * 画师行：圆形首字 + 名字（有别名时跟一行）+ 件数与花费。
 *
 * 不在这里放「打开主页」按钮——点整行进画师页，主页链接在那一页。
 * 行内再塞一个外链按钮，既难点又容易误触（它是往浏览器跳的动作）。
 */
@Composable
internal fun ArtistRow(
    name: String,
    aliases: List<String>,
    works: Int,
    spend: Long?,
    writable: Boolean,
    canMerge: Boolean,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onMerge: () -> Unit,
    onDelete: () -> Unit,
    /** 全表最大件数：调用方算一次传进来，别在每一行里对全表求 max */
    maxWorks: Int,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CardBg)
            .border(1.dp, RimBrush, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 6.dp, top = 11.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(38.dp).clip(CircleShape).background(AccentC),
            contentAlignment = Alignment.Center,
        ) {
            Text(name.take(1), style = T.label, color = Accent)
        }
        Spacer(Modifier.width(Space.m))
        Column(Modifier.weight(1f)) {
            Text(
                name,
                style = T.body,
                color = Paper,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (aliases.isNotEmpty()) {
                Text(
                    aliases.joinToString(" / "),
                    style = T.micro,
                    color = Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else if (maxWorks > 0) {
                // 花费占比细条：只在没有别名时出现，别名那一行信息更重
                Spacer(Modifier.height(5.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(1.5.dp)
                        .clip(RoundedCornerShape(1.dp))
                        .background(CHigh),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth((works.toFloat() / maxWorks).coerceIn(0f, 1f))
                            .height(1.5.dp)
                            .background(Accent.copy(alpha = 0.7f)),
                    )
                }
            }
        }
        val hidePrices = LocalHidePrices.current
        Column(horizontalAlignment = Alignment.End) {
            Text("$works 件", style = T.micro, color = OnMid)
            Text(
                if (spend != null) (if (hidePrices) "¥****" else "¥$spend") else "价格未填",
                style = T.micro,
                color = if (spend != null) Accent else Muted,
            )
        }
        if (writable) {
            Spacer(Modifier.width(Space.xxs))
            RowMoreMenu(
                canMerge = canMerge,
                onRename = onRename,
                onMerge = onMerge,
                onDelete = onDelete,
            )
        } else {
            Text("›", style = T.label, color = Muted, modifier = Modifier.padding(start = 6.dp, end = 6.dp))
        }
    }
}

/**
 * 标签行：#名字 + 用过多少件 + 「⋯」（重命名 / 合并进… / 删除）。
 */
@Composable
internal fun TagRow(
    name: String,
    works: Int,
    writable: Boolean,
    canMerge: Boolean,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onMoveGroup: (() -> Unit)? = null,
    onMerge: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CardBg)
            .border(1.dp, RimBrush, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "#$name",
            style = T.body,
            color = Paper,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text("$works 件", style = T.micro, color = Muted)
        if (writable) {
            Spacer(Modifier.width(Space.xs))
            RowMoreMenu(
                canMerge = canMerge,
                onRename = onRename,
                onMoveGroup = onMoveGroup,
                onMerge = onMerge,
                onDelete = onDelete,
            )
        }
    }
}

@Composable
private fun RowMoreMenu(
    canMerge: Boolean,
    onRename: () -> Unit,
    onMoveGroup: (() -> Unit)? = null,
    onMerge: () -> Unit,
    onDelete: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        Box(
            Modifier
                .size(34.dp)
                .clip(CircleShape)
                .clickable { open = true },
            contentAlignment = Alignment.Center,
        ) {
            GIcon(GI.More, Muted, size = 16.dp)
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            containerColor = CHigh,
        ) {
            DropdownMenuItem(
                text = { Text("重命名", style = T.bodySm, color = Paper) },
                onClick = {
                    open = false
                    onRename()
                },
            )
            if (onMoveGroup != null) {
                DropdownMenuItem(
                    text = { Text("移至分组", style = T.bodySm, color = Paper) },
                    onClick = {
                        open = false
                        onMoveGroup()
                    },
                )
            }
            DropdownMenuItem(
                text = {
                    Text(
                        "合并其他",
                        style = T.bodySm,
                        color = if (canMerge) Paper else Muted,
                    )
                },
                enabled = canMerge,
                onClick = {
                    open = false
                    onMerge()
                },
            )
            DropdownMenuItem(
                text = { Text("删除", style = T.bodySm, color = Warn) },
                onClick = {
                    open = false
                    onDelete()
                },
            )
        }
    }
}

/**
 * 世界观大卡（R5，方案 B）：卡头是世界观本身，卡内是这个世界观下的角色。
 *
 * 两个入口各管一件事：
 * - 点卡头那一行 → 世界观页（改名 / 删世界 / 调角色顺序 / 移动角色 / 看该世界全部稿件）
 * - 点头像 → 角色页（这个角色的全部稿件）
 *
 * 为什么是「卡」而不是「细线分隔的连续网格」：世界观是这张卡的主体，
 * 视线先落到「这是哪个世界」，再往下扫角色。细线那版里世界观只剩一行字，压不住。
 */
@Composable
internal fun WorldCard(
    title: String,
    sub: String,
    roles: List<Role>,
    tax: Taxonomy,
    roleWorks: (Role) -> Int,
    /** 角色 id → 占位缩略图（没有头像时用） */
    roleThumb: Map<String, File>,
    onOpenRole: (String) -> Unit,
    onClick: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CardBg)
            .border(1.dp, RimBrush, RoundedCornerShape(18.dp))
            .padding(horizontal = 10.dp, vertical = 10.dp),
    ) {
        // 卡头整行 44dp 可点：比一个小箭头好点，也明确「这里进的是世界观」
        Row(
            Modifier
                .fillMaxWidth()
                .height(44.dp)
                .clip(RoundedCornerShape(10.dp))
                // 渐到 Transparent 而不是 CardBg：用 CardBg 中段会出现一条色阶
                .background(Brush.horizontalGradient(listOf(CHigh, Color.Transparent)))
                .clickable(onClick = onClick)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .width(3.dp)
                    .height(16.dp)
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(Accent),
            )
            Spacer(Modifier.width(Space.s))
            Text(
                title,
                style = T.titleSm,
                color = Paper,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(sub, style = T.micro, color = Muted, maxLines = 1)
            Spacer(Modifier.width(4.dp))
            Text("›", style = T.label, color = Muted)
        }

        Spacer(Modifier.height(12.dp))

        if (roles.isEmpty()) {
            Text(
                "还没有角色",
                style = T.micro,
                color = Muted,
                modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
                textAlign = TextAlign.Center,
            )
        } else {
            // 3 列、全展开不封顶：世界观就那么几个，封顶反而会在卡里留空洞
            val rows = roles.chunked(3)
            rows.forEachIndexed { idx, row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { r ->
                        val av = tax.portrait(r)
                        RoleCell(
                            role = r,
                            avatar = av,
                            avatarStamp = av?.lastModified() ?: 0L,
                            thumb = roleThumb[r.id],
                            works = roleWorks(r),
                            onClick = { onOpenRole(r.id) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
                if (idx < rows.lastIndex) {
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
    }
}

/** 卡内的一个角色格：纯方形头像 + 外置名字与件数 */
@Composable
private fun RoleCell(
    role: Role,
    avatar: File?,
    /** 用于打破 File.equals 只比路径的限制，保证同路径覆盖头像后触发重组 */
    @Suppress("UNUSED_PARAMETER") avatarStamp: Long,
    /** 没有头像时的占位：这个角色最近一件稿件的缩略图 */
    thumb: File?,
    works: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(14.dp))
                // 底色从 AccentC 换成 CHigh：琥珀只留给「选中 / 价格 / 主操作」，
                // 满屏占位块用琥珀会让整页看起来都在「亮着」
                .background(CHigh),
            contentAlignment = Alignment.Center,
        ) {
            val src = avatar ?: thumb
            if (src != null) {
                AsyncImage(
                    model = rememberFileImageModel(src),
                    contentDescription = role.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(role.name.take(1), style = T.title, color = Muted)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            role.name,
            style = T.label,
            color = Paper,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
        Text(
            "$works 件",
            style = T.num,
            color = Muted,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
    }
}
