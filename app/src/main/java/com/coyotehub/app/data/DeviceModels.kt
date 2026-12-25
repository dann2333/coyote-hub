package com.coyotehub.app.data

import kotlinx.serialization.Serializable

@Serializable
enum class DeviceType(val displayName: String, val shortLabel: String, val isStimulator: Boolean) {
    COYOTE_V3("郊狼 3.0 脉冲主机", "V3", true),
    COYOTE_V2("郊狼 2.0 脉冲主机", "V2", true),
    PAWPRINT_V1("爪印传感器 V1.0/1.1", "爪1", false),
    PAWPRINT_V2("爪印传感器 V2.0", "爪2", false),
    CIVET("灵猫气压传感器", "灵猫", false),
    OPOSSUM("负鼠振动控制器", "负鼠", false),
    UNKNOWN_CANDIDATE("无名候选设备 (0x180C)", "待识别", false)
}

enum class ConnectionState(val label: String) {
    DISCOVERED("已发现"),
    CONNECTING("连接中"),
    CONNECTED("在线"),
    DISCONNECTING("断开中"),
    DISCONNECTED("离线"),
    ERROR("异常")
}

enum class TransportKind(val label: String) {
    ANDROID_BLE("本机BLE"),
    USB_OTG("USB OTG"),
    LAN_GATEWAY("ESP32网关"),
    SIMULATOR("模拟")
}

data class ChannelWaveformConfig(
    val patternId: String = "breathe",
    val playing: Boolean = false,
    val freqMultiplier: Float = 1.0f,
    val widthScale: Float = 1.0f,
    val customFreqMin: Int = 10,
    val customFreqMax: Int = 100
)

data class PawprintState(
    val indicatorColor: Int = 1,
    val triggerMode: Int = 0,
    val lastEventId: Int = 0,
    val lastEventParam: Int = 0,
    val lastEventActive: Boolean = false,
    val pressed: Boolean = false,
    val acceleration: Int = 0,
    val angleX: Int = 0,
    val angleY: Int = 0,
    val angleZ: Int = 0,
    val extVoltageRaw: Int = 0,
    val autoAngleRange: String = "",
    val autoLightRange: String = "",
    val d0Streaming: Boolean = false,
    val firmwareTypeCode: Int = 0
)

data class CivetState(
    val indicatorColor: Int = 1,
    val pressureKpa: Float = 0f,
    val streaming: Boolean = false,
    val screenRotate: Int = 1
)

data class OpossumState(
    val firmwareVersion: Int = 4,
    val indicatorColor: Int = 1,
    val buttonReporting: Boolean = true,
    val strengthA: Int = 0,
    val strengthB: Int = 0,
    val pressedButtons: Set<String> = emptySet(),
    val playingA: Boolean = false,
    val playingB: Boolean = false,
    val motorLevelA: Int = 0,
    val motorLevelB: Int = 0
)

data class ManagedDevice(
    val id: String,
    val address: String,
    val advertisedName: String,
    val alias: String,
    val type: DeviceType,
    val transport: TransportKind,
    val connectionState: ConnectionState = ConnectionState.DISCOVERED,
    val rssi: Int = -65,
    val filteredRssi: Float = -65f,
    val battery: Int? = null,
    val colorTag: Long = 0xFF00E5FF,
    val groupName: String = "默认组",
    val selected: Boolean = false,
    val pausedByWheelLock: Boolean = false,
    val lastError: String? = null,
    val mtu: Int = 23,
    val packetsSent: Long = 0,
    val packetsFailed: Long = 0,
    val avgWriteMs: Float = 0f,
    val lastSeenMs: Long = System.currentTimeMillis(),
    // 双通道输出状态 (0..200)
    val strengthA: Int = 0,
    val strengthB: Int = 0,
    val targetStrengthA: Int = 0,
    val targetStrengthB: Int = 0,
    val pendingZeroConfirm: Boolean = false,
    val zeroCommandSent: Boolean = false,
    val softLimitA: Int = 40,
    val softLimitB: Int = 40,
    val freqBalanceA: Int = 160,
    val freqBalanceB: Int = 160,
    val pulseBalanceA: Int = 0,
    val pulseBalanceB: Int = 0,
    val waveA: ChannelWaveformConfig = ChannelWaveformConfig(),
    val waveB: ChannelWaveformConfig = ChannelWaveformConfig(),
    // 实时预览用最近 4 组脉冲强度 (0..100)
    val recentPulseA: List<Int> = listOf(0, 0, 0, 0),
    val recentPulseB: List<Int> = listOf(0, 0, 0, 0),
    // 配件状态
    val pawprint: PawprintState = PawprintState(),
    val civet: CivetState = CivetState(),
    val opossum: OpossumState = OpossumState()
) {
    val displayTitle: String
        get() = alias.ifBlank { "${type.shortLabel}-${address.takeLast(5).replace(":", "")}" }
}

data class LogEntry(
    val timestampMs: Long = System.currentTimeMillis(),
    val level: String = "INFO",
    val tag: String,
    val message: String
)

data class BenchmarkSnapshot(
    val running: Boolean = false,
    val connectedCount: Int = 0,
    val maxConnectedObserved: Int = 0,
    val targetTickHz: Float = 10f,
    val actualTickHz: Float = 0f,
    val avgJitterMs: Float = 0f,
    val maxJitterMs: Float = 0f,
    val totalPacketsSent: Long = 0,
    val totalPacketsFailed: Long = 0,
    val gatt133Count: Int = 0,
    val scanThrottleHits: Int = 0,
    val activeScanState: String = "待机",
    val rootAvailable: Boolean = false,
    val usbDevicesDetected: Int = 0,
    val lanGatewayConnected: Boolean = false
)
