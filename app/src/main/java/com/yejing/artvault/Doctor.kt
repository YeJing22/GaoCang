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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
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

/** 提示随本次检查结果变化，避免建议用户点击因核验失败而隐藏的修复按钮。 */
internal fun HealthReport.handlingAdvice(kind: String, entries: List<HealthIssue> = issues): String = when (kind) {
    "资料未能核验" -> if (entries.any { it.artworkFileName != null }) {
        "有稿件读不出来，合并和自动修复可能受阻。\n" +
            "1. 如正在同步，等同步完成后重新体检。\n" +
            "2. 暂停同步并备份整个稿库。点文件名，选择「查找可恢复记录」。\n" +
            "3. 核对版本和资料，确认无误后恢复，再重新体检。\n" +
            "找不到合适的记录时请保留原文件，可复制诊断信息联系开发者。"
    } else {
        "确认稿库可访问，等待同步结束后重新打开稿仓并体检。仍有问题时请保留原文件和恢复记录，复制诊断日志联系开发者。"
    }
    "稿件文件数与解析数不一致" -> if (issues.any { it.artworkFileName != null }) {
        "这可能和上面无法读取的稿件是同一个问题。先处理「资料未能核验」，再重新体检。不要按数量差删除文件。"
    } else "请刷新稿库后重新体检。若数量仍不同，请保留所有文件并核对备份。"
    "版本尺寸不符" -> (if (safeToRepair) "确认原图无误后，点底部「校正尺寸」。"
        else "先处理同步或资料核验问题，重新体检后再点「校正尺寸」。") +
        "校正会更新稿件记录里的宽高，不会旋转或改写原图。"
    "同步冲突" -> "暂停同步，备份正式文件和冲突副本。核对两份内容后再处理冲突，不确定时请保留两份。"
    "原图缺失", "缩略图缺失", "版本缺少 blob" -> "等同步完成后再检查。若仍缺失，按上方记录核对备份，先不要清理图片或清空回收站。"
    "没有主图", "多个主图", "版本缺少 id", "版本 id 重复" -> "点上方稿件进入版本管理，核对主图与各版本。请勿自行修改版本编号。"
    "画师名字重复", "标签名字重复" -> "检查两份档案的名称和别名，确认是否指向同一对象，再决定改名或合并。"
    "单向关联待补齐" -> if (safeToRepair) "核对关联双方后，点「补齐双向关联」。" else "先处理同步或核验问题，重新体检后再核对关联。"
    "关联目标在回收站" -> "若仍需这项关联，可到回收站恢复目标稿件。"
    "价格为负", "日期解析失败", "非稿件带价格", "归档与类型不符" -> "点上方稿件，核对类型、归档和录入信息后再编辑保存。"
    else -> if (kind.endsWith("引用悬空") && repairPlan != null) {
        "先确认对应档案是否需要恢复。确定不再需要后，点「清理悬空引用」核对清单再确认。"
    } else "请先核对相关档案和备份。无法确认时请保留现状，复制报告联系开发者。"
}

/**
 * 库体检（一致性检查）全屏二级页。
 */
