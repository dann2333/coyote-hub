package com.coyotehub.app.transport

import com.coyotehub.app.data.DeviceType
import com.coyotehub.app.data.TransportKind
import com.coyotehub.app.protocol.CivetProtocol
import com.coyotehub.app.protocol.CoyoteV2Protocol
import com.coyotehub.app.protocol.CoyoteV3Protocol
import com.coyotehub.app.protocol.DglabUuids
import com.coyotehub.app.protocol.OpossumProtocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * 内置虚拟多设备模拟器：无需真实硬件即可测试群控、V3/V2双协议、配件联动、雷达定位与压测界面
 */
class SimulatedTransport(
    private val scope: CoroutineScope,
    private val onEvent: (TransportEvent) -> Unit
) : DeviceTransport {

    override val kind: TransportKind = TransportKind.SIMULATOR

    private data class SimDevice(
        val address: String,
        val name: String,
        val type: DeviceType,
        var battery: Int,
        var baseRssi: Int,
        var connected: Boolean = false,
        var strengthA: Int = 0,
        var strengthB: Int = 0,
        var softLimitA: Int = 200,
        var softLimitB: Int = 200,
        var civetStreaming: Boolean = false
    )

    private val fleet = ConcurrentHashMap<String, SimDevice>().apply {
        listOf(
            SimDevice("SIM:V3:00:00:01", DglabUuids.NAME_COYOTE_V3, DeviceType.COYOTE_V3, 94, -52),
            SimDevice("SIM:V3:00:00:02", DglabUuids.NAME_COYOTE_V3, DeviceType.COYOTE_V3, 81, -59),
            SimDevice("SIM:V3:00:00:03", DglabUuids.NAME_COYOTE_V3, DeviceType.COYOTE_V3, 68, -64),
            SimDevice("SIM:V3:00:00:04", DglabUuids.NAME_COYOTE_V3, DeviceType.COYOTE_V3, 76, -69),
            SimDevice("SIM:V2:00:00:05", DglabUuids.NAME_COYOTE_V2, DeviceType.COYOTE_V2, 88, -56),
            SimDevice("SIM:V2:00:00:06", DglabUuids.NAME_COYOTE_V2, DeviceType.COYOTE_V2, 55, -72),
            SimDevice("SIM:PP:00:00:07", DglabUuids.NAME_PAWPRINT_V20, DeviceType.PAWPRINT_V2, 91, -61),
            SimDevice("SIM:CV:00:00:08", DglabUuids.NAME_CIVET, DeviceType.CIVET, 85, -66),
            SimDevice("SIM:OP:00:00:09", DglabUuids.NAME_OPOSSUM, DeviceType.OPOSSUM, 79, -58)
        ).forEach { put(it.address, it) }
    }

    private var scanJob: Job? = null
    private var sensorJob: Job? = null

    override fun startScanning(probeUnnamed: Boolean, dutyWindowSec: Int, pauseIntervalSec: Int) {
        stopScanning()
        onEvent(TransportEvent.ScanState("模拟扫描中（9台虚拟设备）", 0))
        scanJob = scope.launch(Dispatchers.Default) {
            var tick = 0
            while (isActive) {
                fleet.values.forEach { d ->
                    val jitter = Random.nextInt(-2, 3)
                    onEvent(
                        TransportEvent.Discovered(
                            transport = TransportKind.SIMULATOR,
                            address = d.address,
                            name = d.name,
                            type = d.type,
                            rssi = (d.baseRssi + jitter).coerceIn(-95, -35)
                        )
                    )
                }
                tick++
                delay(if (tick <= 2) 450L else 1800L)
            }
        }
        startSensorFeed()
    }

    private fun startSensorFeed() {
        if (sensorJob?.isActive == true) return
        sensorJob = scope.launch(Dispatchers.Default) {
            var t = 0
            while (isActive) {
                fleet.values.filter { it.connected }.forEach { d ->
                    if (d.type == DeviceType.CIVET && d.civetStreaming) {
                        val kpa = (7.5 + sin(t * 0.18) * 5.8 + Random.nextDouble(-0.3, 0.3)).coerceIn(0.0, 22.0)
                        val raw = (kpa * 100.0).roundToInt().toShort()
                        val pkt = ByteArray(17)
                        pkt[0] = 0xD0.toByte()
                        pkt[1] = 0x01
                        ByteBuffer.wrap(pkt, 8, 2).order(ByteOrder.LITTLE_ENDIAN).putShort(raw)
                        onEvent(TransportEvent.Notification(d.address, DglabUuids.CHAR_NOTIFY_150B, pkt))
                    }
                    if (d.type == DeviceType.PAWPRINT_V2 && t % 20 == 12) {
                        // 周期模拟爪印事件
                        val pkt = byteArrayOf(0x5A, 0x01, 0x03, Random.nextInt(30, 180).toByte())
                        onEvent(TransportEvent.Notification(d.address, DglabUuids.CHAR_NOTIFY_150B, pkt))
                    }
                }
                t++
                delay(250L)
            }
        }
    }

    override fun stopScanning() {
        scanJob?.cancel()
        scanJob = null
        onEvent(TransportEvent.ScanState("模拟已暂停", 0))
    }

    override fun connect(address: String, typeHint: DeviceType) {
        val d = fleet[address] ?: return
        scope.launch(Dispatchers.Default) {
            onEvent(TransportEvent.Connecting(address, TransportKind.SIMULATOR))
            delay(180L + Random.nextLong(160L))
            d.connected = true
            onEvent(TransportEvent.MtuChanged(address, 144))
            onEvent(TransportEvent.Connected(address, TransportKind.SIMULATOR, d.type))
            onEvent(TransportEvent.Battery(address, d.battery))
            if (d.type == DeviceType.OPOSSUM) {
                onEvent(TransportEvent.FirmwareVersion(address, 4))
            }
        }
    }

    override fun disconnect(address: String) {
        val d = fleet[address] ?: return
        d.connected = false
        onEvent(TransportEvent.Disconnected(address, "模拟断开"))
    }

    override fun write(
        address: String,
        serviceUuid: UUID,
        charUuid: UUID,
        data: ByteArray,
        withoutResponse: Boolean
    ): Boolean {
        val d = fleet[address] ?: return false
        if (!d.connected || data.isEmpty()) return false
        val start = System.nanoTime()

        when (d.type) {
            DeviceType.COYOTE_V3 -> {
                val head = data[0].toInt() and 0xFF
                if (head == 0xBF && data.size >= 7) {
                    d.softLimitA = (data[1].toInt() and 0xFF).coerceIn(0, 200)
                    d.softLimitB = (data[2].toInt() and 0xFF).coerceIn(0, 200)
                } else if (head == 0xB0 && data.size >= 20) {
                    val seq = (data[1].toInt() and 0xF0) shr 4
                    val modeA = (data[1].toInt() and 0x0C) shr 2
                    val modeB = data[1].toInt() and 0x03
                    val vA = data[2].toInt() and 0xFF
                    val vB = data[3].toInt() and 0xFF
                    d.strengthA = applyMode(d.strengthA, modeA, vA).coerceIn(0, d.softLimitA)
                    d.strengthB = applyMode(d.strengthB, modeB, vB).coerceIn(0, d.softLimitB)
                    if (seq != 0) {
                        val b1 = byteArrayOf(0xB1.toByte(), seq.toByte(), d.strengthA.toByte(), d.strengthB.toByte())
                        onEvent(TransportEvent.Notification(address, DglabUuids.CHAR_NOTIFY_150B, b1))
                    }
                }
            }
            DeviceType.COYOTE_V2 -> {
                if (charUuid == DglabUuids.V2_CHAR_PWM_AB2_1504) {
                    CoyoteV2Protocol.parseStrengthPacket(data)?.let {
                        d.strengthA = it.strengthA
                        d.strengthB = it.strengthB
                        onEvent(TransportEvent.Notification(address, charUuid, data))
                    }
                }
            }
            DeviceType.CIVET -> {
                if ((data[0].toInt() and 0xFF) == 0x50 && data.size >= 3) {
                    d.civetStreaming = (data[2].toInt() and 0xFF) == 0xD0
                }
            }
            DeviceType.OPOSSUM -> {
                val head = data[0].toInt() and 0xFF
                if (head == 0xB3) {
                    if (data.size >= 6) {
                        d.strengthA = applyOpossumOp(d.strengthA, data[2].toInt() and 0xFF, data[3].toInt() and 0xFF)
                        d.strengthB = applyOpossumOp(d.strengthB, data[4].toInt() and 0xFF, data[5].toInt() and 0xFF)
                    } else if (data.size >= 3) {
                        val a = data[1].toInt() and 0xFF
                        val b = data[2].toInt() and 0xFF
                        if (a != 0xFF) d.strengthA = a.coerceIn(0, 200)
                        if (b != 0xFF) d.strengthB = b.coerceIn(0, 200)
                    }
                    val resp = byteArrayOf(0xB3.toByte(), d.strengthA.toByte(), d.strengthB.toByte())
                    onEvent(TransportEvent.Notification(address, DglabUuids.CHAR_NOTIFY_150B, resp))
                }
            }
            DeviceType.PAWPRINT_V1, DeviceType.PAWPRINT_V2 -> {
                val head = data[0].toInt() and 0xFF
                if (head == 0x50) {
                    val typeByte = if (d.type == DeviceType.PAWPRINT_V2) 0x05 else 0x03
                    val s51 = byteArrayOf(0x51, data.getOrElse(1) { 1 }, typeByte.toByte(), d.battery.toByte())
                    onEvent(TransportEvent.Notification(address, DglabUuids.CHAR_NOTIFY_150B, s51))
                } else if (head == 0x60) {
                    val f1 = byteArrayOf(
                        0xF1.toByte(), 0x61,
                        0xFF.toByte(), 0xEC.toByte(), 0x00, 0x28,
                        0xFF.toByte(), 0xC4.toByte(), 0x00, 0x3C,
                        0xFF.toByte(), 0x81.toByte(), 0x00, 0x0A
                    )
                    onEvent(TransportEvent.Notification(address, DglabUuids.CHAR_NOTIFY_150B, f1))
                } else if (head == 0x80) {
                    val bb = ByteBuffer.allocate(10).order(ByteOrder.BIG_ENDIAN)
                    bb.put(0xF1.toByte()).put(0x81.toByte()).putFloat(1.5f).putFloat(50.0f)
                    onEvent(TransportEvent.Notification(address, DglabUuids.CHAR_NOTIFY_150B, bb.array()))
                }
            }
            else -> Unit
        }

        val elapsedMs = ((System.nanoTime() - start) / 1_000_000f) + Random.nextFloat() * 1.6f
        onEvent(TransportEvent.WriteResult(address, true, elapsedMs))
        return true
    }

    /** 供测试 UI 触发模拟物理滚轮回调 */
    fun simulateHardwareWheel(address: String, deltaA: Int, deltaB: Int) {
        val d = fleet[address] ?: return
        if (!d.connected) return
        d.strengthA = (d.strengthA + deltaA).coerceIn(0, d.softLimitA)
        d.strengthB = (d.strengthB + deltaB).coerceIn(0, d.softLimitB)
        if (d.type == DeviceType.COYOTE_V3) {
            onEvent(
                TransportEvent.Notification(
                    address,
                    DglabUuids.CHAR_NOTIFY_150B,
                    byteArrayOf(0xB1.toByte(), 0x00, d.strengthA.toByte(), d.strengthB.toByte())
                )
            )
        } else if (d.type == DeviceType.COYOTE_V2) {
            onEvent(
                TransportEvent.Notification(
                    address,
                    DglabUuids.V2_CHAR_PWM_AB2_1504,
                    CoyoteV2Protocol.buildStrengthPacket(d.strengthA, d.strengthB)
                )
            )
        }
    }

    /** 供测试 UI 触发模拟负鼠按键 */
    fun simulateOpossumButton(address: String, buttonBitPos: Int) {
        val d = fleet[address] ?: return
        val mask = 1 shl buttonBitPos
        val pkt = byteArrayOf(0xD0.toByte(), 0x01, (mask and 0xFF).toByte(), ((mask shr 8) and 0xFF).toByte())
        onEvent(TransportEvent.Notification(address, DglabUuids.CHAR_NOTIFY_150B, pkt))
        scope.launch(Dispatchers.Default) {
            delay(250L)
            onEvent(TransportEvent.Notification(address, DglabUuids.CHAR_NOTIFY_150B, byteArrayOf(0xD0.toByte(), 0x02, 0x00, 0x00)))
        }
    }

    private fun applyMode(cur: Int, mode: Int, value: Int): Int {
        val clamped = if (value > 200) 0 else value
        return when (mode) {
            0b01 -> if (value > 200) cur else (cur + clamped).coerceIn(0, 200)
            0b10 -> (cur - clamped).coerceIn(0, 200)
            0b11 -> clamped.coerceIn(0, 200)
            else -> cur
        }
    }

    private fun applyOpossumOp(cur: Int, op: Int, value: Int): Int = when (op) {
        OpossumProtocol.StrengthOp.INCREASE.code -> (cur + value).coerceIn(0, 200)
        OpossumProtocol.StrengthOp.DECREASE.code -> (cur - value).coerceIn(0, 200)
        OpossumProtocol.StrengthOp.SET_ABSOLUTE.code -> value.coerceIn(0, 200)
        else -> cur
    }

    override fun readBattery(address: String, type: DeviceType) {
        fleet[address]?.let { onEvent(TransportEvent.Battery(address, it.battery)) }
    }

    override fun readRssi(address: String) {
        fleet[address]?.let {
            onEvent(TransportEvent.RssiUpdate(address, (it.baseRssi + Random.nextInt(-2, 3)).coerceIn(-95, -35)))
        }
    }

    override fun closeAll() {
        stopScanning()
        sensorJob?.cancel()
        sensorJob = null
        fleet.values.forEach { it.connected = false }
    }
}
