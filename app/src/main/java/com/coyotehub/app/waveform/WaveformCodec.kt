package com.coyotehub.app.waveform

import android.util.Base64
import com.coyotehub.app.protocol.CoyoteV3Protocol
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

/**
 * 波形导入导出编解码器：
 * 支持：
 * 1. CoyoteHub JSON 格式（单个或数组）
 * 2. COYOTEHUB_B64:... 分享文本
 * 3. V3 官方 8 字节帧 HEX 文本（每行或空格分隔 4 字节频率 + 4 字节强度）
 */
object WaveformCodec {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    fun exportPatternJson(pattern: WaveformPattern): String = json.encodeToString(pattern)

    fun exportListJson(patterns: List<WaveformPattern>): String = json.encodeToString(patterns)

    fun exportShareCode(pattern: WaveformPattern): String {
        val compact = Json { encodeDefaults = true }.encodeToString(pattern)
        val b64 = Base64.encodeToString(compact.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        return "COYOTEHUB:$b64"
    }

    fun importCustomList(raw: String): List<WaveformPattern> =
        runCatching { json.decodeFromString<List<WaveformPattern>>(raw) }.getOrDefault(emptyList())

    fun importFromText(input: String): Result<WaveformPattern> = runCatching {
        val trimmed = input.trim()
        require(trimmed.isNotEmpty()) { "导入文本为空" }

        when {
            trimmed.startsWith("COYOTEHUB:") -> {
                val b64 = trimmed.removePrefix("COYOTEHUB:").trim()
                val decoded = String(Base64.decode(b64, Base64.DEFAULT), Charsets.UTF_8)
                val p = json.decodeFromString<WaveformPattern>(decoded)
                p.copy(id = "custom_${UUID.randomUUID().toString().take(8)}", builtIn = false)
            }
            trimmed.startsWith("{") -> {
                val p = json.decodeFromString<WaveformPattern>(trimmed)
                require(p.steps.isNotEmpty()) { "波形步数不能为空" }
                p.copy(id = "custom_${UUID.randomUUID().toString().take(8)}", builtIn = false)
            }
            else -> {
                // 尝试解析 16 位十六进制帧（每帧 8 字节 = 4 频率 + 4 强度）
                val hexOnly = trimmed.replace(Regex("[^0-9A-Fa-f]"), "")
                require(hexOnly.length >= 16 && hexOnly.length % 16 == 0) {
                    "无法识别的格式：请粘贴 JSON、COYOTEHUB: 分享码或 V3 8字节 HEX 帧序列"
                }
                val steps = mutableListOf<PulseStep>()
                var idx = 0
                while (idx + 16 <= hexOnly.length) {
                    val frame = hexOnly.substring(idx, idx + 16)
                    val freqs = (0 until 4).map { frame.substring(it * 2, it * 2 + 2).toInt(16) }
                    val amps = (4 until 8).map { frame.substring(it * 2, it * 2 + 2).toInt(16) }
                    for (i in 0 until 4) {
                        val ms = CoyoteV3Protocol.decompressFrequencyToMs(freqs[i].coerceIn(10, 240))
                        steps.add(PulseStep(freqMs = ms, intensity = amps[i].coerceIn(0, 100)))
                    }
                    idx += 16
                }
                WaveformPattern(
                    id = "hex_${UUID.randomUUID().toString().take(8)}",
                    name = "导入 HEX 波形 (${steps.size / 4} 帧)",
                    category = "自定义",
                    description = "从官方 V3 十六进制帧序列导入",
                    builtIn = false,
                    steps = steps
                )
            }
        }
    }
}
