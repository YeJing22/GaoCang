package com.yejing.artvault

import androidx.compose.runtime.compositionLocalOf

internal enum class BatchFlag { Star, Reference }

val LocalAutoPlayGif = compositionLocalOf { true }
val LocalHidePrices = compositionLocalOf { false }
val LocalShowCardTitle = compositionLocalOf { true }
val LocalShowFilmstrip = compositionLocalOf { true }
val LocalExpandVersions = compositionLocalOf<((Art) -> Unit)?> { null }
internal data class ConvertRequest(
    val targets: List<Art>,
    val toArtwork: Boolean,
)

val LocalOpenPoster = compositionLocalOf<((List<Art>, Filter) -> Unit)?> { null }
internal val LocalConvertSelection = compositionLocalOf<((ConvertRequest) -> Unit)?> { null }
internal val LocalBatchFlag = compositionLocalOf<((List<Art>, BatchFlag, Boolean) -> Unit)?> { null }

internal data class UndoState(val opId: String, val label: String)

internal data class FolderSnap(
    val folderId: String?,
    val nonArt: Boolean,
    val openArtId: String?,
    val grid: GridSession,
)

/** 全屏二级/三级页不可变快照路由：携带层级深度 [rank]，保证任意跨级进出都是严丝合缝的双向推拉，且页内翻页不改变路由 key */
internal sealed interface OverlaySnap {
    val routeKey: String
    val rank: Int
    data class LinkPicker(val srcIds: List<String>) : OverlaySnap {
        override val routeKey = "linkPicker"
        override val rank = 170
    }
    data object History : OverlaySnap {
        override val routeKey = "history"
        override val rank = 150
    }
    data object Trash : OverlaySnap {
        override val routeKey = "trash"
        override val rank = 140
    }
    data object Quarantine : OverlaySnap {
        override val routeKey = "quarantine"
        override val rank = 20
    }
    data class Assign(val targets: List<Art>) : OverlaySnap {
        override val routeKey = "assign"
        override val rank = 130
    }
    data class Edit(val artId: String) : OverlaySnap {
        override val routeKey = "edit:$artId"
        override val rank = 120
    }
    data class Capture(val items: List<MediaItem>, val isNewDerived: Boolean, val sourceId: String?) : OverlaySnap {
        override val routeKey = "capture"
        override val rank = 110
    }
    data object Media : OverlaySnap {
        override val routeKey = "media"
        override val rank = 100
    }
    data class LinksTop(val artId: String) : OverlaySnap {
        override val routeKey = "linksTop:$artId"
        override val rank = 90
    }
    data class Linked(val artId: String, val session: DetailSession) : OverlaySnap {
        override val routeKey = "linked:$artId"
        override val rank = 80
    }
    data class Links(val artId: String) : OverlaySnap {
        override val routeKey = "links:$artId"
        override val rank = 70
    }
    data class RoleGraph(val focusRoleId: String?, val initWorldId: String?) : OverlaySnap {
        override val routeKey = "roleGraph:${focusRoleId.orEmpty()}|${initWorldId.orEmpty()}"
        override val rank = 60
    }
    data class Role(val roleId: String, val openArtId: String?, val page: RolePageState) : OverlaySnap {
        override val routeKey = "role:$roleId"
        override val rank = 50
    }
    data class World(val worldId: String?) : OverlaySnap {
        override val routeKey = "world:${worldId ?: "UNASSIGNED"}"
        override val rank = 40
    }
    data class Artist(val artistId: String, val openArtId: String?, val grid: GridSession) : OverlaySnap {
        override val routeKey = "artist:$artistId"
        override val rank = 30
    }
    /** 注意：routeKey 固定为 "detail"，绝不含 detailId —— 页内左右滑切上下张由 HorizontalPager 处理，不触发外层整屏转场 */
    data class Detail(val activeArtId: String) : OverlaySnap {
        override val routeKey = "detail"
        override val rank = 20
    }
    data object Search : OverlaySnap {
        override val routeKey = "search"
        override val rank = 10
    }
    data object Similar : OverlaySnap {
        override val routeKey = "similar"
        override val rank = 10
    }
    data object VisionIndex : OverlaySnap {
        override val routeKey = "visionIndex"
        override val rank = 25
    }
    data object CardDisplay : OverlaySnap {
        override val routeKey = "cardDisplay"
        override val rank = 35
    }
    data object Doctor : OverlaySnap {
        override val routeKey = "doctor"
        override val rank = 65
    }
    data object Backups : OverlaySnap {
        override val routeKey = "backups"
        override val rank = 45
    }
    data object MirrorPreview : OverlaySnap {
        override val routeKey = "mirrorPreview"
        override val rank = 35
    }
    data object MirrorRules : OverlaySnap {
        override val routeKey = "mirrorRules"
        override val rank = 40
    }
    data class Poster(val request: PosterRequest) : OverlaySnap {
        override val routeKey = "poster"
        override val rank = 135
    }
}

