package com.coyotehub.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coyotehub.app.data.AccessoryRule
import com.coyotehub.app.data.ConnectionState
import com.coyotehub.app.data.DeviceType
import com.coyotehub.app.data.ManagedDevice
import com.coyotehub.app.data.RuleActionType
import com.coyotehub.app.data.RuleTriggerSource
import com.coyotehub.app.data.TransportKind
import com.coyotehub.app.protocol.PawprintProtocol
import com.coyotehub.app.ui.MainViewModel
import com.coyotehub.app.ui.components.DeviceTypeBadge
import com.coyotehub.app.ui.components.HubCard
import com.coyotehub.app.ui.components.SectionHeader
import com.coyotehub.app.ui.components.StatusPill
import com.coyotehub.app.ui.theme.HubColors
import java.util.UUID
import kotlin.math.roundToInt

/**
 * 配件全功能控制与联动规则中心：爪印 V1.1/V2.0、灵猫、负鼠、规则引擎
 */
@Composable
fun AccessoriesScreen(viewModel: MainViewModel) {
    val devices by viewModel.devices.collectAsState()
    val appData by viewModel.appData.collectAsState()
    val accessories = remember(devices) { devices.filter { !it.type.isStimulator && it.type != DeviceType.UNKNOWN_CANDIDATE } }
    var showAddRule by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
        contentPadding = PaddingValues(top = 10.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { SectionHeader("在线配件 (${accessories.size})", "爪印 V1.1/2.0 · 灵猫 · 负鼠") }

        if (accessories.isEmpty()) {
            item {
                HubCard {
                    Text(
                        "当前未发现配件。提示：爪印开机长按进入白蓝快闪；灵猫/负鼠开机连按 5 次电源键进入黄灯蓝牙发现模式。",
                        color = HubColors.TextSecondary,
                        fontSize = 12.sp
                    )
                }
            }
        }

        items(accessories, key = { it.id }) { dev ->
            when (dev.type) {
                DeviceType.PAWPRINT_V1, DeviceType.PAWPRINT_V2 -> PawprintCard(dev, viewModel)
                DeviceType.CIVET -> CivetCard(dev, viewModel)
                DeviceType.OPOSSUM -> OpossumCard(dev, viewModel)
                else -> Unit
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                SectionHeader("配件联动规则引擎 (${appData.rules.size})", "自动映射至单台/组/全员")
                OutlinedButton(
                    onClick = { showAddRule = true },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = Modifier.height(28.dp)
                ) {
                    Icon(Icons.Default.Add, null, modifier = Modifier.size(14.dp))
                    Text("新增规则", fontSize = 11.sp)
                }
            }
        }

        items(appData.rules, key = { it.id }) { rule ->
            HubCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(rule.name, color = HubColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "${rule.triggerSource.label} -> ${rule.actionType.label} (${rule.targetScope}/${rule.targetChannel})",
                            color = HubColors.TextSecondary,
                            fontSize = 10.sp
                        )
                    }
                    Switch(
                        checked = rule.enabled,
                        onCheckedChange = { on ->
                            viewModel.saveRules(appData.rules.map { if (it.id == rule.id) it.copy(enabled = on) else it })
                        }
                    )
                    IconButton(onClick = {
                        viewModel.saveRules(appData.rules.filterNot { it.id == rule.id })
                    }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Delete, null, tint = HubColors.Crimson, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }

    if (showAddRule) {
        var name by remember { mutableStateOf("自定义联动规则") }
        var source by remember { mutableStateOf(RuleTriggerSource.PAWPRINT_EVENT) }
        var action by remember { mutableStateOf(RuleActionType.ADD_STRENGTH) }
        var value by remember { mutableFloatStateOf(2f) }
        var threshold by remember { mutableFloatStateOf(12f) }
        var scope by remember { mutableStateOf("SELECTED") }
        AlertDialog(
            onDismissRequest = { showAddRule = false },
            containerColor = HubColors.Surface,
            title = { Text("新建联动规则", color = HubColors.TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("规则名") }, singleLine = true)
                    Text("触发源", color = HubColors.TextSecondary, fontSize = 11.sp)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        RuleTriggerSource.entries.forEach { t ->
                            FilterChip(selected = source == t, onClick = { source = t }, label = { Text(t.label.take(6), fontSize = 10.sp) })
                        }
                    }
                    Text("动作", color = HubColors.TextSecondary, fontSize = 11.sp)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        RuleActionType.entries.forEach { a ->
                            FilterChip(selected = action == a, onClick = { action = a }, label = { Text(a.label.take(6), fontSize = 10.sp) })
                        }
                    }
                    Text("目标范围", color = HubColors.TextSecondary, fontSize = 11.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("SELECTED" to "已选", "ALL" to "全部").forEach { (k, lbl) ->
                            FilterChip(selected = scope == k, onClick = { scope = k }, label = { Text(lbl, fontSize = 10.sp) })
                        }
                    }
                    Text("阈值/数值: ${value.roundToInt()} / ${threshold.roundToInt()}", fontSize = 11.sp, color = HubColors.TextSecondary)
                    Slider(value = value, onValueChange = { value = it }, valueRange = 1f..30f)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val rule = AccessoryRule(
                        id = "rule_${UUID.randomUUID().toString().take(6)}",
                        name = name,
                        triggerSource = source,
                        thresholdValue = threshold,
                        targetScope = scope,
                        actionType = action,
                        actionValue = value.roundToInt()
                    )
                    viewModel.saveRules(appData.rules + rule)
                    showAddRule = false
                }) { Text("添加", color = HubColors.Cyan) }
            },
            dismissButton = { TextButton(onClick = { showAddRule = false }) { Text("取消") } }
        )
    }
}

