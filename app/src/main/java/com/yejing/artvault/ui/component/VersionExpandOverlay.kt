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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.yejing.artvault.Accent
import com.yejing.artvault.Art
import com.yejing.artvault.CheckerBoard
import com.yejing.artvault.FixedMotionScale
import com.yejing.artvault.Library
import com.yejing.artvault.OnAccent
import com.yejing.artvault.Space
import com.yejing.artvault.T
import kotlinx.coroutines.withContext

/**
 * 全屏灰底多版本展开浮层：点击卡片底部胶片条原地弹出，铺开该槽全部版本的缩略图。
 *
 * 动效由 [FixedMotionScale] 驱动，完全独立于系统「动画程序时长缩放」开关；
 * 仅在 [art] 非空时动态注册 [BackHandler]，确保打开态返回键优先级最高、收起时立刻交回控制权。
 */
@Composable
fun VersionExpandOverlay(
    art: Art?,
    lib: Library?,
    onDismiss: () -> Unit,
    onOpenVersion: (Art, String) -> Unit,
    onOpenDetail: (Art) -> Unit,
) {
    // 打开态动态注册 BackHandler（不常驻）
    if (art != null) {
        BackHandler(onBack = onDismiss)
    }

    var cachedArt by remember { mutableStateOf<Art?>(null) }
    var cachedLib by remember { mutableStateOf<Library?>(null) }
    if (art != null && lib != null) {
        cachedArt = art
        cachedLib = lib
    }

    val progress = remember { FloatAnimatable(0f) }
    val visible = art != null && lib != null
    LaunchedEffect(visible) {
        withContext(FixedMotionScale) {
            if (visible) {
                progress.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(dampingRatio = 0.84f, stiffness = 420f),
                )
            } else {
                progress.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(durationMillis = 190, easing = FastOutSlowInEasing),
                )
                cachedArt = null
            }
        }
    }

    val displayArt = art ?: cachedArt ?: return
    val displayLib = lib ?: cachedLib ?: return
    val p = progress.value.coerceIn(0f, 1f)
    if (!visible && p <= 0.005f) return

    val primaryId = displayArt.primary?.id
    val ordered = remember(displayArt.versions, primaryId) {
        val pri = displayArt.versions.firstOrNull { it.id == primaryId }
        val rest = displayArt.versions.filter { it.id != primaryId }
        if (pri != null) listOf(pri) + rest else displayArt.versions
    }
    val columns = if (ordered.size <= 6) 2 else 3
    val title = displayArt.title.ifBlank { "未命名" }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF161412).copy(alpha = 0.87f * p))
            .pointerInput(visible) {
                if (visible) {
                    detectTapGestures { onDismiss() }
                }
            },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = p
                    val sc = 0.92f + 0.08f * p
                    scaleX = sc
                    scaleY = sc
                    translationY = (1f - p) * 28.dp.toPx()
                }
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // 顶部标题与收起按钮
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = T.title,
                        color = Color(0xFFF6F3EE),
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = "共 ${ordered.size} 个版本 · 点击任意版本查看",
                        style = T.label,
                        color = Color(0xFFC5BCB0),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(Space.m))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.14f))
                        .border(1.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(50))
                        .clickable(enabled = visible, onClick = onDismiss)
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "收起",
                        style = T.label,
                        color = Color.White,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }

            // 全部版本缩略图网格
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                itemsIndexed(ordered, key = { _, ver -> ver.id }) { idx, ver ->
                    val isPri = ver.id == primaryId
                    val verName = ver.label.ifBlank { if (isPri) "主图" else "版本 ${idx + 1}" }
                    val cardShape = RoundedCornerShape(12.dp)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = visible) { onOpenVersion(displayArt, ver.id) },
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(3f / 4f)
                                .clip(cardShape)
                                .background(Color(0xFF26231F))
                                .border(
                                    width = if (isPri) 1.5.dp else 1.dp,
                                    color = if (isPri) Accent else Color.White.copy(alpha = 0.16f),
                                    shape = cardShape,
                                ),
                        ) {
                            if (ver.hasAlpha) CheckerBoard(cell = 10.dp)
                            AsyncImage(
                                model = displayLib.thumb(ver),
                                contentDescription = verName,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize(),
                            )
                            if (isPri) {
                                Text(
                                    text = "主图",
                                    style = T.micro,
                                    color = OnAccent,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(7.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Accent.copy(alpha = 0.92f))
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            } else {
                                Text(
                                    text = "${idx + 1}",
                                    style = T.micro,
                                    color = Color.White,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(7.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color(0x99161412))
                                        .border(0.5.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(6.dp))
                                        .padding(horizontal = 6.dp, vertical = 1.dp),
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = verName,
                            style = T.label,
                            color = Color(0xFFEBE4DA),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 2.dp),
                        )
                    }
                }
            }

            // 底部快捷进详情页按钮
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.14f))
                        .border(1.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(50))
                        .clickable(enabled = visible) { onOpenDetail(displayArt) }
                        .padding(horizontal = 22.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "进入详情页 · 管理版本",
                        style = T.label,
                        color = Color(0xFFF6F3EE),
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}
