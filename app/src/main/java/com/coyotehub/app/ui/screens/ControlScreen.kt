package com.coyotehub.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import com.coyotehub.app.data.ConnectionState
import com.coyotehub.app.data.DeviceType
import com.coyotehub.app.data.GroupStrengthMode
import com.coyotehub.app.data.ManagedDevice
import com.coyotehub.app.data.TransportKind
import com.coyotehub.app.ui.MainViewModel
import com.coyotehub.app.ui.components.DeviceTypeBadge
import com.coyotehub.app.ui.components.HubCard
import com.coyotehub.app.ui.components.MiniPulseBars
import com.coyotehub.app.ui.components.SectionHeader
import com.coyotehub.app.ui.components.StatusPill
import com.coyotehub.app.ui.theme.HubColors
import com.coyotehub.app.waveform.BuiltInWaveforms
import kotlin.math.roundToInt

@Composable
fun ControlScreen(viewModel: MainViewModel) {
    val devices by viewModel.devices.collectAsState()
    val appData by viewModel.appData.collectAsState()
    val customWaves by viewModel.customWaveforms.collectAsState()
    val allWaves = remember(customWaves) { BuiltInWaveforms.all + customWaves }

    var groupFilter by remember { mutableStateOf("全部") }
    var groupChannel by remember { mutableStateOf("AB") }
    var groupSliderVal by remember { mutableFloatStateOf(0f) }
    var editingDevice by remember { mutableStateOf<ManagedDevice?>(null) }
    var tuningDevice by remember { mutableStateOf<ManagedDevice?>(null) }
    var newGroupDialog by remember { mutableStateOf(false) }

    val filtered = remember(devices, groupFilter) {
        if (groupFilter == "全部") devices else devices.filter { it.groupName == groupFilter }
    }

    val settings = appData.settings
    val sliderMax = if (settings.groupStrengthMode == GroupStrengthMode.PERCENT_OF_LIMIT) 100f else 200f

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
        contentPadding = PaddingValues(top = 10.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 群控总控制台
        item {
            HubCard(borderColor = HubColors.Cyan.copy(alpha = 0.35f)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column {
                            Text("群控统一操作台", color = HubColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Text(
                                "模式：${settings.groupStrengthMode.title}",
                                color = HubColors.Cyan,
                                fontSize = 11.sp
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button(
                                onClick = { viewModel.controller.setGroupPlaying(true, groupChannel) },
                                colors = ButtonDefaults.buttonColors(containerColor = HubColors.Teal),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.height(32.dp)
                            ) {
                                Icon(Icons.Default.PlayArrow, null, modifier = Modifier.size(16.dp))
                                Text("同步开", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = { viewModel.controller.setGroupPlaying(false, groupChannel) },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.height(32.dp)
                            ) {
                                Icon(Icons.Default.Pause, null, modifier = Modifier.size(16.dp))
                                Text("暂停", fontSize = 11.sp)
                            }
                        }
                    }

                    // 目标通道 + 相对增减快捷按钮
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        listOf("A", "B", "AB").forEach { ch ->
                            FilterChip(
                                selected = groupChannel == ch,
                                onClick = { groupChannel = ch },
                                label = { Text(if (ch == "AB") "双通道" else "$ch 通道", fontSize = 11.sp) }
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        Text("相位同步: ${if (settings.phaseSyncEnabled) "开" else "关"}", color = HubColors.TextSecondary, fontSize = 11.sp)
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        listOf(-5 to "-5", -1 to "-1", 1 to "+1", 5 to "+5").forEach { (d, label) ->
                            Button(
                                onClick = { viewModel.controller.applyGroupStrengthDelta(groupChannel, d) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (d > 0) HubColors.SurfaceElevated else HubColors.Border
                                ),
                                contentPadding = PaddingValues(vertical = 6.dp),
                                modifier = Modifier.weight(1f).height(34.dp),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(label, color = if (d > 0) HubColors.Cyan else HubColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                        }
                    }

                    if (settings.groupStrengthMode != GroupStrengthMode.INDEPENDENT_ONLY) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = if (settings.groupStrengthMode == GroupStrengthMode.PERCENT_OF_LIMIT) {
                                    "百分比联动: ${groupSliderVal.roundToInt()}%"
                                } else {
                                    "目标值(受上限约束): ${groupSliderVal.roundToInt()}"
                                },
                                color = HubColors.TextSecondary,
                                fontSize = 11.sp,
                                modifier = Modifier.width(132.dp)
                            )
                            Slider(
                                value = groupSliderVal.coerceIn(0f, sliderMax),
                                onValueChange = { groupSliderVal = it },
                                onValueChangeFinished = {
                                    viewModel.controller.applyGroupStrengthAbsoluteOrPercent(groupChannel, groupSliderVal.roundToInt())
                                },
                                valueRange = 0f..sliderMax,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    // 快捷波形切换
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        allWaves.take(10).forEach { w ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(HubColors.SurfaceElevated)
                                    .border(1.dp, HubColors.Border, RoundedCornerShape(8.dp))
                                    .clickable {
                                        viewModel.controller.setGroupWaveform(w.id, groupChannel)
                                        viewModel.showMessage("已下发波形「${w.name}」到所选设备")
                                    }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                Text(w.name, color = HubColors.TextPrimary, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }

        // 选择与分组工具栏
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(selected = groupFilter == "全部", onClick = { groupFilter = "全部" }, label = { Text("全部 (${devices.size})", fontSize = 11.sp) })
                    appData.groups.forEach { g ->
                        val c = devices.count { it.groupName == g }
                        FilterChip(
                            selected = groupFilter == g,
                            onClick = { groupFilter = g },
                            label = { Text("$g ($c)", fontSize = 11.sp) }
                        )
                    }
                    OutlinedButton(
                        onClick = { newGroupDialog = true },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Icon(Icons.Default.Add, null, modifier = Modifier.size(14.dp))
                        Text("建组", fontSize = 11.sp)
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = { viewModel.controller.selectAll(onlyOnline = true) }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Text("全选在线", fontSize = 11.sp, color = HubColors.Cyan)
                    }
                    TextButton(onClick = { viewModel.controller.invertSelection() }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Text("反选", fontSize = 11.sp, color = HubColors.Cyan)
                    }
                    TextButton(onClick = { viewModel.controller.clearSelection() }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Text("清空", fontSize = 11.sp, color = HubColors.TextSecondary)
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { viewModel.controller.connectAllDiscovered() }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Text("一键全连", fontSize = 11.sp, color = HubColors.Teal)
                    }
                }
            }
        }

        item {
            SectionHeader("设备列表", "支持单选/多选/识别/独立软上限")
        }

        if (filtered.isEmpty()) {
            item {
                HubCard {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth().padding(20.dp)) {
                        Text("暂未发现设备", color = HubColors.TextPrimary, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text("请确保设备已开机，或右上角点击扫描按钮", color = HubColors.TextSecondary, fontSize = 12.sp)
                    }
                }
            }
        }

        items(filtered, key = { it.id }) { dev ->
            DeviceControlCard(
                device = dev,
                onToggleSelect = { viewModel.controller.toggleSelect(dev.address) },
                onConnectToggle = {
                    if (dev.connectionState == ConnectionState.CONNECTED) viewModel.controller.disconnectDevice(dev.address)
                    else viewModel.controller.connectDevice(dev.address)
                },
                onIdentify = { viewModel.controller.identifyDevice(dev.address) },
                onEdit = { editingDevice = dev },
                onTuneLimits = { tuningDevice = dev },
                onStepStrength = { ch, delta -> viewModel.controller.applySingleStrengthDelta(dev.address, ch, delta) },
                onTogglePlay = { ch, play -> viewModel.controller.setDevicePlaying(dev.address, ch, play) },
                onSimWheelDown = { viewModel.simulateWheel(dev.address, -2, 0) },
                onSimWheelUp = { viewModel.simulateWheel(dev.address, 2, 0) }
            )
        }
    }

    // 备注 / 分组 / 设备类型覆写弹窗
    editingDevice?.let { dev ->
        var alias by remember(dev.address) { mutableStateOf(dev.alias) }
        var group by remember(dev.address) { mutableStateOf(dev.groupName) }
        var type by remember(dev.address) { mutableStateOf(dev.type) }
        AlertDialog(
            onDismissRequest = { editingDevice = null },
            containerColor = HubColors.Surface,
            title = { Text("编辑设备：${dev.displayTitle}", color = HubColors.TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = alias, onValueChange = { alias = it }, label = { Text("自定义备注名") }, singleLine = true)
                    OutlinedTextField(value = group, onValueChange = { group = it }, label = { Text("所属分组") }, singleLine = true)
                    Text("设备类型（无名 3.0 可手动指定）", color = HubColors.TextSecondary, fontSize = 11.sp)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DeviceType.entries.forEach { t ->
                            FilterChip(selected = type == t, onClick = { type = t }, label = { Text(t.shortLabel, fontSize = 11.sp) })
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.updateDeviceProfile(dev.address, alias, group, type)
                    editingDevice = null
                }) { Text("保存", color = HubColors.Cyan) }
            },
            dismissButton = {
                TextButton(onClick = { editingDevice = null }) { Text("取消", color = HubColors.TextSecondary) }
            }
        )
    }

    // 软上限与平衡参数 (0xBF) 弹窗
    tuningDevice?.let { dev ->
        var limA by remember(dev.address) { mutableFloatStateOf(dev.softLimitA.toFloat()) }
        var limB by remember(dev.address) { mutableFloatStateOf(dev.softLimitB.toFloat()) }
        var fbA by remember(dev.address) { mutableFloatStateOf(dev.freqBalanceA.toFloat()) }
        var fbB by remember(dev.address) { mutableFloatStateOf(dev.freqBalanceB.toFloat()) }
        var pbA by remember(dev.address) { mutableFloatStateOf(dev.pulseBalanceA.toFloat()) }
        var pbB by remember(dev.address) { mutableFloatStateOf(dev.pulseBalanceB.toFloat()) }
        AlertDialog(
            onDismissRequest = { tuningDevice = null },
            containerColor = HubColors.Surface,
            title = { Text("软上限 & 平衡参数（0xBF）", color = HubColors.TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("0xBF 断电持久化保存且无返回确认。", color = HubColors.Amber, fontSize = 11.sp)
                    Text("A 通道软上限: ${limA.roundToInt()}", fontSize = 12.sp, color = HubColors.TextPrimary)
                    Slider(value = limA, onValueChange = { limA = it }, valueRange = 0f..200f)
                    Text("B 通道软上限: ${limB.roundToInt()}", fontSize = 12.sp, color = HubColors.TextPrimary)
                    Slider(value = limB, onValueChange = { limB = it }, valueRange = 0f..200f)
                    Text("频率平衡1 (A/B): ${fbA.roundToInt()} / ${fbB.roundToInt()}", fontSize = 12.sp, color = HubColors.TextSecondary)
                    Slider(value = fbA, onValueChange = { fbA = it }, valueRange = 0f..255f)
                    Slider(value = fbB, onValueChange = { fbB = it }, valueRange = 0f..255f)
                    Text("强度平衡2 (A/B): ${pbA.roundToInt()} / ${pbB.roundToInt()}", fontSize = 12.sp, color = HubColors.TextSecondary)
                    Slider(value = pbA, onValueChange = { pbA = it }, valueRange = 0f..255f)
                    Slider(value = pbB, onValueChange = { pbB = it }, valueRange = 0f..255f)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.controller.applySoftLimitsAndBalance(
                        dev.address,
                        limA.roundToInt(), limB.roundToInt(),
                        fbA.roundToInt(), fbB.roundToInt(),
                        pbA.roundToInt(), pbB.roundToInt()
                    )
                    tuningDevice = null
                }) { Text("下发并保存", color = HubColors.Cyan) }
            },
            dismissButton = {
                TextButton(onClick = { tuningDevice = null }) { Text("取消", color = HubColors.TextSecondary) }
            }
        )
    }

    if (newGroupDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { newGroupDialog = false },
            containerColor = HubColors.Surface,
            title = { Text("新建设备分组", color = HubColors.TextPrimary) },
            text = { OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("分组名称") }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.controller.addGroup(name)
                    newGroupDialog = false
                }) { Text("确定", color = HubColors.Cyan) }
            },
            dismissButton = { TextButton(onClick = { newGroupDialog = false }) { Text("取消") } }
        )
    }
}