@Composable
private fun PawprintCard(dev: ManagedDevice, viewModel: MainViewModel) {
    val isV2 = dev.type == DeviceType.PAWPRINT_V2
    val online = dev.connectionState == ConnectionState.CONNECTED
    var ledColor by remember { mutableIntStateOf(1) }

    HubCard(borderColor = HubColors.Amber.copy(alpha = 0.45f)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(dev.displayTitle, color = HubColors.TextPrimary, fontWeight = FontWeight.Bold)
                    DeviceTypeBadge(dev.type)
                    StatusPill(if (online) "在线" else "离线", if (online) HubColors.Teal else HubColors.TextSecondary)
                }
                Text("电量 ${dev.battery ?: "--"}%", color = HubColors.TextSecondary, fontSize = 11.sp)
            }
            Text(
                "事件ID=${dev.pawprint.lastEventId} · 参数=${dev.pawprint.lastEventParam} · 状态=${if (dev.pawprint.lastEventActive) "触发中" else "待机"}",
                color = HubColors.Amber,
                fontSize = 12.sp
            )
            if (dev.pawprint.autoAngleRange.isNotBlank()) {
                Text("角度检测结果：${dev.pawprint.autoAngleRange}", color = HubColors.Cyan, fontSize = 11.sp)
            }
            if (dev.pawprint.autoLightRange.isNotBlank()) {
                Text("光敏检测结果：${dev.pawprint.autoLightRange}", color = HubColors.Teal, fontSize = 11.sp)
            }

            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(
                    onClick = { viewModel.controller.writeRawAccessoryCommand(dev.address, PawprintProtocol.buildNoTrigger(ledColor), "无触发模式") },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), modifier = Modifier.height(28.dp)
                ) { Text("无触发", fontSize = 10.sp) }
                Button(
                    onClick = { viewModel.controller.writeRawAccessoryCommand(dev.address, PawprintProtocol.buildD0RawMode(ledColor), "D0直传模式") },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), modifier = Modifier.height(28.dp)
                ) { Text("D0直传", fontSize = 10.sp) }
                Button(
                    onClick = {
                        viewModel.controller.writeRawAccessoryCommand(
                            dev.address,
                            PawprintProtocol.buildProbability(ledColor, listOf(3 to 100, 5 to 60), 5),
                            "概率触发(事件3:50%,事件5:30%)"
                        )
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), modifier = Modifier.height(28.dp)
                ) { Text("概率触发", fontSize = 10.sp) }
                Button(
                    onClick = {
                        viewModel.controller.writeRawAccessoryCommand(
                            dev.address,
                            PawprintProtocol.buildRandomReaction(ledColor, 7, 10, 30, 8, 20, 40, 20, 20),
                            "随机反应触发"
                        )
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), modifier = Modifier.height(28.dp)
                ) { Text("随机反应", fontSize = 10.sp) }
                Button(
                    onClick = {
                        viewModel.controller.writeRawAccessoryCommand(
                            dev.address,
                            PawprintProtocol.buildButtonAndAccel(ledColor, 3, false, 3, 5, 10, 20, 20, 20, 4, true, 180, 50),
                            "按钮+加速度"
                        )
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), modifier = Modifier.height(28.dp)
                ) { Text("按钮+加速度", fontSize = 10.sp) }
                if (isV2) {
                    Button(
                        onClick = {
                            viewModel.controller.writeRawAccessoryCommand(
                                dev.address,
                                PawprintProtocol.buildV2LightAndButton(ledColor, 3, false, 0, 0, 0, 0, 6, 1, 2, 5, 126, 130, 10),
                                "V2 光敏+按钮"
                            )
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), modifier = Modifier.height(28.dp)
                    ) { Text("光敏+按钮", fontSize = 10.sp) }
                }
            }

            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { viewModel.controller.writeRawAccessoryCommand(dev.address, PawprintProtocol.buildResetParams(isV2), "0x5F 重置参数") }, modifier = Modifier.height(28.dp), contentPadding = PaddingValues(horizontal = 8.dp)) { Text("重置参数(5F)", fontSize = 10.sp) }
                OutlinedButton(onClick = { viewModel.controller.writeRawAccessoryCommand(dev.address, PawprintProtocol.buildAutoAngleDetect(isV2), "0x60 角度自动检测") }, modifier = Modifier.height(28.dp), contentPadding = PaddingValues(horizontal = 8.dp)) { Text("测角度(60)", fontSize = 10.sp) }
                if (isV2) {
                    OutlinedButton(onClick = { viewModel.controller.writeRawAccessoryCommand(dev.address, PawprintProtocol.buildAutoLightDetect(), "0x80 光敏自动检测") }, modifier = Modifier.height(28.dp), contentPadding = PaddingValues(horizontal = 8.dp)) { Text("测光敏(80)", fontSize = 10.sp) }
                }
                OutlinedButton(onClick = { viewModel.controller.writeRawAccessoryCommand(dev.address, PawprintProtocol.buildShoulderLightBlink(2, 4, PawprintProtocol.BlinkSpeed.FAST), "肩灯红蓝快闪") }, modifier = Modifier.height(28.dp), contentPadding = PaddingValues(horizontal = 8.dp)) { Text("肩灯快闪", fontSize = 10.sp) }
            }
        }
    }
}

