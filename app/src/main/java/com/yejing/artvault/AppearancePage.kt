package com.yejing.artvault

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale
import com.yejing.artvault.ui.component.HairLine
import com.yejing.artvault.ui.component.SectionLabel

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ThemeSettingsPage(
    lib: Library?,
    arts: List<Art>,
    themePreset: ThemePreset,
    onThemePreset: (ThemePreset) -> Unit,
    hidePrices: Boolean,
    back: () -> Unit,
) {
    ProfileSubPage(
        title = "主题配色",
        subtitle = "2 套浅色 + 2 套深色，切换后立即生效",
        onBack = back,
    ) {
        val presets = ThemePreset.entries
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            presets.chunked(2).forEach { pair ->
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    pair.forEach { preset ->
                        val active = preset == themePreset
                        val p = preset.palette
                        Column(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(16.dp))
                                .background(CardBg)
                                .border(
                                    width = if (active) 1.5.dp else 1.dp,
                                    color = if (active) Accent else OutlineSoft,
                                    shape = RoundedCornerShape(16.dp),
                                )
                                .clickable { onThemePreset(preset) }
                                .padding(10.dp),
                        ) {
                            // 迷你界面色块预览
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(78.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(p.ink)
                                    .border(1.dp, p.outline, RoundedCornerShape(10.dp))
                                    .padding(10.dp),
                            ) {
                                Column {
                                    Box(
                                        Modifier
                                            .fillMaxWidth(0.56f)
                                            .height(8.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(p.paper),
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Box(
                                        Modifier
                                            .fillMaxWidth(0.80f)
                                            .height(6.dp)
                                            .clip(RoundedCornerShape(3.dp))
                                            .background(p.muted),
                                    )
                                }
                                Row(
                                    Modifier.align(Alignment.BottomStart),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Box(Modifier.size(14.dp).clip(CircleShape).background(p.accent))
                                    Box(Modifier.size(14.dp).clip(CircleShape).background(p.amber))
                                    Box(Modifier.size(14.dp).clip(CircleShape).background(p.mint))
                                }
                                Box(
                                    Modifier
                                        .align(Alignment.BottomEnd)
                                        .width(42.dp)
                                        .height(24.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(p.cardBg)
                                        .border(1.dp, p.outline, RoundedCornerShape(6.dp)),
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    preset.label,
                                    style = T.body,
                                    color = Paper,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Spacer(Modifier.weight(1f))
                                if (active) {
                                    Text(
                                        "当前",
                                        style = T.micro,
                                        color = Accent,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(AccentC)
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                }
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(preset.sub, style = T.micro, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Text("切换时整页配色平滑过渡，不闪白。", style = T.micro, color = Muted, modifier = Modifier.padding(horizontal = 2.dp))

        SectionLabel("预览 · 当前：${themePreset.label}")
        val sampleArt = remember(arts) { arts.firstOrNull { it.primary != null } }
        val sampleThumb = remember(sampleArt, lib) { sampleArt?.primary?.let { lib?.thumb(it) } }
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(CardBg)
                .border(1.dp, OutlineSoft, RoundedCornerShape(18.dp))
                .padding(14.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .width(64.dp)
                        .height(84.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(CHigh)
                        .border(1.dp, OutlineSoft, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (sampleThumb != null) {
                        AsyncImage(
                            model = sampleThumb,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Text("稿", style = T.titleSm, color = Muted)
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        sampleArt?.title?.ifBlank { "示例稿件" } ?: "示例稿件",
                        style = T.body,
                        color = Paper,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        ProfileMiniBadge("#插图", Accent, AccentC)
                        ProfileMiniBadge("稿件", Mint, MintC)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val pVal = sampleArt?.priceTotal
                        Text(
                            when {
                                hidePrices -> "¥****"
                                pVal != null -> "¥$pVal"
                                else -> "¥2,880"
                            },
                            style = T.titleSm,
                            color = Accent,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.weight(1f))
                        ProfileMiniBadge("配色预览", OnMid, CHigh)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            HairLine(color = OutlineSoft)
            Spacer(Modifier.height(12.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ProfileMiniBadge("主按钮", OnAccent, Accent)
                ProfileMiniBadge("次要", Accent, AccentC)
                ProfileMiniBadge("常规", OnMid, CHigh)
                ProfileMiniBadge("删除", Warn, WarnC)
                ProfileMiniBadge("¥ 价格", Accent, AccentC)
                ProfileMiniBadge("推断", Mint, MintC)
            }
        }
    }
}
