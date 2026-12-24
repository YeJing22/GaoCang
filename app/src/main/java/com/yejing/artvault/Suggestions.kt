package com.yejing.artvault

import android.icu.text.AlphabeticIndex
import android.icu.util.ULocale
import android.view.ViewGroup
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.GIcon
import kotlinx.coroutines.withContext
import java.text.Collator
import java.util.Locale

/* ────────────────────────────────────────────────────────────────
 * 表单里的「已有值」候选。
 *
 * 目的只有一个：**别让同一个画师 / 同一个标签被写成两种字**。
 * 手打「忍 」和「忍」、手打「半身」和「半身像」都会让统计和筛选裂成两半，
 * 而这类错数据事后极难发现，所以一律优先引导从已存在的值里挑。
 * ──────────────────────────────────────────────────────────────── */

// tagList / toggleTag 已迁入 :core/Library.kt 共享

/** 角色分组的小标题（世界观名）：比 Label 轻，不抢视觉 */
@Composable
internal fun GroupHint(text: String) {
    Spacer(Modifier.height(7.dp))
    Text(text, style = T.micro, color = Muted, modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(5.dp))
}

private val alphaIndex by lazy {
    runCatching {
        AlphabeticIndex<Unit>(ULocale.SIMPLIFIED_CHINESE).buildImmutableIndex()
    }.getOrNull()
}

private val pinyinAnchors = listOf(
    '阿' to "A", '八' to "B", '擦' to "C", '搭' to "D", '蛾' to "E",
    '发' to "F", '噶' to "G", '哈' to "H", '击' to "J", '喀' to "K",
    '垃' to "L", '妈' to "M", '拿' to "N", '哦' to "O", '啪' to "P",
    '期' to "Q", '然' to "R", '撒' to "S", '塌' to "T", '挖' to "W",
    '昔' to "X", '压' to "Y", '匝' to "Z",
)

private fun pinyinInitialFallback(ch: Char): String {
    if (ch.code !in 0x4E00..0x9FFF) return "#"
    val collator = Collator.getInstance(Locale.CHINA)
    val s = ch.toString()
    if (collator.compare(s, "阿") < 0) return "#"
    for (i in pinyinAnchors.indices.reversed()) {
        if (collator.compare(s, pinyinAnchors[i].first.toString()) >= 0) {
            return pinyinAnchors[i].second
        }
    }
    return "#"
}

/** 取名称的首字母分组键：英文 A–Z、中文按拼音首字母 A–Z，其余归 `#` */
internal fun initialLetterOf(name: String): String {
    val t = name.trim()
    if (t.isEmpty()) return "#"
    val c = t[0]
    if (c in 'a'..'z' || c in 'A'..'Z') return c.uppercaseChar().toString()
    val label = runCatching {
        alphaIndex?.let { idx -> idx.getBucket(idx.getBucketIndex(t))?.label }
    }.getOrNull()
    if (label != null && label.length == 1 && label[0] in 'A'..'Z') return label
    return pinyinInitialFallback(c)
}

/** 按首字母（A–Z 在前，`#` 在末）分组，组内按中英文拼音 / 字母升序排列 */
internal fun <T> groupByInitial(items: List<T>, nameOf: (T) -> String): List<Pair<String, List<T>>> {
    if (items.isEmpty()) return emptyList()
    val collator = Collator.getInstance(Locale.CHINA)
    val sorted = items.sortedWith { a, b -> collator.compare(nameOf(a), nameOf(b)) }
    val buckets = linkedMapOf<String, MutableList<T>>()
    for (item in sorted) {
        val key = initialLetterOf(nameOf(item))
        buckets.getOrPut(key) { ArrayList() }.add(item)
    }
    return buckets.entries
        .sortedWith(compareBy<Map.Entry<String, MutableList<T>>> { it.key == "#" }.thenBy { it.key })
        .map { it.key to it.value }
}

/**
 * 全屏自底向上滑入/下滑退场宿主（全程在 [FixedMotionScale] 下驱动）：
 * - 退场时先等待两帧，让下层列表完成筛选与回顶重绘后再下滑揭示，杜绝旧画面闪现；
 * - 未挂载时不组合内容，零常驻开销。
 */
@Composable
internal fun FullScreenSlideDialog(
    visible: Boolean,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    var mounted by remember { mutableStateOf(visible) }
    val anim = remember { Animatable(0f) }

    if (visible && !mounted) mounted = true

    LaunchedEffect(visible) {
        if (visible) {
            mounted = true
            withContext(FixedMotionScale) {
                anim.animateTo(1f, tween(240, easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)))
            }
        } else if (mounted) {
            withFrameNanos {}
            withFrameNanos {}
            withContext(FixedMotionScale) {
                anim.animateTo(0f, tween(190, easing = FastOutSlowInEasing))
            }
            mounted = false
        }
    }

    if (!mounted) return

    val p = anim.value
    val isDark = ThemeState.palette.isDark
    Dialog(
        onDismissRequest = { if (visible) onDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val view = LocalView.current
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let { w ->
                w.setDimAmount(0f)
                w.setBackgroundDrawableResource(android.R.color.transparent)
                w.setWindowAnimations(0)
                w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                WindowCompat.setDecorFitsSystemWindows(w, false)
                val ctrl = WindowCompat.getInsetsController(w, view)
                ctrl.isAppearanceLightStatusBars = !isDark
                ctrl.isAppearanceLightNavigationBars = !isDark
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = (0.28f * p).coerceIn(0f, 0.28f))),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationY = (1f - p) * size.height
                    }
                    .background(Ink)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding(),
            ) {
                content()
            }
        }
    }
}

@Composable
internal fun FullScreenSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(CardBg)
            .border(1.dp, Outline, RoundedCornerShape(12.dp))
            .padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GIcon(GI.Search, Muted, size = 16.dp, strokeWidth = 1.8f)
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) {
                Text(
                    placeholder,
                    style = T.body,
                    color = Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = T.body.copy(color = Paper),
                cursorBrush = SolidColor(Accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (query.isNotEmpty()) {
            Spacer(Modifier.width(Space.xs))
            Box(
                Modifier
                    .clip(CircleShape)
                    .clickable { onQueryChange("") }
                    .padding(5.dp),
            ) {
                GIcon(GI.Close, Muted, size = 14.dp, strokeWidth = 2f)
            }
        }
    }
}
