package com.coyotehub.app.waveform

import com.coyotehub.app.protocol.CoyoteV3Protocol
import kotlinx.serialization.Serializable
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 单个 25ms 脉冲采样点（每 4 个组成一包 100ms B0 帧）
 */
@Serializable
data class PulseStep(
    val freqMs: Int = 20,      // 周期 10..1000 ms（会自动压缩到 V3 10..240）
    val intensity: Int = 50    // 脉宽/波形强度 0..100
)

@Serializable
data class WaveformPattern(
    val id: String,
    val name: String,
    val category: String = "经典",
    val description: String = "",
    val builtIn: Boolean = true,
    val steps: List<PulseStep> // 数量最好是 4 的倍数；不足会自动循环补齐
) {
    /**
     * 获取当前全局主时钟 Tick（每 Tick = 100ms）对应的 4 组 V3 脉冲数据，确保多设备相位同步
     */
    fun sampleV3Packet(
        tickIndex: Long,
        freqMultiplier: Float = 1f,
        widthScale: Float = 1f,
        fadeFactor: Float = 1f
    ): CoyoteV3Protocol.ChannelPulse {
        if (steps.isEmpty()) {
            return CoyoteV3Protocol.ChannelPulse.silenced()
        }
        val freqs = IntArray(4)
        val widths = IntArray(4)
        val base = ((tickIndex * 4L) % steps.size).toInt().let { if (it < 0) it + steps.size else it }
        for (i in 0 until 4) {
            val s = steps[(base + i) % steps.size]
            val scaledPeriod = (s.freqMs / freqMultiplier.coerceIn(0.25f, 4.0f)).roundToInt().coerceIn(10, 1000)
            freqs[i] = CoyoteV3Protocol.compressFrequency(scaledPeriod)
            widths[i] = (s.intensity * widthScale.coerceIn(0f, 2f) * fadeFactor.coerceIn(0f, 1f))
                .roundToInt()
                .coerceIn(0, 100)
        }
        return CoyoteV3Protocol.ChannelPulse(freqs, widths)
    }

    /**
     * 供负鼠振动器使用的 4 字节强度序列 (0..100)
     */
    fun sampleVibration(
        tickIndex: Long,
        widthScale: Float = 1f,
        fadeFactor: Float = 1f
    ): IntArray {
        val pulse = sampleV3Packet(tickIndex, 1f, widthScale, fadeFactor)
        return pulse.intensities
    }
}

object BuiltInWaveforms {

