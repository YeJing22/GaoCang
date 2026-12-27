package com.yejing.artvault

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yejing.artvault.ui.component.ChipPill
import com.yejing.artvault.ui.component.HairLine
import com.yejing.artvault.ui.component.SectionLabel
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScreenSenseSettingsPage(
    scope: kotlinx.coroutines.CoroutineScope,
    senseTick: Int,
    senseOn: Boolean,
    onSenseChanged: () -> Unit,
    back: () -> Unit,
) {
    val ctx = LocalContext.current
    var senseDebugDump by remember { mutableStateOf(Prefs(ctx).senseDebugDump) }
    var shizukuTick by remember { mutableIntStateOf(0) }
    var shizukuBusy by remember { mutableStateOf(false) }
    var shizukuAuto by remember { mutableStateOf(Prefs(ctx).shizukuAutoSense) }
    DisposableEffect(Unit) {
        val permListener = rikka.shizuku.Shizuku.OnRequestPermissionResultListener { reqCode, _ ->
            if (reqCode == ShizukuSense.REQ_CODE) shizukuTick++
        }
        val binderListener = rikka.shizuku.Shizuku.OnBinderReceivedListener { shizukuTick++ }
        val deadListener = rikka.shizuku.Shizuku.OnBinderDeadListener { shizukuTick++ }
        runCatching {
            rikka.shizuku.Shizuku.addRequestPermissionResultListener(permListener)
            rikka.shizuku.Shizuku.addBinderReceivedListenerSticky(binderListener)
            rikka.shizuku.Shizuku.addBinderDeadListener(deadListener)
        }
        onDispose {
            runCatching {
                rikka.shizuku.Shizuku.removeRequestPermissionResultListener(permListener)
                rikka.shizuku.Shizuku.removeBinderReceivedListener(binderListener)
                rikka.shizuku.Shizuku.removeBinderDeadListener(deadListener)
            }
        }
    }
    val shizukuStatus = remember(shizukuTick, senseTick) { ShizukuSense.status() }

    ProfileSubPage(
        title = "屏幕取字",
        subtitle = "无障碍服务 · 手动点一次读一次",
        onBack = back,
    ) {
        // 状态主卡
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(CardBg)
                .border(1.dp, OutlineSoft, RoundedCornerShape(18.dp))
                .padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (senseOn) Mint else Muted),
                )
                Spacer(Modifier.width(Space.s))
                Text(
                    if (senseOn) "无障碍服务已开启" else "无障碍服务未开启",
                    style = T.body,
                    color = Paper,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.weight(1f))
                ProfileMiniBadge(
                    text = if (senseOn) "已开启" else "未开启",
                    fg = if (senseOn) Mint else Muted,
                    bg = if (senseOn) MintC else CHigh,
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "仅在你手动点击「取字」时读取一次当前屏文本，不监听输入、不联网；现已支持在建档页与编辑页顶栏一键呼出并原地填入，不影响已选世界观、角色与标签。",
                style = T.bodySm,
                color = OnMid,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "目前适配米画师「我的稿件 → 点进某张稿件 → 更多」弹出的详细信息。",
                style = T.micro,
                color = Muted,
            )
        }

        Spacer(Modifier.height(10.dp))
        // Shizuku 一键拉起 / 自动保活卡
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(CardBg)
                .border(1.dp, OutlineSoft, RoundedCornerShape(18.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Shizuku 免手动保活", style = T.body, color = Paper, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                when (shizukuStatus) {
                    ShizukuSense.Status.Ready -> ProfileMiniBadge("已授权", Mint, MintC)
                    ShizukuSense.Status.NeedPermission -> ProfileMiniBadge("待授权", Amber, AmberC)
                    ShizukuSense.Status.Unavailable -> ProfileMiniBadge("未运行", Muted, CHigh)
                }
            }
            Text(
                "部分系统在关闭 App 后会自动关掉无障碍。授权 Shizuku 后，可一键开启/关闭无障碍，并在每次打开稿仓时自动恢复悬浮球，无需再反复去系统设置里找。",
                style = T.micro,
                color = Muted,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                when (shizukuStatus) {
                    ShizukuSense.Status.Unavailable -> {
                        ChipPill("重新检测 Shizuku") {
                            shizukuTick++
                            if (ShizukuSense.status() == ShizukuSense.Status.Unavailable) {
                                toast(ctx, "未检测到 Shizuku 服务，请先在 Shizuku App 中启动服务")
                            }
                        }
                    }
                    ShizukuSense.Status.NeedPermission -> {
                        ChipPill("申请 Shizuku 授权", selected = true) {
                            ShizukuSense.requestPermission()
                        }
                    }
                    ShizukuSense.Status.Ready -> {
                        if (!senseOn) {
                            ChipPill(if (shizukuBusy) "开启中…" else "用 Shizuku 一键开启", selected = true) {
                                if (shizukuBusy) return@ChipPill
                                shizukuBusy = true
                                scope.launch {
                                    val ok = ShizukuSense.enableScreenSense(ctx)
                                    if (ok) {
                                        shizukuAuto = true
                                        Prefs(ctx).shizukuAutoSense = true
                                        kotlinx.coroutines.delay(250)
                                        onSenseChanged()
                                        toast(ctx, "已通过 Shizuku 开启屏幕取字")
                                    } else {
                                        toast(ctx, "Shizuku 开启失败，请检查 Shizuku 服务状态")
                                    }
                                    shizukuBusy = false
                                }
                            }
                        } else {
                            ChipPill(if (shizukuBusy) "关闭中…" else "用 Shizuku 一键关闭") {
                                if (shizukuBusy) return@ChipPill
                                shizukuBusy = true
                                scope.launch {
                                    val ok = ShizukuSense.disableScreenSense(ctx)
                                    if (ok) {
                                        kotlinx.coroutines.delay(250)
                                        onSenseChanged()
                                        toast(ctx, "已关闭屏幕取字")
                                    } else {
                                        toast(ctx, "关闭失败")
                                    }
                                    shizukuBusy = false
                                }
                            }
                        }
                    }
                }
            }
            if (shizukuStatus == ShizukuSense.Status.Ready) {
                HairLine(color = OutlineSoft)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            val next = !shizukuAuto
                            shizukuAuto = next
                            Prefs(ctx).shizukuAutoSense = next
                        }
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("启动稿仓时自动拉起屏幕取字", style = T.bodySm, color = Paper)
                        Text("检测到无障碍被系统关闭时自动恢复", style = T.micro, color = Muted)
                    }
                    Spacer(Modifier.width(Space.s))
                    CompactSwitch(checked = shizukuAuto)
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        // 灵动取字胶囊预览与快捷控制卡（随当前主题实时变色）
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(CardBg)
                .border(1.dp, OutlineSoft, RoundedCornerShape(18.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("灵动取字胶囊", style = T.body, color = Paper, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(2.dp))
                    Text("随当前主题自动换色 · 单击展开功能条 · 拖动记住位置", style = T.micro, color = Muted)
                }
            }
            // 实时主题色灵动岛双态迷你预览（收起药丸 + 展开功能条）
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Ink)
                    .border(1.dp, OutlineSoft, RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // 收起态预览
                Row(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(CardBg)
                        .border(1.dp, Outline, RoundedCornerShape(50))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(Accent))
                    Text("取字", style = T.micro, color = Paper, fontWeight = FontWeight.SemiBold)
                    Text("▾", style = T.micro, color = Muted)
                }
                // 展开态预览
                Row(
                    Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .background(CardBg)
                        .border(1.dp, AccentC2, RoundedCornerShape(18.dp))
                        .padding(horizontal = 9.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        "取字",
                        style = T.micro,
                        color = OnAccent,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(Accent)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                    Text(
                        "回稿仓",
                        style = T.micro,
                        color = Paper,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(CHigh)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                    Text(
                        "隐藏",
                        style = T.micro,
                        color = OnMid,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(CHigh)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
            if (senseOn) {
                val visibleNow = SenseHandoff.islandVisible
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (!visibleNow) {
                        ChipPill("显示灵动胶囊", selected = true) {
                            ScreenSenseService.requestShowBall(ctx, temporary = false)
                            toast(ctx, "已显示灵动取字胶囊")
                        }
                    } else {
                        ChipPill("隐藏胶囊") {
                            ScreenSenseService.requestHideBall(ctx)
                            toast(ctx, "已隐藏灵动胶囊")
                        }
                    }
                    ChipPill("重置停靠位置") {
                        Prefs(ctx).senseIslandX = -1f
                        Prefs(ctx).senseIslandYDp = -1
                        if (visibleNow) {
                            ScreenSenseService.requestHideBall(ctx)
                            scope.launch {
                                kotlinx.coroutines.delay(80)
                                ScreenSenseService.requestShowBall(ctx, temporary = false)
                            }
                        }
                        toast(ctx, "已恢复顶部居中位置")
                    }
                }
            }
        }

        if (!senseOn && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            Spacer(Modifier.height(10.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(AmberC)
                    .border(1.dp, Amber.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "Android 13+ 手动开启提示：若系统无障碍开关置灰并提示「受限设置」，可直接使用上方 Shizuku 一键开启，或进入应用信息页点右上角 ⋮ 选择「允许受限设置」后再手动开启。",
                    style = T.micro,
                    color = Paper,
                )
                ChipPill("前往应用信息", selected = true) {
                    runCatching {
                        ctx.startActivity(
                            android.content.Intent(
                                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                android.net.Uri.fromParts("package", ctx.packageName, null),
                            ),
                        )
                    }.onFailure {
                        toast(ctx, "无法打开应用信息页，请在系统设置→应用管理中手动打开")
                    }
                }
            }
        }

        SectionLabel("调试与设置")
        SubGroupCard {
            SettingRow(
                "保存未识别调试快照 (.debug)",
                sub = "仅排查识别规则时开启，只留最近 5 份",
                trailing = { CompactSwitch(checked = senseDebugDump) },
                onClick = {
                    val next = !senseDebugDump
                    senseDebugDump = next
                    Prefs(ctx).senseDebugDump = next
                },
            )
            SubGroupDivider()
            SettingRow(
                "无障碍设置",
                sub = if (senseOn) "已开启 · 可随时关闭" else "前往系统无障碍中开启「稿仓屏幕取字」",
                trailing = { ValuePill(if (senseOn) "前往 ›" else "去开启 ›") },
                onClick = { ScreenSenseService.openSettings(ctx) },
            )
        }
    }
}
