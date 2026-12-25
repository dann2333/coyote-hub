package com.coyotehub.app.protocol

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.min

/**
 * 郊狼 3.0 (47L121000) 蓝牙协议编解码器
 * 严格遵循官方 dungeonlab-open/dglab-bluetooth-protocol/coyote/v3/README_CN.md
 */
object CoyoteV3Protocol {

    enum class IntensityMode(val bits: Int) {
        NO_CHANGE(0b00),
        INCREASE(0b01),
        DECREASE(0b10),
        SET_ABSOLUTE(0b11)
    }

    data class ChannelPulse(
        val frequencies: IntArray, // 4 bytes, valid 10..240
        val intensities: IntArray  // 4 bytes, valid 0..100
    ) {
        init {
            require(frequencies.size == 4 && intensities.size == 4) {
                "Each V3 channel packet must contain exactly 4 pairs"
            }
        }

        companion object {
            /**
             * 使用超过 100 的波形强度使设备丢弃本通道本周期波形（官方静音/单通道技巧）
             */
            fun silenced(): ChannelPulse = ChannelPulse(
                frequencies = intArrayOf(0, 0, 0, 0),
                intensities = intArrayOf(0, 0, 0, 101)
            )
        }
    }

    data class B1Response(
        val sequenceNumber: Int,
        val strengthA: Int,
        val strengthB: Int
    )

    /**
     * 官方频率压缩算法: (10..1000 ms 周期) -> (10..240)
     */
    fun compressFrequency(periodMs: Int): Int = when (periodMs) {
        in 10..100 -> periodMs
        in 101..600 -> floor((periodMs - 100) / 5.0 + 100).toInt()
        in 601..1000 -> floor((periodMs - 600) / 10.0 + 200).toInt()
        else -> 10
    }

    /**
     * 反向换算（用于 UI 展示约略周期 ms）
     */
    fun decompressFrequencyToMs(encoded: Int): Int = when {
        encoded <= 10 -> 10
        encoded <= 100 -> encoded
        encoded <= 200 -> (encoded - 100) * 5 + 100
        encoded <= 240 -> (encoded - 200) * 10 + 600
        else -> 1000
    }

    /**
     * 构造 20 字节 B0 指令（每 100ms 写入 0x180C -> 0x150A）
     */
    fun buildB0(
        sequenceNumber: Int,
        modeA: IntensityMode,
        modeB: IntensityMode,
        strengthA: Int,
        strengthB: Int,
        pulseA: ChannelPulse,
        pulseB: ChannelPulse
    ): ByteArray {
        val seq = sequenceNumber.coerceIn(0, 0x0F)
        val methodByte = ((seq shl 4) or (modeA.bits shl 2) or modeB.bits) and 0xFF
        val out = ByteArray(20)
        out[0] = 0xB0.toByte()
        out[1] = methodByte.toByte()
        out[2] = strengthA.coerceIn(0, 255).toByte()
        out[3] = strengthB.coerceIn(0, 255).toByte()
        for (i in 0 until 4) {
            out[4 + i] = pulseA.frequencies[i].coerceIn(0, 255).toByte()
            out[8 + i] = pulseA.intensities[i].coerceIn(0, 255).toByte()
            out[12 + i] = pulseB.frequencies[i].coerceIn(0, 255).toByte()
            out[16 + i] = pulseB.intensities[i].coerceIn(0, 255).toByte()
        }
        return out
    }

    /**
     * 构造 7 字节 BF 指令：设置软上限与频率/脉宽平衡参数（断电保存、无返回）
     */
    fun buildBF(
        softLimitA: Int,
        softLimitB: Int,
        freqBalanceA: Int,
        freqBalanceB: Int,
        pulseBalanceA: Int,
        pulseBalanceB: Int
    ): ByteArray = byteArrayOf(
        0xBF.toByte(),
        softLimitA.coerceIn(0, 200).toByte(),
        softLimitB.coerceIn(0, 200).toByte(),
        freqBalanceA.coerceIn(0, 255).toByte(),
        freqBalanceB.coerceIn(0, 255).toByte(),
        pulseBalanceA.coerceIn(0, 255).toByte(),
        pulseBalanceB.coerceIn(0, 255).toByte()
    )

