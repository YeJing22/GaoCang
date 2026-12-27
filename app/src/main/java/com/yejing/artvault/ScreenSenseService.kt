package com.yejing.artvault

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 屏幕取字（无障碍）：
 * 1. **纯手动触发**，只在用户点击「取字」时读取一次当前屏文本，不监听输入、不后台轮询；
 * 2. **主题联动灵动岛胶囊**（`TYPE_ACCESSIBILITY_OVERLAY`，无需额外悬浮窗权限）：
 *    点击药丸展开功能条（取字 / 回稿仓 / 隐藏 / 记此稿 / 瞄准本页），点外部自动缩回；
 * 3. **原地反馈**：识别结果与提示直接播报在灵动胶囊内，彻底规避国产 ROM 拦截服务 Toast。
 */
class ScreenSenseService : AccessibilityService() {

    companion object {
        /** 服务是否已被用户在系统设置里启用。注意不能用进程内变量判断（进程随时会被回收） */
        fun isEnabled(ctx: Context): Boolean {
            val cm = ctx.getSystemService(Context.ACCESSIBILITY_SERVICE) as? android.view.accessibility.AccessibilityManager
                ?: return false
            val want = ComponentName(ctx, ScreenSenseService::class.java)
            return cm.getEnabledAccessibilityServiceList(android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                .any { info ->
                    val si = info.resolveInfo?.serviceInfo ?: return@any false
                    si.packageName == want.packageName && si.name == want.className
                }
        }

        fun openSettings(ctx: Context) {
            runCatching {
                ctx.startActivity(
                    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }.onFailure {
                Toast.makeText(ctx, "打不开无障碍设置，请到「设置 → 辅助功能」里手动开", Toast.LENGTH_LONG).show()
            }
        }

        const val ACTION_SHOW_BALL = "com.yejing.artvault.action.SHOW_SENSE_BALL"
        const val ACTION_HIDE_BALL = "com.yejing.artvault.action.HIDE_SENSE_BALL"
        const val ACTION_SYNC_THEME = "com.yejing.artvault.action.SYNC_SENSE_THEME"
        private const val EXTRA_TEMPORARY = "temporary"

        fun requestShowBall(ctx: Context, temporary: Boolean = false) {
            ctx.sendBroadcast(
                Intent(ACTION_SHOW_BALL)
                    .setPackage(ctx.packageName)
                    .putExtra(EXTRA_TEMPORARY, temporary),
            )
        }

        fun requestHideBall(ctx: Context) {
            ctx.sendBroadcast(Intent(ACTION_HIDE_BALL).setPackage(ctx.packageName))
        }

        fun syncTheme(ctx: Context) {
            ctx.sendBroadcast(Intent(ACTION_SYNC_THEME).setPackage(ctx.packageName))
        }

        private const val KEEP = 5
    }

    private var island: SenseIslandView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var centerXPx: Int = 0
    private var anchorYPx: Int = 0
    private val mainHandler = Handler(Looper.getMainLooper())
    private var inFeedback: Boolean = false
    private val resetFeedback = Runnable {
        inFeedback = false
        renderCollapsed(animate = true)
    }

    private var receiverRegistered = false
    private val commandReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_SHOW_BALL -> {
                    val temp = intent.getBooleanExtra(EXTRA_TEMPORARY, false)
                    if (!temp) SenseHandoff.autoHideAfterForm = false
                    showIsland()
                    renderCollapsed(animate = true)
                }
                ACTION_HIDE_BALL -> {
                    SenseHandoff.autoHideAfterForm = false
                    hideIsland()
                }
                ACTION_SYNC_THEME -> applyCurrentTheme()
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        SenseHandoff.onStateChange = { mainHandler.post { syncIslandState() } }
        if (!receiverRegistered) {
            runCatching {
                val filter = IntentFilter().apply {
                    addAction(ACTION_SHOW_BALL)
                    addAction(ACTION_HIDE_BALL)
                    addAction(ACTION_SYNC_THEME)
                }
                ContextCompat.registerReceiver(
                    this,
                    commandReceiver,
                    filter,
                    ContextCompat.RECEIVER_NOT_EXPORTED,
                )
                receiverRegistered = true
            }
        }
        showIsland()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // 刻意空着：严格按需手动点「取字」才读取当前屏，不做后台常驻监听
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        teardown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        teardown()
        super.onDestroy()
    }

    private fun teardown() {
        SenseHandoff.onStateChange = null
        mainHandler.removeCallbacks(resetFeedback)
        inFeedback = false
        if (receiverRegistered) {
            runCatching { unregisterReceiver(commandReceiver) }
            receiverRegistered = false
        }
        hideIsland()
    }

    private fun currentIslandColors(): IslandColors {
        val id = Prefs(this).themePreset
        val preset = ThemePreset.entries.firstOrNull { it.id == id } ?: ThemePreset.WarmPaper
        return preset.toIslandColors()
    }

    private fun applyCurrentTheme() {
        val v = island ?: return
        v.applyTheme(currentIslandColors())
        if (!inFeedback) {
            if (v.mode == SenseIslandView.Mode.Expanded) renderExpanded(animate = false)
            else renderCollapsed(animate = false)
        }
    }

    private fun syncIslandState() {
        val v = island ?: return
        v.applyTheme(currentIslandColors())
        if (inFeedback) return
        if (v.mode == SenseIslandView.Mode.Expanded) {
            renderExpanded(animate = false)
        } else {
            renderCollapsed(animate = false)
        }
    }

    // ── 灵动胶囊窗口管理 ──────────────────────────────────────────────

    private fun statusBarHeightPx(): Int {
        val resId = resources.getIdentifier("status_bar_height", "dimen", "android")
        val px = if (resId > 0) resources.getDimensionPixelSize(resId) else 0
        return if (px > 0) px else (28 * resources.displayMetrics.density).toInt()
    }

    private fun initAnchorFromPrefs() {
        val dm = resources.displayMetrics
        val prefs = Prefs(this)
        val savedX = prefs.senseIslandX
        val savedYDp = prefs.senseIslandYDp
        centerXPx = if (savedX in 0f..1f) (dm.widthPixels * savedX).toInt() else dm.widthPixels / 2
        anchorYPx = if (savedYDp >= 0) (savedYDp * dm.density).toInt() else statusBarHeightPx() + (8 * dm.density).toInt()
    }

    private fun persistAnchor() {
        val dm = resources.displayMetrics
        if (dm.widthPixels <= 0) return
        val prefs = Prefs(this)
        prefs.senseIslandX = (centerXPx.toFloat() / dm.widthPixels).coerceIn(0.05f, 0.95f)
        prefs.senseIslandYDp = (anchorYPx / dm.density).toInt().coerceAtLeast(0)
    }

    private fun showIsland() {
        if (island != null) {
            applyCurrentTheme()
            return
        }
        val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return
        initAnchorFromPrefs()

        val view = SenseIslandView(
            context = this,
            onTapCollapsed = {
                mainHandler.removeCallbacks(resetFeedback)
                inFeedback = false
                renderExpanded(animate = true)
            },
            onLongPressCollapsed = {
                if (!SenseHandoff.appVisible) {
                    captureScreen()
                } else {
                    renderExpanded(animate = true)
                }
            },
            onOutsideTap = { renderCollapsed(animate = true) },
            onDragMove = { dx, dy -> handleDrag(dx, dy) },
            onDragEnd = { persistAnchor() },
        ).apply {
            applyTheme(currentIslandColors())
        }

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            collapsedFlags(),
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = centerXPx
            y = anchorYPx
        }

        island = view
        layoutParams = lp
        renderCollapsed(animate = false, updateWindow = false)
        repositionParams(view, lp)

        runCatching { wm.addView(view, lp) }
            .onSuccess {
                SenseHandoff.islandVisible = true
            }
            .onFailure {
                island = null
                layoutParams = null
                SenseHandoff.islandVisible = false
            }
    }

