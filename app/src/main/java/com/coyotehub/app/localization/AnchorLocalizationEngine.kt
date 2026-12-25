package com.coyotehub.app.localization

import com.coyotehub.app.data.AnchorNodeConfig
import com.coyotehub.app.data.AppSettings
import com.coyotehub.app.data.ManagedDevice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.random.Random

/**
 * 可扩展的多手机/多网关交叉定位引擎
 * 支持：
 * - 两台或多台安卓手机同一 Wi-Fi / 热点下通过 UDP 广播（或指定单播 IP）同步各自 RSSI 观测
 * - 自动支持 2 台基站镜像候选解 / 3+ 台基站唯一三角定位解（任意扩展 N 台）
 * - 内置虚拟副基站演示模式，方便单机立刻验证雷达图效果
 */
class AnchorLocalizationEngine(
    private val scope: CoroutineScope,
    private val onLog: (String, String, String) -> Unit
) {
    val localAnchorId: String = "anc_${UUID.randomUUID().toString().take(6)}"

    private val filters = ConcurrentHashMap<String, KalmanRssiFilter>()
    // anchorId -> (deviceAddress -> AnchorObservation)
    private val obsMatrix = ConcurrentHashMap<String, ConcurrentHashMap<String, AnchorObservation>>()
    private val anchorNodes = ConcurrentHashMap<String, AnchorNodeConfig>()

    // 虚拟演示基站 (单机体验)
    private val virtualAnchors = ConcurrentHashMap<String, AnchorNodeConfig>().apply {
        put("sim_anc_2", AnchorNodeConfig("sim_anc_2", "副机-B (模拟)", 4.0f, 0.0f))
        put("sim_anc_3", AnchorNodeConfig("sim_anc_3", "副机-C (模拟)", 2.0f, 3.5f))
    }

    // 模拟真实目标位置（仅当虚拟副基站启用且设备为模拟或未收到远程数据时）
    private val simTargetCoords = mapOf(
        "SIM:V3:00:00:01" to Point2D(1.4f, 1.3f),
        "SIM:V3:00:00:02" to Point2D(2.9f, 1.8f),
        "SIM:V3:00:00:03" to Point2D(0.9f, 2.7f),
        "SIM:V3:00:00:04" to Point2D(3.3f, 2.9f),
        "SIM:V2:00:00:05" to Point2D(2.1f, 0.9f),
        "SIM:V2:00:00:06" to Point2D(3.6f, 0.8f),
        "SIM:PP:00:00:07" to Point2D(1.9f, 2.2f),
        "SIM:CV:00:00:08" to Point2D(2.6f, 2.5f),
        "SIM:OP:00:00:09" to Point2D(1.1f, 0.9f)
    )

    private val _anchors = MutableStateFlow<List<AnchorNodeConfig>>(emptyList())
    val anchors: StateFlow<List<AnchorNodeConfig>> = _anchors.asStateFlow()

    private val _targets = MutableStateFlow<List<LocalizedTarget>>(emptyList())
    val targets: StateFlow<List<LocalizedTarget>> = _targets.asStateFlow()

    private val _localIp = MutableStateFlow("未知")
    val localIp: StateFlow<String> = _localIp.asStateFlow()

    private var udpRxJob: Job? = null
    private var udpTxJob: Job? = null
    private var solveJob: Job? = null
    private var rxSocket: DatagramSocket? = null

    private var currentSettings = AppSettings()
    private var currentDevicesProvider: () -> List<ManagedDevice> = { emptyList() }

    fun bindDeviceProvider(provider: () -> List<ManagedDevice>) {
        currentDevicesProvider = provider
    }

    fun updateSettings(settings: AppSettings) {
        val restartMesh = settings.anchorEnabled != currentSettings.anchorEnabled ||
            settings.anchorUdpPort != currentSettings.anchorUdpPort
        currentSettings = settings
        _localIp.value = detectLocalIpv4()
        anchorNodes[localAnchorId] = AnchorNodeConfig(
            id = localAnchorId,
            label = settings.anchorLabel,
            x = settings.anchorX,
            y = settings.anchorY,
            ip = _localIp.value,
            lastSeenMs = System.currentTimeMillis()
        )
        if (restartMesh) {
            if (settings.anchorEnabled) startMesh(settings.anchorUdpPort) else stopMesh()
        }
        startSolverLoop()
    }

    /** 快捷追加/删除虚拟基站（用于展示 2 台镜像 vs 3/4 台三角锁定差异） */
    fun setVirtualAnchorCount(count: Int) {
        virtualAnchors.clear()
        val presets = listOf(
            AnchorNodeConfig("sim_anc_2", "副机-B (模拟)", 4.0f, 0.0f),
            AnchorNodeConfig("sim_anc_3", "副机-C (模拟)", 2.0f, 3.5f),
            AnchorNodeConfig("sim_anc_4", "ESP32-D (模拟)", 4.2f, 3.4f)
        )
        presets.take(count.coerceIn(0, 3)).forEach { virtualAnchors[it.id] = it }
        onLog("INFO", "LOC", "虚拟副基站数量已设为 ${virtualAnchors.size}（含本机共 ${virtualAnchors.size + 1} 台）")
    }

    fun getVirtualAnchorCount(): Int = virtualAnchors.size

    fun ingestLocalRssi(deviceAddress: String, rawRssi: Int) {
        val filter = filters.getOrPut("$localAnchorId|$deviceAddress") { KalmanRssiFilter() }
        val smooth = filter.update(rawRssi.toFloat())
        val dist = LocalizationMath.rssiToDistance(
            rssi = smooth,
            txPowerAt1m = currentSettings.rssiTxPowerAt1m,
            pathLossExponent = currentSettings.rssiPathLossExponent
        )
        val map = obsMatrix.getOrPut(localAnchorId) { ConcurrentHashMap() }
        map[deviceAddress] = AnchorObservation(
            anchorId = localAnchorId,
            anchorLabel = currentSettings.anchorLabel,
            x = currentSettings.anchorX,
            y = currentSettings.anchorY,
            rssi = smooth,
            distanceM = dist,
            timestampMs = System.currentTimeMillis()
        )
    }

    fun calibrateAt1Meter(deviceAddress: String): Float? {
        val localObs = obsMatrix[localAnchorId]?.get(deviceAddress) ?: return null
        return LocalizationMath.calibrateTxPowerAt1m(localObs.rssi)
    }

    private fun startMesh(port: Int) {
        stopMesh()
        _localIp.value = detectLocalIpv4()
        onLog("INFO", "LOC", "开启多机定位局域网同步 UDP:$port (本机 ${_localIp.value})")

        udpRxJob = scope.launch(Dispatchers.IO) {
            runCatching {
                val sock = DatagramSocket(port).apply { broadcast = true; reuseAddress = true }
                rxSocket = sock
                val buf = ByteArray(8192)
                while (isActive) {
                    val pkt = DatagramPacket(buf, buf.size)
                    sock.receive(pkt)
                    val text = String(pkt.data, pkt.offset, pkt.length, Charsets.UTF_8)
                    handleRemotePacket(text, pkt.address.hostAddress.orEmpty())
                }
            }.onFailure {
                onLog("WARN", "LOC", "UDP 接收停止: ${it.message}")
            }
        }

        udpTxJob = scope.launch(Dispatchers.IO) {
            val txSock = DatagramSocket().apply { broadcast = true }
            try {
                while (isActive) {
                    val payload = buildBroadcastPayload()
                    val bytes = payload.toByteArray(Charsets.UTF_8)
                    // 广播发送
                    runCatching {
                        val bcast = InetAddress.getByName("255.255.255.255")
                        txSock.send(DatagramPacket(bytes, bytes.size, bcast, port))
                    }
                    // 指定单播对端 IP（适配部分屏蔽广播的手机热点）
                    val peers = currentSettings.anchorPeerIps.split(",", ";", " ", "\n")
                        .map { it.trim() }.filter { it.isNotEmpty() }
                    peers.forEach { ip ->
                        runCatching {
                            val addr = InetAddress.getByName(ip)
                            txSock.send(DatagramPacket(bytes, bytes.size, addr, port))
                        }
                    }
                    delay(500L)
                }
            } finally {
                txSock.close()
            }
        }
    }

    private fun stopMesh() {
        udpRxJob?.cancel()
        udpTxJob?.cancel()
        udpRxJob = null
        udpTxJob = null
        runCatching { rxSocket?.close() }
        rxSocket = null
    }

    private fun buildBroadcastPayload(): String {
        val obsArr = JSONArray()
        obsMatrix[localAnchorId]?.forEach { (addr, obs) ->
            obsArr.put(
                JSONObject()
                    .put("addr", addr)
                    .put("rssi", obs.rssi.toDouble())
                    .put("dist", obs.distanceM.toDouble())
            )
        }
        return JSONObject()
            .put("type", "coyote_anchor_v1")
            .put("id", localAnchorId)
            .put("label", currentSettings.anchorLabel)
            .put("x", currentSettings.anchorX.toDouble())
            .put("y", currentSettings.anchorY.toDouble())
            .put("ts", System.currentTimeMillis())
            .put("obs", obsArr)
            .toString()
    }

    private fun handleRemotePacket(text: String, senderIp: String) {
        runCatching {
            val obj = JSONObject(text)
            if (obj.optString("type") != "coyote_anchor_v1") return
            val remoteId = obj.getString("id")
            if (remoteId == localAnchorId) return
            val label = obj.optString("label", remoteId)
            val x = obj.getDouble("x").toFloat()
            val y = obj.getDouble("y").toFloat()
            val now = System.currentTimeMillis()
            anchorNodes[remoteId] = AnchorNodeConfig(remoteId, label, x, y, senderIp, now)

            val map = obsMatrix.getOrPut(remoteId) { ConcurrentHashMap() }
            val arr = obj.optJSONArray("obs") ?: return
            for (i in 0 until arr.length()) {
                val item = arr.getJSONObject(i)
                val devAddr = item.getString("addr")
                val rssi = item.getDouble("rssi").toFloat()
                val dist = LocalizationMath.rssiToDistance(
                    rssi,
                    currentSettings.rssiTxPowerAt1m,
                    currentSettings.rssiPathLossExponent
                )
                map[devAddr] = AnchorObservation(remoteId, label, x, y, rssi, dist, now)
            }
        }
    }

    private fun startSolverLoop() {
        if (solveJob?.isActive == true) return
        solveJob = scope.launch(Dispatchers.Default) {
            while (isActive) {
                val now = System.currentTimeMillis()
                val devices = currentDevicesProvider()
                val deviceMap = devices.associateBy { it.address }

                // 清理 15 秒未见心跳的远端基站
                anchorNodes.entries.removeIf { it.key != localAnchorId && now - it.value.lastSeenMs > 15_000L }

                val activeAnchors = anchorNodes.values.toMutableList()
                if (currentSettings.rssiSimulateAnchors) {
                    activeAnchors.addAll(virtualAnchors.values.map { it.copy(lastSeenMs = now) })
                    // 为模拟设备生成带轻微多径噪声的虚拟基站观测
                    devices.forEach { d ->
                        val truth = simTargetCoords[d.address] ?: return@forEach
                        val localNode = anchorNodes[localAnchorId]
                        if (localNode != null) {
                            val distL = hypot(truth.x - localNode.x, truth.y - localNode.y).coerceAtLeast(0.2f)
                            val rssiL = distToSimulatedRssi(distL)
                            ingestLocalRssi(d.address, rssiL.toInt())
                        }
                        virtualAnchors.values.forEach { va ->
                            val dist = hypot(truth.x - va.x, truth.y - va.y).coerceAtLeast(0.2f)
                            val simRssi = distToSimulatedRssi(dist)
                            val flt = filters.getOrPut("${va.id}|${d.address}") { KalmanRssiFilter() }
                            val smooth = flt.update(simRssi)
                            val estDist = LocalizationMath.rssiToDistance(
                                smooth,
                                currentSettings.rssiTxPowerAt1m,
                                currentSettings.rssiPathLossExponent
                            )
                            val m = obsMatrix.getOrPut(va.id) { ConcurrentHashMap() }
                            m[d.address] = AnchorObservation(va.id, va.label, va.x, va.y, smooth, estDist, now)
                        }
                    }
                }

                _anchors.value = activeAnchors.sortedBy { if (it.id == localAnchorId) "" else it.label }

                // 收集所有已知目标地址
                val allAddresses = mutableSetOf<String>()
                devices.forEach { allAddresses.add(it.address) }
                obsMatrix.values.forEach { m -> allAddresses.addAll(m.keys) }

                val activeIds = activeAnchors.map { it.id }.toSet()
                val solved = allAddresses.mapNotNull { addr ->
                    val obs = activeIds.mapNotNull { aid ->
                        obsMatrix[aid]?.get(addr)?.takeIf { now - it.timestampMs < 12_000L }
                    }
                    if (obs.isEmpty()) return@mapNotNull null
                    val name = deviceMap[addr]?.displayTitle ?: addr.takeLast(5)
                    LocalizationMath.solvePosition(
                        deviceAddress = addr,
                        displayName = name,
                        observations = obs,
                        frontHalfPlaneOnly = currentSettings.rssiFrontHalfPlaneOnly
                    )
                }.sortedBy { it.displayName }

                _targets.value = solved
                delay(450L)
            }
        }
    }

    private fun distToSimulatedRssi(distM: Float): Float {
        val noise = Random.nextDouble(-1.8, 1.8).toFloat()
        return currentSettings.rssiTxPowerAt1m -
            10f * currentSettings.rssiPathLossExponent * log10(distM.toDouble()).toFloat() + noise
    }

    private fun detectLocalIpv4(): String {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return "未知"
            for (ni in interfaces) {
                if (!ni.isUp || ni.isLoopback) continue
                for (addr in ni.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        return addr.hostAddress ?: continue
                    }
                }
            }
            "未连Wi-Fi"
        }.getOrDefault("未连Wi-Fi")
    }

    fun shutdown() {
        stopMesh()
        solveJob?.cancel()
        solveJob = null
    }
}