@Composable
private fun CivetCard(dev: ManagedDevice, viewModel: MainViewModel) {
    val online = dev.connectionState == ConnectionState.CONNECTED
    HubCard(borderColor = HubColors.Violet.copy(alpha = 0.45f)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(dev.displayTitle, color = HubColors.TextPrimary, fontWeight = FontWeight.Bold)
                    DeviceTypeBadge(dev.type)
                    StatusPill(if (online) "在线" else "离线", if (online) HubColors.Teal else HubColors.TextSecondary)
                }
                Text("电量 ${dev.battery ?: "--"}%", color = HubColors.TextSecondary, fontSize = 11.sp)
            }
            Text("实时气压：${"%.2f".format(dev.civet.pressureKpa)} kPa", color = HubColors.Violet, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            LinearProgressIndicator(
                progress = { (dev.civet.pressureKpa / 22f).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                color = HubColors.Violet,
                trackColor = HubColors.Bg
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(
                    onClick = { viewModel.controller.toggleCivetStream(dev.address, !dev.civet.streaming) },
                    modifier = Modifier.height(30.dp), contentPadding = PaddingValues(horizontal = 10.dp)
                ) { Text(if (dev.civet.streaming) "停止上报" else "开启上报", fontSize = 11.sp) }
                OutlinedButton(
                    onClick = { viewModel.controller.resetCivetPressure(dev.address) },
                    modifier = Modifier.height(30.dp), contentPadding = PaddingValues(horizontal = 10.dp)
                ) { Text("气压归零(66)", fontSize = 11.sp) }
                OutlinedButton(
                    onClick = { viewModel.controller.rotateCivetScreen(dev.address) },
                    modifier = Modifier.height(30.dp), contentPadding = PaddingValues(horizontal = 10.dp)
                ) { Text("翻转屏幕", fontSize = 11.sp) }
            }
        }
    }
}

