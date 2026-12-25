package com.coyotehub.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coyotehub.app.ui.MainViewModel
import com.coyotehub.app.ui.components.HubCard
import com.coyotehub.app.ui.components.SectionHeader
import com.coyotehub.app.ui.components.StatusPill
import com.coyotehub.app.ui.components.WaveformPreviewCanvas
import com.coyotehub.app.ui.theme.HubColors
import com.coyotehub.app.waveform.BuiltInWaveforms
import com.coyotehub.app.waveform.PulseStep
import com.coyotehub.app.waveform.WaveformCodec
import com.coyotehub.app.waveform.WaveformPattern
import java.util.UUID
import kotlin.math.roundToInt

@Composable
fun WaveformsScreen(
    viewModel: MainViewModel,
    onRequestAudioPermission: () -> Unit
) {
    val appData by viewModel.appData.collectAsState()
    val customWaves by viewModel.customWaveforms.collectAsState()
    val audioFrame by viewModel.audioFrame.collectAsState()
    val sceneState by viewModel.sceneState.collectAsState()
    val clipboard = LocalClipboardManager.current

    var freqMul by remember { mutableFloatStateOf(1.0f) }
    var widthScale by remember { mutableFloatStateOf(1.0f) }
    var channelTarget by remember { mutableStateOf("AB") }
    var showImportDialog by remember { mutableStateOf(false) }

    // 交互式波形编辑器（16 个 25ms 点 = 400ms 循环帧）
    var editorName by remember { mutableStateOf("我的自定义波形") }
    var editorFreqMs by remember { mutableFloatStateOf(20f) }
    val editorAmps = remember { mutableStateListOf(10, 25, 45, 70, 90, 100, 85, 60, 40, 20, 0, 0, 30, 65, 95, 50) }

    val allWaves = remember(customWaves) { BuiltInWaveforms.all + customWaves }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
        contentPadding = PaddingValues(top = 10.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 全局实时调参 + 音频律动
        item {
            HubCard(borderColor = HubColors.Cyan.copy(alpha = 0.35f)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("实时波形调参 & 音频律动", color = HubColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("A", "B", "AB").forEach { ch ->
                                FilterChip(selected = channelTarget == ch, onClick = { channelTarget = ch }, label = { Text(ch, fontSize = 11.sp) })
                            }
                        }
                    }

                    Text("频率倍率: ${"%.2f".format(freqMul)}×", color = HubColors.TextSecondary, fontSize = 11.sp)
                    Slider(
                        value = freqMul,
                        onValueChange = {
                            freqMul = it
                            viewModel.controller.updateGroupWaveformTuning(channelTarget, freqMul, widthScale)
                        },
                        valueRange = 0.4f..2.5f
                    )
                    Text("脉宽缩放: ${(widthScale * 100).roundToInt()}%", color = HubColors.TextSecondary, fontSize = 11.sp)
                    Slider(
                        value = widthScale,
                        onValueChange = {
                            widthScale = it
                            viewModel.controller.updateGroupWaveformTuning(channelTarget, freqMul, widthScale)
                        },
                        valueRange = 0.2f..1.6f
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Default.Mic, null, tint = if (audioFrame.active) HubColors.Teal else HubColors.TextSecondary)
                            Column {
                                Text("音频律动模式（实时驱动频率/脉宽）", color = HubColors.TextPrimary, fontSize = 12.sp)
                                Text(
                                    if (audioFrame.active) {
                                        "周期 ${audioFrame.suggestedFreqMs}ms · 脉宽 ${audioFrame.suggestedPulseWidth}%" +
                                            if (viewModel.controller.audioEngine.isSimulated()) " (演示节拍)" else ""
                                    } else "开启后可随音乐/环境声实时变化（无权限自动用演示节拍）",
                                    color = HubColors.TextSecondary,
                                    fontSize = 10.sp
                                )
                            }
                        }
                        Switch(
                            checked = audioFrame.active,
                            onCheckedChange = { enable ->
                                if (enable) {
                                    onRequestAudioPermission()
                                    viewModel.controller.audioEngine.start(appData.settings.audioSensitivity, allowFallbackSimulation = true)
                                    viewModel.controller.setGroupPlaying(true, channelTarget)
                                } else {
                                    viewModel.controller.audioEngine.stop()
                                }
                            }
                        )
                    }
                    if (audioFrame.active) {
                        LinearProgressIndicator(
                            progress = { audioFrame.level },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                            color = HubColors.Teal,
                            trackColor = HubColors.Bg
                        )
                    }
                }
            }
        }

        // 自动化剧本编排
        item {
            HubCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SectionHeader("定时循环 / 自动化剧本", "同步驱动选中设备")
                        if (sceneState.running) {
                            StatusPill("${sceneState.activeSceneName} · ${sceneState.stepIndex + 1}/${sceneState.totalSteps} (${sceneState.remainingSec}s)", HubColors.Teal)
                        }
                    }
                    appData.scenes.forEach { scene ->
                        val active = sceneState.running && sceneState.activeSceneId == scene.id
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(HubColors.Bg)
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(scene.name, color = HubColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                Text(
                                    "${scene.steps.size} 步 · ${if (scene.loop) "循环" else "单次"} · 总时长 ${scene.steps.sumOf { it.durationSec }}s",
                                    color = HubColors.TextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                            Button(
                                onClick = {
                                    if (active) viewModel.controller.scriptEngine.stop()
                                    else viewModel.controller.scriptEngine.start(scene)
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = if (active) HubColors.Crimson else HubColors.Teal),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.height(30.dp)
                            ) {
                                Icon(if (active) Icons.Default.Stop else Icons.Default.PlayArrow, null, modifier = Modifier.size(16.dp))
                                Text(if (active) "停止" else "运行", fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }

        // 自定义波形绘制编辑器
        item {
            HubCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SectionHeader("自定义波形编辑器", "点击/拖动柱状点修改脉宽")
                        OutlinedButton(
                            onClick = { showImportDialog = true },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                            modifier = Modifier.height(28.dp)
                        ) { Text("导入 JSON/HEX", fontSize = 11.sp) }
                    }
                    OutlinedTextField(
                        value = editorName,
                        onValueChange = { editorName = it },
                        label = { Text("波形名称") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("基准周期: ${editorFreqMs.roundToInt()} ms (≈ ${1000 / editorFreqMs.roundToInt().coerceAtLeast(1)} Hz)", color = HubColors.TextSecondary, fontSize = 11.sp)
                    Slider(value = editorFreqMs, onValueChange = { editorFreqMs = it }, valueRange = 10f..200f)

                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(110.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(HubColors.Bg)
                            .border(1.dp, HubColors.Border, RoundedCornerShape(10.dp))
                            .pointerInput(Unit) {
                                detectTapGestures { pos ->
                                    val idx = ((pos.x / size.width) * editorAmps.size).toInt().coerceIn(0, editorAmps.lastIndex)
                                    val amp = ((1f - pos.y / size.height) * 100f).roundToInt().coerceIn(0, 100)
                                    editorAmps[idx] = amp
                                }
                            }
                            .padding(6.dp)
                    ) {
                        val gap = 4f
                        val bw = (size.width - gap * (editorAmps.size - 1)) / editorAmps.size
                        editorAmps.forEachIndexed { idx, amp ->
                            val h = (amp / 100f) * size.height
                            drawRect(
                                color = HubColors.Cyan.copy(alpha = 0.85f),
                                topLeft = Offset(idx * (bw + gap), size.height - h),
                                size = Size(bw, h.coerceAtLeast(3f))
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                val p = WaveformPattern(
                                    id = "custom_${UUID.randomUUID().toString().take(8)}",
                                    name = editorName.ifBlank { "自定义波形" },
                                    category = "自定义",
                                    description = "用户手绘 16 步自定义波形",
                                    builtIn = false,
                                    steps = editorAmps.map { PulseStep(editorFreqMs.roundToInt(), it) }
                                )
                                viewModel.saveWaveform(p)
                                viewModel.controller.setGroupWaveform(p.id, channelTarget)
                                viewModel.showMessage("已保存并应用「${p.name}」")
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("保存并应用到选中设备", fontSize = 12.sp) }
                    }
                }
            }
        }

        item { SectionHeader("波形库 (${allWaves.size})", "含 12 款经典预设与自定义波形") }

        items(allWaves, key = { it.id }) { wave ->
            HubCard {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(wave.name, color = HubColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            StatusPill(wave.category, if (wave.builtIn) HubColors.Cyan else HubColors.Violet)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = {
                                val code = WaveformCodec.exportShareCode(wave)
                                clipboard.setText(AnnotatedString(code))
                                viewModel.showMessage("已复制「${wave.name}」分享码到剪贴板")
                            }) { Text("导出码", fontSize = 11.sp, color = HubColors.TextSecondary) }
                            if (!wave.builtIn) {
                                IconButton(onClick = { viewModel.deleteWaveform(wave.id) }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Default.Delete, null, tint = HubColors.Crimson, modifier = Modifier.size(16.dp))
                                }
                            }
                            Button(
                                onClick = {
                                    viewModel.controller.setGroupWaveform(wave.id, channelTarget)
                                    viewModel.controller.setGroupPlaying(true, channelTarget)
                                    viewModel.showMessage("正在向选中设备播放「${wave.name}」")
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                modifier = Modifier.height(28.dp)
                            ) { Text("应用", fontSize = 11.sp) }
                        }
                    }
                    if (wave.description.isNotBlank()) {
                        Text(wave.description, color = HubColors.TextSecondary, fontSize = 11.sp)
                    }
                    WaveformPreviewCanvas(wave.steps, color = if (wave.builtIn) HubColors.Cyan else HubColors.Violet)
                }
            }
        }
    }

    if (showImportDialog) {
        var text by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            containerColor = HubColors.Surface,
            title = { Text("导入波形（JSON / 分享码 / V3 HEX）", color = HubColors.TextPrimary) },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("粘贴 COYOTEHUB:... / JSON / 8字节HEX帧") },
                    minLines = 4,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (viewModel.importWaveformText(text)) showImportDialog = false
                }) { Text("导入", color = HubColors.Cyan) }
            },
            dismissButton = { TextButton(onClick = { showImportDialog = false }) { Text("取消") } }
        )
    }
}