    val all: List<WaveformPattern> by lazy {
        listOf(
            // 1. 呼吸
            WaveformPattern(
                id = "breathe",
                name = "正弦缓变",
                category = "连续",
                description = "15ms 载波周期，正弦包络 0-95",
                steps = (0 until 40).map { i ->
                    val phase = (sin(i * 2 * PI / 40.0 - PI / 2) + 1) / 2
                    PulseStep(freqMs = 15, intensity = (phase * 95).roundToInt())
                }
            ),
            // 2. 潮汐
            WaveformPattern(
                id = "tide",
                name = "频幅同步",
                category = "连续",
                description = "周期 12-120ms 与幅值 15-100 同步调制",
                steps = (0 until 48).map { i ->
                    val p = (sin(i * 2 * PI / 48.0 - PI / 2) + 1) / 2
                    PulseStep(
                        freqMs = (120 - p * 105).roundToInt().coerceIn(12, 140),
                        intensity = (15 + p * 85).roundToInt().coerceIn(0, 100)
                    )
                }
            ),
            // 3. 脉动
            WaveformPattern(
                id = "pulse_burst",
                name = "脉冲群",
                category = "节奏",
                description = "4 步突发 + 8 步间隔周期序列",
                steps = List(24) { i ->
                    when (i % 12) {
                        in 0..2 -> PulseStep(12, 90)
                        3 -> PulseStep(12, 45)
                        else -> PulseStep(100, 0)
                    }
                }
            ),
            // 4. 双拍
            WaveformPattern(
                id = "heartbeat",
                name = "双拍节律",
                category = "节奏",
                description = "双峰突发包络 + 长间隔",
                steps = listOf(
                    PulseStep(12, 85), PulseStep(12, 95), PulseStep(12, 40), PulseStep(20, 0),
                    PulseStep(20, 0), PulseStep(12, 65), PulseStep(12, 80), PulseStep(20, 0),
                    PulseStep(40, 0), PulseStep(40, 0), PulseStep(40, 0), PulseStep(40, 0),
                    PulseStep(40, 0), PulseStep(40, 0), PulseStep(40, 0), PulseStep(40, 0)
                )
            ),
            // 5. 阶梯波
            WaveformPattern(
                id = "escalator",
                name = "四阶递进",
                category = "阶跃",
                description = "四级频率与幅值阶跃上升",
                steps = (0 until 32).map { i ->
                    val tier = i / 8
                    val freq = listOf(80, 45, 22, 12)[tier]
                    val amp = listOf(25, 50, 75, 100)[tier]
                    PulseStep(freq, amp)
                }
            ),
            // 6. 中高频调制
            WaveformPattern(
                id = "gentle_wave",
                name = "中高频调制",
                category = "连续",
                description = "周期 10-22ms，幅值 30-70 平滑波动",
                steps = (0 until 32).map { i ->
                    val p = (sin(i * 2 * PI / 32.0) + 1) / 2
                    PulseStep(freqMs = 10 + (p * 12).roundToInt(), intensity = (30 + p * 40).roundToInt())
                }
            ),
            // 7. 双频交替
            WaveformPattern(
                id = "dual_freq",
                name = "双频切换",
                category = "经典",
                description = "10Hz 与 100Hz 方波交替",
                steps = (0 until 40).map { i ->
                    if (i < 20) PulseStep(100, 90) else PulseStep(10, 80)
                }
            ),
            // 8. 锯齿包络
            WaveformPattern(
                id = "thrust",
                name = "锯齿包络",
                category = "经典",
                description = "固定 100Hz 线性上升后归零",
                steps = listOf(
                    20, 40, 60, 80, 90, 95, 100, 0, 0, 0, 0, 0
                ).flatMap { w -> listOf(PulseStep(10, w), PulseStep(10, w)) }
            ),
            // 9. 低频方波
            WaveformPattern(
                id = "low_thump",
                name = "低频方波",
                category = "阶跃",
                description = "140ms 固定周期，幅值 95",
                steps = List(16) { PulseStep(140, 95) }
            ),
            // 10. 高频恒定
            WaveformPattern(
                id = "high_tingle",
                name = "高频恒定",
                category = "经典",
                description = "100Hz 固定周期，幅值 75",
                steps = List(16) { PulseStep(10, 75) }
            ),
            // 11. 扫频递增
            WaveformPattern(
                id = "accel",
                name = "扫频递增",
                category = "阶跃",
                description = "周期从 140ms 递减至 10ms",
                steps = listOf(140, 130, 120, 110, 100, 90, 80, 70, 60, 50, 40, 30, 20, 15, 10, 10)
                    .flatMap { f -> listOf(PulseStep(f, 95), PulseStep(f, 95)) }
            ),
            // 12. 窄占空脉冲
            WaveformPattern(
                id = "spike",
                name = "窄占空脉冲",
                category = "阶跃",
                description = "低占空比 3/40 突发帧",
                steps = (0 until 40).map { i ->
                    if (i in 36..38) PulseStep(10, 100) else PulseStep(20, 0)
                }
            )
        )
    }

    fun findById(id: String, custom: List<WaveformPattern> = emptyList()): WaveformPattern =
        custom.firstOrNull { it.id == id }
            ?: all.firstOrNull { it.id == id }
            ?: all.first()
}
