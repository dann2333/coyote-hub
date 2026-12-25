package com.coyotehub.app.transport

import com.coyotehub.app.data.DeviceType
import com.coyotehub.app.data.TransportKind
import com.coyotehub.app.protocol.DglabUuids
import com.coyotehub.app.protocol.hexToByteArray
import com.coyotehub.app.protocol.toHexString
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * 局域网 ESP32 / 树莓派 BLE 群控网关 WebSocket 客户端
 * 用于 10～50+ 台设备横向扩展（可同时将远程网关 RSSI 反馈给多机定位引擎）
 */
class LanGatewayTransport(
    private val onEvent: (TransportEvent) -> Unit,
    private val onConnectionStatus: (Boolean) -> Unit
) : DeviceTransport {

    override val kind: TransportKind = TransportKind.LAN_GATEWAY

    private val client = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(10, TimeUnit.SECONDS)
        .build()

    private var socket: WebSocket? = null
    private var isOpen = false

    fun connectGateway(url: String) {
        disconnectGateway()
        val req = runCatching { Request.Builder().url(url).build() }.getOrElse {
            onEvent(TransportEvent.Log("ERROR", "LAN", "无效网关地址: $url"))
            return
        }
        onEvent(TransportEvent.Log("INFO", "LAN", "正在连接 ESP32 网关: $url"))
        socket = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                isOpen = true
                onConnectionStatus(true)
                onEvent(TransportEvent.Log("INFO", "LAN", "已连接 ESP32 局域网网关"))
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleJson(text)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                isOpen = false
                onConnectionStatus(false)
                onEvent(TransportEvent.Log("WARN", "LAN", "网关已关闭: $reason"))
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                isOpen = false
                onConnectionStatus(false)
                onEvent(TransportEvent.Log("ERROR", "LAN", "网关连接失败: ${t.message}"))
            }
        })
    }

    fun disconnectGateway() {
        isOpen = false
        socket?.close(1000, "bye")
        socket = null
        onConnectionStatus(false)
    }

    private fun handleJson(text: String) {
        runCatching {
            val obj = JSONObject(text)
            when (obj.optString("event")) {
                "discovered" -> {
                    val name = obj.optString("name")
                    val type = DglabUuids.detectTypeByName(name) ?: DeviceType.UNKNOWN_CANDIDATE
                    onEvent(
                        TransportEvent.Discovered(
                            transport = TransportKind.LAN_GATEWAY,
                            address = "LAN:${obj.getString("address")}",
                            name = name,
                            type = type,
                            rssi = obj.optInt("rssi", -70)
                        )
                    )
                }
                "connected" -> onEvent(TransportEvent.Connected("LAN:${obj.getString("address")}", TransportKind.LAN_GATEWAY))
                "disconnected" -> onEvent(TransportEvent.Disconnected("LAN:${obj.getString("address")}", obj.optString("reason", "网关设备断开")))
                "notify" -> onEvent(
                    TransportEvent.Notification(
                        "LAN:${obj.getString("address")}",
                        UUID.fromString(obj.getString("char")),
                        obj.getString("hex").hexToByteArray()
                    )
                )
                "battery" -> onEvent(TransportEvent.Battery("LAN:${obj.getString("address")}", obj.getInt("percent")))
                "rssi" -> onEvent(TransportEvent.RssiUpdate("LAN:${obj.getString("address")}", obj.getInt("rssi")))
            }
        }
    }

    private fun send(obj: JSONObject): Boolean {
        val ws = socket ?: return false
        if (!isOpen) return false
        return ws.send(obj.toString())
    }

    override fun startScanning(probeUnnamed: Boolean, dutyWindowSec: Int, pauseIntervalSec: Int) {
        send(JSONObject().put("cmd", "scan").put("enable", true).put("probeUnnamed", probeUnnamed))
    }

    override fun stopScanning() {
        send(JSONObject().put("cmd", "scan").put("enable", false))
    }

    override fun connect(address: String, typeHint: DeviceType) {
        send(JSONObject().put("cmd", "connect").put("address", address.removePrefix("LAN:")).put("type", typeHint.name))
    }

    override fun disconnect(address: String) {
        send(JSONObject().put("cmd", "disconnect").put("address", address.removePrefix("LAN:")))
    }

    override fun write(address: String, serviceUuid: UUID, charUuid: UUID, data: ByteArray, withoutResponse: Boolean): Boolean =
        send(
            JSONObject()
                .put("cmd", "write")
                .put("address", address.removePrefix("LAN:"))
                .put("svc", serviceUuid.toString())
                .put("char", charUuid.toString())
                .put("hex", data.toHexString())
                .put("noResp", withoutResponse)
        )

    override fun readBattery(address: String, type: DeviceType) {
        send(JSONObject().put("cmd", "battery").put("address", address.removePrefix("LAN:")))
    }

    override fun readRssi(address: String) {
        send(JSONObject().put("cmd", "rssi").put("address", address.removePrefix("LAN:")))
    }

    override fun closeAll() {
        disconnectGateway()
    }
}
