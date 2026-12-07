package com.yejing.artvault.ui.component

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable as FloatAnimatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yejing.artvault.Accent
import com.yejing.artvault.AccentC
import com.yejing.artvault.AccentC2
import com.yejing.artvault.CHigh
import com.yejing.artvault.CardBg
import com.yejing.artvault.FixedMotionScale
import com.yejing.artvault.GlideSpring
import com.yejing.artvault.Ink
import com.yejing.artvault.Muted
import com.yejing.artvault.OnAccent
import com.yejing.artvault.OnMid
import com.yejing.artvault.Outline
import com.yejing.artvault.Paper
import com.yejing.artvault.RimBrush
import com.yejing.artvault.T
import com.yejing.artvault.Warn
import com.yejing.artvault.pressBounce
import com.yejing.artvault.rememberAppColorAsState
import com.yejing.artvault.rememberAppFloatAsState
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

data class NavDest(val icon: GI, val label: String)

/**
 * 四个目的地。分类 tab 装的是「世界观 / 角色 / 画师 / 标签 / 归档」这些实体，
 * 所以名字从「角色库」改成「分类」——原来那个名字和内容对不上（R2，2026-11-19）。
 */
val NavDests = listOf(
    NavDest(GI.Grid, "稿库"),
    NavDest(GI.Tag, "分类"),
    NavDest(GI.Stats, "账本"),
    NavDest(GI.Person, "我的"),
)

/** 底栏总高：22 上渐变 + 64 条 + 10 下。动作条必须用同一个数，否则进出多选会跳。 */
private val BarTop = 22.dp
private val BarHeight = 64.dp
private val BarBottom = 10.dp

/**
 * 底栏底板。**导航态和动作态共用这一块**（同位置、同高、同圆角、同渐变），
 * 切换时只是里面的内容换掉——所以进出多选时网格一像素不动。
 *
 * 以前是「导航条消失 + 另起一条动作条」，两条各自带渐变和 fixedHeight 补偿，
 * 多选进出整屏会跳一下（R2 之前）。
 */
@Composable
private fun BarShell(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .background(
                // R6：渐变提前收口（0.35 → 0.22），让「卡片在底栏上方淡出」这件事先发生，
                // 再让胶囊自己半透明 —— 毛玻璃观感靠的是这两层配合，而不是真模糊
                // （Compose 无法模糊身后内容：Modifier.blur 在 API 31 以下是空实现，minSdk 28）。
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    0.22f to Ink.copy(alpha = 0.90f),
                    0.6f to Ink.copy(alpha = 0.98f),
                    1f to Ink,
                )
            )
            .navigationBarsPadding()
            .padding(start = 12.dp, end = 12.dp, top = BarTop, bottom = BarBottom),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(BarHeight)
                .clip(RoundedCornerShape(22.dp))
                // 0.97 → 0.93：只有顶上那一小条能透出网格，多了会读不清图标
                .background(CardBg.copy(alpha = 0.93f))
                .border(1.dp, RimBrush, RoundedCornerShape(22.dp)),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

/**
 * 底部导航：4 个 tab + 中间的录入键。
 * 录入从右下角的 FAB 挪到正中间——FAB 一直盖着第三列卡片，回顶按钮也被迫抬到 164dp 去躲它。
 */