@Composable
private fun DeviceControlCard(
    device: ManagedDevice,
    onToggleSelect: () -> Unit,
    onConnectToggle: () -> Unit,
    onIdentify: () -> Unit,
    onEdit: () -> Unit,
    onTuneLimits: () -> Unit,
    onStepStrength: (String, Int) -> Unit,
    onTogglePlay: (String, Boolean) -> Unit,
    onSimWheelDown: () -> Unit,
    onSimWheelUp: () -> Unit
) {
    val online = device.connectionState == ConnectionState.CONNECTED
    val border = when {
        device.pausedByWheelLock -> HubColors.Crimson
        device.selected && online -> HubColors.Cyan.copy(alpha = 0.7f)
        else -> HubColors.Border
    }

    HubCard(borderColor = border) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                IconButton(onClick = onToggleSelect, modifier = Modifier.size(30.dp)) {
                    Icon(
                        if (device.selected) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank,
                        contentDescription = "选择",
                        tint = if (device.selected) HubColors.Cyan else HubColors.TextSecondary
                    )
                }
                Spacer(Modifier.width(4.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(device.displayTitle, color = HubColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        DeviceTypeBadge(device.type)
                        StatusPill(device.groupName, HubColors.Violet)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "${device.transport.label} · ${device.connectionState.label} · ${device.rssi}dBm",
                            color = if (online) HubColors.Teal else HubColors.TextSecondary,
                            fontSize = 10.sp
                        )
                        device.battery?.let {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.BatteryStd, null, tint = if (it < 20) HubColors.Crimson else HubColors.Teal, modifier = Modifier.size(12.dp))
                                Text("$it%", fontSize = 10.sp, color = HubColors.TextSecondary)
                            }
                        }
                        if (device.pendingZeroConfirm) {
                            StatusPill("待确认归零", HubColors.Amber)
                        } else if (device.zeroCommandSent && device.strengthA == 0 && device.strengthB == 0) {
                            StatusPill("已归零", HubColors.Teal)
                        }
                    }
                }

                IconButton(onClick = onIdentify, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Default.FlashOn, contentDescription = "识别脉冲", tint = HubColors.Amber, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onEdit, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Default.Edit, contentDescription = "编辑", tint = HubColors.TextSecondary, modifier = Modifier.size(16.dp))
                }
                if (device.type.isStimulator) {
                    IconButton(onClick = onTuneLimits, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Default.Tune, contentDescription = "上限与平衡", tint = HubColors.Cyan, modifier = Modifier.size(16.dp))
                    }
                }
                OutlinedButton(
                    onClick = onConnectToggle,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier.height(28.dp)
                ) {
                    Text(if (online) "断开" else "连接", fontSize = 10.sp, color = if (online) HubColors.TextSecondary else HubColors.Cyan)
                }
            }

            if (online && device.type.isStimulator) {
                ChannelRow(
                    channelLabel = "A",
                    value = device.strengthA,
                    limit = device.softLimitA,
                    playing = device.waveA.playing,
                    pulses = device.recentPulseA,
                    accent = HubColors.Cyan,
                    onDec = { onStepStrength("A", -1) },
                    onInc = { onStepStrength("A", 1) },
                    onPlayToggle = { onTogglePlay("A", !device.waveA.playing) }
                )
                ChannelRow(
                    channelLabel = "B",
                    value = device.strengthB,
                    limit = device.softLimitB,
                    playing = device.waveB.playing,
                    pulses = device.recentPulseB,
                    accent = HubColors.Violet,
                    onDec = { onStepStrength("B", -1) },
                    onInc = { onStepStrength("B", 1) },
                    onPlayToggle = { onTogglePlay("B", !device.waveB.playing) }
                )

                if (device.transport == TransportKind.SIMULATOR) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = onSimWheelDown, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) {
                            Text("模拟滚轮 -2", fontSize = 10.sp, color = HubColors.Amber)
                        }
                        TextButton(onClick = onSimWheelUp, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) {
                            Text("模拟滚轮 +2", fontSize = 10.sp, color = HubColors.Amber)
                        }
                    }
                }
            } else if (online && device.type == DeviceType.CIVET) {
                Text("当前气压：${"%.2f".format(device.civet.pressureKpa)} kPa · 详细控制在「配件」页", color = HubColors.Violet, fontSize = 12.sp)
            } else if (online && (device.type == DeviceType.PAWPRINT_V1 || device.type == DeviceType.PAWPRINT_V2)) {
                Text("最近事件 ID=${device.pawprint.lastEventId} 参数=${device.pawprint.lastEventParam} · 详细配置在「配件」页", color = HubColors.Amber, fontSize = 12.sp)
            } else if (online && device.type == DeviceType.OPOSSUM) {
                Text("双通道振动 A=${device.opossum.strengthA} / B=${device.opossum.strengthB} · 按键=${device.opossum.pressedButtons.joinToString()}", color = Color(0xFFFF80AB), fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun ChannelRow(
    channelLabel: String,
    value: Int,
    limit: Int,
    playing: Boolean,
    pulses: List<Int>,
    accent: Color,
    onDec: () -> Unit,
    onInc: () -> Unit,
    onPlayToggle: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(HubColors.Bg)
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        Text(channelLabel, color = accent, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(18.dp))
        IconButton(onClick = onDec, modifier = Modifier.size(28.dp)) {
            Icon(Icons.Default.Remove, null, tint = HubColors.TextPrimary, modifier = Modifier.size(16.dp))
        }
        Text(
            text = "$value",
            color = HubColors.TextPrimary,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.width(34.dp)
        )
        Text("/$limit", color = HubColors.TextSecondary, fontSize = 10.sp, modifier = Modifier.width(34.dp))
        IconButton(onClick = onInc, modifier = Modifier.size(28.dp)) {
            Icon(Icons.Default.Add, null, tint = accent, modifier = Modifier.size(16.dp))
        }
        Spacer(Modifier.weight(1f))
        MiniPulseBars(pulses, accent)
        Spacer(Modifier.width(8.dp))
        IconButton(onClick = onPlayToggle, modifier = Modifier.size(30.dp)) {
            Icon(
                if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                contentDescription = "播放/暂停",
                tint = if (playing) HubColors.Teal else HubColors.TextSecondary
            )
        }
    }
}
