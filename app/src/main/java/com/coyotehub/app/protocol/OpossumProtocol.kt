package com.coyotehub.app.protocol

/**
 * 负鼠振动控制器 (47L127000) 蓝牙协议编解码器
 * 严格遵循官方 opossum-vibrate-controller/README_CN.md
 */
object OpossumProtocol {

    enum class StrengthOp(val code: Int) {
        UNCHANGED(0x00),
        INCREASE(0x01),
        DECREASE(0x10),
        SET_ABSOLUTE(0x11)
    }

    private val BUTTON_BITS: List<Pair<Int, String>> = listOf(
        0 to "SEL_1",
        1 to "SEL_2",
        2 to "HOME",
        8 to "Up",
        9 to "Down",
        10 to "Left",
        11 to "Right",
        12 to "B",
        13 to "A",
        14 to "G",
        15 to "D"
    )

    private val B2_FIXED_PREFIX = "FFFF00FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFF0809".hexToByteArray()

    data class StrengthReportB3(val strengthA: Int, val strengthB: Int)
    data class ButtonsReportD0(val seq: Int, val pressedButtons: Set<String>)

    /** 0x50 设置指示灯颜色及按键上报开关 (3 字节) */
    fun buildConfig(color: Int = 0x01, enableButtons: Boolean = true): ByteArray =
        byteArrayOf(0x50, color.coerceIn(1, 6).toByte(), if (enableButtons) 0x01 else 0x00)

    /** 0xB0 双通道振动波形（20 字节，每 100ms 写入，4 组 0..100） */
    fun buildVibrationB0(waveA: IntArray, waveB: IntArray): ByteArray {
        require(waveA.size == 4 && waveB.size == 4)
        return ByteArray(20).apply {
            this[0] = 0xB0.toByte()
            for (i in 0 until 4) {
                this[8 + i] = waveA[i].coerceIn(0, 100).toByte()
                this[16 + i] = waveB[i].coerceIn(0, 100).toByte()
            }
        }
    }

    /** 0xB3 强度控制（fw <= 3 为 3 字节绝对值，0xFF 表示不修改） */
    fun buildStrengthB3Legacy(strengthA: Int?, strengthB: Int?): ByteArray = byteArrayOf(
        0xB3.toByte(),
        (strengthA?.let { (it.coerceIn(0, 200) / 10) * 10 } ?: 0xFF).toByte(),
        (strengthB?.let { (it.coerceIn(0, 200) / 10) * 10 } ?: 0xFF).toByte()
    )

    /** 0xB3 强度控制（fw >= 4 为 6 字节，支持相对增减和绝对设置） */
    fun buildStrengthB3V4(
        seq: Int,
        opA: StrengthOp,
        valueA: Int,
        opB: StrengthOp,
        valueB: Int
    ): ByteArray = byteArrayOf(
        0xB3.toByte(),
        (seq and 0xFF).toByte(),
        opA.code.toByte(),
        (valueA.coerceIn(0, 200)).toByte(),
        opB.code.toByte(),
        (valueB.coerceIn(0, 200)).toByte()
    )

    /**
     * 0xB2 屏幕显示更新（共 24 字节，需 MTU >= 27；建议连接后请求 MTU 144）
     */
    fun buildDisplayB2(displayA: Int, displayB: Int): ByteArray = ByteArray(24).apply {
        this[0] = 0xB2.toByte()
        System.arraycopy(B2_FIXED_PREFIX, 0, this, 1, B2_FIXED_PREFIX.size)
        this[22] = displayA.coerceIn(0, 200).toByte()
        this[23] = displayB.coerceIn(0, 200).toByte()
    }

    fun parseB3(data: ByteArray): StrengthReportB3? {
        if (data.size < 3 || (data[0].toInt() and 0xFF) != 0xB3) return null
        return StrengthReportB3(
            strengthA = data[1].toInt() and 0xFF,
            strengthB = data[2].toInt() and 0xFF
        )
    }

    fun parseD0(data: ByteArray): ButtonsReportD0? {
        if (data.size < 4 || (data[0].toInt() and 0xFF) != 0xD0) return null
        val seq = data[1].toInt() and 0xFF
        val bits = (data[2].toInt() and 0xFF) or ((data[3].toInt() and 0xFF) shl 8)
        val pressed = mutableSetOf<String>()
        for ((pos, name) in BUTTON_BITS) {
            if ((bits and (1 shl pos)) != 0) pressed.add(name)
        }
        return ButtonsReportD0(seq, pressed)
    }
}
