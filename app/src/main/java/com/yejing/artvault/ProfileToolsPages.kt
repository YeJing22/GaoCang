package com.yejing.artvault

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yejing.artvault.ui.component.ChipPill
import com.yejing.artvault.ui.component.HairLine
import com.yejing.artvault.ui.component.SectionLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TagGapRulesSettingsPage(
    tax: Taxonomy?,
    tags: TagBook?,
    autoFoldRoleTagGroups: Boolean,
    onAutoFoldRoleTagGroups: (Boolean) -> Unit,
    scopeRefreshTick: Int,
    editScope: (TagGroup) -> Unit,
    back: () -> Unit,
) {
    ProfileSubPage(
        title = "标签分组与选标联动",
        subtitle = "配置分组适用角色与选标签时的自动折叠行为",
        onBack = back,
    ) {
        val groupList = remember(tags?.groups, scopeRefreshTick) { tags?.groups.orEmpty() }

        SectionLabel("角色专属分组联动模式")
        SubGroupCard {
            SettingRow(
                "联动折叠（推荐）",
                sub = "在编辑、建档与批量赋值选标签时，自动折叠非当前出场角色的专属标签分组（仍可手动点开）。",
                trailing = {
                    if (autoFoldRoleTagGroups) ValuePill("当前使用")
                },
                onClick = { onAutoFoldRoleTagGroups(true) },
            )
            SubGroupDivider()
            SettingRow(
                "始终同权展开",
                sub = "选标签与筛选面板始终展开全部标签分组，不按出场角色自动折叠。",
                trailing = {
                    if (!autoFoldRoleTagGroups) ValuePill("当前使用")
                },
                onClick = { onAutoFoldRoleTagGroups(false) },
            )
        }

        Spacer(Modifier.height(14.dp))
        SectionLabel("标签分组适用角色范围")
        if (groupList.isEmpty()) {
            SubGroupCard {
                SettingRow(
                    "还没有创建标签分组",
                    sub = "可在「分类 → 标签」中新建分组，再为角色专属标签设置适用角色；复杂组合查漏请使用筛选面板的「高级条件」与同步预设。",
                )
            }
        } else {
            SubGroupCard {
                groupList.forEachIndexed { idx, g ->
                    if (idx > 0) SubGroupDivider()
                    val scopeLabel = if (g.roleIds.isEmpty()) {
                        "全局通用 ›"
                    } else {
                        val rNames = tax?.let { tx -> g.roleIds.mapNotNull { tx.roleName(it) } }.orEmpty()
                        val joined = rNames.joinToString("·").ifBlank { "${g.roleIds.size}个角色" }
                        "仅:$joined ›"
                    }
                    SettingRow(
                        title = g.name,
                        trailing = { ValuePill(scopeLabel) },
                        onClick = if (tags?.writable == true && tax != null) {
                            { editScope(g) }
                        } else null,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MaintenanceSettingsPage(
    root: File?,
    demo: Boolean,
    onOpenQuarantine: () -> Unit,
    quarantineTick: Int,
    onOpenDoctor: () -> Unit,
    onBackups: () -> Unit,
    lib: Library?,
    arts: List<Art>,
    hasCrash: Boolean,
    purgeTick: Int,
    showIsolation: () -> Unit,
    emptyIsolation: () -> Unit,
    viewDiagnostics: () -> Unit,
    viewCrash: () -> Unit,
    back: () -> Unit,
) {
    val ctx = LocalContext.current
    val purgeReport by produceState<PurgeReport?>(null, root, lib, demo, purgeTick, quarantineTick) {
        value = if (root != null && lib != null && !demo) {
            withContext(Dispatchers.IO) { runCatching { Purge.scan(root, lib) }.getOrNull() }
        } else null
    }
    val refBlobCount = purgeReport?.referencedCount
        ?: remember(arts) { arts.flatMap { it.versions }.map { it.blob }.toSet().size }
    val orphanCount = purgeReport?.orphanTotalCount ?: 0
    val orphanBytes = (purgeReport?.orphanBytes ?: 0L) + (purgeReport?.orphanThumbBytes ?: 0L)
    val isolatedCount = purgeReport?.isolatedBlobs?.size ?: 0
    val isolatedBytes = (purgeReport?.isolatedBytes ?: 0L) + (purgeReport?.isolatedThumbBytes ?: 0L)

    ProfileSubPage(
        title = "空间与维护",
        subtitle = "",
        onBack = back,
    ) {
        if (root != null && lib != null && !demo) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(CardBg)
                    .border(1.dp, OutlineSoft, RoundedCornerShape(16.dp))
                    .padding(vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).padding(start = 16.dp, end = 8.dp)) {
                        Text("有效原图", style = T.micro, color = Muted, maxLines = 1)
                        Spacer(Modifier.height(4.dp))
                        Text("$refBlobCount 张", style = T.bodySm, color = Paper, fontWeight = FontWeight.Medium)
                    }
                    Box(Modifier.width(1.dp).height(24.dp).background(OutlineSoft))
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text("残留文件", style = T.micro, color = Muted, maxLines = 1)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (purgeReport == null) "…" else if (orphanCount > 0) profileSizeText(orphanBytes) else "无",
                            style = T.bodySm,
                            color = if (orphanCount > 0) Amber else Paper,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    Box(Modifier.width(1.dp).height(24.dp).background(OutlineSoft))
                    Column(Modifier.weight(1f).padding(start = 10.dp, end = 16.dp)) {
                        Text("隔离区", style = T.micro, color = Muted, maxLines = 1)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (purgeReport == null) "…" else if (isolatedCount > 0) profileSizeText(isolatedBytes) else "空",
                            style = T.bodySm,
                            color = if (isolatedCount > 0) Warn else Paper,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
                if (orphanCount > 0 || isolatedCount > 0) {
                    HairLine(color = OutlineSoft)
                    FlowRow(
                        Modifier.padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (orphanCount > 0) {
                            ChipPill("隔离残留 ($orphanCount)", selected = true) { showIsolation() }
                        }
                        if (isolatedCount > 0) {
                            ChipPill("查看隔离区 ($isolatedCount)") { onOpenQuarantine() }
                            ChipPill("清空隔离区") { emptyIsolation() }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        SubGroupCard {
            LocalBackupSession.current?.let { session ->
                SettingRow(
                    "元数据备份",
                    sub = session.autoMessage ?: "手动保存、校验备份与撤回恢复",
                    trailing = { ValuePill(if (session.automatic) "自动开启 ›" else "管理 ›", warn = session.autoMessage != null) },
                    onClick = onBackups,
                )
                SubGroupDivider()
            }
            SettingRow(
                "一致性检查",
                sub = if (root != null) LocalVaultHealth.current.status else null,
                trailing = { ValuePill("体检 ›") },
                enabled = root != null,
                onClick = if (root != null) onOpenDoctor else null,
            )
            SubGroupDivider()
            SettingRow(
                "隔离区",
                trailing = {
                    ValuePill(
                        if (isolatedCount > 0) "$isolatedCount 张 ›" else "查看 ›",
                        warn = isolatedCount > 0,
                    )
                },
                enabled = root != null && lib != null && !demo,
                onClick = if (root != null && lib != null && !demo) onOpenQuarantine else null,
            )
            SubGroupDivider()
            SettingRow(
                "诊断日志",
                sub = "出错时自动记录，最近 12 条仅保存在本机",
                trailing = { ValuePill("查看 ›") },
                onClick = viewDiagnostics,
            )
            SubGroupDivider()
            SettingRow(
                "崩溃日志",
                trailing = { ValuePill(if (hasCrash) "查看 ›" else "无记录", warn = hasCrash) },
                enabled = hasCrash,
                onClick = if (hasCrash) {
                    { viewCrash() }
                } else null,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AboutSettingsPage(
    versionName: String,
    openPrivacy: () -> Unit,
    openLicenses: () -> Unit,
    back: () -> Unit,
) {
    val ctx = LocalContext.current
    val clip = androidx.compose.ui.platform.LocalClipboardManager.current
    ProfileSubPage(
        title = "关于稿仓",
        subtitle = "版本信息、开源协议与隐私说明",
        onBack = back,
    ) {
        SubGroupCard {
            SettingRow("应用", value = "稿仓 v$versionName")
            SubGroupDivider()
            SettingRow("开源协议", value = "MIT License")
            SubGroupDivider()
            SettingRow(
                "开源仓库",
                trailing = { ValuePill("复制地址 ›") },
                sub = "https://github.com/YeJing22/GaoCang",
                onClick = {
                    clip.setText(androidx.compose.ui.text.AnnotatedString("https://github.com/YeJing22/GaoCang"))
                    toast(ctx, "已复制仓库地址")
                },
            )
            SubGroupDivider()
            SettingRow(
                "隐私与权限说明",
                trailing = { ValuePill("查看 ›") },
                sub = "纯本地离线，无联网权限；数据保存在用户自选目录",
                onClick = { openPrivacy() },
            )
            SubGroupDivider()
            SettingRow(
                "第三方开源许可",
                trailing = { ValuePill("查看 ›") },
                sub = "Coil / ML Kit / Image Cropper / Reorderable / Drag Select",
                onClick = { openLicenses() },
            )
        }
        Spacer(Modifier.height(Space.m))
        Text(
            "本软件完全免费，并已在GitHub开源，如果你通过付费渠道取得，说明你被骗了，请立刻退款并联系开发者@Yejing5801进行举报。",
            style = T.micro,
            color = Muted,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}
