package com.yejing.artvault

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.yejing.artvault.ui.component.ChipPill
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.GIcon
import com.yejing.artvault.ui.component.PrimaryButton
import com.yejing.artvault.ui.component.RoundIconButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class MediaItem(
    val uri: Uri,
    val name: String,
    val bucket: String,
    /** 与系统原生图库一致的展示与排序时间戳（毫秒）：DATE_TAKEN 优先，回落 DATE_MODIFIED，兜底 DATE_ADDED */
    val dateMs: Long,
    val w: Int,
    val h: Int,
    val size: Long,
    val mime: String,
    val takenMs: Long = 0,
    val id: Long = 0,
)

internal data class MediaBucket(
    val name: String,
    val count: Int,
    val coverUri: Uri,
)

/**
 * 与 Android 原生图库 / PhotoPicker 对齐的有效时间戳（毫秒）：
 * - 有 EXIF 拍摄时间（`DATE_TAKEN > 0`）优先用拍摄时间（兼容个别三方工具误写入秒级时间戳 `< 1e11`）；
 * - 大量约稿 PNG / 微信 QQ 保存图没有 `DATE_TAKEN`，回落文件真实保存修改时间 `DATE_MODIFIED * 1000`；
 * - 只有两者都缺失时才兜底 `DATE_ADDED * 1000`（避免整目录拷贝或媒体库重扫导致旧图按入库秒数乱跳）。
 */
internal fun effectiveMediaTimeMs(takenMs: Long, modifiedSec: Long, addedSec: Long): Long {
    val normTaken = when {
        takenMs >= 100_000_000_000L -> takenMs
        takenMs > 0L -> takenMs * 1000L
        else -> 0L
    }
    return when {
        normTaken > 0L -> normTaken
        modifiedSec > 0L -> modifiedSec * 1000L
        addedSec > 0L -> addedSec * 1000L
        else -> 0L
    }
}

/** 原生图库顺序：有效时间倒序，同秒连存按 MediaStore `_ID` 倒序稳定打平 */
internal fun sortMediaItems(items: List<MediaItem>): List<MediaItem> =
    items.sortedWith(compareByDescending<MediaItem> { it.dateMs }.thenByDescending { it.id })

/**
 * 相册文件夹按首字母升序分组（英文 A–Z 与中文拼音首字母 A–Z 混排，`#` 置末，同字母内按中文 Collator 升序）。
 * 输入 `items` 已按原生图库倒序排好，因此每个文件夹首次命中的图片即为最新封面图。
 */
internal fun groupMediaBucketsAlphabetically(items: List<MediaItem>): List<Pair<String, List<MediaBucket>>> {
    if (items.isEmpty()) return emptyList()
    val counts = LinkedHashMap<String, Int>()
    val covers = HashMap<String, Uri>()
    for (m in items) {
        counts[m.bucket] = (counts[m.bucket] ?: 0) + 1
        if (m.bucket !in covers) covers[m.bucket] = m.uri
    }
    val buckets = counts.entries.map { (name, count) ->
        MediaBucket(name = name, count = count, coverUri = covers.getValue(name))
    }
    return groupByInitial(buckets) { it.name }
}

/**
 * 直接读系统媒体库。自己查 MediaStore 做按字母排序的相册筛选、原生图库时间序与多选编号。
 */
