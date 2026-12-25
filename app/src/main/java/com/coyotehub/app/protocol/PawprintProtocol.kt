package com.coyotehub.app.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 爪印无线按钮传感器 V1.0/V1.1 (47L120100/47L120300) 与 V2.0 (47L120500) 协议编解码器
 * 严格遵循官方 paw-prints/v1.1/README_CN.md 与 paw-prints/v2/README_CN.md
 * 多字节字段均采用大端序
 */
object PawprintProtocol {

    enum class Color(val code: Int, val label: String) {
        OFF(0x00, "熄灭"),
        YELLOW(0x01, "黄色"),
        RED(0x02, "红色"),
        PURPLE(0x03, "紫色"),
        BLUE(0x04, "蓝色"),
        CYAN(0x05, "青色"),
        GREEN(0x06, "绿色"),
        WHITE(0x07, "白色")
    }

    enum class BlinkSpeed(val code: Int, val label: String) {
        SLOW(0x01, "慢速"),
        FAST(0x02, "快速"),
        STOP(0x03, "停止")
    }

    sealed class IncomingMessage {
        data class Status51(val color: Int, val deviceTypeCode: Int, val battery: Int) : IncomingMessage()
        data class EventTrigger5A(val color: Int, val eventId: Int, val param: Int) : IncomingMessage()
        data class EventClear5B(val color: Int, val eventId: Int) : IncomingMessage()
        data class ParamUpdate5C(val color: Int, val eventId: Int, val param: Int) : IncomingMessage()
        data class RawTelemetryD0(
            val color: Int,
            val seq: Int,
            val pressed: Boolean,
            val acceleration: Int,
            val angleX: Int,
            val angleY: Int,
            val angleZ: Int,
            val extVoltageRaw: Int
        ) : IncomingMessage()
        data class AutoAngleResultF1(
            val xMin: Int, val xMax: Int,
            val yMin: Int, val yMax: Int,
            val zMin: Int, val zMax: Int
        ) : IncomingMessage()
        data class AutoLightResultF1(
            val lightMin: Float,
            val lightMax: Float
        ) : IncomingMessage()
    }

    /** 0x50 无触发模式（连接后 5 秒内必须写入，否则爪印自动断开） */
    fun buildNoTrigger(color: Int = Color.YELLOW.code): ByteArray = ByteArray(17).apply {
        this[0] = 0x50
        this[1] = color.coerceIn(1, 6).toByte()
        this[2] = 0x00
    }

    /** 0x50 D0 原始物理数据直传模式 (V1.1 每 100ms 上报一次) */
    fun buildD0RawMode(color: Int = Color.YELLOW.code): ByteArray = ByteArray(17).apply {
        this[0] = 0x50
        this[1] = color.coerceIn(1, 6).toByte()
        this[2] = 0xD0.toByte()
        this[3] = 0x01
    }

    /** 0x50 -> 0x03 随机反应触发 */
    fun buildRandomReaction(
        color: Int,
        eventId: Int,
        minDelaySec: Int,
        maxDelaySec: Int,
        reactionSec: Int,
        incSpeed: Int,
        decOnClear: Int,
        decSpeed: Int,
        incOnTrigger: Int
    ): ByteArray = ByteArray(17).apply {
        this[0] = 0x50
        this[1] = color.coerceIn(1, 6).toByte()
        this[2] = 0x03
        this[3] = eventId.coerceIn(1, 24).toByte()
        writeU16BE(this, 4, minDelaySec.coerceIn(1, 65535))
        writeU16BE(this, 6, maxDelaySec.coerceIn(1, 65535))
        writeU16BE(this, 8, reactionSec.coerceIn(1, 65535))
        this[10] = incSpeed.coerceIn(0, 120).toByte()
        this[11] = decOnClear.coerceIn(0, 255).toByte()
        this[12] = decSpeed.coerceIn(0, 120).toByte()
        this[13] = incOnTrigger.coerceIn(0, 255).toByte()
    }

    /** 0x50 -> 0x04 概率触发 (最多 6 个事件，概率 0..200 对应 0..100%) */
    fun buildProbability(
        color: Int,
        entries: List<Pair<Int, Int>>,
        cooldownSec: Int
    ): ByteArray = ByteArray(17).apply {
        this[0] = 0x50
        this[1] = color.coerceIn(1, 6).toByte()
        this[2] = 0x04
        for (i in 0 until 6) {
            val (eid, prob) = entries.getOrNull(i) ?: (0 to 0)
            this[3 + i * 2] = eid.coerceIn(0, 24).toByte()
            this[4 + i * 2] = prob.coerceIn(0, 200).toByte()
        }
        writeU16BE(this, 15, cooldownSec.coerceIn(0, 65535))
    }