    private fun hideIsland() {
        val v = island ?: return
        v.cancelAnimations()
        val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        runCatching { wm?.removeView(v) }
        island = null
        layoutParams = null
        SenseHandoff.islandVisible = false
    }

    private fun collapsedFlags(): Int =
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN

    private fun expandedFlags(): Int =
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN

    private fun handleDrag(dx: Int, dy: Int) {
        val v = island ?: return
        val lp = layoutParams ?: return
        val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return
        val dm = resources.displayMetrics
        val margin = (4 * dm.density).toInt()
        val w = v.width.takeIf { it > 0 } ?: v.measuredWidth
        val h = v.height.takeIf { it > 0 } ?: v.measuredHeight
        val maxX = (dm.widthPixels - margin - w).coerceAtLeast(margin)
        val maxY = (dm.heightPixels - margin - h).coerceAtLeast(margin)
        lp.x = (lp.x + dx).coerceIn(margin, maxX)
        lp.y = (lp.y + dy).coerceIn(margin, maxY)
        centerXPx = lp.x + w / 2
        anchorYPx = lp.y
        runCatching { wm.updateViewLayout(v, lp) }
    }

    private fun repositionParams(v: View, lp: WindowManager.LayoutParams) {
        val dm = resources.displayMetrics
        val maxW = (dm.widthPixels - (16 * dm.density).toInt()).coerceAtLeast(100)
        v.measure(
            View.MeasureSpec.makeMeasureSpec(maxW, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.AT_MOST),
        )
        val w = v.measuredWidth
        val h = v.measuredHeight
        val margin = (4 * dm.density).toInt()
        val maxX = (dm.widthPixels - margin - w).coerceAtLeast(margin)
        val maxY = (dm.heightPixels - margin - h).coerceAtLeast(margin)
        lp.x = (centerXPx - w / 2).coerceIn(margin, maxX)
        lp.y = anchorYPx.coerceIn(margin, maxY)
    }