suspend fun queryMedia(
    ctx: Context,
    /** 库内自产目录不展示（绝对路径，不带尾斜杠） */
    exclude: List<String> = emptyList(),
): List<MediaItem> = withContext(Dispatchers.IO) {
    val proj = arrayOf(
        MediaStore.Images.Media._ID,
        MediaStore.Images.Media.DISPLAY_NAME,
        MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
        MediaStore.Images.Media.DATE_ADDED,
        MediaStore.Images.Media.DATE_MODIFIED,
        MediaStore.Images.Media.DATE_TAKEN,
        MediaStore.Images.Media.WIDTH,
        MediaStore.Images.Media.HEIGHT,
        MediaStore.Images.Media.SIZE,
        MediaStore.Images.Media.MIME_TYPE,
        MediaStore.Images.Media.DATA,
    )
    val out = ArrayList<MediaItem>(2048)
    runCatching {
        ctx.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            proj,
            null,
            null,
            "${MediaStore.Images.Media.DATE_MODIFIED} DESC, ${MediaStore.Images.Media._ID} DESC",
        )?.use { c ->
            val iId = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val iName = c.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
            val iBucket = c.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
            val iAdded = c.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
            val iMod = c.getColumnIndex(MediaStore.Images.Media.DATE_MODIFIED)
            val iTaken = c.getColumnIndex(MediaStore.Images.Media.DATE_TAKEN)
            val iW = c.getColumnIndexOrThrow(MediaStore.Images.Media.WIDTH)
            val iH = c.getColumnIndexOrThrow(MediaStore.Images.Media.HEIGHT)
            val iSize = c.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
            val iMime = c.getColumnIndexOrThrow(MediaStore.Images.Media.MIME_TYPE)
            val iData = c.getColumnIndex(MediaStore.Images.Media.DATA)
            while (c.moveToNext()) {
                if (exclude.isNotEmpty() && iData >= 0) {
                    val path = c.getString(iData)
                    if (path != null && exclude.any { path.startsWith("$it/") }) continue
                }
                val id = c.getLong(iId)
                val addedSec = c.getLong(iAdded)
                val modSec = if (iMod >= 0) c.getLong(iMod) else 0L
                val takenMs = if (iTaken >= 0) c.getLong(iTaken) else 0L
                val bucketName = c.getString(iBucket)?.trim().takeUnless { it.isNullOrEmpty() } ?: "其他"
                out += MediaItem(
                    uri = Uri.withAppendedPath(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id.toString()),
                    name = c.getString(iName) ?: "image",
                    bucket = bucketName,
                    dateMs = effectiveMediaTimeMs(takenMs, modSec, addedSec),
                    w = c.getInt(iW),
                    h = c.getInt(iH),
                    size = c.getLong(iSize),
                    mime = c.getString(iMime) ?: "image/*",
                    takenMs = takenMs,
                    id = id,
                )
            }
        }
    }
    sortMediaItems(out)
}

/**
 * 把系统选择器返回的 Uri 变成 [MediaItem]。
 * 注意：ACTION_GET_CONTENT 的授权只在本次会话内有效，选完立刻进建档落盘。
 */
