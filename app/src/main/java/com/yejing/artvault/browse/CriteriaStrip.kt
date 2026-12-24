package com.yejing.artvault.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.unit.dp
import com.yejing.artvault.*
import com.yejing.artvault.Role
import com.yejing.artvault.ui.component.*

/** 搜索与图库共用的已选条件胶囊条（支持带角色头像，单点即可单独撤回某一项）。 */
@Composable
internal fun CriteriaStrip(
    filter: Filter,
    tax: Taxonomy,
    artists: ArtistBook,
    folders: FolderBook,
    colorId: String?,
    onClearColor: () -> Unit,
    onChange: (Filter) -> Unit,
    modifier: Modifier = Modifier,
    showQuery: Boolean = true,
    showKind: Boolean = true,
    prefix: @Composable RowScope.() -> Unit = {},
) {
    val hidePrices = LocalHidePrices.current
    val f = filter
    val scroll = rememberScrollState()
    Row(
        modifier
            .scrollHint(scroll, style = ScrollHintStyle.EdgeArrows)
            .horizontalScroll(scroll)
            .padding(end = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        prefix()
        if (showKind && f.hasExplicitKind) Term(f.kind.label) { onChange(f.chooseKind(null)) }
        if (showQuery && f.query.isNotBlank()) Term("“${f.query.trim()}”") { onChange(f.copy(query = "")) }
        if (f.roleIds.size > 1 || (f.roleMode == RoleMode.Only && f.roleIds.isNotEmpty())) {
            Text(f.roleMode.short, color = OnMid, style = T.label)
        }
        f.roleIds.forEach { id ->
            val role = tax.roles.firstOrNull { it.id == id }
            Term(role?.name ?: "角色", role = role, tax = tax) { onChange(f.copy(roleIds = f.roleIds - id)) }
        }
        f.excludedRoleIds.forEach { id ->
            Term(tax.roleName(id) ?: "角色", true, tax.roles.firstOrNull { it.id == id }, tax) {
                onChange(f.copy(excludedRoleIds = f.excludedRoleIds - id))
            }
        }
        if (f.excludePets) Term("无附属", true) { onChange(f.copy(excludePets = false)) }
        if (f.requireAnyPet) Term("含附属") { onChange(f.copy(requireAnyPet = false)) }
        if (f.artistId != null) {
            Term(
                if (f.artistId == SELF_MADE_ARTIST) "自制" else artists.byId(f.artistId)?.name ?: "画师档案缺失"
            ) { onChange(f.copy(artistId = null)) }
        }
        if (f.tags.size > 1) Text(if (f.matchAllTags) "全含" else "任一", color = OnMid, style = T.label)
        f.tags.forEach { name -> Term("#$name") { onChange(f.copy(tags = f.tags - name)) } }
        f.excludedTags.forEach { name ->
            Term("排除 #$name", true) { onChange(f.copy(excludedTags = f.excludedTags - name)) }
        }
        if (f.worldId != null) Term(tax.worldName(f.worldId) ?: "世界观") { onChange(f.copy(worldId = null)) }
        if (f.folderId != null) Term(folders.byId(f.folderId)?.name ?: "未分类") { onChange(f.copy(folderId = null)) }
        f.excludedFolderIds.forEach { id ->
            Term("排除 " + (folders.byId(id)?.name ?: "未分类"), true) {
                onChange(f.copy(excludedFolderIds = f.excludedFolderIds - id))
            }
        }
        if (f.priceMin != null || f.priceMax != null) {
            val value = when {
                hidePrices -> "价格"
                f.priceMin == f.priceMax -> "¥${f.priceMin}"
                f.priceMin == null -> "≤ ¥${f.priceMax}"
                f.priceMax == null -> "≥ ¥${f.priceMin}"
                else -> "¥${f.priceMin}–${f.priceMax}"
            }
            Term(value) { onChange(f.copy(priceMin = null, priceMax = null)) }
        }
        if (f.dateFrom != null || f.dateTo != null) {
            val value = when {
                f.dateFrom == f.dateTo -> f.dateFrom.orEmpty()
                f.dateFrom == null -> "截至 ${f.dateTo}"
                f.dateTo == null -> "自 ${f.dateFrom}"
                else -> "${f.dateFrom} 至 ${f.dateTo}"
            }
            Term(value) { onChange(f.copy(dateFrom = null, dateTo = null)) }
        }
        if (f.starredOnly) Term("星标") { onChange(f.copy(starredOnly = false)) }
        f.gaps.forEach { gap -> Term(gap.label) { onChange(f.copy(gaps = f.gaps - gap)) } }
        VisionColor.swatchById(colorId)?.let { swatch -> Term(swatch.label, remove = onClearColor) }
        f.ruleGroups.ruleSections().forEach { section ->
            Term(section.title, section.group.exclude) {
                onChange(f.copy(ruleGroups = f.ruleGroups.filterIndexed { i, _ -> section.index != i }))
            }
        }
    }
}

@Composable
private fun Term(
    name: String,
    negative: Boolean = false,
    role: Role? = null,
    tax: Taxonomy? = null,
    remove: () -> Unit,
) {
    val color = if (negative) Warn else Accent
    Row(
        Modifier
            .heightIn(min = 36.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(if (negative) WarnC else AccentC)
            .clearAndSetSemantics {
                contentDescription = if (negative) "取消排除 $name" else "移除条件 $name"
                onClick { remove(); true }
            }
            .clickable(onClick = remove)
            .padding(start = if (role == null) 11.dp else 5.dp, end = 9.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (role != null && tax != null) RolePortrait(tax, role, Modifier.size(25.dp))
        if (negative) Glyph(Mark.Omit, Warn, 14.dp)
        Text(
            name,
            style = T.label,
            color = color,
            modifier = Modifier.widthIn(max = 185.dp).horizontalScroll(rememberScrollState()),
        )
        Glyph(Mark.Cross, color, 13.dp)
    }
}
