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
import com.yejing.artvault.Amber
import com.yejing.artvault.AppDropdownMenu
import com.yejing.artvault.AppDropdownMenuItem
import com.yejing.artvault.CHigh
import com.yejing.artvault.CardBg
import com.yejing.artvault.FixedMotionScale
import com.yejing.artvault.GalleryScope
import com.yejing.artvault.GlideSpring
import com.yejing.artvault.Ink
import com.yejing.artvault.Mint
import com.yejing.artvault.Muted
import com.yejing.artvault.OnAccent
import com.yejing.artvault.OnMid
import com.yejing.artvault.Outline
import com.yejing.artvault.OutlineSoft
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
 * 四个目的地：主界面（跟随展厅/参考/副库/全部切换图标与文字）、分类（世界观/角色/画师/标签/文件夹含副库）、回顾、我的。
 */
val NavDests = listOf(
    NavDest(GI.Star, "展厅"),
    NavDest(GI.Tag, "分类"),
    NavDest(GI.Stats, "回顾"),
    NavDest(GI.Person, "我的"),
)

/** 底栏总高：18 上渐变 + 64 条 + 贴近系统导航栏的自适应下距。动作条必须用同一个数，否则进出多选会跳。 */
private val BarTop = 18.dp
private val BarHeight = 64.dp
private val BarBottom = 2.dp

/** 底栏与系统导航栏之间的额外留白：三键导航栏自身顶部已有留白则紧贴，手势条留 2dp，无导航栏留 10dp。 */
internal fun bottomBarGap(navBottom: androidx.compose.ui.unit.Dp): androidx.compose.ui.unit.Dp = when {
    navBottom >= 32.dp -> 0.dp
    navBottom > 0.dp -> BarBottom
    else -> 10.dp
}

/** 底栏胶囊自身占用的高度（不含系统导航栏 inset），供浮动按钮、撤销条与列表底部留白共享。 */
internal fun bottomBarClearance(navBottom: androidx.compose.ui.unit.Dp): androidx.compose.ui.unit.Dp =
    BarHeight + bottomBarGap(navBottom)

internal val BottomBarControlsHeight = BarHeight + BarBottom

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
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val gap = bottomBarGap(navBottom)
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
            .padding(start = 12.dp, end = 12.dp, top = BarTop, bottom = gap),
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
    galleryScope: GalleryScope = GalleryScope.Showcase,
    modifier: Modifier = Modifier,
) {
    // 5 等分槽位：[主界面=0, 分类=1, 录入=2, 回顾=3, 我的=4]
    val slot = if (selected < 2) selected else selected + 1
    val animSlot by rememberAppFloatAsState(slot.toFloat(), GlideSpring)
    val density = LocalDensity.current
    val homeDest = remember(galleryScope) {
        when (galleryScope) {
            GalleryScope.Showcase -> NavDest(GI.Star, "展厅")
            GalleryScope.Reference -> NavDest(GI.Bookmark, "参考")
            GalleryScope.SubLibrary -> NavDest(GI.Folder, "副库")
            GalleryScope.All -> NavDest(GI.Grid, "图库")
        }
    }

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
                NavItem(homeDest, selected == 0) { onSelect(0) }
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
                MorphNavIcon(icon = dest.icon, tint = tint)
            }
            Spacer(Modifier.height(1.dp))
            MorphNavLabel(
                label = dest.label,
                tint = tint,
                selected = selected,
            )
        }
    }
}