private fun toMediaItem(ctx: Context, uri: Uri): MediaItem? = runCatching {
    val proj = arrayOf(
        MediaStore.Images.Media.DISPLAY_NAME,
        MediaStore.Images.Media.SIZE,
        MediaStore.Images.Media.WIDTH,
        MediaStore.Images.Media.HEIGHT,
        MediaStore.Images.Media.MIME_TYPE,
        MediaStore.Images.Media.DATE_ADDED,
        MediaStore.Images.Media.DATE_MODIFIED,
        MediaStore.Images.Media.DATE_TAKEN,
    )
    ctx.contentResolver.query(uri, proj, null, null, null)?.use { c ->
        if (!c.moveToFirst()) null
        else {
            val addedSec = c.getLong(5)
            val modSec = c.getLong(6)
            val takenMs = c.getLong(7)
            MediaItem(
                uri = uri,
                name = c.getString(0) ?: "image",
                bucket = "系统选择",
                dateMs = effectiveMediaTimeMs(takenMs, modSec, addedSec),
                w = c.getInt(2),
                h = c.getInt(3),
                size = c.getLong(1),
                mime = c.getString(4) ?: "image/*",
                takenMs = takenMs,
            )
        }
    }
}.getOrNull()

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaPickerScreen(
    onClose: () -> Unit,
    onDone: (List<MediaItem>) -> Unit,
    /** 库内自产目录，不展示 */
    excludeDirs: List<File> = emptyList(),
    /** 本地文件夹批量扫描入口（仅新建普通稿件模式传入，追加版本/建制品不传） */
    onOpenFolderScan: (() -> Unit)? = null,
    /** 从建档页退回时保留上一次已选图片 URI 顺序 */
    initialPicked: List<String> = emptyList(),
) {
    val ctx = LocalContext.current
    var all by remember { mutableStateOf<List<MediaItem>?>(null) }
    var bucket by remember { mutableStateOf<String?>(null) }
    var showFolderSheet by remember { mutableStateOf(false) }
    var picked by remember(initialPicked) { mutableStateOf(initialPicked) }
    var previewItem by remember { mutableStateOf<MediaItem?>(null) }
    var permTick by remember { mutableIntStateOf(0) }

    val needMediaPerm = remember(permTick) {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            androidx.core.content.ContextCompat.checkSelfPermission(
                ctx,
                android.Manifest.permission.READ_MEDIA_IMAGES,
            ) != android.content.pm.PackageManager.PERMISSION_GRANTED
    }
    val mediaPermLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { permTick++ }

    val sysPick = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetMultipleContents(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            val items = uris.mapNotNull { toMediaItem(ctx, it) }
            if (items.isNotEmpty()) onDone(items)
        }
    }

    LaunchedEffect(excludeDirs, permTick) {
        all = queryMedia(ctx, excludeDirs.map { it.absolutePath })
    }

    val list = all
    val itemByKey = remember(list) { list.orEmpty().associateBy { it.uri.toString() } }
    val groupedBuckets = remember(list) { groupMediaBucketsAlphabetically(list.orEmpty()) }
    val totalBucketCount = remember(groupedBuckets) { groupedBuckets.sumOf { it.second.size } }
    val shown = remember(list, bucket) {
        if (bucket == null) list.orEmpty() else list.orEmpty().filter { it.bucket == bucket }
    }
    val orderMap = remember(picked) {
        picked.withIndex().associate { (i, key) -> key to (i + 1) }
    }
    val gridState = rememberLazyGridState()
    LaunchedEffect(bucket) {
        gridState.scrollToItem(0)
    }

    BackHandler { onClose() }
    if (previewItem != null) {
        BackHandler { previewItem = null }
    }

    Column(Modifier.fillMaxSize().background(Ink)) {
        // 顶栏：只放标题与外跳入口，避免选图后胶囊变多把标题挤折行
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundIconButton(GI.Close, onClick = onClose, background = Color.Transparent)
            Spacer(Modifier.width(Space.xxs))
            Column(Modifier.weight(1f)) {
                Text("选择图片", style = T.titleSm, color = Paper, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    when {
                        list == null -> "正在读取媒体库…"
                        list.isEmpty() -> "读不到图片，请检查读图或所有文件访问权限"
                        else -> "长按缩略图可预览大图"
                    },
                    style = T.micro,
                    color = if (list?.isEmpty() == true) Warn else Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (list?.isEmpty() == true && needMediaPerm) {
                ChipPill("授权读图", selected = true) {
                    mediaPermLauncher.launch(android.Manifest.permission.READ_MEDIA_IMAGES)
                }
                Spacer(Modifier.width(Space.xs))
            }
            if (onOpenFolderScan != null) {
                ChipPill("扫文件夹", onClick = onOpenFolderScan)
                Spacer(Modifier.width(Space.xs))
            }
            ChipPill("系统图库") { sysPick.launch("image/*") }
        }

        // 二级条：左侧按字母排序的相册选择器，右侧已选计数与清空
        if (!list.isNullOrEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier
                        .weight(1f, fill = false)
                        .clip(RoundedCornerShape(50))
                        .background(CardBg)
                        .border(1.dp, Outline, RoundedCornerShape(50))
                        .clickable(enabled = totalBucketCount > 0) { showFolderSheet = true }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        bucket ?: "全部图片",
                        style = T.label,
                        color = Paper,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 190.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "${shown.size}",
                        style = T.num,
                        color = Muted,
                    )
                    Spacer(Modifier.width(Space.xs))
                    Text("▾", style = T.label, color = Muted)
                }
                Spacer(Modifier.weight(1f))
                if (picked.isNotEmpty()) {
                    Text(
                        "已选 ${picked.size} 张",
                        style = T.micro,
                        color = Accent,
                        fontWeight = FontWeight.Medium,
                    )
                    Spacer(Modifier.width(Space.xs))
                    Text(
                        "清空",
                        style = T.micro,
                        color = Muted,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(CardBg)
                            .border(0.8.dp, Outline, RoundedCornerShape(50))
                            .clickable { picked = emptyList() }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (list == null) {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center).size(28.dp),
                    color = Accent,
                    strokeWidth = 2.dp,
                )
            } else if (shown.isEmpty()) {
                Text(
                    if (list.isEmpty()) "媒体库暂无可用图片" else "这个文件夹里没有图片",
                    style = T.bodySm,
                    color = Muted,
                    modifier = Modifier.align(Alignment.Center),
                )
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(4),
                    state = gridState,
                    contentPadding = PaddingValues(
                        start = 8.dp,
                        end = 8.dp,
                        top = 2.dp,
                        bottom = if (picked.isNotEmpty()) 88.dp else 16.dp,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(Space.xxs),
                    verticalArrangement = Arrangement.spacedBy(Space.xxs),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(shown, key = { it.uri.toString() }) { m ->
                        val key = m.uri.toString()
                        val order = orderMap[key]
                        val on = order != null
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(CardBg)
                                .then(
                                    if (on) Modifier.border(2.dp, Accent, RoundedCornerShape(10.dp))
                                    else Modifier
                                )
                                .combinedClickable(
                                    onClick = {
                                        picked = if (on) picked - key else picked + key
                                    },
                                    onLongClick = { previewItem = m },
                                ),
                        ) {
                            AsyncImage(
                                model = ImageRequest.Builder(ctx).data(m.uri).size(320).build(),
                                contentDescription = m.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                            if (on) {
                                Box(
                                    Modifier
                                        .fillMaxSize()
                                        .background( Ink.copy(alpha = 0.18f) )
                                )
                                Box(
                                    Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(4.dp)
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(Accent),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        "$order",
                                        fontSize = 10.sp,
                                        color = OnAccent,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            } else {
                                Box(
                                    Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(4.dp)
                                        .size(18.dp)
                                        .clip(CircleShape)
                                        .background(Ink.copy(alpha = 0.42f))
                                        .border(1.dp, Color.White.copy(alpha = 0.72f), CircleShape),
                                )
                            }
                        }
                    }
                }
            }

            if (picked.isNotEmpty()) {
                val ordered = remember(picked, itemByKey) {
                    picked.mapNotNull { itemByKey[it] }
                }
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Ink.copy(alpha = 0.94f), Ink)))
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    PrimaryButton(
                        text = "下一步 · 建档 ${ordered.size} 张",
                        enabled = ordered.isNotEmpty(),
                        onClick = { onDone(ordered) },
                    )
                }
            }
        }
    }

    if (showFolderSheet && !list.isNullOrEmpty()) {
        MediaFolderPickerDialog(
            allCount = list.size,
            allCoverUri = list.first().uri,
            groupedBuckets = groupedBuckets,
            currentBucket = bucket,
            onDismiss = { showFolderSheet = false },
            onSelect = { next ->
                bucket = next
                showFolderSheet = false
            },
        )
    }

    previewItem?.let { item ->
        val key = item.uri.toString()
        val order = orderMap[key]
        val on = order != null
        AlertDialog(
            onDismissRequest = { previewItem = null },
            containerColor = CardBg,
            shape = RoundedCornerShape(24.dp),
            title = {
                Column {
                    Text(
                        item.name,
                        style = T.label,
                        color = Paper,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val sizeKb = (item.size / 1024L).coerceAtLeast(1L)
                    val sizeStr = if (sizeKb >= 1024L) "%.1f MB".format(sizeKb / 1024f) else "$sizeKb KB"
                    val dimStr = if (item.w > 0 && item.h > 0) "${item.w}×${item.h} · " else ""
                    Text(
                        "$dimStr$sizeStr · ${item.bucket}",
                        style = T.micro,
                        color = Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
            text = {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 200.dp, max = 380.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Ink),
                    contentAlignment = Alignment.Center,
                ) {
                    AsyncImage(
                        model = ImageRequest.Builder(ctx).data(item.uri).size(1400).build(),
                        contentDescription = item.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        picked = if (on) picked - key else picked + key
                        previewItem = null
                    },
                ) {
                    Text(
                        if (on) "取消选中（#$order）" else "选中这张",
                        style = T.label,
                        color = Accent,
                        fontWeight = FontWeight.Medium,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { previewItem = null }) {
                    Text("关闭", style = T.label, color = Muted)
                }
            },
        )
    }
}

/**
 * 相册文件夹二级选择弹窗（供选图建档与选头像共用）：
 * 按首字母 A–Z 分组升序排列，带封面缩略图与快速搜索。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MediaFolderPickerDialog(
    allCount: Int,
    allCoverUri: Uri?,
    groupedBuckets: List<Pair<String, List<MediaBucket>>>,
    currentBucket: String?,
    onDismiss: () -> Unit,
    onSelect: (String?) -> Unit,
) {
    val ctx = LocalContext.current
    var query by remember { mutableStateOf("") }
    val q = query.trim()
    val totalFolders = remember(groupedBuckets) { groupedBuckets.sumOf { it.second.size } }
    val filteredGroups = remember(groupedBuckets, q) {
        if (q.isEmpty()) {
            groupedBuckets
        } else {
            groupedBuckets.mapNotNull { (letter, list) ->
                val hits = list.filter { it.name.contains(q, ignoreCase = true) }
                if (hits.isEmpty()) null else letter to hits
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        shape = RoundedCornerShape(24.dp),
        title = {
            Text("选择文件夹", style = T.titleSm, color = Paper)
        },
        text = {
            Column(Modifier.fillMaxWidth()) {
                if (totalFolders > 5) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(CHigh)
                            .border(1.dp, Outline, RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (query.isEmpty()) {
                                Text(
                                    "搜索相册文件夹（共 $totalFolders 个）",
                                    style = T.bodySm,
                                    color = Muted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            BasicTextField(
                                value = query,
                                onValueChange = { query = it },
                                singleLine = true,
                                textStyle = T.bodySm.copy(color = Paper),
                                cursorBrush = SolidColor(Accent),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (query.isNotEmpty()) {
                            Spacer(Modifier.width(Space.xs))
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(50))
                                    .clickable { query = "" }
                                    .padding(4.dp),
                            ) {
                                GIcon(GI.Close, Muted, size = 14.dp, strokeWidth = 2f)
                            }
                        }
                    }
                    Spacer(Modifier.height(Space.s))
                }

                LazyColumn(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(Space.xs),
                ) {
                    if (q.isEmpty()) {
                        item(key = "__all_folders__") {
                            val selected = currentBucket == null
                            FolderOptionRow(
                                name = "全部图片",
                                count = allCount,
                                coverUri = allCoverUri,
                                selected = selected,
                                ctx = ctx,
                                onClick = { onSelect(null) },
                            )
                        }
                    }
                    if (filteredGroups.isEmpty()) {
                        item(key = "__empty_folder_search__") {
                            Text(
                                "没有匹配的文件夹",
                                style = T.micro,
                                color = Muted,
                                modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                            )
                        }
                    } else {
                        filteredGroups.forEach { (letter, buckets) ->
                            stickyHeader(key = "bucket_hdr_$letter") {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .background(CardBg)
                                        .padding(top = 4.dp, bottom = 2.dp, start = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        letter,
                                        style = T.micro,
                                        color = Accent,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Spacer(Modifier.width(Space.xs))
                                    Text(
                                        "${buckets.size}",
                                        style = T.num,
                                        color = Muted,
                                    )
                                }
                            }
                            items(buckets, key = { it.name }) { b ->
                                FolderOptionRow(
                                    name = b.name,
                                    count = b.count,
                                    coverUri = b.coverUri,
                                    selected = currentBucket == b.name,
                                    ctx = ctx,
                                    onClick = { onSelect(b.name) },
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭", style = T.label, color = Muted)
            }
        },
    )
}

@Composable
private fun FolderOptionRow(
    name: String,
    count: Int,
    coverUri: Uri?,
    selected: Boolean,
    ctx: Context,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) AccentC else CHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Ink),
        ) {
            if (coverUri != null) {
                AsyncImage(
                    model = ImageRequest.Builder(ctx).data(coverUri).size(160).build(),
                    contentDescription = name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Text(
            name,
            style = T.bodySm,
            color = if (selected) Accent else Paper,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(Space.s))
        Text(
            "$count",
            style = T.num,
            color = if (selected) Accent else Muted,
        )
        if (selected) {
            Spacer(Modifier.width(Space.xs))
            GIcon(GI.Check, Accent, size = 14.dp, strokeWidth = 2f)
        }
    }
}