    /** 0x50 -> 0x0F 外部电压检测触发 */
    fun buildExternalVoltage(
        color: Int,
        eventId: Int,
        highImpedance: Boolean,
        lowByte: Int,
        highByte: Int,
        mapRangeByte: Int
    ): ByteArray = ByteArray(17).apply {
        this[0] = 0x50
        this[1] = color.coerceIn(1, 6).toByte()
        this[2] = 0x0F
        this[3] = eventId.coerceIn(1, 24).toByte()
        this[4] = if (highImpedance) 1 else 0
        this[5] = lowByte.coerceIn(0, 255).toByte()
        this[6] = highByte.coerceIn(0, 255).toByte()
        this[7] = mapRangeByte.coerceIn(0, 255).toByte()
    }

    /** 0x50 -> 0x05 按下/抬起 + 加速度触发 */
    fun buildButtonAndAccel(
        color: Int,
        buttonEventByte: Int, // V1.1: eventId (0..24); V2.0: eventId | (mode<<5) | (level<<6)
        triggerOnRelease: Boolean,
        triggerDebounce: Int,
        clearDebounce: Int,
        incSpeed: Int,
        decOnClear: Int,
        decSpeed: Int,
        incOnTrigger: Int,
        accelEventId: Int,
        triggerAbove: Boolean,
        accelThreshold: Int,
        mapRange: Int
    ): ByteArray = ByteArray(17).apply {
        this[0] = 0x50
        this[1] = color.coerceIn(1, 6).toByte()
        this[2] = 0x05
        this[3] = (buttonEventByte and 0xFF).toByte()
        val cfg = ((clearDebounce.coerceIn(0, 7) shl 5) or
            (triggerDebounce.coerceIn(0, 7) shl 2) or
            (if (triggerOnRelease) 1 else 0)) and 0xFF
        this[4] = cfg.toByte()
        this[5] = incSpeed.coerceIn(0, 120).toByte()
        this[6] = decOnClear.coerceIn(0, 255).toByte()
        this[7] = decSpeed.coerceIn(0, 120).toByte()
        this[8] = incOnTrigger.coerceIn(0, 255).toByte()
        this[9] = accelEventId.coerceIn(0, 24).toByte()
        this[10] = if (triggerAbove) 1 else 0
        writeU16BE(this, 11, accelThreshold.coerceIn(0, 400))
        this[16] = mapRange.coerceIn(0, 255).toByte()
    }

    /** 0x50 -> 0x05 按下/抬起 + 角度触发 */
    fun buildButtonAndAngle(
        color: Int,
        buttonEventByte: Int,
        triggerOnRelease: Boolean,
        triggerDebounce: Int,
        clearDebounce: Int,
        incSpeed: Int,
        decOnClear: Int,
        decSpeed: Int,
        incOnTrigger: Int,
        angleEventId: Int,
        xRange: Pair<Int, Int>,
        yRange: Pair<Int, Int>,
        zRange: Pair<Int, Int>,
        mapRange: Int
    ): ByteArray = ByteArray(17).apply {
        this[0] = 0x50
        this[1] = color.coerceIn(1, 6).toByte()
        this[2] = 0x05
        this[3] = (buttonEventByte and 0xFF).toByte()
        val cfg = ((clearDebounce.coerceIn(0, 7) shl 5) or
            (triggerDebounce.coerceIn(0, 7) shl 2) or
            (1 shl 1) or
            (if (triggerOnRelease) 1 else 0)) and 0xFF
        this[4] = cfg.toByte()
        this[5] = incSpeed.coerceIn(0, 120).toByte()
        this[6] = decOnClear.coerceIn(0, 255).toByte()
        this[7] = decSpeed.coerceIn(0, 120).toByte()
        this[8] = incOnTrigger.coerceIn(0, 255).toByte()
        this[9] = angleEventId.coerceIn(0, 24).toByte()
        this[10] = xRange.first.coerceIn(-128, 127).toByte()
        this[11] = xRange.second.coerceIn(-128, 127).toByte()
        this[12] = yRange.first.coerceIn(-128, 127).toByte()
        this[13] = yRange.second.coerceIn(-128, 127).toByte()
        this[14] = zRange.first.coerceIn(-128, 127).toByte()
        this[15] = zRange.second.coerceIn(-128, 127).toByte()
        this[16] = mapRange.coerceIn(0, 255).toByte()
    }

