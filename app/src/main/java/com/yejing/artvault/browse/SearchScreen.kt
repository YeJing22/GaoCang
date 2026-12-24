package com.yejing.artvault.browse

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.yejing.artvault.*
import com.yejing.artvault.Role
import com.yejing.artvault.ui.component.*

@Composable
internal fun MatchModeRow(mode: RoleMode, excluding: Boolean, change: (RoleMode?) -> Unit) {
    MatchControls(
        listOf("同框 AND", "任一 OR", "仅所选"),
        RoleMode.entries.indexOf(mode),
        excluding,
        setOperator = { change(RoleMode.entries[it]) },
        toggleExclusion = { change(if (excluding) mode else null) },
    )
}

internal fun Filter.pickRole(role: Role, exclude: Boolean): Filter {
    val (included, excluded) = toggleIncludeExclude(role.id, !exclude, roleIds, excludedRoleIds)
    return copy(
        roleIds = included,
        excludedRoleIds = excluded,
        excludePets = excludePets && !(role.pet && role.id in included),
    )
}

@Composable
internal fun RolePortrait(tax: Taxonomy, role: Role, modifier: Modifier = Modifier) {
    val file = tax.portrait(role)
    Box(modifier.clip(CircleShape).background(AccentC), contentAlignment = Alignment.Center) {
        Text(role.name.take(1), color = Accent, style = T.title)
        if (file != null) {
            AsyncImage(
                model = rememberFileImageModel(file),
                contentDescription = null,
                modifier = Modifier.fillMaxSize().background(CardBg),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

@Composable
private fun RoleTile(role: Role, tax: Taxonomy, f: Filter, click: () -> Unit) {
    val included = role.id in f.roleIds
    val excluded = role.id in f.excludedRoleIds
    val color = if (excluded) Warn else if (included) Accent else OnMid
    Column(
        Modifier
            .width(62.dp)
            .clip(RoundedCornerShape(7.dp))
            .semantics(mergeDescendants = true) {
                selected = included || excluded
                stateDescription = when {
                    excluded -> "排除"
                    included -> "包含"
                    else -> "未选"
                }
            }
            .clickable(onClick = click)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box {
            RolePortrait(
                tax,
                role,
                Modifier
                    .size(48.dp)
                    .border(2.dp, if (included || excluded) color else Color.Transparent, CircleShape)
                    .padding(3.dp),
            )
            if (included || excluded) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .size(17.dp)
                        .background(color, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Glyph(if (excluded) Mark.Cross else Mark.Check, Ink, 13.dp)
                }
            }
        }
        Text(
            role.name,
            style = T.micro,
            color = color,
            softWrap = false,
            modifier = Modifier.horizontalScroll(rememberScrollState()),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    filter: Filter,
    galleryScope: GalleryScope,
    onFilter: (Filter) -> Unit,
    onPage: (Int) -> Unit,
    onReset: () -> Unit,
    tax: Taxonomy,
    artists: ArtistBook,
    tags: TagBook,
    folders: FolderBook,
    presets: List<FilterPreset>,
    results: List<Art>,
    lib: Library,
    columns: Int,
    scopeLabel: String?,
    onClearScope: (() -> Unit)?,
    onOpen: (Int) -> Unit,
    onOpenFilter: () -> Unit,
    onClose: () -> Unit,
    onApply: () -> Unit,
    history: List<String>,
    onSubmitQuery: (String) -> Unit,
    onClearHistory: () -> Unit,
    selectedColorId: String?,
    onSelectColor: (String?) -> Unit,
    colorIndexing: Boolean,
    ocrIndexedCount: Int,
    onOpenVisionIndex: () -> Unit,
) {
    val focus = LocalFocusManager.current
    var excluding by remember { mutableStateOf(false) }
    var showPets by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf(false) }
    val people = remember(tax.roles) { tax.roles.filterNot { it.pet } }
    val pets = remember(tax.roles) { tax.roles.filter { it.pet } }
    val query = filter.query
    fun submit() {
        if (query.isNotBlank()) onSubmitQuery(query.trim())
        focus.clearFocus()
    }
    fun clear() {
        onReset()
        excluding = false
        preview = false
        focus.clearFocus()
    }
    val rolePicker: (Role) -> Unit = { onFilter(filter.pickRole(it, excluding)) }

    Column(Modifier.fillMaxSize().background(Ink).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
            Tool(Mark.Arrow, "退出搜索", click = onClose)
            Row(
                Modifier
                    .weight(1f)
                    .height(42.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(CardBg)
                    .padding(start = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Glyph(Mark.Search, Accent, 19.dp)
                BasicTextField(
                    value = query,
                    onValueChange = {
                        onFilter(filter.copy(query = it))
                        preview = it.isNotBlank()
                    },
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                    textStyle = T.bodySm.copy(color = Paper),
                    cursorBrush = SolidColor(Accent),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        submit()
                        preview = true
                    }),
                    decorationBox = { field ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (query.isBlank()) Text("角色、画师、标签或文字", style = T.bodySm, color = Muted)
                            field()
                        }
                    },
                )
                if (query.isNotEmpty()) {
                    Tool(Mark.Cross, "清除文字") {
                        onFilter(filter.copy(query = ""))
                        preview = false
                    }
                }
            }
            Tool(Mark.Filter, "全部筛选") {
                focus.clearFocus()
                onOpenFilter()
            }
        }
        SearchCriteria(filter, galleryScope, tax, artists, folders, scopeLabel, onClearScope, selectedColorId, onSelectColor, onFilter)
        if (preview) {
            if (query.isNotBlank()) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    tax.roles.filter { it.name.contains(query.trim(), true) }.take(3).forEach { role ->
                        StudioChoice(role.name, role.id in filter.roleIds) {
                            onFilter(filter.pickRole(role, excluding).copy(query = ""))
                            focus.clearFocus()
                        }
                    }
                    artists.all.filter { listOf(it.name).plus(it.aliases).any { n -> n.contains(query.trim(), true) } }
                        .take(3).forEach { artist ->
                            StudioChoice("画师 · " + artist.name, filter.artistId == artist.id) {
                                onFilter(filter.copy(artistId = artist.id, query = ""))
                                focus.clearFocus()
                            }
                        }
                    tags.all.filter { t -> (t.aliases + t.name).any { it.contains(query.trim(), true) } }
                        .take(3).forEach { tag ->
                            StudioChoice("#" + tag.name, tag.name in filter.tags) {
                                onFilter(
                                    filter.copy(
                                        tags = filter.tags + tag.name,
                                        excludedTags = filter.excludedTags - tag.name,
                                        query = "",
                                    )
                                )
                                focus.clearFocus()
                            }
                        }
                }
            }
            val grid = rememberLazyGridState()
            LaunchedEffect(filter, selectedColorId, scopeLabel) { grid.scrollToItem(0) }
            if (results.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(if (colorIndexing) "匹配颜色中…" else "没有符合条件的作品", style = T.body, color = Muted)
                }
            } else {
                LazyVerticalGrid(
                    GridCells.Fixed(columns),
                    state = grid,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(7.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    itemsIndexed(results, key = { _, art -> art.id }) { i, art ->
                        ArtCard(art, lib, onClick = { submit(); onOpen(i) })
                    }
                }
            }
        } else {
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(14.dp, 8.dp, 14.dp, 20.dp),
                verticalArrangement = Arrangement.spacedBy(11.dp),
            ) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("角色", color = Paper, style = T.titleSm, modifier = Modifier.weight(1f))
                        if (pets.isNotEmpty()) {
                            Text(
                                if (showPets) "收起附属" else "展开附属",
                                color = Accent,
                                style = T.label,
                                modifier = Modifier.clickable { showPets = !showPets }.padding(8.dp),
                            )
                        }
                        Text(
                            "按世界观",
                            color = OnMid,
                            style = T.label,
                            modifier = Modifier.clickable { onPage(1) }.padding(8.dp),
                        )
                    }
                    MatchModeRow(filter.roleMode, excluding) { next ->
                        excluding = next == null
                        if (next != null) onFilter(filter.copy(roleMode = next))
                    }
                }
                item {
                    PortraitGrid(people, tax, filter, rolePicker)
                }
                if (pets.isNotEmpty()) item {
                    val petIds = pets.mapTo(hashSetOf()) { it.id }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                val nextExclude = !filter.excludePets
                                onFilter(
                                    filter.copy(
                                        excludePets = nextExclude,
                                        requireAnyPet = if (nextExclude) false else filter.requireAnyPet,
                                        roleIds = if (nextExclude) filter.roleIds - petIds else filter.roleIds,
                                    )
                                )
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("不含附属角色", style = T.bodySm, color = OnMid, modifier = Modifier.weight(1f))
                        CompactSwitch(filter.excludePets)
                    }
                    if (showPets) PortraitGrid(pets, tax, filter, rolePicker)
                }
                item {
                    HairLine(color = OutlineSoft)
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("画师与日期" to 0, "标签" to 2, "高级筛选" to 3).forEach { (label, page) ->
                            StudioChoice(label, false, Modifier.weight(1f)) { onPage(page) }
                        }
                    }
                }
                if (presets.isNotEmpty()) item {
                    Text("常用组合", style = T.titleSm, color = Paper)
                    FlowRow(
                        Modifier.fillMaxWidth().padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        presets.forEach { p ->
                            StudioChoice(p.name, filter.copy(sort = Sort()) == p.filter.copy(sort = Sort())) {
                                onFilter(p.filter.copy(sort = filter.sort))
                                excluding = false
                            }
                        }
                    }
                }
                if (history.isNotEmpty()) item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("最近搜索", style = T.titleSm, color = Paper, modifier = Modifier.weight(1f))
                        Text(
                            "清空",
                            style = T.label,
                            color = Muted,
                            modifier = Modifier.clickable(onClick = onClearHistory).padding(8.dp),
                        )
                    }
                    FlowRow(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        history.take(8).forEach { h ->
                            StudioChoice(h, false) {
                                onFilter(filter.copy(query = h))
                                preview = true
                            }
                        }
                    }
                }
                item {
                    Text(if (colorIndexing) "正在匹配颜色…" else "颜色", style = T.titleSm, color = Paper)
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
                        VisionColor.PRESET_SWATCHES.forEach { sw ->
                            val chosen = selectedColorId == sw.id
                            Box(
                                Modifier
                                    .size(43.dp)
                                    .semantics {
                                        contentDescription = sw.label
                                        selected = chosen
                                    }
                                    .clickable { onSelectColor(if (chosen) null else sw.id) }
                                    .padding(4.dp)
                                    .border(if (chosen) 2.dp else 1.dp, if (chosen) Accent else Outline, CircleShape)
                                    .padding(4.dp)
                                    .background(Color(sw.rgb or 0xFF000000.toInt()), CircleShape),
                            )
                        }
                    }
                    Text(
                        if (ocrIndexedCount == 0) "建立图片文字索引 ›" else "管理文字与颜色索引 ›",
                        color = Accent,
                        style = T.bodySm,
                        modifier = Modifier.clickable(onClick = onOpenVisionIndex).padding(vertical = 9.dp),
                    )
                }
            }
        }
        HairLine(color = OutlineSoft)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("重置", style = T.bodySm, color = OnMid, modifier = Modifier.clickable { clear() }.padding(10.dp))
            StudioChoice(if (preview) "改条件" else "预览", false) {
                preview = !preview
                focus.clearFocus()
            }
            Box(
                Modifier
                    .weight(1f)
                    .height(44.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(Accent)
                    .clickable {
                        submit()
                        onApply()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text("查看 ${results.size} 件", color = OnAccent, style = T.bodySm, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun SearchCriteria(
    f: Filter,
    galleryScope: GalleryScope,
    tax: Taxonomy,
    artists: ArtistBook,
    folders: FolderBook,
    scope: String?,
    clearScope: (() -> Unit)?,
    color: String?,
    setColor: (String?) -> Unit,
    update: (Filter) -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(start = 14.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        val label = if (f.hasExplicitKind) f.kind.label else galleryScope.label
        RoleSelector(label, Modifier.widthIn(max = 94.dp), active = f.hasExplicitKind,
            description = "搜索范围，$label", width = 228.dp) {
            listOf(RoleOption("跟随图库 · ${galleryScope.label}", !f.hasExplicitKind) { update(f.chooseKind(null)) }) +
                listOf(KindFilter.Artwork, KindFilter.Showcase, KindFilter.NonArt, KindFilter.All).map { kind ->
                    RoleOption(kind.label, f.hasExplicitKind && f.kind == kind,
                        detail = if (kind == KindFilter.Showcase) "稿件与星标副库" else null) {
                        update(f.chooseKind(kind))
                    }
                }
        }
        CriteriaStrip(
            f,
            tax,
            artists,
            folders,
            color,
            { setColor(null) },
            update,
            modifier = Modifier.weight(1f).padding(start = 6.dp),
            showQuery = false,
            showKind = false,
        ) {
            if (scope != null && clearScope != null) StudioChoice("$scope ×", true, onClick = clearScope)
        }
    }
}

@Composable
internal fun PortraitGrid(roles: List<Role>, tax: Taxonomy, filter: Filter, choose: (Role) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val cols = (maxWidth / 72.dp).toInt().coerceIn(3, 6)
        Column {
            roles.chunked(cols).forEach { row ->
                Row(Modifier.fillMaxWidth()) {
                    row.forEach { role ->
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            RoleTile(role, tax, filter) { choose(role) }
                        }
                    }
                    repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}
