package com.coyotehub.app.protocol

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sqrt

/**
 * 郊狼 2.0 (D-LAB ESTIM01) 蓝牙协议编解码器
 * 严格遵循官方 dungeonlab-open/dglab-bluetooth-protocol/coyote/v2/README_CN.md
 * 3 字节强度与波形数据均采用小端序（低字节在前）
 */
object CoyoteV2Protocol {

    /**
     * 写入 0x180B -> 0x1507 的固定初始化指令：步长=10，最大值=2000 (0x07D0 小端)
     */
    val STRENGTH_CONFIG_BYTES: ByteArray = byteArrayOf(0x0A, 0xD0.toByte(), 0x07)

    data class WaveXYZ(
        val x: Int, // 0..31 (5 bits)
        val y: Int, // 0..1023 (10 bits)
        val z: Int  // 0..31 (5 bits)
    )

    data class StrengthAB(
        val strengthA: Int, // 0..200
        val strengthB: Int  // 0..200
    )

    /**
     * 构建 PWM_AB2 (0x1504): 21-11bit = S_A, 10-0bit = S_B, S = display * 10
     */
    fun buildStrengthPacket(strengthA: Int, strengthB: Int): ByteArray {
        val sA = (strengthA.coerceIn(0, 200) * 10) and 0x7FF
        val sB = (strengthB.coerceIn(0, 200) * 10) and 0x7FF
        val packed = (sA shl 11) or sB
        return byteArrayOf(
            (packed and 0xFF).toByte(),
            ((packed shr 8) and 0xFF).toByte(),
            ((packed shr 16) and 0xFF).toByte()
        )
    }

    /**
     * 解析 PWM_AB2 (0x1504) 读取/通知得到的 3 字节小端数据
     */
    fun parseStrengthPacket(data: ByteArray): StrengthAB? {
        if (data.size < 3) return null
        val packed = (data[0].toInt() and 0xFF) or
            ((data[1].toInt() and 0xFF) shl 8) or
            ((data[2].toInt() and 0xFF) shl 16)
        val sA = (packed shr 11) and 0x7FF
        val sB = packed and 0x7FF
        return StrengthAB(
            strengthA = (sA / 10).coerceIn(0, 200),
            strengthB = (sB / 10).coerceIn(0, 200)
        )
    }

    /**
     * 构建 PWM_A34 (0x1506) 或 PWM_B34 (0x1505)
     * 19-15bit = Z, 14-5bit = Y, 4-0bit = X (小端 3 字节)
     */
    fun buildWavePacket(xyz: WaveXYZ): ByteArray {
        val x = xyz.x.coerceIn(0, 31)
        val y = xyz.y.coerceIn(0, 1023)
        val z = xyz.z.coerceIn(0, 31)
        val packed = (z shl 15) or (y shl 5) or x
        return byteArrayOf(
            (packed and 0xFF).toByte(),
            ((packed shr 8) and 0xFF).toByte(),
            ((packed shr 16) and 0xFF).toByte()
        )
    }

    /**
     * 官方参考公式: Frequency (10..1000ms 周期) -> X, Y
     */
    fun frequencyMsToXY(periodMs: Int): Pair<Int, Int> {
        val freq = periodMs.coerceIn(10, 1000)
        val x = max(1, floor(sqrt(freq / 1000.0) * 15.0).toInt()).coerceIn(1, 31)
        val y = (freq - x).coerceIn(0, 1023)
        return x to y
    }

    /**
     * V3 波形参数 -> V2 WaveXYZ（供群控统一波形引擎双代兼容）
     */
    fun fromV3Params(encodedFreq: Int, pulseIntensity: Int): WaveXYZ {
        val periodMs = CoyoteV3Protocol.decompressFrequencyToMs(encodedFreq)
        val (x, y) = frequencyMsToXY(periodMs)
        val z = (pulseIntensity.coerceIn(0, 100) / 5).coerceIn(0, 20)
        return WaveXYZ(x, y, z)
    }

    /**
     * V2 XYZ -> V3 (压缩频率, 波形强度)
     */
    fun toV3Params(xyz: WaveXYZ): Pair<Int, Int> {
        val compressedFreq = CoyoteV3Protocol.compressFrequency((xyz.x + xyz.y).coerceIn(10, 1000))
        val pulseIntensity = (xyz.z * 5).coerceIn(0, 100)
        return compressedFreq to pulseIntensity
    }
}