/** 导航文字平滑过渡：与 [MorphNavIcon] 同步由 [FixedMotionScale] 驱动，旧字轻滑淡出、新字淡入 */
@Composable
private fun MorphNavLabel(label: String, tint: Color, selected: Boolean) {
    var shown by remember { mutableStateOf(label) }
    var prev by remember { mutableStateOf<String?>(null) }
    val progress = remember { FloatAnimatable(1f) }
    val density = LocalDensity.current
    val slidePx = with(density) { 5.dp.toPx() }

    LaunchedEffect(label) {
        if (label != shown) {
            prev = shown
            shown = label
            progress.snapTo(0f)
            withContext(FixedMotionScale) {
                progress.animateTo(1f, spring(dampingRatio = 0.78f, stiffness = 420f))
            }
            prev = null
        }
    }

    val p = progress.value.coerceIn(0f, 1f)
    val fw = if (selected) FontWeight.Medium else FontWeight.Normal
    Box(contentAlignment = Alignment.Center) {
        val outgoing = prev
        if (outgoing != null && p < 0.99f) {
            val outAlpha = (1f - p * 1.5f).coerceIn(0f, 1f)
            if (outAlpha > 0.01f) {
                Text(
                    outgoing,
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                    color = tint,
                    fontWeight = fw,
                    maxLines = 1,
                    modifier = Modifier.graphicsLayer {
                        alpha = outAlpha
                        translationY = -slidePx * p
                    },
                )
            }
        }
        val inAlpha = if (outgoing != null) ((p - 0.14f) / 0.86f).coerceIn(0f, 1f) else 1f
        val inOffsetY = if (outgoing != null) slidePx * (1f - p) else 0f
        Text(
            shown,
            fontSize = 10.sp,
            lineHeight = 12.sp,
            color = tint,
            fontWeight = fw,
            maxLines = 1,
            modifier = Modifier.graphicsLayer {
                alpha = inAlpha
                translationY = inOffsetY
            },
        )
    }
}

/** 导航图标平滑过渡：由 [FixedMotionScale] 驱动，无视系统动画缩放设置，旧图标轻缩淡出、新图标弹性放大淡入 */
@Composable
private fun MorphNavIcon(icon: GI, tint: Color) {
    var shown by remember { mutableStateOf(icon) }
    var prev by remember { mutableStateOf<GI?>(null) }
    val progress = remember { FloatAnimatable(1f) }

    LaunchedEffect(icon) {
        if (icon != shown) {
            prev = shown
            shown = icon
            progress.snapTo(0f)
            withContext(FixedMotionScale) {
                progress.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 420f))
            }
            prev = null
        }
    }

    val p = progress.value.coerceIn(0f, 1f)
    Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
        val outgoing = prev
        if (outgoing != null && p < 0.99f) {
            val outAlpha = (1f - p * 1.45f).coerceIn(0f, 1f)
            val outScale = 1f - 0.28f * p
            if (outAlpha > 0.01f) {
                Box(
                    Modifier.graphicsLayer {
                        alpha = outAlpha
                        scaleX = outScale
                        scaleY = outScale
                    },
                ) {
                    GIcon(outgoing, tint, size = 20.dp)
                }
            }
        }
        val inAlpha = if (outgoing != null) ((p - 0.12f) / 0.88f).coerceIn(0f, 1f) else 1f
        val inScale = if (outgoing != null) 0.68f + 0.32f * p else 1f
        Box(
            Modifier.graphicsLayer {
                alpha = inAlpha
                scaleX = inScale
                scaleY = inScale
            },
        ) {
            GIcon(shown, tint, size = 20.dp)
        }
    }
}

/** 中间那颗：实心主色、48×40、圆角 14。默认 +，展开菜单时平滑旋转 45° 成为 ×。 */
@Composable
private fun RowScope.CaptureItem(menuOpen: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val rot by rememberAppFloatAsState(if (menuOpen) 45f else 0f)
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
                GIcon(GI.Plus, OnAccent, size = 21.dp, strokeWidth = 2.2f)
            }
        }
    }
}

/**
 * 底栏中央按钮展开添加来源。
 * 全程由 [FixedMotionScale] 驱动，不依赖系统动画缩放开关。
 */
