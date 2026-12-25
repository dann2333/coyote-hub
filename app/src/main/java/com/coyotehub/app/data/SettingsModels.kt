package com.coyotehub.app.data

import kotlinx.serialization.Serializable

/**
 * 新设备被发现后的默认动作
 */
@Serializable
enum class AutoDiscoveryAction(val title: String, val desc: String) {
    AUTO_TAKEOVER_ZERO(
        "自动直连并保持 0 强度静音",
        "开机即纳管：发现后自动连接并强制保持静音等待统一操控（可能抢连正在使用官方 App 的设备）"
    ),
    LIST_ONLY_MANUAL(
        "仅列入发现列表，手动连接",
        "更安全：自动识别展示信号强弱与类型，点击后再连接"
    )
}

/**
 * 连接建立后的默认初始化动作
 */
@Serializable
enum class ConnectActionPolicy(val title: String, val desc: String) {
    ZERO_KEEP_DEVICE_LIMITS(
        "保持 0 强度静音，保留主机原软上限",
        "连上后归零等待统一操控，不覆盖主机内已保存的软上限和平衡参数"
    ),
    ZERO_AND_APPLY_LIMITS(
        "归零并下发 App 默认软上限（0xBF）",
        "最安全推荐：每次重连都重写软上限和平衡参数，防止主机残留意外高上限"
    ),
    STANDBY_NO_WRITE(
        "仅订阅状态与读电量，等待指令",
        "连接时不主动写强度指令，仅在波形保持静音状态下等待手动操控"
    )
}

/**
 * 物理旋钮/按键变化（0xB1 seq=0 / V2 回读）的策略
 */
@Serializable
enum class HardwareWheelPolicy(val title: String, val desc: String) {
    ALLOW_BOTH_SYNC(
        "允许硬件增减并同步到界面（推荐）",
        "设备端物理旋钮可增减通道幅值，App 实时同步"
    ),
    ALLOW_DECREASE_ONLY(
        "仅允许硬件下调，拦截硬件上调",
        "硬件下调立即同步；硬件上调自动回退至原目标值"
    ),
    LOCK_TARGET_PAUSE_ON_DOWN(
        "主控锁定（拦截上调，下调时暂停并告警）",
        "硬件上调自动回退；硬件下调时同步下降并暂停输出（不反向拉高通道幅值）"
    )
}

/**
 * 群控调强度策略
 */
@Serializable
enum class GroupStrengthMode(val title: String, val desc: String) {
    RELATIVE_CLAMPED(
        "相对增减（按各自软上限封顶）",
        "多选统一 +1/+5 或 -1/-5，每台设备独立受自身软上限约束"
    ),
    PERCENT_OF_LIMIT(
        "按各自软上限百分比联动",
        "拖到 50% 时，上限 40 的设备设为 20，上限 100 的设备设为 50"
    ),
    ABSOLUTE_UNIFIED(
        "统一绝对值（超上限自动截断）",
        "多选设为同一目标数值，超过某台设备软上限时自动截断"
    ),
    INDEPENDENT_ONLY(
        "仅独立控制（禁用群控强度联动）",
        "仅群控波形/启停，强度只允许单台独立调节"
    )
}

/**
 * 异常断连重连后的策略
 */
@Serializable
enum class ReconnectPolicy(val title: String, val desc: String) {
    RESET_ZERO_STANDBY(
        "归零静音待命（推荐）",
        "重连后强制 0 强度静音，需手动重新开启"
    ),
    PAUSE_WAIT_RESUME(
        "保留原强度设定，保持波形静音待恢复",
        "重连后不输出脉冲，点击恢复后按淡入时长启动"
    ),
    AUTO_RESUME_WITH_FADE(
        "重连后自动 2 秒淡入恢复",
        "仅在确认现场安全时启用；重连后缓慢淡入恢复断连前状态"
    )
}

@Serializable
enum class TransportMode(val title: String) {
    HYBRID_ALL("全后端融合（内置 BLE + USB OTG + LAN 网关）"),
    ANDROID_BLE_ONLY("仅手机内置蓝牙"),
    SIMULATOR("内置虚拟多设备模拟器（免硬件演示）")
}

@Serializable
data class AppSettings(
    val autoDiscoveryEnabled: Boolean = true,
    val autoDiscoveryAction: AutoDiscoveryAction = AutoDiscoveryAction.AUTO_TAKEOVER_ZERO,
    val probeUnnamedCandidates: Boolean = false,
    val connectActionPolicy: ConnectActionPolicy = ConnectActionPolicy.ZERO_KEEP_DEVICE_LIMITS,
    val hardwareWheelPolicy: HardwareWheelPolicy = HardwareWheelPolicy.ALLOW_BOTH_SYNC,
    val groupStrengthMode: GroupStrengthMode = GroupStrengthMode.RELATIVE_CLAMPED,
    val reconnectPolicy: ReconnectPolicy = ReconnectPolicy.RESET_ZERO_STANDBY,
    val autoReconnectEnabled: Boolean = true,
    val fadeInMillis: Int = 2000,
    val phaseSyncEnabled: Boolean = true,
    val backgroundKeepAliveEnabled: Boolean = true,
    val useWriteWithoutResponse: Boolean = true,
    val requestHighConnectionPriority: Boolean = true,
    val scanDutyWindowSec: Int = 10,
    val scanPauseIntervalSec: Int = 15,
    val maxConcurrentBleConnections: Int = 15,
    // 默认软上限与平衡参数（V3 0xBF）
    val defaultLimitA: Int = 40,
    val defaultLimitB: Int = 40,
    val defaultFreqBalanceA: Int = 160,
    val defaultFreqBalanceB: Int = 160,
    val defaultPulseBalanceA: Int = 0,
    val defaultPulseBalanceB: Int = 0,
    // V2 软上限映射（0..200）
    val defaultV2LimitA: Int = 40,
    val defaultV2LimitB: Int = 40,
    // 识别脉冲参数
    val identifyStrength: Int = 5,
    val identifyDurationMs: Int = 800,
    // 传输与扩展
    val transportMode: TransportMode = TransportMode.SIMULATOR,
    val usbGatewayEnabled: Boolean = false,
    val usbBaudRate: Int = 115200,
    val lanGatewayEnabled: Boolean = false,
    val lanGatewayUrl: String = "ws://192.168.1.100:8765",
    // Root 可选增强
    val rootKeepAliveAssist: Boolean = false,
    val rootAutoRecoverBtOn133: Boolean = false,
    val rootEnableHciSnoopLog: Boolean = false,
    // 多机交叉定位参数
    val anchorEnabled: Boolean = false,
    val anchorLabel: String = "主机-GT6",
    val anchorX: Float = 0f,
    val anchorY: Float = 0f,
    val anchorUdpPort: Int = 47470,
    val anchorPeerIps: String = "",
    val rssiTxPowerAt1m: Float = -59f,
    val rssiPathLossExponent: Float = 2.4f,
    val rssiFrontHalfPlaneOnly: Boolean = false,
    val rssiSimulateAnchors: Boolean = true,
    // 音频律动
    val audioSensitivity: Float = 1.0f,
    val audioModulateStrength: Boolean = false,
    val audioMaxStrengthBoost: Int = 10,
    // 安全确认记录
    val safetyDisclaimerAccepted: Boolean = false,
    val autoResumeRiskConfirmed: Boolean = false,
    val lockWheelRiskConfirmed: Boolean = false
)
