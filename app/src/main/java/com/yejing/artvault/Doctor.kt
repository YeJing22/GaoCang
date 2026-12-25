package com.yejing.artvault

import android.graphics.BitmapFactory
import android.media.ExifInterface
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yejing.artvault.browse.RuleSheet
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.HairLine
import com.yejing.artvault.ui.component.PrimaryButton
import com.yejing.artvault.ui.component.RoundIconButton
import com.yejing.artvault.ui.component.SectionLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import java.io.File

/* ────────────────────────────────────────────────────────────────
 * 一致性自检（「库体检」全屏页）。
 *
 * 6 项结构化检查清单 + 通过 / 警告 / 错误状态胶囊 + 问题明细分组 +
 * 底部一键校正尺寸 / 清理悬空引用 / 重新体检。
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

private data class CheckItemSpec(
    val title: String,
    val sub: String,
    val isError: Boolean,
    val kinds: Set<String>,
)

private val CHECK_ITEMS = listOf(
    CheckItemSpec("同步与文件完整性", "冲突副本、异常记录与未恢复的写入", true, setOf("同步冲突", "资料未能核验")),
    CheckItemSpec(
        title = "主图与版本 id",
        sub = "每槽恰一主图 · 版本 id 唯一",
        isError = true,
        kinds = setOf("没有主图", "多个主图", "版本缺少 id", "版本 id 重复"),
    ),
    CheckItemSpec(
        title = "引用可解析",
        sub = "画师 / 世界观 / 角色 / 标签 / 归档",
        isError = true,
        kinds = setOf(
            "画师引用悬空", "世界观引用悬空", "角色引用悬空",
            "标签引用悬空", "归档引用悬空", "标签分组角色引用悬空",
            "关联引用悬空", "关联目标在回收站",
        ),
    ),
    CheckItemSpec(
        title = "名字不撞",
        sub = "画师与标签的别名互不重复",
        isError = false,
        kinds = setOf("画师名字重复", "标签名字重复"),
    ),
    CheckItemSpec(
        title = "原图与缩略图在位",
        sub = "blobs/ 与 thumbs/ 都在",
        isError = true,
        kinds = setOf("版本缺少 blob", "原图缺失", "缩略图缺失"),
    ),
    CheckItemSpec(
        title = "尺寸 · 价格 · 日期",
        sub = "宽高与原图一致 · 价格非负 · 日期可解析",
        isError = false,
        kinds = setOf("版本尺寸不符", "价格为负", "非稿件带价格", "日期解析失败"),
    ),
    CheckItemSpec(
        title = "类型 · 归档 · 关系",
        sub = "一槽一文件 · 角色关系与双向关联完整",
        isError = false,
        kinds = setOf(
            "稿件文件数与解析数不一致", "文件名与 id 不一致",
            "未知 kind", "系统归档标记未知", "归档与类型不符", "角色关系悬空",
            "单向关联待补齐",
        ),
    ),
)

private val ERROR_KINDS: Set<String> = CHECK_ITEMS.filter { it.isError }.flatMapTo(HashSet()) { it.kinds }

/**
 * 库体检（一致性检查）全屏二级页。
 */
