package com.coyotehub.app.transport

import android.content.Context
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbManager
import com.coyotehub.app.data.DeviceType
import com.coyotehub.app.data.TransportKind
import com.coyotehub.app.protocol.DglabUuids
import com.coyotehub.app.protocol.hexToByteArray
import com.coyotehub.app.protocol.toHexString
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID

/**
 * USB OTG 外挂射频网关传输层（免 Root 突破手机蓝牙数量上限）
 * 通过 Android USB Host API 连接 ESP32-S3/C3/C6 或 nRF52840 串口板，使用 NDJSON 协议收发
 * 协议文档见仓库 gateway/esp32_gateway_protocol.md
 */
class UsbSerialGatewayTransport(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onEvent: (TransportEvent) -> Unit
) : DeviceTransport {

    override val kind: TransportKind = TransportKind.USB_OTG

    private val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager
    private var activeConnection: UsbDeviceConnection? = null
    private var outEndpoint: UsbEndpoint? = null
    private var inEndpoint: UsbEndpoint? = null
    private var readJob: Job? = null

    private val supportedVendorIds = setOf(4292, 6790, 12346, 6421)

    fun detectGatewayDevices(): List<UsbDevice> {
        val list = usbManager?.deviceList?.values?.toList().orEmpty()
        return list.filter { it.vendorId in supportedVendorIds }
    }

    fun attachIfPermitted(baudRate: Int = 115200): Boolean {
        val mgr = usbManager ?: return false
        val device = detectGatewayDevices().firstOrNull() ?: return false
        if (!mgr.hasPermission(device)) {
            onEvent(TransportEvent.Log("WARN", "USB", "检测到 USB 网关 ${device.productName}，请授予 USB 权限"))
            return false
        }
        val conn = mgr.openDevice(device) ?: return false
        val intf = (0 until device.interfaceCount).map { device.getInterface(it) }
            .firstOrNull { it.interfaceClass == UsbConstants.USB_CLASS_CDC_DATA || it.endpointCount >= 2 }
            ?: return false
        if (!conn.claimInterface(intf, true)) {
            conn.close()
            return false
        }
        var epIn: UsbEndpoint? = null
        var epOut: UsbEndpoint? = null
        for (i in 0 until intf.endpointCount) {
            val ep = intf.getEndpoint(i)
            if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                if (ep.direction == UsbConstants.USB_DIR_IN) epIn = ep else epOut = ep
            }
        }
        if (epIn == null || epOut == null) {
            conn.close()
            return false
        }
        activeConnection = conn
        inEndpoint = epIn
        outEndpoint = epOut
        onEvent(TransportEvent.Log("INFO", "USB", "USB OTG 网关已挂载: ${device.productName} ($baudRate bps)"))
        startReader()
        return true
    }

    private fun startReader() {
        readJob?.cancel()
        readJob = scope.launch(Dispatchers.IO) {
            val buf = ByteArray(1024)
            val sb = StringBuilder()
            while (isActive) {
                val conn = activeConnection ?: break
                val ep = inEndpoint ?: break
                val n = conn.bulkTransfer(ep, buf, buf.size, 250)
                if (n > 0) {
                    sb.append(String(buf, 0, n, Charsets.UTF_8))
                    while (true) {
                        val nl = sb.indexOf("\n")
                        if (nl < 0) break
                        val line = sb.substring(0, nl).trim()
                        sb.delete(0, nl + 1)
                        if (line.isNotEmpty()) handleLine(line)
                    }
                }
            }
        }
    }

    private fun handleLine(line: String) {
        runCatching {
            val obj = JSONObject(line)
            when (obj.optString("event")) {
                "discovered" -> {
                    val name = obj.optString("name")
                    val type = DglabUuids.detectTypeByName(name) ?: DeviceType.UNKNOWN_CANDIDATE
                    onEvent(
                        TransportEvent.Discovered(
                            transport = TransportKind.USB_OTG,
                            address = "USB:${obj.getString("address")}",
                            name = name,
                            type = type,
                            rssi = obj.optInt("rssi", -70)
                        )
                    )
                }
                "connected" -> onEvent(TransportEvent.Connected("USB:${obj.getString("address")}", TransportKind.USB_OTG))
                "disconnected" -> onEvent(TransportEvent.Disconnected("USB:${obj.getString("address")}", obj.optString("reason", "USB 网关断开")))
                "notify" -> onEvent(
                    TransportEvent.Notification(
                        "USB:${obj.getString("address")}",
                        UUID.fromString(obj.getString("char")),
                        obj.getString("hex").hexToByteArray()
                    )
                )
                "battery" -> onEvent(TransportEvent.Battery("USB:${obj.getString("address")}", obj.getInt("percent")))
                "rssi" -> onEvent(TransportEvent.RssiUpdate("USB:${obj.getString("address")}", obj.getInt("rssi")))
            }
        }.onFailure {
            onEvent(TransportEvent.Log("WARN", "USB", "解析 NDJSON 失败: $line"))
        }
    }

    private fun sendJson(obj: JSONObject): Boolean {
        val conn = activeConnection ?: return false
        val ep = outEndpoint ?: return false
        val payload = (obj.toString() + "\n").toByteArray(Charsets.UTF_8)
        return conn.bulkTransfer(ep, payload, payload.size, 150) >= 0
    }

    override fun startScanning(probeUnnamed: Boolean, dutyWindowSec: Int, pauseIntervalSec: Int) {
        if (activeConnection == null) attachIfPermitted()
        sendJson(JSONObject().put("cmd", "scan").put("enable", true).put("probeUnnamed", probeUnnamed))
    }

    override fun stopScanning() {
        sendJson(JSONObject().put("cmd", "scan").put("enable", false))
    }

    override fun connect(address: String, typeHint: DeviceType) {
        sendJson(JSONObject().put("cmd", "connect").put("address", address.removePrefix("USB:")).put("type", typeHint.name))
    }

    override fun disconnect(address: String) {
        sendJson(JSONObject().put("cmd", "disconnect").put("address", address.removePrefix("USB:")))
    }

    override fun write(address: String, serviceUuid: UUID, charUuid: UUID, data: ByteArray, withoutResponse: Boolean): Boolean =
        sendJson(
            JSONObject()
                .put("cmd", "write")
                .put("address", address.removePrefix("USB:"))
                .put("svc", serviceUuid.toString())
                .put("char", charUuid.toString())
                .put("hex", data.toHexString())
                .put("noResp", withoutResponse)
        )

    override fun readBattery(address: String, type: DeviceType) {
        sendJson(JSONObject().put("cmd", "battery").put("address", address.removePrefix("USB:")))
    }

    override fun readRssi(address: String) {
        sendJson(JSONObject().put("cmd", "rssi").put("address", address.removePrefix("USB:")))
    }

    override fun closeAll() {
        readJob?.cancel()
        readJob = null
        runCatching { activeConnection?.close() }
        activeConnection = null
        inEndpoint = null
        outEndpoint = null
    }
}