@Composable
fun GaoBottomBar(
    selected: Int,
    onSelect: (Int) -> Unit,
    onCapture: () -> Unit,
    menuOpen: Boolean = false,
    modifier: Modifier = Modifier,
) {
    // 5 等分槽位：[稿库=0, 分类=1, 录入=2, 账本=3, 我的=4]
    val slot = if (selected < 2) selected else selected + 1
    val animSlot by rememberAppFloatAsState(slot.toFloat(), GlideSpring)
    val density = LocalDensity.current

    BarShell(modifier) {
        BoxWithConstraints(Modifier.fillMaxWidth().fillMaxHeight()) {
            val slotW = maxWidth / 5f
            val pillW = (slotW - 10.dp).coerceAtLeast(48.dp)
            val pillPad = (slotW - pillW) / 2f
            val xPx = with(density) { (animSlot * slotW.value + pillPad.value).dp.toPx() }.roundToInt()

            // FlClash / M3 风格弹性滑动药丸指示器（无视系统动画缩放）
            Box(
                Modifier
                    .offset { IntOffset(xPx, 0) }
                    .align(Alignment.CenterStart)
                    .width(pillW)
                    .height(48.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(CHigh),
            )

            Row(
                Modifier.fillMaxWidth().fillMaxHeight(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NavItem(NavDests[0], selected == 0) { onSelect(0) }
                NavItem(NavDests[1], selected == 1) { onSelect(1) }
                CaptureItem(menuOpen = menuOpen, onClick = onCapture)
                NavItem(NavDests[2], selected == 2) { onSelect(2) }
                NavItem(NavDests[3], selected == 3) { onSelect(3) }
            }
        }
    }
}

@Composable
private fun RowScope.NavItem(dest: NavDest, selected: Boolean, onClick: () -> Unit) {
    val tint by rememberAppColorAsState(if (selected) Paper else Muted, 180)
    val iconScale by rememberAppFloatAsState(if (selected) 1.06f else 1f)
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier
            .weight(1f)
            .height(BarHeight)
            .pressBounce(interaction, pressedScale = 0.90f)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.padding(top = 3.dp, bottom = 1.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.graphicsLayer { scaleX = iconScale; scaleY = iconScale }) {
                GIcon(dest.icon, tint, size = 20.dp)
            }
            Spacer(Modifier.height(1.dp))
            Text(
                dest.label,
                fontSize = 10.sp,
                lineHeight = 12.sp,
                color = tint,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            )
        }
    }
}

/** 中间那颗：实心主色、48×40、圆角 14。默认 Sparkle 创作星芒，展开菜单时切换为关闭 ×。 */
@Composable
private fun RowScope.CaptureItem(menuOpen: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val rot by rememberAppFloatAsState(if (menuOpen) 90f else 0f)
    Box(Modifier.weight(1f).height(BarHeight), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(width = 48.dp, height = 40.dp)
                .pressBounce(interaction, pressedScale = 0.91f, hapticOnPress = true)
                .clip(RoundedCornerShape(14.dp))
                .background(Accent)
                .clickable(interactionSource = interaction, indication = null, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.graphicsLayer { rotationZ = rot }) {
                if (menuOpen) {
                    GIcon(GI.Close, OnAccent, size = 19.dp, strokeWidth = 2.2f)
                } else {
                    GIcon(GI.Sparkle, OnAccent, size = 21.dp, strokeWidth = 1.6f, filled = true)
                }
            }
        }
    }
}

/**
 * 底栏中央按钮展开的快捷双动作浮层：「新稿入库」与「生成当前海报」。
 * 全程由 [FixedMotionScale] 驱动，不依赖系统动画缩放开关。
 */