@Composable
fun CenterActionMenuOverlay(
    visible: Boolean,
    onDismiss: () -> Unit,
    onNewArtwork: () -> Unit,
    onScan: () -> Unit,
    onAppend: () -> Unit,
    posterCount: Int,
    posterSub: String = "当前 $posterCount 件",
    onPoster: () -> Unit,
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
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(start = 20.dp, end = 20.dp, bottom = bottomBarClearance(navBottom) + 10.dp + navBottom)
                .graphicsLayer {
                    alpha = p
                    val sc = 0.88f + 0.12f * p
                    scaleX = sc
                    scaleY = sc
                    translationY = (1f - p) * 26.dp.toPx()
                },
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CenterMenuActionCard(GI.Plus, "新稿入库", "从相册选择", visible, onNewArtwork, Modifier.weight(1f))
                CenterMenuActionCard(GI.Grid, "追加版本", "选择已有稿件", visible, onAppend, Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CenterMenuActionCard(GI.Folder, "扫描文件夹", "批量建库", visible, onScan, Modifier.weight(1f))
                CenterMenuActionCard(GI.Image, "生成海报", posterSub, visible && posterCount > 0, onPoster, Modifier.weight(1f))
            }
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
            .padding(horizontal = 9.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier
                .size(28.dp)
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
 * 多选：批量编辑、合并、导出、更多。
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
    onConvert: (() -> Unit)? = null,
    onConvertToArtwork: (() -> Unit)? = null,
    onStar: (() -> Unit)? = null,
    starLabel: String = "设为星标",
    starActive: Boolean = false,
    onReference: (() -> Unit)? = null,
    referenceLabel: String = "设为常用参考",
    referenceActive: Boolean = false,
) {
    var moreOpen by remember { mutableStateOf(false) }

    BarShell(modifier) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BarAction("批量编辑", count > 0, true, Modifier.weight(1.18f), onAssign)
            Spacer(Modifier.width(4.dp))
            BarAction("合并", count >= 2, false, Modifier.weight(1f), onMerge)
            if (onExport != null) {
                Spacer(Modifier.width(4.dp))
                BarAction("导出", count > 0, false, Modifier.weight(1f), onExport)
            }
            Spacer(Modifier.width(4.dp))
            Box(Modifier.weight(1f)) {
                BarAction("更多", count > 0, false, Modifier.fillMaxWidth(), { moreOpen = true })
                AppDropdownMenu(expanded = moreOpen, onDismissRequest = { moreOpen = false }) {
                    if (onStar != null) AppDropdownMenuItem(
                        leadingIcon = {
                            GIcon(GI.Star, if (starActive) Amber else OnMid, size = 18.dp, filled = starActive)
                        },
                        text = { Text(starLabel, style = T.bodySm, color = Paper) },
                        onClick = { moreOpen = false; onStar() },
                    )
                    if (onReference != null) AppDropdownMenuItem(
                        leadingIcon = {
                            GIcon(GI.Bookmark, if (referenceActive) Mint else OnMid, size = 18.dp, filled = referenceActive)
                        },
                        text = { Text(referenceLabel, style = T.bodySm, color = Paper) },
                        onClick = { moreOpen = false; onReference() },
                    )
                    if (onStar != null || onReference != null) {
                        androidx.compose.material3.HorizontalDivider(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), color = OutlineSoft)
                    }
                    if (onLink != null) AppDropdownMenuItem(
                        enabled = count == 2,
                        text = { Text(if (count == 2) "建立关联" else "建立关联（需选 2 件）", style = T.bodySm, color = if (count == 2) Paper else Muted) },
                        onClick = { moreOpen = false; onLink() },
                    )
                    if (onPoster != null) AppDropdownMenuItem(
                        text = { Text("生成海报", style = T.bodySm, color = Paper) },
                        onClick = { moreOpen = false; onPoster() },
                    )
                    if (onConvert != null) AppDropdownMenuItem(
                        text = { Text("转为非稿件", style = T.bodySm, color = Paper) },
                        onClick = { moreOpen = false; onConvert() },
                    )
                    if (onConvertToArtwork != null) AppDropdownMenuItem(
                        text = { Text("转为稿件", style = T.bodySm, color = Paper) },
                        onClick = { moreOpen = false; onConvertToArtwork() },
                    )
                    androidx.compose.material3.HorizontalDivider(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), color = OutlineSoft)
                    AppDropdownMenuItem(
                        text = { Text("移入回收站", style = T.bodySm, color = Warn) },
                        onClick = { moreOpen = false; onDelete() },
                    )
                }
            }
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
