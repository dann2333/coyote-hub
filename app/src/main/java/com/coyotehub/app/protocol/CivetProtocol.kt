package com.coyotehub.app.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 灵猫气压传感器 (47L124000) 蓝牙协议编解码器
 * 严格遵循官方 civet-edging-sensor/README_CN.md
 */
object CivetProtocol {

    data class PressureMessageD0(
        val indicatorColor: Int,
        val pressureKpa: Float
    )

    /** 0x50 开启/停止 100ms 气压上报 (17 字节) */
    fun buildSetReporting(enabled: Boolean, indicatorColor: Int = 0x01): ByteArray =
        ByteArray(17).apply {
            this[0] = 0x50
            this[1] = indicatorColor.coerceIn(1, 6).toByte()
            this[2] = if (enabled) 0xD0.toByte() else 0x00
        }

    /** 0x66 气压读值归零重置 (13 字节) */
    fun buildResetPressure(): ByteArray = byteArrayOf(
        0x66, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x02
    )

    /** 0x66 翻转屏幕显示方向 (direction: 1 或 3) */
    fun buildRotateScreen(direction: Int): ByteArray = byteArrayOf(
        0x66, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
        (if (direction == 3) 3 else 1).toByte(),
        0x00, 0x00
    )

    /**
     * 解析 D0 气压消息 (17 字节): 第 8、9 字节为小端有符号 Int16，除以 100 得到 kPa
     */
    fun parseD0(data: ByteArray): PressureMessageD0? {
        if (data.size < 10 || (data[0].toInt() and 0xFF) != 0xD0) return null
        val raw = ByteBuffer.wrap(data, 8, 2).order(ByteOrder.LITTLE_ENDIAN).short
        return PressureMessageD0(
            indicatorColor = data[1].toInt() and 0xFF,
            pressureKpa = raw / 100f
        )
    }
}
