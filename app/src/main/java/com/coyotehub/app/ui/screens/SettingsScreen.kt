package com.coyotehub.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coyotehub.app.data.AutoDiscoveryAction
import com.coyotehub.app.data.ConnectActionPolicy
import com.coyotehub.app.data.GroupStrengthMode
import com.coyotehub.app.data.HardwareWheelPolicy
import com.coyotehub.app.data.ReconnectPolicy
import com.coyotehub.app.ui.MainViewModel
import com.coyotehub.app.ui.components.HubCard
import com.coyotehub.app.ui.components.SectionHeader
import com.coyotehub.app.ui.theme.HubColors
import kotlin.math.roundToInt

/**
 * 全量策略设置页：用户要求的所有行为策略、物理旋钮回调、群控模式、软上限、保活与真我 GT6 优化指引
 */
@Composable
fun SettingsScreen(viewModel: MainViewModel) {
    val appData by viewModel.appData.collectAsState()
    val s = appData.settings
    val clipboard = LocalClipboardManager.current

    var confirmAutoResume by remember { mutableStateOf(false) }
    var confirmLockWheel by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
        contentPadding = PaddingValues(top = 10.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 1. 自动发现与接管策略
        item {
            HubCard {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionHeader("1. 自动发现与新设备接管策略")
                    SwitchRow("启动后自动持续扫描", "占空比扫描，自动防 Android 限流", s.autoDiscoveryEnabled) {
                        viewModel.updateSettings { cur -> cur.copy(autoDiscoveryEnabled = it) }
                    }
                    SwitchRow("探测无名 3.0 候选设备", "已绑定过官方 App 的郊狼 3.0 可能不广播 47L121000", s.probeUnnamedCandidates) {
                        viewModel.updateSettings { cur -> cur.copy(probeUnnamedCandidates = it) }
                    }
                    AutoDiscoveryAction.entries.forEach { opt ->
                        RadioOption(opt.title, opt.desc, s.autoDiscoveryAction == opt) {
                            viewModel.updateSettings { cur -> cur.copy(autoDiscoveryAction = opt) }
                        }
                    }
                }
            }
        }

        // 2. 连接建立后的默认动作
        item {
            HubCard {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionHeader("2. 连接后默认动作")
                    ConnectActionPolicy.entries.forEach { opt ->
                        RadioOption(opt.title, opt.desc, s.connectActionPolicy == opt) {
                            viewModel.updateSettings { cur -> cur.copy(connectActionPolicy = opt) }
                        }
                    }
                }
            }
        }

        // 3. 物理旋钮回调策略
        item {
            HubCard(borderColor = HubColors.Amber.copy(alpha = 0.35f)) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionHeader("3. 主机物理旋钮回调策略", "安全控制")
                    HardwareWheelPolicy.entries.forEach { opt ->
                        RadioOption(opt.title, opt.desc, s.hardwareWheelPolicy == opt) {
                            if (opt == HardwareWheelPolicy.LOCK_TARGET_PAUSE_ON_DOWN && !s.lockWheelRiskConfirmed) {
                                confirmLockWheel = true
                            } else {
                                viewModel.updateSettings { cur -> cur.copy(hardwareWheelPolicy = opt) }
                            }
                        }
                    }
                }
            }
        }

        // 4. 群控强度联动策略
        item {
            HubCard {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionHeader("4. 群控强度联动模式", "多选控制规则")
                    GroupStrengthMode.entries.forEach { opt ->
                        RadioOption(opt.title, opt.desc, s.groupStrengthMode == opt) {
                            viewModel.updateSettings { cur -> cur.copy(groupStrengthMode = opt) }
                        }
                    }
                }
            }
        }

        // 5. 断连与重连策略
        item {
            HubCard {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionHeader("5. 断连重连策略")
                    SwitchRow("异常断连自动重连", "4 秒退避重试，避免狂刷蓝牙栈", s.autoReconnectEnabled) {
                        viewModel.updateSettings { cur -> cur.copy(autoReconnectEnabled = it) }
                    }
                    ReconnectPolicy.entries.forEach { opt ->
                        RadioOption(opt.title, opt.desc, s.reconnectPolicy == opt) {
                            if (opt == ReconnectPolicy.AUTO_RESUME_WITH_FADE && !s.autoResumeRiskConfirmed) {
                                confirmAutoResume = true
                            } else {
                                viewModel.updateSettings { cur -> cur.copy(reconnectPolicy = opt) }
                            }
                        }
                    }
                }
            }
        }

        // 6. 输出、同步、默认软上限 & 平衡参数
        item {
            HubCard {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionHeader("6. 默认软上限、平衡参数与推流调优")
                    SwitchRow("多机波形相位同步", "共享同一 100ms 主时钟 Tick", s.phaseSyncEnabled) {
                        viewModel.updateSettings { cur -> cur.copy(phaseSyncEnabled = it) }
                    }
                    SwitchRow("波形帧使用无应答写入", "仅纯波形帧用 WRITE_NO_RESPONSE；改强度/急停强制带应答", s.useWriteWithoutResponse) {
                        viewModel.updateSettings { cur -> cur.copy(useWriteWithoutResponse = it) }
                    }
                    SwitchRow("请求高连接优先级 (HIGH)", "降低 10Hz 多机并发推流抖动", s.requestHighConnectionPriority) {
                        viewModel.updateSettings { cur -> cur.copy(requestHighConnectionPriority = it) }
                    }
                    SwitchRow("前台保活服务（支持熄屏推流）", "通知栏附带常驻急停按钮", s.backgroundKeepAliveEnabled) {
                        viewModel.updateSettings { cur -> cur.copy(backgroundKeepAliveEnabled = it) }
                    }

                    Text("默认 V3 软上限 A / B：${s.defaultLimitA} / ${s.defaultLimitB}", fontSize = 12.sp, color = HubColors.TextSecondary)
                    Slider(value = s.defaultLimitA.toFloat(), onValueChange = { viewModel.updateSettings { c -> c.copy(defaultLimitA = it.roundToInt()) } }, valueRange = 0f..200f)
                    Slider(value = s.defaultLimitB.toFloat(), onValueChange = { viewModel.updateSettings { c -> c.copy(defaultLimitB = it.roundToInt()) } }, valueRange = 0f..200f)

                    Text("默认频率平衡 1 (A/B)：${s.defaultFreqBalanceA} / ${s.defaultFreqBalanceB}", fontSize = 12.sp, color = HubColors.TextSecondary)
                    Slider(value = s.defaultFreqBalanceA.toFloat(), onValueChange = { viewModel.updateSettings { c -> c.copy(defaultFreqBalanceA = it.roundToInt(), defaultFreqBalanceB = it.roundToInt()) } }, valueRange = 0f..255f)

                    Text("播放淡入时长：${s.fadeInMillis} ms", fontSize = 12.sp, color = HubColors.TextSecondary)
                    Slider(value = s.fadeInMillis.toFloat(), onValueChange = { viewModel.updateSettings { c -> c.copy(fadeInMillis = it.roundToInt()) } }, valueRange = 0f..4000f)

                    Text("本机 BLE 最大并发接管数：${s.maxConcurrentBleConnections} 台", fontSize = 12.sp, color = HubColors.TextSecondary)
                    Slider(value = s.maxConcurrentBleConnections.toFloat(), onValueChange = { viewModel.updateSettings { c -> c.copy(maxConcurrentBleConnections = it.roundToInt()) } }, valueRange = 3f..20f)
                }
            }
        }

        // 7. 真我 GT6 (Realme UI / ColorOS) 优化指引与安全须知
        item {
            HubCard(borderColor = HubColors.Teal.copy(alpha = 0.35f)) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionHeader("7. Realme GT6 后台配置与导出")
                    Text(
                        "• Realme GT6 后台配置：设置 → 应用 → 应用管理 → CoyoteHub → 耗电管理 → 允许完全后台行为 + 允许自启动；多任务卡片下拉锁定。\n" +
                            "• 通道幅值默认归零，软上限按设备单独持久化（0xBF）。",
                        color = HubColors.TextSecondary,
                        fontSize = 11.sp
                    )
                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = {
                            val json = viewModel.exportAllConfig()
                            clipboard.setText(AnnotatedString(json))
                            viewModel.showMessage("已复制全部配置/设备备注/规则 JSON 到剪贴板")
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("导出全部配置 JSON 到剪贴板") }
                }
            }
        }
    }

    if (confirmAutoResume) {
        AlertDialog(
            onDismissRequest = { confirmAutoResume = false },
            containerColor = HubColors.Surface,
            title = { Text("确认启用「重连后自动恢复」", color = HubColors.Amber) },
            text = { Text("启用后，异常断连并重连时将按淡入时长自动恢复断连前输出状态。", color = HubColors.TextPrimary, fontSize = 13.sp) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.updateSettings { it.copy(autoResumeRiskConfirmed = true, reconnectPolicy = ReconnectPolicy.AUTO_RESUME_WITH_FADE) }
                    confirmAutoResume = false
                }) { Text("确认启用", color = HubColors.Amber) }
            },
            dismissButton = { TextButton(onClick = { confirmAutoResume = false }) { Text("取消") } }
        )
    }

    if (confirmLockWheel) {
        AlertDialog(
            onDismissRequest = { confirmLockWheel = false },
            containerColor = HubColors.Surface,
            title = { Text("主控锁定模式说明", color = HubColors.Amber) },
            text = {
                Text(
                    "硬件上调事件将被回退至目标值；硬件下调事件将同步下降并暂停该设备输出，不执行反向拉高。",
                    color = HubColors.TextPrimary,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.updateSettings { it.copy(lockWheelRiskConfirmed = true, hardwareWheelPolicy = HardwareWheelPolicy.LOCK_TARGET_PAUSE_ON_DOWN) }
                    confirmLockWheel = false
                }) { Text("确认启用", color = HubColors.Cyan) }
            },
            dismissButton = { TextButton(onClick = { confirmLockWheel = false }) { Text("取消") } }
        )
    }
}

@Composable
private fun SwitchRow(title: String, desc: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, color = HubColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(desc, color = HubColors.TextSecondary, fontSize = 10.sp)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun RadioOption(title: String, desc: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) HubColors.Cyan.copy(alpha = 0.08f) else HubColors.Bg)
            .border(1.dp, if (selected) HubColors.Cyan.copy(alpha = 0.4f) else HubColors.Border, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = HubColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text(desc, color = HubColors.TextSecondary, fontSize = 10.sp)
        }
    }
}