/** 顶层只决定哪一层获得返回。浮窗、多选与预览仍由各自的局部 BackHandler 优先处理。 */
internal data class AppRouter(
    val tab: Int,
    val overlay: OverlaySnap?,
    val dialog: Dialog?,
    val folder: FolderSnap?,
    val reviewing: Boolean,
    val picking: Boolean,
) {
    enum class Dialog { Delete, Export, Merge, Convert, Filter, Directory, Scan }
    enum class Layer { Dialog, Screen, FolderDetail, Folder, Review, Pick, Home, System }

    val overlayOpen get() = dialog != null || overlay != null || folder != null
    fun backLayer(): Layer = when {
        dialog != null -> Layer.Dialog
        overlay != null -> Layer.Screen
        folder?.openArtId != null -> Layer.FolderDetail
        folder != null -> Layer.Folder
        tab == 2 && reviewing -> Layer.Review
        tab == 0 && picking -> Layer.Pick
        tab != 0 -> Layer.Home
        else -> Layer.System
    }
}

/** 打开媒体选择器的意图：合为单一状态，避免新旧状态漏复位 */
internal sealed interface MediaMode {
    data object NewArtwork : MediaMode
    data class AddVersion(val artId: String) : MediaMode
    data class NewDerived(val sourceId: String) : MediaMode
}

/** 通用「点一张稿」选择态（屏幕取字套用 / 制品关联原稿 / 选库内已有稿转为制品 / 拆出版本合并至其他稿件） */
internal data class PickArt(
    val mode: Mode,
    val artId: String = "",
    val verIds: List<String> = emptyList(),
) {
    enum class Mode { Apply, Link, AdoptDerived, MoveVersions, Append }
}

/**
 * 文件夹二级页与筛选面板共用的类型锁定规则（单一真相来源）：
 * - 非稿件分类（含系统与自定义）锁为 [KindFilter.All]（展示该目录内全部作品）
 * - 副库未分类锁为 [KindFilter.NonArt]
 * - 稿库未分类锁为 [KindFilter.Artwork]
 * - 普通稿库文件夹返回 null（默认 [KindFilter.Artwork]）
 */
internal fun folderLockedKind(folderId: String?, nonArt: Boolean, folders: FolderBook): KindFilter? {
    val folder = folderId?.let(folders::byId)
    return when {
        folder?.isNonArt == true -> KindFilter.All
        folderId == null && nonArt -> KindFilter.NonArt
        folderId == null -> KindFilter.Artwork
        else -> null
    }
}

/** 主界面视角与显式类型筛选统一口径：未显式指定类型时按顶栏视角收窄，显式指定类型（含仅稿件）时直接按该类型生效。 */
internal fun resolveHomeSourceAndFilter(
    source: List<Art>,
    allArts: List<Art>,
    galleryScope: GalleryScope,
    filter: Filter,
    referenceIds: Set<String>? = null,
): Pair<List<Art>, Filter> = if (filter.hasExplicitKind) {
    source to filter
} else {
    source.filterByGalleryScope(galleryScope, allArts, referenceIds) to filter.copy(
        kind = if (galleryScope == GalleryScope.SubLibrary) KindFilter.NonArt else KindFilter.All,
        explicitKind = false,
    )
}
