package com.yejing.artvault

import android.graphics.BitmapFactory
import android.media.ExifInterface
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import org.json.JSONObject
import org.json.JSONArray
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/* ────────────────────────────────────────────────────────────────
 * 一致性自检（「体检」）。
 *
 * 为什么要它：结构改成 id 引用之后，坏数据的样子变了——不再是「画师名怪怪的」，
 * 而是「某条引用指向一个不存在的 id」，那种东西在界面上只是**少显示一个标签**，人眼看不出。
 * 这里把 B5 验收里「自动检查」那部分做成随手可跑的入口：
 * 每槽恰一主图 / 版本 id 唯一 / 引用可解析 / 名字不撞 / blob 在位 / 价格日期没坏。
 *
 * **只报告，不修复。** 修是 C 阶段命令层的事（要能撤销、要能解释改了什么）。
 * ──────────────────────────────────────────────────────────────── */

/** 只读文件头获取原图真实像素尺寸（仅对 JPEG 检查 EXIF 旋转，不解码像素） */
private fun readBlobSize(file: File): Pair<Int, Int>? = runCatching {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, opts)
    val rawW = opts.outWidth
    val rawH = opts.outHeight
    if (rawW <= 0 || rawH <= 0) return@runCatching null
    val ext = file.extension.lowercase()
    val rotated = if (ext == "jpg" || ext == "jpeg") {
        runCatching {
            val ori = ExifInterface(file.absolutePath)
                .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            ori == ExifInterface.ORIENTATION_ROTATE_90 ||
                ori == ExifInterface.ORIENTATION_ROTATE_270 ||
                ori == ExifInterface.ORIENTATION_TRANSPOSE ||
                ori == ExifInterface.ORIENTATION_TRANSVERSE
        }.getOrDefault(false)
    } else false
    if (rotated) rawH to rawW else rawW to rawH
}.getOrNull()

suspend fun inspectVault(
    root: File,
    arts: List<Art>,
    artists: ArtistBook,
    tags: TagBook,
    folders: FolderBook,
    tax: Taxonomy,
    onProgress: ((done: Int, total: Int) -> Unit)? = null,
): HealthReport = inspectVaultCore(root, arts, artists, tags, folders, tax, ::readBlobSize, onProgress)

suspend fun fixVersionDimensions(
    root: File,
    arts: List<Art>,
): Int = fixVersionDimensionsCore(root, arts, ::readBlobSize)

/**
 * 体检结果弹窗。打开即扫（IO 线程），可以一键复制整份报告。
 * 只报告，不提供「自动修复」——修要能撤销、要能说清改了什么，那是 C 阶段的事。
 */
