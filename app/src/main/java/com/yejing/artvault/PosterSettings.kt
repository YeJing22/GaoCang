package com.yejing.artvault

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role as SemanticRole
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yejing.artvault.browse.RuleSheet
import com.yejing.artvault.ui.component.ChoiceTrack
import com.yejing.artvault.ui.component.EditionTabs
import com.yejing.artvault.ui.component.HairLine
import com.yejing.artvault.ui.component.PrimaryButton

/** 用实际入画的稿件推导头像和文案，排除的稿件不会参与统计或署名。 */
@Composable
internal fun rememberPosterHeader(
    request: PosterRequest, picks: List<PosterPick>, tax: Taxonomy, options: PosterOptions,
): PosterHeaderDefaults {
    val portraits = LocalPortraits.current
    return remember(request, picks, tax.roles, portraits, options.includePets, options.swapDualRoles) {
        val inferred = defaultPosterHeader(picks.map { it.art }, request.filter, tax,
            options.includePets, options.swapDualRoles) { portraits?.source(it.id) ?: tax.avatarFile(it) }
        inferred.copy(bigTime = request.stamp ?: inferred.bigTime, title = request.title ?: inferred.title)
    }
}

@Composable
internal fun SheetDragHandleScope.PosterSettings(
    request: PosterRequest,
    picks: List<PosterPick>,
    tax: Taxonomy,
    initial: PosterOptions,
    petLabel: String,
    close: () -> Unit,
    save: (PosterOptions) -> Unit,
) {
    var draft by remember { mutableStateOf(initial) }
    var tab by remember { mutableIntStateOf(0) }
    val defaults = rememberPosterHeader(request, picks, tax, draft)
    RuleSheet(
        title = "海报设置",
        close = close,
        footer = { PrimaryButton("完成", { save(draft) }, Modifier.padding(top = 8.dp, bottom = 12.dp)) },
    ) {
        EditionTabs(listOf("画面与导出", "刊头与落款"), tab, compact = true) { tab = it }
        if (tab == 0) {
            PosterOptionLabel("导出宽度")
            val widths = listOf(1080, 1440, POSTER_EXPORT_WIDTH)
            ChoiceTrack(widths.map { "$it px" }, widths.indexOf(draft.width), Modifier.fillMaxWidth(), 48.dp, trackColor = Ink) {
                draft = draft.copy(width = widths[it])
            }
            PosterOptionLabel("画面取景")
            ChoiceTrack(PosterFit.entries.map { it.label }, draft.fit.ordinal, Modifier.fillMaxWidth(), 48.dp, trackColor = Ink) {
                draft = draft.copy(fit = PosterFit.entries[it])
            }
            PosterOptionLabel("透明底与留白")
            ChoiceTrack(PosterMat.entries.map { it.label }, draft.mat.ordinal, Modifier.fillMaxWidth(), 48.dp, trackColor = Ink) {
                draft = draft.copy(mat = PosterMat.entries[it])
            }
            Spacer(Modifier.height(12.dp))
            PosterToggle("按月分隔", draft.groupByMonth) { draft = draft.copy(groupByMonth = it) }
            PosterToggle("显示总件数", draft.showCount) { draft = draft.copy(showCount = it) }
            PosterToggle("显示收稿日期跨度", draft.showDates) { draft = draft.copy(showDates = it) }
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("时间与标题", style = T.bodySm, color = OnMid, modifier = Modifier.weight(1f))
                TextButton(onClick = { draft = draft.copy(title = null, time = null) }) {
                    Text("恢复自动标题", style = T.bodySm, color = Accent)
                }
            }
            Field(draft.time ?: defaults.bigTime, { draft = draft.copy(time = it) }, "时间大标，留空隐藏", maxLength = 60)
            Spacer(Modifier.height(8.dp))
            Field(draft.title ?: defaults.title, { draft = draft.copy(title = it) }, "海报标题，留空隐藏", maxLength = 160)
            Spacer(Modifier.height(10.dp))
            PosterToggle("显示角色头像", draft.showAvatars) { draft = draft.copy(showAvatars = it) }
            PosterToggle("显示角色名", draft.showRoleNames) { draft = draft.copy(showRoleNames = it) }
            if (draft.showAvatars || draft.showRoleNames) {
                PosterToggle("包含${petLabel}角色", draft.includePets) { draft = draft.copy(includePets = it) }
                if (defaults.roleNames.size == 2) {
                    PosterToggle("互换双人顺序", draft.swapDualRoles, defaults.roleNames.joinToString("  /  ")) {
                        draft = draft.copy(swapDualRoles = it)
                    }
                }
            }
            PosterToggle("本页画师鸣谢", draft.showCredits) { draft = draft.copy(showCredits = it) }
            PosterToggle("底部水印", draft.showWatermark) { draft = draft.copy(showWatermark = it) }
        }
    }
}

@Composable
private fun PosterOptionLabel(text: String) {
    Text(text, style = T.bodySm, fontWeight = FontWeight.Medium, color = OnMid,
        modifier = Modifier.padding(top = 18.dp, bottom = 8.dp))
}

@Composable
private fun PosterToggle(title: String, checked: Boolean, detail: String? = null, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, role = SemanticRole.Switch, onValueChange = change)
        .heightIn(min = 50.dp).padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = T.body, color = Paper)
            if (detail != null) Text(detail, style = T.bodySm, color = OnMid)
        }
        CompactSwitch(checked)
    }
    HairLine(color = OutlineSoft)
}