    private fun commitWindowLayout() {
        val v = island ?: return
        val lp = layoutParams ?: return
        val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return
        repositionParams(v, lp)
        runCatching { wm.updateViewLayout(v, lp) }
    }

    // ── 三态渲染 ──────────────────────────────────────────────────────

    private fun collapsedLabel(armed: SenseTarget?): String = when {
        !SenseHandoff.appVisible && armed != null -> "取字 · 待填"
        !SenseHandoff.appVisible -> "取字"
        armed != null -> "已瞄准"
        SenseHandoff.uiContext is SenseUiContext.Detail -> "记此稿"
        SenseHandoff.uiContext is SenseUiContext.Edit || SenseHandoff.uiContext is SenseUiContext.Capture -> "瞄准本页"
        else -> "屏幕取字"
    }

    private fun renderCollapsed(animate: Boolean, updateWindow: Boolean = true) {
        val v = island ?: return
        val lp = layoutParams ?: return
        val armed = SenseHandoff.activeTarget()
        lp.flags = collapsedFlags()
        v.showCollapsed(collapsedLabel(armed), isArmed = armed != null, animate = animate)
        if (updateWindow) commitWindowLayout()
    }

    private fun renderExpanded(animate: Boolean) {
        val v = island ?: return
        val lp = layoutParams ?: return
        val armed = SenseHandoff.activeTarget()
        val inApp = SenseHandoff.appVisible
        val uiCtx = SenseHandoff.uiContext

        val headerText: String?
        val onClearHeader: (() -> Unit)?
        val actions: List<IslandActionItem>

        if (!inApp) {
            headerText = armed?.let { "将填入：${it.label}" }
            onClearHeader = armed?.let {
                {
                    SenseHandoff.clearTarget()
                    renderExpanded(animate = false)
                }
            }
            actions = listOf(
                IslandActionItem("取字", primary = true) { captureScreen() },
                IslandActionItem("回稿仓") {
                    renderCollapsed(animate = false)
                    openApp(showReturnHint = false)
                },
                IslandActionItem("隐藏", muted = true) {
                    SenseHandoff.autoHideAfterForm = false
                    hideIsland()
                },
            )
        } else {
            val contextTarget = when (uiCtx) {
                is SenseUiContext.Detail -> SenseTarget.DetailArt(uiCtx.artId, uiCtx.label)
                is SenseUiContext.Edit -> SenseTarget.EditForm(uiCtx.artId, uiCtx.label)
                is SenseUiContext.Capture -> SenseTarget.CaptureDraft(uiCtx.workKey, uiCtx.label)
                SenseUiContext.None -> null
            }
            val alreadySame = armed != null && armed == contextTarget
            headerText = when {
                armed != null -> "已瞄准：${armed.label} · 切去米画师点取字"
                contextTarget == null -> "打开详情 / 建档 / 编辑页，或切去米画师取字"
                else -> null
            }
            onClearHeader = armed?.let {
                {
                    SenseHandoff.clearTarget()
                    renderExpanded(animate = false)
                }
            }
            actions = buildList {
                if (contextTarget != null && !alreadySame) {
                    val primaryText = when (contextTarget) {
                        is SenseTarget.DetailArt -> "记此稿"
                        is SenseTarget.EditForm, is SenseTarget.CaptureDraft -> "瞄准本页"
                    }
                    add(
                        IslandActionItem(primaryText, primary = true) {
                            SenseHandoff.arm(contextTarget)
                            showFeedback("✓ 已瞄准 · 去米画师点取字", IslandFeedbackTone.Success)
                        },
                    )
                }
                if (armed != null) {
                    add(
                        IslandActionItem("取消瞄准") {
                            SenseHandoff.clearTarget()
                            renderCollapsed(animate = true)
                        },
                    )
                }
                add(
                    IslandActionItem("隐藏", muted = true) {
                        SenseHandoff.autoHideAfterForm = false
                        hideIsland()
                    },
                )
            }
        }

        lp.flags = expandedFlags()
        v.showExpanded(
            headerText = headerText,
            onClearHeader = onClearHeader,
            actions = actions,
            isArmed = armed != null,
            animate = animate,
        )
        commitWindowLayout()
    }