    /**
     * 解析 0x150B 返回的 B1 消息
     */
    fun parseB1(data: ByteArray): B1Response? {
        if (data.size < 4 || (data[0].toInt() and 0xFF) != 0xB1) return null
        return B1Response(
            sequenceNumber = data[1].toInt() and 0xFF,
            strengthA = data[2].toInt() and 0xFF,
            strengthB = data[3].toInt() and 0xFF
        )
    }

    /**
     * 官方推荐序列号与强度累计发送状态机（每台 V3 设备独立持有）
     */
    class StrengthSequencer {
        var lastOrderNo: Int = 0
            private set
        var pendingOrderNo: Int = 0
            private set
        var pendingSinceMs: Long = 0L
            private set
        var accumulatedDeltaA: Int = 0
        var accumulatedDeltaB: Int = 0
        var absoluteTargetA: Int? = null
        var absoluteTargetB: Int? = null

        private val ackTimeoutMs = 1500L

        fun nextPacketParams(nowMs: Long = System.currentTimeMillis()): Triple<Int, Pair<IntensityMode, Int>, Pair<IntensityMode, Int>> {
            // 如果上一条非零序号指令超过 1.5s 未收到 B1，释放锁并丢弃未发出的正向累加值避免意外跃升
            if (pendingOrderNo != 0 && nowMs - pendingSinceMs > ackTimeoutMs) {
                pendingOrderNo = 0
                if (accumulatedDeltaA > 0) accumulatedDeltaA = 0
                if (accumulatedDeltaB > 0) accumulatedDeltaB = 0
            }

            if (pendingOrderNo != 0) {
                return Triple(0, IntensityMode.NO_CHANGE to 0, IntensityMode.NO_CHANGE to 0)
            }

            val absA = absoluteTargetA
            val absB = absoluteTargetB
            val modeA: IntensityMode
            val valA: Int
            val modeB: IntensityMode
            val valB: Int

            if (absA != null) {
                modeA = IntensityMode.SET_ABSOLUTE
                valA = absA.coerceIn(0, 200)
                absoluteTargetA = null
                accumulatedDeltaA = 0
            } else if (accumulatedDeltaA != 0) {
                modeA = if (accumulatedDeltaA > 0) IntensityMode.INCREASE else IntensityMode.DECREASE
                valA = min(abs(accumulatedDeltaA), 200)
                accumulatedDeltaA = 0
            } else {
                modeA = IntensityMode.NO_CHANGE
                valA = 0
            }

            if (absB != null) {
                modeB = IntensityMode.SET_ABSOLUTE
                valB = absB.coerceIn(0, 200)
                absoluteTargetB = null
                accumulatedDeltaB = 0
            } else if (accumulatedDeltaB != 0) {
                modeB = if (accumulatedDeltaB > 0) IntensityMode.INCREASE else IntensityMode.DECREASE
                valB = min(abs(accumulatedDeltaB), 200)
                accumulatedDeltaB = 0
            } else {
                modeB = IntensityMode.NO_CHANGE
                valB = 0
            }

            return if (modeA != IntensityMode.NO_CHANGE || modeB != IntensityMode.NO_CHANGE) {
                lastOrderNo = lastOrderNo % 15 + 1
                pendingOrderNo = lastOrderNo
                pendingSinceMs = nowMs
                Triple(lastOrderNo, modeA to valA, modeB to valB)
            } else {
                Triple(0, modeA to 0, modeB to 0)
            }
        }

        fun forceZero(): Triple<Int, Pair<IntensityMode, Int>, Pair<IntensityMode, Int>> {
            accumulatedDeltaA = 0
            accumulatedDeltaB = 0
            absoluteTargetA = null
            absoluteTargetB = null
            lastOrderNo = lastOrderNo % 15 + 1
            pendingOrderNo = lastOrderNo
            pendingSinceMs = System.currentTimeMillis()
            return Triple(lastOrderNo, IntensityMode.SET_ABSOLUTE to 0, IntensityMode.SET_ABSOLUTE to 0)
        }

        fun onB1Received(response: B1Response) {
            if (pendingOrderNo != 0 && response.sequenceNumber == pendingOrderNo) {
                pendingOrderNo = 0
            }
        }
    }
}
