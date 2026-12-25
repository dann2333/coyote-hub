package com.coyotehub.app.transport

import com.coyotehub.app.data.DeviceType
import com.coyotehub.app.data.TransportKind
import java.util.UUID

sealed class TransportEvent {
    data class Discovered(
        val transport: TransportKind,
        val address: String,
        val name: String,
        val type: DeviceType,
        val rssi: Int
    ) : TransportEvent()

    data class Connecting(val address: String, val transport: TransportKind) : TransportEvent()
    data class Connected(val address: String, val transport: TransportKind, val resolvedType: DeviceType? = null) : TransportEvent()
    data class Disconnected(val address: String, val reason: String) : TransportEvent()
    data class Notification(val address: String, val characteristicUuid: UUID, val data: ByteArray) : TransportEvent()
    data class Battery(val address: String, val percent: Int) : TransportEvent()
    data class FirmwareVersion(val address: String, val versionByte: Int) : TransportEvent()
    data class RssiUpdate(val address: String, val rssi: Int) : TransportEvent()
    data class MtuChanged(val address: String, val mtu: Int) : TransportEvent()
    data class WriteResult(val address: String, val ok: Boolean, val latencyMs: Float) : TransportEvent()
    data class ErrorEvent(val address: String?, val code: Int, val message: String) : TransportEvent()
    data class ScanState(val state: String, val throttleHits: Int = 0) : TransportEvent()
    data class Log(val level: String, val tag: String, val message: String) : TransportEvent()
}

interface DeviceTransport {
    val kind: TransportKind
    fun startScanning(probeUnnamed: Boolean, dutyWindowSec: Int, pauseIntervalSec: Int)
    fun stopScanning()
    fun connect(address: String, typeHint: DeviceType)
    fun disconnect(address: String)
    fun write(address: String, serviceUuid: UUID, charUuid: UUID, data: ByteArray, withoutResponse: Boolean = true): Boolean
    fun readBattery(address: String, type: DeviceType)
    fun readRssi(address: String)
    fun closeAll()
}
