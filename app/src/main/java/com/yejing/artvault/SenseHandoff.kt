package com.yejing.artvault

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** 屏幕取字锁定的精准回填目标：决定识别返回后落到哪张稿或哪份正在填写的草稿。 */
sealed interface SenseTarget {
    val label: String

    /** 详情页点「记此稿」：识别返回后直进该稿编辑页 */
    data class DetailArt(val artId: String, override val label: String) : SenseTarget

    /** 编辑页点「屏幕取字」：识别返回后原地无损回填当前开着的编辑表单 */
    data class EditForm(val artId: String, override val label: String) : SenseTarget

    /** 建档页点「屏幕取字」：识别返回后原地无损回填对应件次的建档草稿 */
    data class CaptureDraft(val workKey: String, override val label: String) : SenseTarget
}

/** 当前稿仓前台停留的上下文，供灵动取字胶囊展示对应快捷按钮。 */
sealed interface SenseUiContext {
    data object None : SenseUiContext
    data class Detail(val artId: String, val label: String) : SenseUiContext
    data class Edit(val artId: String, val label: String) : SenseUiContext
    data class Capture(val workKey: String, val label: String) : SenseUiContext
}

/** 投递给当前在栈建档/编辑表单的原地回填事件。 */
data class SenseFormFillEvent(
    val seq: Long,
    val target: SenseTarget,
    val draft: SenseDraft,
)

/**
 * 无障碍服务 ⇄ 界面 的交接枢纽。
 *
 * 支持三条路径：
 * 1. **建档/编辑页内一键取字**（主路径）：表单内点「屏幕取字」自动拉起并瞄准当前草稿，
 *    去米画师点灵动胶囊「取字」后直接原地无损回填，不丢已选世界观/角色/标签。
 * 2. **详情页先记再取**：在详情页展开灵动胶囊点「记此稿」，去米画师抓完直进该稿编辑页。
 * 3. **外部直接取字**：未瞄准目标时，拉回稿仓弹底部抽屉选「填入当前表单 / 套用到已有 / 新建一稿」。
 */
object SenseHandoff {

    /** 服务侧订阅状态变化，实时刷新灵动胶囊文案、状态点与主题色，无需轮询 */
    @Volatile
    var onStateChange: (() -> Unit)? = null

    /** 非空 = 刚识别到一屏，Root 应消费并路由到目标表单或确认面板 */
    var draft by mutableStateOf<SenseDraft?>(null)

    /** 每次取字单调递增：即使连续两次识别到相同内容（data class 相等），也能确保重新唤醒界面 */
    var draftSeq by mutableLongStateOf(0L)
        private set

    /** 投递给当前已打开的 CaptureScreen / EditScreen 的原地回填事件 */
    var formFillEvent by mutableStateOf<SenseFormFillEvent?>(null)
        private set

    private var fillSeq = 0L

    fun postDraft(d: SenseDraft) {
        draft = d
        draftSeq++
    }

    fun deliverToForm(target: SenseTarget, d: SenseDraft) {
        fillSeq++
        formFillEvent = SenseFormFillEvent(fillSeq, target, d)
    }

    fun consumeFormFill(seq: Long) {
        if (formFillEvent?.seq == seq) {
            formFillEvent = null
        }
    }

    /** 稿仓是否在前台 */
    private var _appVisible by mutableStateOf(false)
    var appVisible: Boolean
        get() = _appVisible
        set(v) {
            if (_appVisible != v) {
                _appVisible = v
                onStateChange?.invoke()
            }
        }

    /** 灵动胶囊当前是否在屏幕上可见（由 ScreenSenseService 维护） */
    var islandVisible by mutableStateOf(false)

    /** 若本次是由建档/编辑页临时唤出（原本收起着），保存退出表单后可自动收起 */
    var autoHideAfterForm by mutableStateOf(false)

    /** 稿仓当前前台页面上下文 */
    private var _uiContext by mutableStateOf<SenseUiContext>(SenseUiContext.None)
    var uiContext: SenseUiContext
        get() = _uiContext
        set(v) {
            if (_uiContext != v) {
                _uiContext = v
                onStateChange?.invoke()
            }
        }

    /** 详情页正在看的稿件 ID（兼容旧读取路径） */
    val uiArtId: String?
        get() = when (val ctx = _uiContext) {
            is SenseUiContext.Detail -> ctx.artId
            else -> null
        }

    /** 已瞄准、等待米画师取字后回填的目标 */
    var armedTarget by mutableStateOf<SenseTarget?>(null)
        private set

    @Volatile
    private var targetAt: Long = 0L

    /** 瞄准超时：15 分钟未抓屏自动过期，避免隔天误填入旧目标 */
    private const val TTL_MS = 15 * 60 * 1000L

    fun arm(target: SenseTarget, temporary: Boolean = false) {
        armedTarget = target
        targetAt = System.currentTimeMillis()
        if (temporary) autoHideAfterForm = true
        onStateChange?.invoke()
    }

    fun arm(artId: String, label: String = "当前稿件") {
        arm(SenseTarget.DetailArt(artId, label))
    }

    fun activeTarget(): SenseTarget? {
        val cur = armedTarget ?: return null
        if (System.currentTimeMillis() - targetAt > TTL_MS) {
            armedTarget = null
            targetAt = 0L
            onStateChange?.invoke()
            return null
        }
        return cur
    }

    /** 取出并清掉已瞄准目标；过期 / 未设置返回 null */
    fun takeTarget(): SenseTarget? {
        val cur = activeTarget() ?: return null
        armedTarget = null
        targetAt = 0L
        onStateChange?.invoke()
        return cur
    }

    /** 放弃或离开对应表单时清除瞄准 */
    fun clearTarget(onlyIf: ((SenseTarget) -> Boolean)? = null) {
        val cur = armedTarget ?: return
        if (onlyIf != null && !onlyIf(cur)) return
        armedTarget = null
        targetAt = 0L
        onStateChange?.invoke()
    }
}