@Composable
fun CenterActionMenuOverlay(
    visible: Boolean,
    posterCount: Int,
    onDismiss: () -> Unit,
    onNewArtwork: () -> Unit,
    onGeneratePoster: () -> Unit,
) {
    if (visible) {
        BackHandler(onBack = onDismiss)
    }

    val progress = remember { FloatAnimatable(0f) }
    LaunchedEffect(visible) {
        withContext(FixedMotionScale) {
            if (visible) {
                progress.animateTo(1f, spring(dampingRatio = 0.80f, stiffness = 460f))
            } else {
                progress.animateTo(0f, tween(160, easing = FastOutSlowInEasing))
            }
        }
    }

    val p = progress.value.coerceIn(0f, 1f)
    if (!visible && p <= 0.005f) return

    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF141210).copy(alpha = 0.42f * p))
            .pointerInput(visible) {
                if (visible) detectTapGestures { onDismiss() }
            },
    ) {
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(start = 20.dp, end = 20.dp, bottom = 86.dp + navBottom)
                .graphicsLayer {
                    alpha = p
                    val sc = 0.88f + 0.12f * p
                    scaleX = sc
                    scaleY = sc
                    translationY = (1f - p) * 26.dp.toPx()
                },
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CenterMenuActionCard(
                icon = GI.Plus,
                title = "新稿入库",
                sub = "从相册选图建档",
                enabled = visible,
                onClick = onNewArtwork,
                modifier = Modifier.weight(1f),
            )
            CenterMenuActionCard(
                icon = GI.Image,
                title = "生成当前海报",
                sub = if (posterCount > 0) "当前筛选 $posterCount 件" else "当前无筛选稿件",
                enabled = visible && posterCount > 0,
                onClick = onGeneratePoster,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun CenterMenuActionCard(
    icon: GI,
    title: String,
    sub: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier = modifier
            .pressBounce(interaction, pressedScale = 0.95f)
            .clip(shape)
            .background(CardBg)
            .border(1.dp, if (enabled) AccentC2 else Outline, shape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(if (enabled) AccentC else CHigh),
            contentAlignment = Alignment.Center,
        ) {
            GIcon(icon, if (enabled) Accent else Muted, size = 18.dp, strokeWidth = 2.0f)
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = T.label,
                color = if (enabled) Paper else Muted,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = sub,
                style = T.micro,
                color = Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * 多选动作条（排法 A）：和导航栏同一块底板，保持 4 格宽裕布局：
 * `赋值` ｜ `合并` ｜ `更多`（生成海报 / 导出到相册 / 建立关联）｜ `删除`
 */
@Composable
fun GaoActionBar(
    count: Int,
    onAssign: () -> Unit,
    onMerge: () -> Unit,
    onExport: (() -> Unit)?,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    onLink: (() -> Unit)? = null,
    onPoster: (() -> Unit)? = null,
) {
    var moreOpen by remember { mutableStateOf(false) }
    val hasMore = onPoster != null || onExport != null || onLink != null

    BarShell(modifier) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BarAction("赋值", count >= 1, primary = true, Modifier.weight(1f), onAssign)
            Spacer(Modifier.width(4.dp))
            BarAction("合并", count >= 2, primary = false, Modifier.weight(1f), onMerge)
            if (hasMore) {
                Spacer(Modifier.width(4.dp))
                Box(Modifier.weight(1f)) {
                    BarAction("更多", count >= 1, primary = false, Modifier.fillMaxWidth(), onClick = {
                        moreOpen = true
                    })
                    DropdownMenu(
                        expanded = moreOpen,
                        onDismissRequest = { moreOpen = false },
                        containerColor = CardBg,
                    ) {
                        if (onPoster != null) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        "生成海报",
                                        style = T.bodySm,
                                        color = Paper,
                                        fontWeight = FontWeight.Medium,
                                    )
                                },
                                onClick = {
                                    moreOpen = false
                                    onPoster()
                                },
                            )
                        }
                        if (onExport != null) {
                            DropdownMenuItem(
                                text = {
                                    Text("导出到相册", style = T.bodySm, color = Paper)
                                },
                                onClick = {
                                    moreOpen = false
                                    onExport()
                                },
                            )
                        }
                        if (onLink != null) {
                            val canLink = count == 2
                            DropdownMenuItem(
                                enabled = canLink,
                                text = {
                                    Text(
                                        if (canLink) "建立关联" else "建立关联（需选 2 件）",
                                        style = T.bodySm,
                                        color = if (canLink) Paper else Muted,
                                    )
                                },
                                onClick = {
                                    moreOpen = false
                                    onLink()
                                },
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.width(4.dp))
            BarAction("删除", count >= 1, primary = false, Modifier.weight(1f), onDelete, danger = true)
        }
    }
}

@Composable
private fun BarAction(
    text: String,
    enabled: Boolean,
    primary: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    danger: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .height(44.dp)
            .then(if (enabled) Modifier.pressBounce(interaction, pressedScale = 0.92f) else Modifier)
            .clip(RoundedCornerShape(14.dp))
            .background(if (primary && enabled) Accent else Color.Transparent)
            .then(
                if (enabled) Modifier.clickable(interactionSource = interaction, indication = null, onClick = onClick)
                else Modifier
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = T.bodySm,
            color = when {
                !enabled -> Muted.copy(alpha = 0.5f)
                primary -> OnAccent
                danger -> Warn
                else -> OnMid
            },
            fontWeight = if (primary && enabled) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}