@Composable
fun DoctorDialog(
    root: File,
    arts: List<Art>,
    artists: ArtistBook,
    tags: TagBook,
    folders: FolderBook,
    tax: Taxonomy,
    onClose: () -> Unit,
    /** 清完悬空引用要让外面的库重新加载（界面上那些「档案缺失」才会消失） */
    onChanged: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var report by remember { mutableStateOf<HealthReport?>(null) }
    var running by remember { mutableStateOf(true) }
    var scanError by remember { mutableStateOf<String?>(null) }
    var scanDone by remember { mutableStateOf(0) }
    var scanTotal by remember { mutableStateOf(0) }
    var confirmPurge by remember { mutableStateOf(false) }
    var purging by remember { mutableStateOf(false) }
    var fixingDims by remember { mutableStateOf(false) }
    val clip = LocalClipboardManager.current

    LaunchedEffect(root) {
        running = true
        scanError = null
        val res = runCatching {
            inspectVault(root, arts, artists, tags, folders, tax) { d, t ->
                scanDone = d
                scanTotal = t
            }
        }
        report = res.getOrNull()
        scanError = res.exceptionOrNull()?.let { it.message ?: it::class.simpleName }
        running = false
    }

    AlertDialog(
        onDismissRequest = onClose,
        containerColor = CardBg,
        shape = RoundedCornerShape(24.dp),
        title = { Text("一致性检查", style = T.titleSm, color = Paper) },
        text = {
            Column {
                val r = report
                when {
                    running -> Text(
                        if (scanTotal > 0) "正在扫库… $scanDone / $scanTotal" else "正在扫库…",
                        style = T.bodySm,
                        color = Muted,
                    )

                    scanError != null || r == null -> Text(
                        "检查出错：${scanError ?: "未知原因"}",
                        style = T.bodySm,
                        color = Warn,
                    )

                    r.ok -> {
                        Text("全部通过", style = T.body, color = Mint, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(Space.xs))
                        Text(
                            "${r.artCount} 件稿件 · ${r.blobCount} 个 blob\n" +
                                "主图、版本 id、引用、名字、原图与缩略图都没问题。",
                            style = T.micro,
                            color = Muted,
                        )
                    }

                    else -> {
                        val grouped = r.issues.groupBy { it.kind }
                        Text(
                            "${r.issues.size} 个问题 · ${grouped.size} 类（每类最多列 20 条）",
                            style = T.label,
                            color = Warn,
                        )
                        Spacer(Modifier.height(Space.s))
                        LazyColumn(
                            Modifier.heightIn(max = 340.dp),
                            verticalArrangement = Arrangement.spacedBy(Space.s),
                        ) {
                            grouped.forEach { (kind, list) ->
                                item {
                                    Column(
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(CardBg)
                                            .padding(10.dp),
                                    ) {
                                        Text("$kind · ${list.size}", style = T.label, color = Paper)
                                        Spacer(Modifier.height(Space.xxs))
                                        list.forEach { i ->
                                            Text(
                                                "· ${i.detail}",
                                                style = T.micro,
                                                color = Muted,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            val r = report
            if (r != null && !r.ok) {
                Row {
                    if (r.hasDimMismatch) {
                        TextButton(
                            onClick = {
                                fixingDims = true
                                scope.launch {
                                    val n = fixVersionDimensions(root, arts)
                                    fixingDims = false
                                    toast(ctx, if (n > 0) "已校正 $n 件稿件的原图尺寸" else "没有需要校正的")
                                    if (n > 0) onChanged()
                                    val refreshed = Library(
                                        artworksDir = File(root, "meta/artworks"),
                                        thumbsDir = File(root, "thumbs"),
                                        blobsDir = File(root, "blobs"),
                                        demo = false,
                                    ).load()
                                    report = inspectVault(root, refreshed, artists, tags, folders, tax)
                                }
                            },
                            enabled = !fixingDims && !purging,
                        ) {
                            Text(
                                if (fixingDims) "校正中…" else "校正尺寸",
                                style = T.label,
                                color = Accent,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                    if (r.hasDangling) {
                        TextButton(
                            onClick = { confirmPurge = true },
                            enabled = !purging && !fixingDims,
                        ) {
                            Text(
                                if (purging) "清理中…" else "清理悬空引用",
                                style = T.label,
                                color = Warn,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                    TextButton(onClick = { clip.setText(AnnotatedString(r.text())) }) {
                        Text("复制报告", style = T.label, color = Accent, fontWeight = FontWeight.Medium)
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onClose) { Text("关闭", style = T.label, color = Muted) }
        },
    )

    if (confirmPurge) {
        AlertDialog(
            onDismissRequest = { confirmPurge = false },
            containerColor = CardBg,
            shape = RoundedCornerShape(24.dp),
            title = { Text("清理悬空引用？", style = T.titleSm, color = Paper) },
            text = {
                Text(
                    "会把指向不存在实体的 id 清空：世界观 / 画师 / 归档置为「未填」，角色 / 标签从列表里摘掉。\n" +
                        "图片、标题、价格、备注都不动，稿件本身也不会删。\n\n" +
                        "清完之后这些稿件会变成「未归类 / 未填画师」，你可以再手动补上。",
                    style = T.bodySm,
                    color = Muted,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmPurge = false
                    purging = true
                    scope.launch {
                        val n = purgeDanglingRefs(root, arts, artists, tags, folders, tax)
                        purging = false
                        toast(ctx, if (n > 0) "已清理 $n 件的悬空引用" else "没有可清理的")
                        if (n > 0) onChanged()
                        report = inspectVault(root, arts, artists, tags, folders, tax)
                    }
                }) { Text("清理", style = T.label, color = Warn, fontWeight = FontWeight.Medium) }
            },
            dismissButton = {
                TextButton(onClick = { confirmPurge = false }) {
                    Text("取消", style = T.label, color = Muted)
                }
            },
        )
    }
}
