package com.yejing.artvault

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.yejing.artvault.browse.RuleSheet
import com.yejing.artvault.ui.component.PrimaryButton
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal fun SenseDraft.filledFieldLabels(isArtwork: Boolean): List<String> = buildList {
    if (!title.isNullOrBlank()) add("标题")
    if (!artist.isNullOrBlank()) add("画师")
    if (isArtwork && price != null) add("价格")
    if (isArtwork && !platform.isNullOrBlank()) add("平台")
    if (!receivedAt.isNullOrBlank()) add("时间")
}

internal class SenseTriggerState(
    val armed: Boolean,
    val busy: Boolean,
    val trigger: () -> Unit,
)

/**
 * 共享「屏幕取字」一键触发状态（供建档页、编辑页与详情页「更多」菜单共用）：
 * - 服务已开：直接瞄准当前目标并唤出灵动胶囊（若原为隐藏态则标记为临时唤出，保存/退出表单后自动收起）；
 * - 服务未开且 Shizuku 已授权：原地静默拉起无障碍服务并瞄准；
 * - 否则：原地弹出轻量引导底部抽屉（草稿与页面状态零丢失），从系统设置开启返回后自动完成瞄准。
 */
@Composable
internal fun rememberSenseTrigger(target: SenseTarget?): SenseTriggerState {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val latestTarget by rememberUpdatedState(target)
    var busy by remember { mutableStateOf(false) }
    var showSetup by remember { mutableStateOf(false) }
    var pendingAutoArm by remember { mutableStateOf(false) }
    var shizukuStatus by remember { mutableStateOf(ShizukuSense.status()) }

    val armed = target != null && SenseHandoff.armedTarget == target

    fun readyHint(t: SenseTarget): String = when (t) {
        is SenseTarget.DetailArt -> "已记住此稿并唤出灵动胶囊，切去米画师点「取字」即可录入"
        is SenseTarget.EditForm, is SenseTarget.CaptureDraft -> "灵动胶囊已就绪，切去米画师点「取字」即可原地填入"
    }

    fun armAndShow(t: SenseTarget, temporary: Boolean, message: String) {
        SenseHandoff.arm(t, temporary = temporary)
        ScreenSenseService.requestShowBall(ctx, temporary = temporary)
        toast(ctx, message)
    }

    fun startViaShizuku(t: SenseTarget) {
        if (busy) return
        busy = true
        scope.launch {
            val ok = ShizukuSense.enableScreenSense(ctx)
            if (ok) {
                Prefs(ctx).shizukuAutoSense = true
                SenseHandoff.arm(t, temporary = true)
                delay(300)
                ScreenSenseService.requestShowBall(ctx, temporary = true)
                showSetup = false
                toast(ctx, readyHint(t))
            } else {
                shizukuStatus = ShizukuSense.status()
                toast(ctx, "Shizuku 开启失败，可改用系统无障碍设置")
            }
            busy = false
        }
    }

    // 从系统无障碍设置返回时，若已开启则自动完成瞄准并唤出灵动胶囊
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, ev ->
            if (ev == Lifecycle.Event.ON_RESUME) {
                shizukuStatus = ShizukuSense.status()
                val t = latestTarget
                if (pendingAutoArm && t != null && ScreenSenseService.isEnabled(ctx)) {
                    pendingAutoArm = false
                    showSetup = false
                    armAndShow(t, temporary = true, message = readyHint(t))
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    DisposableEffect(Unit) {
        val permListener = rikka.shizuku.Shizuku.OnRequestPermissionResultListener { reqCode, _ ->
            if (reqCode == ShizukuSense.REQ_CODE) {
                shizukuStatus = ShizukuSense.status()
                val t = latestTarget
                if (showSetup && t != null && shizukuStatus == ShizukuSense.Status.Ready) {
                    startViaShizuku(t)
                }
            }
        }
        runCatching { rikka.shizuku.Shizuku.addRequestPermissionResultListener(permListener) }
        onDispose { runCatching { rikka.shizuku.Shizuku.removeRequestPermissionResultListener(permListener) } }
    }

    AppModalSheetHost(visible = showSetup, onDismiss = { showSetup = false }) {
        RuleSheet(
            title = "开启屏幕取字",
            close = { showSetup = false },
            footer = {
                Column(
                    Modifier.padding(bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val needShizukuPerm = shizukuStatus == ShizukuSense.Status.NeedPermission
                    if (needShizukuPerm) {
                        PrimaryButton(
                            text = "授权 Shizuku 并一键开启",
                            onClick = { ShizukuSense.requestPermission() },
                        )
                    }
                    PrimaryButton(
                        text = "前往系统无障碍开启",
                        container = if (needShizukuPerm) CHigh else Accent,
                        content = if (needShizukuPerm) Paper else OnAccent,
                        onClick = {
                            pendingAutoArm = true
                            ScreenSenseService.openSettings(ctx)
                        },
                    )
                    TextButton(
                        onClick = { showSetup = false },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("稍后再说", style = T.bodySm, color = Muted)
                    }
                }
            },
        ) {
            Text(
                "开启「稿仓 · 屏幕取字」后返回本页，将自动记住当前目标并唤出灵动取字胶囊；去米画师点「取字」即可填入标题、画师、价格与时间，不覆盖已选的世界观、角色与标签。",
                style = T.bodySm,
                color = OnMid,
            )
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "Android 13+ 若系统无障碍开关置灰，可在应用信息右上角 ⋮ 开启「允许受限设置」，或直接使用 Shizuku 免手动开启。",
                    style = T.micro,
                    color = Muted,
                )
            }
        }
    }

    return SenseTriggerState(
        armed = armed,
        busy = busy,
        trigger = {
            val t = latestTarget ?: return@SenseTriggerState
            if (busy) return@SenseTriggerState
            when {
                armed && SenseHandoff.islandVisible -> {
                    SenseHandoff.clearTarget { it == t }
                    if (SenseHandoff.autoHideAfterForm) {
                        ScreenSenseService.requestHideBall(ctx)
                    }
                    toast(ctx, "已取消等待取字")
                }
                ScreenSenseService.isEnabled(ctx) -> {
                    val temp = !SenseHandoff.islandVisible
                    armAndShow(t, temporary = temp, message = readyHint(t))
                }
                ShizukuSense.status() == ShizukuSense.Status.Ready -> {
                    startViaShizuku(t)
                }
                else -> {
                    shizukuStatus = ShizukuSense.status()
                    showSetup = true
                }
            }
        },
    )
}

/** 建档页 / 编辑页顶栏使用的「屏幕取字」胶囊按钮。 */
@Composable
internal fun SenseFormActionButton(
    target: SenseTarget,
    compact: Boolean = false,
) {
    val sense = rememberSenseTrigger(target)
    val label = when {
        sense.busy -> "开启中…"
        sense.armed -> if (compact) "待取字" else "等待取字"
        else -> if (compact) "取字" else "屏幕取字"
    }

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (sense.armed) AccentC else CardBg)
            .border(1.dp, if (sense.armed) Accent else Outline, RoundedCornerShape(50))
            .clickable(enabled = !sense.busy, onClick = sense.trigger)
            .padding(horizontal = if (compact) 10.dp else 11.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(if (sense.armed) Mint else Accent),
        )
        Text(
            label,
            style = T.micro,
            color = if (sense.armed) Accent else Paper,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

/** 原地取字回填后的柔和提示条，支持一键撤回本次填入、恢复填前草稿。 */
@Composable
internal fun SenseFillUndoBanner(
    filledFields: List<String>?,
    onUndo: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val fields = filledFields.orEmpty()
    if (fields.isEmpty()) return
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MintC)
            .border(1.dp, Mint.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
            .padding(start = 12.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(Mint))
        Spacer(Modifier.width(8.dp))
        Text(
            "已从米画师填入：${fields.joinToString(" · ")}",
            style = T.micro,
            color = Paper,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            "撤回",
            style = T.micro,
            color = Accent,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onUndo)
                .padding(horizontal = 8.dp, vertical = 4.dp),
        )
        Text(
            "×",
            style = T.bodySm,
            color = Muted,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onDismiss)
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}
