package com.yejing.artvault

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import coil.compose.AsyncImage
import com.yejing.artvault.ui.component.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.time.LocalDate

internal class PortraitLibrary(private val store: PortraitStore) {
    private val pending = Mutex()
    private val books = mutableStateMapOf<String, PortraitWheel>()
    private val errors = mutableStateMapOf<String, Boolean>()
    fun current(id: String) = books[id] ?: PortraitWheel()
    fun broken(id: String) = errors[id] == true
    fun source(id: String) = current(id).selection?.let { store.file(id, it) }
    fun candidate(id: String) = store.candidate(id)
    fun file(id: String, name: String) = store.file(id, name)

    suspend fun refresh(roles: List<Role>) = pending.withLock {
        val today = LocalDate.now()
        val loaded = withContext(Dispatchers.IO) {
            roles.associate { role ->
                role.id to runCatching {
                    val before = store.load(role.id)
                    val after = before.refresh(today, PortraitStore.launch)
                    if (before != after) check(store.save(role.id, after))
                    after
                }.getOrNull()
            }
        }
        loaded.forEach { (id, state) ->
            errors[id] = state == null
            if (state != null) books[id] = state
        }
    }

    suspend fun edit(id: String, modify: (PortraitWheel) -> PortraitWheel): Boolean = pending.withLock {
        val next = withContext(Dispatchers.IO) {
            runCatching {
                val before = store.load(id)
                val changed = modify(before).refresh(LocalDate.now(), PortraitStore.launch, advance = false)
                check(store.save(id, changed))
                changed
            }.getOrNull()
        } ?: return@withLock false
        books[id] = next
        true
    }
}

internal val LocalPortraits = staticCompositionLocalOf<PortraitLibrary?> { null }

/** 读取角色当前生效头像：优先本机轮换候选，未选或无候选时回退库内原头像。 */
@Composable
internal fun Taxonomy.portrait(role: Role): File? =
    LocalPortraits.current?.source(role.id) ?: avatarFile(role)

@Composable
internal fun rememberPortraits(root: File?, tax: Taxonomy?): PortraitLibrary? {
    val ctx = LocalContext.current
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val library = remember(root) { root?.let { PortraitLibrary(PortraitStore(ctx.filesDir, it)) } }
    LaunchedEffect(library, tax?.roles, lifecycle) {
        if (library != null && tax != null) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                library.refresh(tax.roles)
                val now = java.time.ZonedDateTime.now()
                val midnight = now.toLocalDate().plusDays(1).atStartOfDay(now.zone)
                delay(java.time.Duration.between(now, midnight).toMillis().coerceAtLeast(500L))
            }
        }
    }
    return library
}

