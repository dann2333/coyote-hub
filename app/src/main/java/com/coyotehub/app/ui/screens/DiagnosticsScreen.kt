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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coyotehub.app.data.TransportMode
import com.coyotehub.app.ui.MainViewModel
import com.coyotehub.app.ui.components.HubCard
import com.coyotehub.app.ui.components.SectionHeader
import com.coyotehub.app.ui.components.StatusPill
import com.coyotehub.app.ui.theme.HubColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 诊断、真我 GT6 并发压测、USB OTG / ESP32 网关扩展、Root 工具箱与实时日志
 */
@Composable
fun DiagnosticsScreen(
    viewModel: MainViewModel,
    onRequestBluetoothPermissions: () -> Unit
) {
    val bm by viewModel.benchmark.collectAsState()
    val appData by viewModel.appData.collectAsState()
    val settings = appData.settings
    val logs by viewModel.logs.collectAsState()
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    var lanUrlInput by remember(settings.lanGatewayUrl) { mutableStateOf(settings.lanGatewayUrl) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
        contentPadding = PaddingValues(top = 10.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 传输后端切换
        item {
            HubCard(borderColor = HubColors.Cyan.copy(alpha = 0.35f)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionHeader("运行后端模式", "一键切换模拟演示 / 真机 BLE / 多端融合")
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        TransportMode.entries.forEach { m ->
                            FilterChip(
                                selected = settings.transportMode == m,
                                onClick = {
                                    if (m != TransportMode.SIMULATOR) onRequestBluetoothPermissions()
                                    viewModel.switchTransportMode(m)
                                },
                                label = {
                                    Text(
                                        when (m) {
                                            TransportMode.SIMULATOR -> "模拟器(免硬件)"
                                            TransportMode.ANDROID_BLE_ONLY -> "仅真机BLE"
                                            TransportMode.HYBRID_ALL -> "BLE+OTG+ESP32"
                                        },
                                        fontSize = 11.sp
                                    )
                                }
                            )
                        }
                    }
                    Text(
                        "提示：真我 GT6（骁龙8 Gen3）实机测试时请切到「仅真机BLE」或「BLE+OTG+ESP32」模式，观察下方并发上限与 100ms 推流抖动。",
                        color = HubColors.TextSecondary,
                        fontSize = 11.sp
                    )
                }
            }
        }

        // 实时并发压测面板
        item {
            HubCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SectionHeader("蓝牙并发极限压测面板", "10Hz 主时钟监控")
                        StatusPill(bm.activeScanState, HubColors.Cyan)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        StatBox("当前在线", "${bm.connectedCount}", Modifier.weight(1f))
                        StatBox("历史峰值", "${bm.maxConnectedObserved}", Modifier.weight(1f))
                        StatBox("主时钟 Hz", "%.2f".format(bm.actualTickHz), Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        StatBox("平均抖动", "%.1fms".format(bm.avgJitterMs), Modifier.weight(1f))
                        StatBox("GATT 133", "${bm.gatt133Count}", Modifier.weight(1f))
                        StatBox("限流命中", "${bm.scanThrottleHits}", Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        StatBox("累计发包", "${bm.totalPacketsSent}", Modifier.weight(1f))
                        StatBox("写包失败", "${bm.totalPacketsFailed}", Modifier.weight(1f))
                        StatBox("USB网关", "${bm.usbDevicesDetected} 台", Modifier.weight(1f))
                    }
                }
            }
        }

        // 扩展网关：USB OTG & LAN ESP32
        item {
            HubCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionHeader("外挂射频扩展后端（突破手机连接上限）", "免 Root 可用")
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("USB OTG 串口网关（ESP32 / nRF52840）", color = HubColors.TextPrimary, fontSize = 13.sp)
                            Text("检测到 ${bm.usbDevicesDetected} 块兼容开发板", color = HubColors.TextSecondary, fontSize = 10.sp)
                        }
                        Switch(
                            checked = settings.usbGatewayEnabled,
                            onCheckedChange = {
                                viewModel.updateSettings { s -> s.copy(usbGatewayEnabled = it) }
                                if (it) viewModel.controller.usbTransport.attachIfPermitted(settings.usbBaudRate)
                            }
                        )
                    }

                    OutlinedTextField(
                        value = lanUrlInput,
                        onValueChange = { lanUrlInput = it },
                        label = { Text("LAN ESP32 WebSocket 网关地址") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                viewModel.updateSettings { it.copy(lanGatewayEnabled = true, lanGatewayUrl = lanUrlInput) }
                                viewModel.controller.lanTransport.connectGateway(lanUrlInput)
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text(if (bm.lanGatewayConnected) "重连网关" else "连接网关", fontSize = 12.sp) }
                        OutlinedButton(
                            onClick = {
                                viewModel.updateSettings { it.copy(lanGatewayEnabled = false) }
                                viewModel.controller.lanTransport.disconnectGateway()
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("断开网关", fontSize = 12.sp) }
                    }
                    StatusPill(
                        if (bm.lanGatewayConnected) "LAN 网关已连接" else "LAN 网关未连接",
                        if (bm.lanGatewayConnected) HubColors.Teal else HubColors.TextSecondary
                    )
                }
            }
        }

        // Root 增强工具箱
        item {
            HubCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        SectionHeader("Root 可选增强工具箱", "免 Root 不影响核心功能")
                        StatusPill(if (bm.rootAvailable) "已检测到 su" else "未 Root", if (bm.rootAvailable) HubColors.Teal else HubColors.Amber)
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("连续 GATT 133 时自动尝试重启蓝牙栈", color = HubColors.TextPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                        Switch(
                            checked = settings.rootAutoRecoverBtOn133,
                            onCheckedChange = { viewModel.updateSettings { s -> s.copy(rootAutoRecoverBtOn133 = it) } }
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = { viewModel.runRootDozeWhitelist() }, modifier = Modifier.weight(1f)) { Text("加 Doze 白名单", fontSize = 11.sp) }
                        OutlinedButton(onClick = { viewModel.runRootRestartBluetooth() }, modifier = Modifier.weight(1f)) { Text("重启蓝牙栈", fontSize = 11.sp) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = { viewModel.setRootHciLog(true) }, modifier = Modifier.weight(1f)) { Text("开 HCI 抓包", fontSize = 11.sp) }
                        OutlinedButton(onClick = { viewModel.setRootHciLog(false) }, modifier = Modifier.weight(1f)) { Text("关 HCI 抓包", fontSize = 11.sp) }
                    }
                }
            }
        }

        // 实时事件与协议日志
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                SectionHeader("实时协议与运行日志 (${logs.size})", "最近 160 条")
                OutlinedButton(onClick = { viewModel.controller.clearLogs() }, modifier = Modifier.height(28.dp), contentPadding = PaddingValues(horizontal = 10.dp)) {
                    Text("清空", fontSize = 11.sp)
                }
            }
        }

        items(logs) { log ->
            val col = when (log.level) {
                "ERROR" -> HubColors.Crimson
                "WARN" -> HubColors.Amber
                else -> HubColors.Teal
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(HubColors.Surface)
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(timeFmt.format(Date(log.timestampMs)), color = HubColors.TextSecondary, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                Text("[${log.tag}]", color = col, fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                Text(log.message, color = HubColors.TextPrimary, fontSize = 10.sp, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun StatBox(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(HubColors.Bg)
            .padding(vertical = 8.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(value, color = HubColors.Cyan, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(2.dp))
        Text(label, color = HubColors.TextSecondary, fontSize = 10.sp)
    }
}