@Composable
fun DoctorScreen(
    root: File,
    arts: List<Art>,
    artists: ArtistBook,
    tags: TagBook,
    folders: FolderBook,
    tax: Taxonomy,
    onClose: () -> Unit,
    /** 清完悬空引用或校正尺寸后刷新外部库 */
    onChanged: () -> Unit,
    /** 点击明细中的稿件超链接，直接跳转至该稿件详情页 */
    onOpenArt: (String) -> Unit = {},
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val clip = LocalClipboardManager.current
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    var report by remember { mutableStateOf<HealthReport?>(null) }
    var running by remember { mutableStateOf(true) }
    var scanError by remember { mutableStateOf<String?>(null) }
    var scanDone by remember { mutableIntStateOf(0) }
    var scanTotal by remember { mutableIntStateOf(0) }
    var scanTrigger by remember { mutableIntStateOf(0) }
    var confirmPurge by remember(root) { mutableStateOf<ReferenceRepairPlan?>(null) }
    var purging by remember { mutableStateOf(false) }
    var fixingDims by remember { mutableStateOf(false) }
    var fixingLinks by remember { mutableStateOf(false) }

    BackHandler { if (!purging && !fixingDims && !fixingLinks) onClose() }

    LaunchedEffect(root, scanTrigger) {
        running = true
        scanError = null
        scanDone = 0
        scanTotal = 0
        val res = runCatching {
            withContext(Dispatchers.IO) {
                val current = Library(File(root, "meta/artworks"), File(root, "thumbs"), File(root, "blobs"), false)
                inspectVault(root, current.load(), ArtistBook.load(root), TagBook.load(root), FolderBook.load(root),
                    Taxonomy(File(root, "meta/taxonomy.json")).load()) { d, t ->
                    scanDone = d
                    scanTotal = t
                }
            }
        }
        report = res.getOrNull()
        scanError = res.exceptionOrNull()?.let { it.message ?: it::class.simpleName }
        running = false
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Ink)
            .pointerInput(Unit) { detectTapGestures {} },
    ) {
        Column(Modifier.fillMaxSize()) {
            // 顶部栏
            Row(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RoundIconButton(GI.Back, onClick = { if (!purging && !fixingDims && !fixingLinks) onClose() }, background = Color.Transparent)
                Spacer(Modifier.width(Space.xxs))
                Column(Modifier.weight(1f)) {
                    Text("一致性检查", style = T.titleSm, color = Paper)
                    Text(
                        "扫主图 / 版本 id / 引用 / 原图与缩略图",
                        style = T.micro,
                        color = Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val r = report
                if (r != null && !running) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "复制报告",
                        style = T.micro,
                        color = OnMid,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(CardBg)
                            .border(1.dp, Outline, RoundedCornerShape(999.dp))
                            .clickable {
                                clip.setText(AnnotatedString(r.text()))
                                toast(ctx, "体检报告已复制")
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
            HairLine(color = OutlineSoft)

            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(top = 14.dp, bottom = 112.dp + navBottom),
            ) {
                val r = report
                when {
                    running -> {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(CardBg)
                                .border(1.dp, OutlineSoft, RoundedCornerShape(18.dp))
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator(Modifier.size(28.dp), color = Accent, strokeWidth = 2.5.dp)
                            Text(
                                if (scanTotal > 0) "正在扫库… $scanDone / $scanTotal" else "正在扫库…",
                                style = T.body,
                                color = Paper,
                                fontWeight = FontWeight.Medium,
                            )
                            if (scanTotal > 0) {
                                val frac = (scanDone.toFloat() / scanTotal).coerceIn(0f, 1f)
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(CircleShape)
                                        .background(CHigh),
                                ) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth(frac)
                                            .height(6.dp)
                                            .clip(CircleShape)
                                            .background(Accent),
                                    )
                                }
                            }
                        }
                    }

                    scanError != null || r == null -> {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(CardBg)
                                .border(1.dp, OutlineSoft, RoundedCornerShape(18.dp))
                                .padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text("检查出错", style = T.titleSm, color = Warn)
                            Text(scanError ?: "未知原因", style = T.bodySm, color = Muted)
                        }
                    }

                    else -> {
                        val grouped = remember(r) { r.issues.groupBy { it.kind } }
                        val checkResults = remember(r) {
                            CHECK_ITEMS.map { spec ->
                                val cnt = r.issues.count { it.kind in spec.kinds }
                                spec to cnt
                            }
                        }
                        val passedCount = remember(checkResults) { checkResults.count { it.second == 0 } }

                        // 顶部汇总
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = if (r.ok) "全部通过" else "${r.issues.size} 个问题 · ${grouped.size} 类",
                                style = T.title,
                                color = if (r.ok) Mint else Paper,
                                fontWeight = FontWeight.Bold,
                            )
                            Spacer(Modifier.weight(1f))
                            DoctorStatusPill(
                                text = if (r.ok) "健康" else "需处理",
                                fg = if (r.ok) Mint else Warn,
                                bg = if (r.ok) MintC else WarnC,
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "${r.artCount} 件稿件 · ${r.blobCount} 个图像文件",
                            style = T.micro,
                            color = Muted,
                        )

                        // 检查清单
                        SectionLabel("检查项 · ${CHECK_ITEMS.size} 项 · $passedCount 通过")
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(CardBg)
                                .border(1.dp, OutlineSoft, RoundedCornerShape(18.dp))
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                        ) {
                            checkResults.forEachIndexed { idx, (spec, cnt) ->
                                if (idx > 0) HairLine(color = OutlineSoft)
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(spec.title, style = T.body, color = Paper)
                                        Spacer(Modifier.height(2.dp))
                                        Text(spec.sub, style = T.micro, color = Muted)
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    when {
                                        cnt == 0 -> DoctorStatusPill("通过", Mint, MintC)
                                        spec.isError -> DoctorStatusPill("$cnt 处", Warn, WarnC)
                                        else -> DoctorStatusPill("$cnt 处", Amber, AmberC)
                                    }
                                }
                            }
                        }

                        if (r.ok) {
                            Spacer(Modifier.height(14.dp))
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(MintC)
                                    .border(1.dp, Mint.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                                    .padding(14.dp),
                            ) {
                                Text(
                                    "主图、版本 id、引用、名字、原图与缩略图均无异常。",
                                    style = T.bodySm,
                                    color = Mint,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        } else {
                            SectionLabel("问题明细 · ${r.issues.size} 条")
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                grouped.forEach { (kind, list) ->
                                    val err = kind in ERROR_KINDS
                                    Column(
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(CardBg)
                                            .border(1.dp, OutlineSoft, RoundedCornerShape(16.dp))
                                            .padding(14.dp),
                                    ) {
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                "$kind · ${list.size}",
                                                style = T.body,
                                                color = Paper,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.weight(1f),
                                            )
                                            DoctorStatusPill(
                                                text = "${list.size} 处",
                                                fg = if (err) Warn else Amber,
                                                bg = if (err) WarnC else AmberC,
                                            )
                                        }
                                        Spacer(Modifier.height(6.dp))
                                        list.forEach { issue ->
                                            val aid = issue.artId
                                            if (aid != null) {
                                                Text(
                                                    "· ${issue.detail}",
                                                    style = T.micro.copy(textDecoration = TextDecoration.Underline),
                                                    color = Accent,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(6.dp))
                                                        .clickable { onOpenArt(aid) }
                                                        .padding(vertical = 4.dp),
                                                )
                                            } else {
                                                Text(
                                                    "· ${issue.detail}",
                                                    style = T.micro,
                                                    color = Muted,
                                                    maxLines = if (issue.kind == "同步冲突") Int.MAX_VALUE else 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.padding(top = 4.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 底部固定操作栏
        val r = report
        if (!running) {
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Ink.copy(alpha = 0.94f))
                    .padding(horizontal = 16.dp)
                    .padding(top = 10.dp, bottom = 20.dp + navBottom),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (r != null && r.safeToRepair && r.hasOneWayLinks) {
                    DoctorActionButton(
                        text = if (fixingLinks) "补齐中…" else "补齐双向关联",
                        fg = Accent,
                        bg = AccentC,
                        enabled = !fixingDims && !purging && !fixingLinks,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            fixingLinks = true
                            scope.launch {
                                val result = runCatching {
                                    OperationJournal.run(root, "link", "体检补齐双向关联") {
                                        repairOneWayLinks(root, arts, folders, tax)
                                    }
                                }
                                fixingLinks = false
                                result.onSuccess { n -> toast(ctx, "已补齐 $n 件稿件的双向关联") }
                                    .onFailure { toast(ctx, it.message ?: "关联未能补齐，请重新核对") }
                                onChanged()
                                scanTrigger++
                            }
                        },
                    )
                }
                if (r != null && r.safeToRepair && r.hasDimMismatch) {
                    DoctorActionButton(
                        text = if (fixingDims) "校正中…" else "校正尺寸",
                        fg = Accent,
                        bg = AccentC,
                        enabled = !fixingDims && !purging && !fixingLinks,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            fixingDims = true
                            scope.launch {
                                val n = fixVersionDimensions(root, arts)
                                fixingDims = false
                                toast(ctx, if (n > 0) "已校正 $n 件稿件的原图尺寸" else "没有需要校正的")
                                if (n > 0) onChanged()
                                scanTrigger++
                            }
                        },
                    )
                }
                if (r?.repairPlan != null) {
                    DoctorActionButton(
                        text = if (purging) "清理中…" else "清理悬空引用",
                        fg = Warn,
                        bg = WarnC,
                        enabled = !purging && !fixingDims && !fixingLinks,
                        modifier = Modifier.weight(1f),
                        onClick = { confirmPurge = r.repairPlan },
                    )
                }
                if (r == null || !r.safeToRepair || (!r.hasDimMismatch && r.repairPlan == null && !r.hasOneWayLinks)) {
                    DoctorActionButton(
                        text = "重新体检",
                        fg = OnAccent,
                        bg = Accent,
                        enabled = !fixingDims && !purging && !fixingLinks,
                        modifier = Modifier.weight(1f),
                        onClick = { scanTrigger++ },
                    )
                }
            }
        }
    }

    AppModalSheetHost(target = confirmPurge, onDismiss = { confirmPurge = null }) { approved ->
        RuleSheet(
            title = "核对 ${approved.count} 项引用清理",
            close = { confirmPurge = null },
            footer = {
                Column(
                    Modifier.padding(bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PrimaryButton(
                        text = "确认清理 ${approved.count} 项失效引用",
                        container = Warn,
                        onClick = {
                            confirmPurge = null
                            purging = true
                            scope.launch {
                                runCatching { applyReferenceRepair(root, approved) }
                                    .onSuccess { toast(ctx, "已清理 $it 项") }
                                    .onFailure { toast(ctx, it.message ?: "资料已变化，请重新核对") }
                                purging = false
                                onChanged()
                                scanTrigger++
                            }
                        },
                    )
                    TextButton(
                        onClick = { confirmPurge = null },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("取消", style = T.bodySm, color = Muted)
                    }
                }
            },
        ) {
            Column(
                Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("仅清除下列找不到目标的引用，稿件、原图、标题、金额和备注均保留。", style = T.bodySm, color = OnMid)
                approved.details.forEach { Text(it, style = T.bodySm, color = Paper) }
            }
        }
    }
}

@Composable
private fun DoctorStatusPill(text: String, fg: Color, bg: Color) {
    Text(
        text = text,
        style = T.micro,
        color = fg,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
private fun DoctorActionButton(
    text: String,
    fg: Color,
    bg: Color,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .height(46.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (enabled) bg else CHigh)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = T.body,
            color = if (enabled) fg else Muted,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
