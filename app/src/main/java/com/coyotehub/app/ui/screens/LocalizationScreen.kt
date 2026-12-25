package com.coyotehub.app.ui.screens

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coyotehub.app.localization.LocalizationQuality
import com.coyotehub.app.ui.MainViewModel
import com.coyotehub.app.ui.components.HubCard
import com.coyotehub.app.ui.components.SectionHeader
import com.coyotehub.app.ui.components.StatusPill
import com.coyotehub.app.ui.theme.HubColors
import kotlin.math.max

/**
 * 可扩展多手机/多网关交叉定位雷达界面（支持 2 台镜像候选解 + 3~N 台三角唯一锁定）
 */
@Composable
fun LocalizationScreen(viewModel: MainViewModel) {
    val appData by viewModel.appData.collectAsState()
    val settings = appData.settings
    val anchors by viewModel.anchors.collectAsState()
    val targets by viewModel.localizedTargets.collectAsState()
    val localIp by viewModel.localIp.collectAsState()

    var selectedAddr by remember { mutableStateOf<String?>(null) }
    var xInput by remember(settings.anchorX) { mutableStateOf(settings.anchorX.toString()) }
    var yInput by remember(settings.anchorY) { mutableStateOf(settings.anchorY.toString()) }
    var labelInput by remember(settings.anchorLabel) { mutableStateOf(settings.anchorLabel) }
    var peersInput by remember(settings.anchorPeerIps) { mutableStateOf(settings.anchorPeerIps) }
    var virtualCount by remember { mutableFloatStateOf(viewModel.controller.localizationEngine.getVirtualAnchorCount().toFloat()) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
        contentPadding = PaddingValues(top = 10.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            HubCard(borderColor = HubColors.Cyan.copy(alpha = 0.35f)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("多机交叉定位雷达", color = HubColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Text("本机 IP：$localIp · 在线基站：${anchors.size} 台", color = HubColors.Teal, fontSize = 11.sp)
                        }
                        StatusPill(
                            text = if (anchors.size >= 3) "唯一三角锁定" else if (anchors.size == 2) "双机镜像模式" else "基站不足",
                            color = if (anchors.size >= 3) HubColors.Teal else if (anchors.size == 2) HubColors.Amber else HubColors.Crimson
                        )
                    }

                    // 2D 雷达画布
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(260.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(HubColors.Bg)
                            .border(1.dp, HubColors.Border, RoundedCornerShape(14.dp))
                    ) {
                        val allX = anchors.map { it.x } + targets.mapNotNull { it.primaryPoint?.x } + targets.mapNotNull { it.mirrorPoint?.x }
                        val allY = anchors.map { it.y } + targets.mapNotNull { it.primaryPoint?.y } + targets.mapNotNull { it.mirrorPoint?.y }
                        val minX = (allX.minOrNull() ?: 0f) - 1.2f
                        val maxX = (allX.maxOrNull() ?: 5f) + 1.2f
                        val minY = (allY.minOrNull() ?: -0.5f) - 1.2f
                        val maxY = (allY.maxOrNull() ?: 4f) + 1.2f
                        val span = max(maxX - minX, maxY - minY).coerceAtLeast(3f)
                        val pad = 28f
                        val drawSize = size.minDimension - pad * 2
                        val offsetX = (size.width - drawSize) / 2f
                        val offsetY = (size.height - drawSize) / 2f
                        fun toScreen(wx: Float, wy: Float): Offset = Offset(
                            x = offsetX + (wx - minX) / span * drawSize,
                            y = offsetY + drawSize - (wy - minY) / span * drawSize
                        )

                        // 米制网格
                        val gridStep = 1f
                        var gx = kotlin.math.floor(minX).toFloat()
                        while (gx <= maxX) {
                            val p0 = toScreen(gx, minY)
                            val p1 = toScreen(gx, maxY)
                            drawLine(HubColors.Border.copy(alpha = 0.4f), p0, p1, 1f)
                            gx += gridStep
                        }
                        var gy = kotlin.math.floor(minY).toFloat()
                        while (gy <= maxY) {
                            val p0 = toScreen(minX, gy)
                            val p1 = toScreen(maxX, gy)
                            drawLine(HubColors.Border.copy(alpha = 0.4f), p0, p1, 1f)
                            gy += gridStep
                        }

                        // 若选中目标，画出各基站测距圆弧
                        val focusTarget = targets.firstOrNull { it.deviceAddress == selectedAddr } ?: targets.firstOrNull()
                        focusTarget?.observations?.forEach { obs ->
                            val c = toScreen(obs.x, obs.y)
                            val radiusPx = (obs.distanceM / span) * drawSize
                            drawCircle(
                                color = HubColors.Cyan.copy(alpha = 0.25f),
                                radius = radiusPx,
                                center = c,
                                style = Stroke(width = 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
                            )
                        }

                        val textPaint = Paint().apply {
                            color = android.graphics.Color.parseColor("#EAF0FA")
                            textSize = 24f
                            isAntiAlias = true
                        }

                        // 绘制基站
                        anchors.forEach { a ->
                            val pos = toScreen(a.x, a.y)
                            drawCircle(HubColors.Amber, radius = 12f, center = pos)
                            drawCircle(HubColors.Bg, radius = 5f, center = pos)
                            drawContext.canvas.nativeCanvas.drawText(
                                "${a.label} (${"%.1f".format(a.x)},${"%.1f".format(a.y)})",
                                pos.x + 14f, pos.y + 8f, textPaint
                            )
                        }

                        // 绘制目标设备
                        targets.forEach { t ->
                            val isFocus = t.deviceAddress == focusTarget?.deviceAddress
                            t.primaryPoint?.let { p ->
                                val sp = toScreen(p.x, p.y)
                                drawCircle(
                                    color = if (isFocus) HubColors.Cyan else HubColors.Teal,
                                    radius = if (isFocus) 11f else 8f,
                                    center = sp
                                )
                                drawContext.canvas.nativeCanvas.drawText(
                                    t.displayName,
                                    sp.x + 12f, sp.y - 6f, textPaint
                                )
                            }
                            t.mirrorPoint?.let { mp ->
                                val sp = toScreen(mp.x, mp.y)
                                drawCircle(
                                    color = HubColors.Violet.copy(alpha = 0.65f),
                                    radius = 8f,
                                    center = sp,
                                    style = Stroke(width = 3f)
                                )
                            }
                        }
                    }

                    Text(
                        text = "物理说明：2 台手机测距会得到基线两侧对称镜像解（实心+虚环）；接入 ≥3 台手机或 ESP32 节点即可唯一三角锁定，室内 BLE 多径误差通常约 1～3 米，建议先 1m 校准。",
                        color = HubColors.TextSecondary,
                        fontSize = 11.sp
                    )
                }
            }
        }

        // 基站组网与模拟控制
        item {
            HubCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionHeader("基站组网配置", "同 Wi-Fi / 热点 UDP:${settings.anchorUdpPort}")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("启用多机 UDP 协作定位同步", color = HubColors.TextPrimary, fontSize = 13.sp)
                        Switch(
                            checked = settings.anchorEnabled,
                            onCheckedChange = { viewModel.updateSettings { s -> s.copy(anchorEnabled = it) } }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("单机演示：启用虚拟副基站", color = HubColors.TextPrimary, fontSize = 13.sp)
                        Switch(
                            checked = settings.rssiSimulateAnchors,
                            onCheckedChange = { viewModel.updateSettings { s -> s.copy(rssiSimulateAnchors = it) } }
                        )
                    }
                    if (settings.rssiSimulateAnchors) {
                        Text("虚拟副基站数量：${virtualCount.toInt()}（含本机共 ${virtualCount.toInt() + 1} 台）", color = HubColors.Amber, fontSize = 11.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(1 to "双机镜像(2)", 2 to "三角锁定(3)", 3 to "四基站(4)").forEach { (c, lbl) ->
                                FilterChip(
                                    selected = virtualCount.toInt() == c,
                                    onClick = {
                                        virtualCount = c.toFloat()
                                        viewModel.controller.localizationEngine.setVirtualAnchorCount(c)
                                    },
                                    label = { Text(lbl, fontSize = 11.sp) }
                                )
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(value = labelInput, onValueChange = { labelInput = it }, label = { Text("本机名称") }, modifier = Modifier.weight(1.2f), singleLine = true)
                        OutlinedTextField(value = xInput, onValueChange = { xInput = it }, label = { Text("X (米)") }, modifier = Modifier.weight(0.7f), singleLine = true)
                        OutlinedTextField(value = yInput, onValueChange = { yInput = it }, label = { Text("Y (米)") }, modifier = Modifier.weight(0.7f), singleLine = true)
                    }
                    OutlinedTextField(
                        value = peersInput,
                        onValueChange = { peersInput = it },
                        label = { Text("指定对端手机 IP（逗号分隔，防热点禁广播）") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Button(
                        onClick = {
                            viewModel.updateSettings {
                                it.copy(
                                    anchorLabel = labelInput.ifBlank { "主机" },
                                    anchorX = xInput.toFloatOrNull() ?: 0f,
                                    anchorY = yInput.toFloatOrNull() ?: 0f,
                                    anchorPeerIps = peersInput
                                )
                            }
                            viewModel.showMessage("已更新本机基站坐标与对端 IP")
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("保存基站坐标") }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("双机时仅取基线前向半平面解", color = HubColors.TextSecondary, fontSize = 12.sp)
                        Switch(
                            checked = settings.rssiFrontHalfPlaneOnly,
                            onCheckedChange = { viewModel.updateSettings { s -> s.copy(rssiFrontHalfPlaneOnly = it) } }
                        )
                    }

                    Text("1m 基准功率 TxPower: ${"%.1f".format(settings.rssiTxPowerAt1m)} dBm", fontSize = 11.sp, color = HubColors.TextSecondary)
                    Slider(
                        value = settings.rssiTxPowerAt1m,
                        onValueChange = { viewModel.updateSettings { s -> s.copy(rssiTxPowerAt1m = it) } },
                        valueRange = -80f..-35f
                    )
                    Text("室内路径损耗指数 n: ${"%.2f".format(settings.rssiPathLossExponent)}", fontSize = 11.sp, color = HubColors.TextSecondary)
                    Slider(
                        value = settings.rssiPathLossExponent,
                        onValueChange = { viewModel.updateSettings { s -> s.copy(rssiPathLossExponent = it) } },
                        valueRange = 1.6f..4.0f
                    )
                }
            }
        }

        item { SectionHeader("定位结果列表", "点击设备在雷达图中高亮测距圆弧") }

        items(targets, key = { it.deviceAddress }) { t ->
            val focus = selectedAddr == t.deviceAddress
            HubCard(borderColor = if (focus) HubColors.Cyan else HubColors.Border) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(t.displayName, color = HubColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            StatusPill(
                                text = t.quality.label,
                                color = when (t.quality) {
                                    LocalizationQuality.MultiLocked -> HubColors.Teal
                                    LocalizationQuality.DualMirror, LocalizationQuality.DualFrontLocked -> HubColors.Amber
                                    LocalizationQuality.Insufficient -> HubColors.TextSecondary
                                }
                            )
                        }
                        val coordText = t.primaryPoint?.let {
                            "相对坐标: (${"%.2f".format(it.x)}m, ${"%.2f".format(it.y)}m)" +
                                (t.mirrorPoint?.let { m -> "  镜像: (${"%.2f".format(m.x)}m, ${"%.2f".format(m.y)}m)" } ?: "")
                        } ?: "等待更多基站观测"
                        Text(coordText, color = HubColors.Cyan, fontSize = 12.sp)
                        Text(
                            t.observations.joinToString("  |  ") { "${it.anchorLabel}: ${"%.1f".format(it.distanceM)}m (${"%.0f".format(it.rssi)}dBm)" },
                            color = HubColors.TextSecondary,
                            fontSize = 10.sp
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        OutlinedButton(
                            onClick = { selectedAddr = t.deviceAddress },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.height(28.dp)
                        ) { Text(if (focus) "已锁定" else "聚焦", fontSize = 10.sp) }
                        Spacer(Modifier.height(4.dp))
                        OutlinedButton(
                            onClick = { viewModel.calibrateRssiAt1m(t.deviceAddress) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.height(28.dp)
                        ) { Text("1m校准", fontSize = 10.sp) }
                    }
                }
            }
        }
    }
}
