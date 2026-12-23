package com.yejing.artvault

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.GIcon
import com.yejing.artvault.ui.component.HairLine
import com.yejing.artvault.ui.component.RoundIconButton
import com.yejing.artvault.ui.component.SectionLabel

/**
 * 独立二级设置页：统一收口卡片标题、金额隐藏、多版本胶片条与稿库摊开版本 4 个显示开关，
 * 顶部附带实时预览示意卡片，拨动开关即时所见即所得。
 */
@Composable
fun CardDisplayScreen(
    columns: Int,
    onColumns: (Int) -> Unit,
    showCardTitle: Boolean,
    onShowCardTitle: (Boolean) -> Unit,
    hidePrices: Boolean,
    onHidePrices: (Boolean) -> Unit,
    showFilmstrip: Boolean,
    onShowFilmstrip: (Boolean) -> Unit,
    expandVersions: Boolean,
    onExpandVersions: (Boolean) -> Unit,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)

    Column(
        Modifier
            .fillMaxSize()
            .background(Ink)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // 顶栏
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundIconButton(GI.Back, onClick = onClose, size = 38.dp, iconSize = 18.dp)
            Spacer(Modifier.width(Space.m))
            Text(
                "卡片与列表显示",
                style = T.title,
                color = Paper,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            // 实时预览区
            SectionLabel("稿库列数")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(2, 3).forEach { count ->
                    com.yejing.artvault.ui.component.ChipPill("${count}列", selected = columns == count) { onColumns(count) }
                }
            }
            SectionLabel("实时预览")
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(CardBg)
                    .border(1.dp, OutlineSoft, RoundedCornerShape(16.dp))
                    .padding(14.dp),
            ) {
                if (expandVersions) {
                    // 摊开多版本模式示意
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(AccentC.copy(alpha = 0.45f))
                            .border(1.dp, AccentC2, RoundedCornerShape(12.dp))
                            .padding(10.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                "多版本示例稿件",
                                style = T.label,
                                color = Paper,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                if (hidePrices) "¥****" else "¥320",
                                style = T.num,
                                color = if (hidePrices) Muted else Accent,
                                maxLines = 1,
                                softWrap = false,
                            )
                            Text(
                                "3 版",
                                style = T.micro,
                                color = Accent,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(CardBg)
                                    .border(0.8.dp, AccentC2, RoundedCornerShape(6.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf("主图", "版本 2", "版本 3").forEachIndexed { idx, lbl ->
                                Column(Modifier.weight(1f)) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(3f / 4f)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Brush.linearGradient(listOf(CHigh, Ink)))
                                            .border(
                                                if (idx == 0) 1.5.dp else 0.8.dp,
                                                if (idx == 0) Accent else Outline,
                                                RoundedCornerShape(8.dp),
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        GIcon(GI.Image, Muted, size = 20.dp)
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        lbl,
                                        style = T.micro,
                                        color = OnMid,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                } else {
                    // 默认网格模式示意（单版本 + 多版本并排）
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        PreviewArtMiniCard(
                            title = "单版本稿件",
                            priceText = if (hidePrices) "¥****" else "¥180",
                            versions = 1,
                            showTitle = showCardTitle,
                            hidePrices = hidePrices,
                            showFilmstrip = showFilmstrip,
                            modifier = Modifier.weight(1f),
                        )
                        PreviewArtMiniCard(
                            title = "多版本稿件",
                            priceText = if (hidePrices) "¥****" else "¥320",
                            versions = 5,
                            showTitle = showCardTitle,
                            hidePrices = hidePrices,
                            showFilmstrip = showFilmstrip,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.weight(1f))
                    }
                }
            }

            SectionLabel("卡片元素")
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(CardBg)
                    .border(1.dp, OutlineSoft, RoundedCornerShape(14.dp)),
            ) {
                SettingRow(
                    "显示卡片标题",
                    trailing = { CompactSwitch(checked = showCardTitle) },
                    onClick = { onShowCardTitle(!showCardTitle) },
                )
                HairLine(Modifier.padding(horizontal = 16.dp), color = OutlineSoft)
                SettingRow(
                    "隐藏全部金额（晒库防窥）",
                    trailing = { CompactSwitch(checked = hidePrices) },
                    onClick = { onHidePrices(!hidePrices) },
                )
                HairLine(Modifier.padding(horizontal = 16.dp), color = OutlineSoft)
                SettingRow(
                    "多版本底部胶片条",
                    trailing = { CompactSwitch(checked = showFilmstrip) },
                    onClick = { onShowFilmstrip(!showFilmstrip) },
                )
            }

            SectionLabel("主界面浏览模式")
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(CardBg)
                    .border(1.dp, OutlineSoft, RoundedCornerShape(14.dp)),
            ) {
                SettingRow(
                    "稿库摊开多版本",
                    trailing = { CompactSwitch(checked = expandVersions) },
                    onClick = { onExpandVersions(!expandVersions) },
                )
            }
            Text(
                "开启「稿库摊开多版本」后，主界面会把多版本槽位平铺在独立圆角框内，方便肉眼找图或排查误合并；底部胶片条仅在默认收起态显示。",
                style = T.micro,
                color = Muted,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun PreviewArtMiniCard(
    title: String,
    priceText: String,
    versions: Int,
    showTitle: Boolean,
    hidePrices: Boolean,
    showFilmstrip: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        val shape = RoundedCornerShape(10.dp)
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(3f / 4f)
                .clip(shape)
                .background(Brush.linearGradient(listOf(CHigh, Ink)))
                .border(1.dp, Outline, shape),
        ) {
            GIcon(GI.Image, Muted, size = 22.dp, modifier = Modifier.align(Alignment.Center))
            if (versions > 1) {
                Text(
                    "$versions",
                    style = T.micro,
                    color = Paper,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(CardBg.copy(alpha = 0.9f))
                        .border(0.6.dp, Outline, RoundedCornerShape(5.dp))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
            if (versions > 1 && showFilmstrip) {
                Row(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(4.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xB8181512))
                        .padding(2.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    repeat(4) {
                        Box(
                            Modifier
                                .weight(1f)
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(3.dp))
                                .background(AccentC2.copy(alpha = 0.7f)),
                        )
                    }
                }
            }
        }
        if (showTitle || !hidePrices) {
            Spacer(Modifier.height(5.dp))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showTitle) {
                    Text(
                        title,
                        style = T.micro,
                        color = OnMid,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                if (!hidePrices || showTitle) {
                    if (showTitle) Spacer(Modifier.width(4.dp))
                    Text(
                        priceText,
                        style = T.micro,
                        color = if (hidePrices) Muted else Accent,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}