    /** V2.0: 0x50 -> 0x11 光敏 + 按钮 */
    fun buildV2LightAndButton(
        color: Int,
        buttonEventByte: Int,
        triggerOnRelease: Boolean,
        incSpeed: Int,
        decOnClear: Int,
        decSpeed: Int,
        incOnTrigger: Int,
        lightEventId: Int,
        lightMode: Int, // 0 below, 1 above, 3 outside
        lightTrigDebounce: Int,
        lightClearDebounce: Int,
        lightLow: Int,
        lightHigh: Int,
        lightMapRange: Int
    ): ByteArray = ByteArray(17).apply {
        this[0] = 0x50
        this[1] = color.coerceIn(1, 6).toByte()
        this[2] = 0x11
        this[3] = (buttonEventByte and 0xFF).toByte()
        this[4] = if (triggerOnRelease) 1 else 0
        this[5] = incSpeed.coerceIn(0, 120).toByte()
        this[6] = decOnClear.coerceIn(0, 255).toByte()
        this[7] = decSpeed.coerceIn(0, 120).toByte()
        this[8] = incOnTrigger.coerceIn(0, 255).toByte()
        this[9] = lightEventId.coerceIn(0, 24).toByte()
        this[10] = (((lightClearDebounce.coerceIn(0, 7) shl 5) or
            (lightTrigDebounce.coerceIn(0, 7) shl 2) or
            (lightMode and 0x03)) and 0xFF).toByte()
        this[11] = lightLow.coerceIn(0, 255).toByte()
        this[12] = lightHigh.coerceIn(0, 255).toByte()
        this[13] = lightMapRange.coerceIn(0, 255).toByte()
    }

    /** 0x5F 重置触发参数 */
    fun buildResetParams(isV2: Boolean): ByteArray =
        if (isV2) byteArrayOf(0x5F, 0x00) else byteArrayOf(0x5F)

    /** 0x60 启动 XYZ 角度自动检测 (3s 绿准备 + 10s 黄采集 -> F1 0x61) */
    fun buildAutoAngleDetect(isV2: Boolean): ByteArray =
        if (isV2) byteArrayOf(0x60, 0x00) else byteArrayOf(0x60)

    /** V2.0: 0x80 启动光敏范围自动检测 (3s 蓝准备 + 10s 红采集 -> F1 0x81) */
    fun buildAutoLightDetect(): ByteArray = byteArrayOf(0x80.toByte(), 0x00)

    /** 0x70 点亮肩灯或设置闪烁 */
    fun buildShoulderLightSolid(color: Int): ByteArray =
        byteArrayOf(0x70, color.coerceIn(0, 7).toByte())

    fun buildShoulderLightBlink(color1: Int, color2: Int, speed: BlinkSpeed): ByteArray =
        byteArrayOf(0x70, color1.coerceIn(0, 7).toByte(), color2.coerceIn(0, 7).toByte(), speed.code.toByte())

    fun parseMessage(data: ByteArray): IncomingMessage? {
        if (data.isEmpty()) return null
        return when (data[0].toInt() and 0xFF) {
            0x51 -> if (data.size >= 4) IncomingMessage.Status51(
                color = data[1].toInt() and 0xFF,
                deviceTypeCode = data[2].toInt() and 0xFF,
                battery = data[3].toInt() and 0xFF
            ) else null
            0x5A -> if (data.size >= 4) IncomingMessage.EventTrigger5A(
                color = data[1].toInt() and 0xFF,
                eventId = data[2].toInt() and 0xFF,
                param = data[3].toInt() and 0xFF
            ) else null
            0x5B -> if (data.size >= 3) IncomingMessage.EventClear5B(
                color = data[1].toInt() and 0xFF,
                eventId = data[2].toInt() and 0xFF
            ) else null
            0x5C -> if (data.size >= 4) IncomingMessage.ParamUpdate5C(
                color = data[1].toInt() and 0xFF,
                eventId = data[2].toInt() and 0xFF,
                param = data[3].toInt() and 0xFF
            ) else null
            0xD0 -> if (data.size >= 9) IncomingMessage.RawTelemetryD0(
                color = data[1].toInt() and 0xFF,
                seq = data[2].toInt() and 0xFF,
                pressed = (data[3].toInt() and 0xFF) != 0,
                acceleration = data[4].toInt() and 0xFF,
                angleX = data[5].toInt(),
                angleY = data[6].toInt(),
                angleZ = data[7].toInt(),
                extVoltageRaw = data[8].toInt() and 0xFF
            ) else null
            0xF1 -> {
                if (data.size >= 14 && (data[1].toInt() and 0xFF) == 0x61) {
                    val bb = ByteBuffer.wrap(data, 2, 12).order(ByteOrder.BIG_ENDIAN)
                    IncomingMessage.AutoAngleResultF1(
                        xMin = (bb.short / 2).coerceIn(-127, 127),
                        xMax = (bb.short / 2).coerceIn(-127, 127),
                        yMin = (bb.short / 2).coerceIn(-127, 127),
                        yMax = (bb.short / 2).coerceIn(-127, 127),
                        zMin = (bb.short / 2).coerceIn(-127, 127),
                        zMax = (bb.short / 2).coerceIn(-127, 127)
                    )
                } else if (data.size >= 10 && (data[1].toInt() and 0xFF) == 0x81) {
                    val bb = ByteBuffer.wrap(data, 2, 8).order(ByteOrder.BIG_ENDIAN)
                    IncomingMessage.AutoLightResultF1(
                        lightMin = bb.float,
                        lightMax = bb.float
                    )
                } else null
            }
            else -> null
        }
    }

    private fun writeU16BE(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = ((value shr 8) and 0xFF).toByte()
        buf[offset + 1] = (value and 0xFF).toByte()
    }
}