    private fun showFeedback(message: String, tone: IslandFeedbackTone, durationMs: Long = 1500L) {
        val v = island ?: return
        val lp = layoutParams ?: return
        inFeedback = true
        mainHandler.removeCallbacks(resetFeedback)
        lp.flags = collapsedFlags()
        v.showFeedback(message, tone)
        commitWindowLayout()
        mainHandler.postDelayed(resetFeedback, durationMs)
    }

    // ── 抓取与识别 ────────────────────────────────────────────────────

    private fun captureScreen() {
        if (SenseHandoff.appVisible) {
            showFeedback("请切到米画师稿件页再取字", IslandFeedbackTone.Normal)
            return
        }
        val root = runCatching { rootInActiveWindow }.getOrNull()
        if (root == null) {
            showFeedback("✕ 读不到当前界面", IslandFeedbackTone.Warn)
            return
        }
        val nodes = JSONArray()
        walk(root, nodes, parentText = null, depth = 0)
        if (nodes.length() == 0) {
            showFeedback("未读取到页面文字", IslandFeedbackTone.Normal)
            return
        }
        val text = body(root, nodes).toString(2)

        val draft = runCatching { SenseRules.best(SenseRules.parse(text)) }.getOrNull()
        if (draft != null) {
            SenseHandoff.postDraft(draft)
            showFeedback("✓ 已识别 ${draft.hitCount} 项 · 返回填入", IslandFeedbackTone.Success, durationMs = 1400L)
            openApp(showReturnHint = true)
            return
        }

        val enableDump = Prefs(this).senseDebugDump
        val out = if (enableDump) runCatching { save(text) }.getOrNull() else null
        showFeedback(
            when {
                !enableDump -> "? 未识别（仅支持米画师详情）"
                out != null -> "? 未识别 · 快照已存 .debug"
                else -> "? 未识别 · 写入 .debug 失败"
            },
            IslandFeedbackTone.Normal,
            durationMs = 2000L,
        )
    }

    private fun walk(
        node: AccessibilityNodeInfo,
        out: JSONArray,
        parentText: String?,
        depth: Int,
    ) {
        if (depth > 40) return
        val text = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        val dup = text.isNotEmpty() && text == parentText
        if ((text.isNotEmpty() || desc.isNotEmpty()) && !dup) {
            val r = android.graphics.Rect()
            node.getBoundsInScreen(r)
            runCatching {
                out.put(
                    JSONObject()
                        .put("t", text)
                        .put("d", desc)
                        .put("id", node.viewIdResourceName.orEmpty())
                        .put("cls", node.className?.toString()?.substringAfterLast('.') ?: "")
                        .put("x", r.left)
                        .put("y", r.top)
                        .put("w", r.width())
                        .put("h", r.height())
                        .put("click", node.isClickable),
                )
            }
        }
        for (i in 0 until node.childCount) {
            val c = runCatching { node.getChild(i) }.getOrNull() ?: continue
            walk(c, out, parentText = text.ifEmpty { desc.ifEmpty { parentText } }, depth = depth + 1)
        }
    }

    private fun body(root: AccessibilityNodeInfo, nodes: JSONArray): JSONObject {
        val dm = resources.displayMetrics
        return JSONObject()
            .put("at", SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()))
            .put("pkg", root.packageName?.toString().orEmpty())
            .put("screen", JSONObject().put("w", dm.widthPixels).put("h", dm.heightPixels).put("dpi", dm.densityDpi))
            .put("nodes", nodes)
    }

    private fun save(text: String): File? {
        val vault = Prefs(this).vaultPath?.let { File(it) }?.takeIf { it.isDirectory }
        val dir = if (vault != null) File(vault, ".debug") else getExternalFilesDir("sense")
        dir ?: return null
        if (!dir.exists() && !dir.mkdirs()) return null

        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val f = File(dir, "screen-$stamp.json")
        f.writeText(text)

        dir.listFiles { x -> x.isFile && x.name.startsWith("screen-") }
            ?.sortedByDescending { it.name }
            ?.drop(KEEP)
            ?.forEach { runCatching { it.delete() } }
        return f
    }

    private fun openApp(showReturnHint: Boolean) {
        val launched = runCatching {
            startActivity(
                Intent(this, MainActivity::class.java).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT,
                ),
            )
            true
        }.getOrDefault(false)
        if (showReturnHint) {
            mainHandler.postDelayed({
                if (!SenseHandoff.appVisible && SenseHandoff.draft != null) {
                    showFeedback("已识别 · 请切回稿仓完成填入", IslandFeedbackTone.Success, durationMs = 2600L)
                }
            }, 600)
        }
        if (!launched && showReturnHint) {
            showFeedback("已识别 · 请手动切回稿仓", IslandFeedbackTone.Success, durationMs = 2400L)
        }
    }
}