@Composable
internal fun DoctorScreen(
    root: File,
    lib: Library,
    focusFile: String?,
    autoOpen: Boolean,
    onFocusHandled: () -> Unit,
    fromMerge: Boolean,
    arts: List<Art>,
    artists: ArtistBook,
    tags: TagBook,
    folders: FolderBook,
    tax: Taxonomy,
    onClose: () -> Unit,
    /** 清完悬空引用或校正尺寸后刷新外部库 */
    onChanged: () -> Unit,
    /** 点击明细中的稿件超链接，直接跳转至该稿件详情页 */
    onOpenArt: (String, String?) -> Unit,
    incident: DiagnosticEvent? = null,
    onReport: (HealthReport) -> Unit = {},
    onLeaveMerge: () -> Unit = onClose,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val clip = LocalClipboardManager.current
    val byId = remember(arts) { arts.associateBy { it.id } }
    var locateFile by remember(root) { mutableStateOf<HealthIssue?>(null) }
    var rescueIssue by remember(root) { mutableStateOf<HealthIssue?>(null) }
    val backupSession = LocalBackupSession.current ?: remember(root) {
        BackupSession(ctx.applicationContext, root, sha256OfStream(root.absolutePath.byteInputStream()))
    }
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    var report by remember { mutableStateOf<HealthReport?>(null) }
    var running by remember { mutableStateOf(true) }
    var scanError by remember { mutableStateOf<String?>(null) }
    var scanIncident by remember(root) { mutableStateOf<DiagnosticEvent?>(null) }
    var scanDone by remember { mutableIntStateOf(0) }
    var scanTotal by remember { mutableIntStateOf(0) }
    var scanTrigger by remember { mutableIntStateOf(0) }
    var confirmPurge by remember(root) { mutableStateOf<ReferenceRepairPlan?>(null) }
    var purging by remember { mutableStateOf(false) }
    var fixingDims by remember { mutableStateOf(false) }
    var fixingLinks by remember { mutableStateOf(false) }

    val active = LocalPageActive.current
    val canLeave = !purging && !fixingDims && !fixingLinks
    if (active && rescueIssue == null) BackHandler { if (canLeave) onClose() }

    LaunchedEffect(root, scanTrigger, active) {
        if (!active) return@LaunchedEffect
        running = true
        scanError = null
        scanIncident = null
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
        res.onFailure {
            if (it is kotlinx.coroutines.CancellationException) throw it
            VaultLog.failure("一致性检查", it)
            scanIncident = DiagnosticEvent("一致性检查", it.vaultProblem(), "只读检查", it.diagnosticTrace())
        }
        report = res.getOrNull()
        res.getOrNull()?.let(onReport)
        if (autoOpen && focusFile != null && res.isSuccess) {
            val issues = res.getOrThrow().issues
            if (issues.none { it.problem == VaultProblem.RECOVERY }) {
                locateFile = issues.firstOrNull { it.artworkFileName == focusFile }
            }
            onFocusHandled()
        }
        scanError = res.exceptionOrNull()?.vaultProblem()?.let { "${it.code} · ${it.title}\n${it.nextStep()}" }
        running = false
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Ink)
            .then(if (rescueIssue != null) Modifier.clearAndSetSemantics {} else Modifier)
            .pointerInput(Unit) { detectTapGestures {} },
    ) {
        Column(Modifier.weight(1f)) {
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
                        if (fromMerge) "来自合并 · 返回后重新预览" else "检查稿件、引用与图片",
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
                                clip.setText(AnnotatedString(r.text(focusFile)))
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
                    .padding(top = 14.dp, bottom = 12.dp),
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
                            TextButton(onClick = { copyFeedback(ctx, scanIncident) }) { Text("复制诊断信息", color = Accent) }
                        }
                    }

                    else -> {
                        val grouped = remember(r, focusFile) { r.groups(focusFile).entries.toList() }
                        val needsAttention = grouped.any { it.key.priority != HealthPriority.LATER }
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
                                text = if (r.ok) "全部通过" else "${r.issues.size} 个问题 · ${r.kindCount} 类",
                                style = T.title,
                                color = if (r.ok) Mint else Paper,
                                fontWeight = FontWeight.Bold,
                            )
                            Spacer(Modifier.weight(1f))
                            DoctorStatusPill(
                                text = when {
                                    r.ok -> "健康"
                                    needsAttention -> "需处理"
                                    else -> "建议核对"
                                },
                                fg = if (r.ok) Mint else if (needsAttention) Warn else Amber,
                                bg = if (r.ok) MintC else if (needsAttention) WarnC else AmberC,
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("${r.artCount} 件稿件 · ${r.blobCount} 个图像文件",
                                style = T.micro, color = Muted, modifier = Modifier.weight(1f))
                            TextButton(onClick = { copyFeedback(ctx, incident, r) }) {
                                Text("复制诊断信息", style = T.bodySm, color = Accent)
                            }
                        }
                        if (r.protectedCount > 0) {
                            Text("救援时保留了 ${r.protectedCount} 条原图线索，相关图片不会自动清理。",
                                style = T.micro, color = OnMid, modifier = Modifier.padding(bottom = 8.dp))
                        }
                        if (fromMerge) {
                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                .background(AccentC).padding(12.dp)) {
                                val selected = incident?.count?.let { "已保留 $it 件稿件的选择顺序和主稿。" }.orEmpty()
                                Text(selected + "返回后会重新读取并预览，不会自动合并。", style = T.bodySm, color = Paper)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    TextButton(onClick = onLeaveMerge, enabled = canLeave) { Text("退出合并", color = Muted) }
                                    TextButton(onClick = onClose, enabled = canLeave) { Text("返回合并预览 ›", color = Accent) }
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
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                grouped.forEachIndexed { index, (group, list) ->
                                    val (priority, kind, problem) = group
                                    if (grouped.getOrNull(index - 1)?.key?.priority != priority) {
                                        SectionLabel(priority.label)
                                    }
                                    val err = kind in ERROR_KINDS || priority == HealthPriority.FIRST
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
                                                if (kind == "资料未能核验") problem.title else kind,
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
                                        Row(
                                            Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable {
                                                clip.setText(AnnotatedString(problem.code))
                                                toast(ctx, "已复制 ${problem.code}")
                                            }.padding(vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text("${problem.code} · ${problem.category.label}", style = T.micro,
                                                color = Muted, modifier = Modifier.weight(1f))
                                            Text("复制编号", style = T.micro, color = Accent)
                                        }
                                        list.forEach { issue ->
                                            val fileName = issue.artworkFileName
                                            val art = issue.artId?.let(byId::get)
                                            if (art != null) {
                                                DoctorArtLink(issue, art, lib, onOpenArt)
                                            } else if (fileName != null) {
                                                Text(
                                                    "$fileName\n查找备份 · 查看位置与分享 ›",
                                                    style = T.bodySm.copy(textDecoration = TextDecoration.Underline),
                                                    color = Accent,
                                                    fontWeight = FontWeight.SemiBold,
                                                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                                                        .clickable { locateFile = issue }.padding(vertical = 8.dp),
                                                )
                                            } else {
                                                Text(
                                                    "· ${issue.detail}",
                                                    style = T.micro,
                                                    color = Muted,
                                                    maxLines = if (issue.kind == "同步冲突" || issue.kind == "资料未能核验") Int.MAX_VALUE else 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.padding(top = 4.dp),
                                                )
                                            }
                                        }
                                        Spacer(Modifier.height(10.dp))
                                        HairLine(color = OutlineSoft)
                                        Text("怎么处理", style = T.bodySm, color = Paper, modifier = Modifier.padding(top = 10.dp))
                                        val advice = if (problem == VaultProblem.PROTECTION ||
                                            problem.category == ProblemCategory.RECOVERY || problem.category == ProblemCategory.ENVIRONMENT
                                        ) problem.nextStep() else r.handlingAdvice(kind, list)
                                        Text(advice, style = T.bodySm, color = OnMid,
                                            modifier = Modifier.padding(top = 4.dp))
                                    }
                                }
                            }
                        }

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
                    }
                }
            }
        }

        // 底部固定操作栏
        val r = report
        if (!running) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(Ink)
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

    if (active) locateFile?.let { issue ->
        IssueFileDialog(root, issue, rescue = {
            locateFile = null
            rescueIssue = issue
        }, dismiss = { locateFile = null })
    }
    if (active) rescueIssue?.let { issue ->
        RescuePage(backupSession, issue, lib, tax, artists, tags, folders, onChanged = {
            onChanged()
            scanTrigger++
        }, onClose = { rescueIssue = null })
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
private fun IssueFileDialog(root: File, issue: HealthIssue, rescue: () -> Unit, dismiss: () -> Unit) {
    val name = issue.artworkFileName ?: return
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var busy by remember(issue) { mutableStateOf(false) }
    var problem by remember(issue) { mutableStateOf<String?>(null) }
    fun launchAction(share: Boolean) {
        if (busy) return
        busy = true
        problem = null
        scope.launch {
            try {
                if (share) {
                    val copy = withContext(Dispatchers.IO) { prepareIssueCopy(root, issue, ctx.cacheDir) }
                    shareIssueCopy(ctx, copy)
                } else {
                    val intent = withContext(Dispatchers.IO) { issueFolderIntent(ctx, root) }
                    clip.setText(AnnotatedString(name))
                    ctx.startActivity(intent)
                }
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (e: Exception) {
                VaultLog.failure(if (share) "分享异常记录" else "定位异常记录", e, name)
                problem = when {
                    !share -> "无法直接打开文件夹。请复制文件名搜索，或者直接分享副本。"
                    e is android.content.ActivityNotFoundException -> "没有可用的分享应用，请尝试打开所在文件夹。"
                    else -> "未能分享，文件可能已变化。请重新体检后再试，原文件已保留。"
                }
            } finally {
                busy = false
            }
        }
    }
    AlertDialog(
        onDismissRequest = dismiss,
        containerColor = CardBg,
        title = { Text("异常稿件文件", style = T.titleSm, color = Paper) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${issue.problem.code} · ${issue.problem.title}", style = T.bodySm, color = Warn)
                Text(name, style = T.bodySm, color = Paper, fontWeight = FontWeight.SemiBold)
                Text(ArtworkCommands.dir(root).absolutePath, style = T.micro, color = Muted)
                val record = issue.failedRecord
                if (record != null) {
                    PrimaryButton(text = "查找可恢复记录", enabled = !busy, onClick = rescue)
                    Text("只查找本机记录，先核对内容，确认后才会恢复。", style = T.micro, color = Muted)
                    HairLine(color = OutlineSoft)
                    Text("这份 JSON 副本（${record.size} 字节）可能含价格、备注和角色信息。请只发给信任的人。", style = T.bodySm, color = OnMid)
                    PrimaryButton(text = "分享文件副本", enabled = !busy, onClick = { launchAction(true) },
                        container = AccentC, content = Accent)
                    Text("在系统分享面板中选择通讯软件和联系人。不会附带原图、其他稿件或日志。", style = T.micro, color = Muted)
                } else {
                    Text("文件暂时无法读取，请先检查存储权限和同步状态，重新体检后再分享。", style = T.bodySm, color = OnMid)
                }
                HairLine(color = OutlineSoft)
                PrimaryButton(text = "打开所在文件夹", enabled = !busy,
                    container = AccentC, content = Accent, onClick = { launchAction(false) })
                Text("打开时会复制文件名。如果没有选中文件，可粘贴搜索。请先备份，勿直接删除。", style = T.micro, color = Muted)
                problem?.let { Text(it, style = T.bodySm, color = Warn) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                clip.setText(AnnotatedString(name))
                toast(ctx, "已复制文件名")
            }) { Text("复制文件名", color = Accent) }
            TextButton(onClick = {
                clip.setText(AnnotatedString(File(ArtworkCommands.dir(root), name).absolutePath))
                toast(ctx, "已复制本机文件路径")
            }) { Text("复制路径", color = Accent) }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("关闭", color = Muted) } },
    )
}

@Composable
private fun DoctorArtLink(issue: HealthIssue, art: Art, lib: Library, open: (String, String?) -> Unit) {
    val version = issue.versionId?.let { id -> art.versions.singleOrNull { it.id == id } }
    val preview = version ?: art.primary
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .clickable { open(art.id, version?.id) }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(60.dp, 76.dp).clip(RoundedCornerShape(10.dp)).background(CHigh)) {
            if (preview != null) {
                if (preview.hasAlpha) CheckerBoard(cell = 8.dp)
                AsyncImage(model = lib.thumb(preview), contentDescription = null,
                    contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val label = if (version == null) "查看稿件" else "查看版本「${version.label.ifBlank { "未命名" }}」"
            Text("$label ›", style = T.bodySm.copy(textDecoration = TextDecoration.Underline),
                fontWeight = FontWeight.SemiBold, color = Accent, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(issue.detail, style = T.micro, color = OnMid)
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