@Composable
private fun OpossumCard(dev: ManagedDevice, viewModel: MainViewModel) {
    val online = dev.connectionState == ConnectionState.CONNECTED
    val accent = Color(0xFFFF80AB)
    HubCard(borderColor = accent.copy(alpha = 0.45f)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(dev.displayTitle, color = HubColors.TextPrimary, fontWeight = FontWeight.Bold)
                    DeviceTypeBadge(dev.type)
                    StatusPill("FW v${dev.opossum.firmwareVersion}", accent)
                }
                Text("MTU ${dev.mtu} · 电量 ${dev.battery ?: "--"}%", color = HubColors.TextSecondary, fontSize = 10.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("振动A ${dev.opossum.strengthA}", color = HubColors.TextPrimary, fontSize = 12.sp)
                Button(onClick = { viewModel.controller.applySingleStrengthDelta(dev.address, "A", 10) }, modifier = Modifier.height(26.dp), contentPadding = PaddingValues(horizontal = 8.dp)) { Text("+10", fontSize = 10.sp) }
                Button(onClick = { viewModel.controller.applySingleStrengthDelta(dev.address, "A", -10) }, modifier = Modifier.height(26.dp), contentPadding = PaddingValues(horizontal = 8.dp)) { Text("-10", fontSize = 10.sp) }
                Button(onClick = { viewModel.controller.setDevicePlaying(dev.address, "A", !dev.opossum.playingA) }, modifier = Modifier.height(26.dp), contentPadding = PaddingValues(horizontal = 8.dp)) { Text(if (dev.opossum.playingA) "停A" else "开A", fontSize = 10.sp) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("振动B ${dev.opossum.strengthB}", color = HubColors.TextPrimary, fontSize = 12.sp)
                Button(onClick = { viewModel.controller.applySingleStrengthDelta(dev.address, "B", 10) }, modifier = Modifier.height(26.dp), contentPadding = PaddingValues(horizontal = 8.dp)) { Text("+10", fontSize = 10.sp) }
                Button(onClick = { viewModel.controller.applySingleStrengthDelta(dev.address, "B", -10) }, modifier = Modifier.height(26.dp), contentPadding = PaddingValues(horizontal = 8.dp)) { Text("-10", fontSize = 10.sp) }
                Button(onClick = { viewModel.controller.setDevicePlaying(dev.address, "B", !dev.opossum.playingB) }, modifier = Modifier.height(26.dp), contentPadding = PaddingValues(horizontal = 8.dp)) { Text(if (dev.opossum.playingB) "停B" else "开B", fontSize = 10.sp) }
            }
            Text(
                "当前按键状态：${if (dev.opossum.pressedButtons.isEmpty()) "无按键按下" else dev.opossum.pressedButtons.joinToString(", ")}",
                color = if (dev.opossum.pressedButtons.isNotEmpty()) HubColors.Cyan else HubColors.TextSecondary,
                fontSize = 11.sp
            )
            if (dev.transport == TransportKind.SIMULATOR && online) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { viewModel.simulateOpossumButton(dev.address, 2) }, modifier = Modifier.height(26.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Text("模拟按 HOME(急停)", fontSize = 10.sp, color = HubColors.Amber)
                    }
                    OutlinedButton(onClick = { viewModel.simulateOpossumButton(dev.address, 13) }, modifier = Modifier.height(26.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Text("模拟按 A 键", fontSize = 10.sp)
                    }
                }
            }
        }
    }
}