@Composable
internal fun PortraitStudio(
    tax: Taxonomy,
    role: Role,
    arts: List<Art>,
    lib: Library,
    onAlbum: (Boolean) -> Unit,
    onCrop: (Uri) -> Unit,
    close: () -> Unit,
) {
    val library = LocalPortraits.current ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val wheel = library.current(role.id)
    var selected by remember(role.id, wheel.selection) { mutableStateOf(wheel.selection) }
    fun change(transform: (PortraitWheel) -> PortraitWheel) {
        scope.launch {
            if (!library.edit(role.id, transform)) toast(ctx, "候选保存失败，原设置已保留")
            selected = library.current(role.id).selection
        }
    }
    val sources = remember(role.id, arts) {
        arts.filter { role.id in it.roleIds && it.versions.isNotEmpty() }
            .sortedByDescending { Dates.sortKey(it.receivedAt) }
    }
    var pickingVersionOf by remember(role.id) { mutableStateOf<Art?>(null) }
    if (LocalPageActive.current) BackHandler(onBack = close)
    Column(Modifier.fillMaxSize().background(Ink).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(54.dp), verticalAlignment = Alignment.CenterVertically) {
            Tool(Mark.Arrow, "返回角色", click = close)
            Text("头像轮换", color = Paper, style = T.titleSm, modifier = Modifier.weight(1f))
            Text(
                "更换原头像",
                color = Accent,
                style = T.bodySm,
                modifier = Modifier.clickable { onAlbum(false) }.padding(12.dp),
            )
        }
        if (library.broken(role.id)) {
            Text("暂时无法读取候选，已保留原档案。", style = T.body, color = Warn, modifier = Modifier.padding(16.dp))
            return@Column
        }
        LazyVerticalGrid(
            GridCells.Fixed(4),
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        com.yejing.artvault.browse.RolePortrait(tax, role, Modifier.size(78.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(role.name, style = T.titleSm, color = Paper)
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (wheel.files.isNotEmpty()) {
                                    StudioChoice("换一张", false) { change { it.next() } }
                                    StudioChoice(if (wheel.pinned) "恢复轮换" else "暂时固定", wheel.pinned) {
                                        change { it.copy(pinned = !it.pinned) }
                                    }
                                } else {
                                    Text("从下方作品或相册添加候选", style = T.label, color = OnMid)
                                }
                            }
                        }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PortraitPeriod.entries.forEach { period ->
                            StudioChoice(period.title, wheel.period == period) {
                                change { it.copy(period = period, pinned = false) }
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("本机候选", style = T.titleSm, color = Paper, modifier = Modifier.weight(1f))
                        Text(
                            "从相册添加",
                            color = Accent,
                            style = T.bodySm,
                            modifier = Modifier.clickable { onAlbum(true) }.padding(9.dp),
                        )
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        (listOf<String?>(null) + wheel.files).forEach { name ->
                            val file = name?.let { library.file(role.id, it) } ?: tax.avatarFile(role)
                            val active = name == selected
                            Column(
                                Modifier.clickable {
                                    selected = name
                                    change { it.pick(name) }
                                },
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Box(
                                    Modifier
                                        .size(62.dp)
                                        .border(2.dp, if (active) Accent else Outline, CircleShape)
                                        .padding(4.dp)
                                        .clip(CircleShape)
                                        .background(AccentC),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (file != null) {
                                        AsyncImage(
                                            rememberFileImageModel(file),
                                            "选择头像",
                                            Modifier.fillMaxSize(),
                                            contentScale = ContentScale.Crop,
                                        )
                                    } else {
                                        Text(role.name.take(1), style = T.title, color = Accent)
                                    }
                                }
                                Text(
                                    if (name == null) "原头像" else if (active) "使用中" else "候选",
                                    color = if (active) Accent else Muted,
                                    style = T.micro,
                                )
                            }
                        }
                    }
                    selected?.let { name ->
                        Text(
                            "移除这张候选",
                            style = T.bodySm,
                            color = Warn,
                            modifier = Modifier.clickable { change { it.remove(name) } }.padding(vertical = 8.dp),
                        )
                    }
                    HairLine(color = OutlineSoft)
                    Text("从作品中裁剪", style = T.titleSm, color = Paper)
                }
            }
            items(sources, key = { it.id }) { art ->
                val pv = art.primary ?: return@items
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(.75f)
                        .clip(RoundedCornerShape(6.dp))
                        .background(CardBg)
                        .clickable {
                            if (art.versions.size > 1) {
                                pickingVersionOf = art
                            } else {
                                val file = lib.image(pv)
                                if (file.isFile) onCrop(Uri.fromFile(file)) else toast(ctx, "本地预览不可用")
                            }
                        },
                ) {
                    AsyncImage(
                        lib.thumb(pv),
                        art.title,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit,
                    )
                    if (art.versions.size > 1) {
                        Text(
                            "${art.versions.size}版",
                            style = T.micro,
                            color = OnAccent,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(4.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(Ink60)
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }
            }
        }
    }

    pickingVersionOf?.let { art ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pickingVersionOf = null },
            containerColor = CardBg,
            shape = RoundedCornerShape(20.dp),
            title = {
                Text(
                    art.title.ifBlank { "选择版本" } + " · ${art.versions.size} 版",
                    style = T.titleSm,
                    color = Paper,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            },
            text = {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    modifier = Modifier.heightIn(max = 360.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(art.versions, key = { it.id }) { ver ->
                        Column(
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(Ink)
                                .clickable {
                                    pickingVersionOf = null
                                    val file = lib.image(ver)
                                    if (file.isFile) onCrop(Uri.fromFile(file)) else toast(ctx, "本地预览不可用")
                                }
                                .padding(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            AsyncImage(
                                lib.thumb(ver),
                                ver.label,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(.8f)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(CardBg),
                                contentScale = ContentScale.Fit,
                            )
                            Text(
                                ver.label.ifBlank { if (ver.isPrimary) "主图" else "版本" },
                                style = T.micro,
                                color = if (ver.isPrimary) Accent else OnMid,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { pickingVersionOf = null }) {
                    Text("取消", color = Muted)
                }
            },
        )
    }
}
