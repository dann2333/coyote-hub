package com.coyotehub.app.data

import kotlinx.serialization.Serializable

@Serializable
data class SavedDeviceProfile(
    val address: String,
    val alias: String = "",
    val type: DeviceType = DeviceType.COYOTE_V3,
    val groupName: String = "默认组",
    val colorTag: Long = 0xFF00E5FF,
    val softLimitA: Int = 40,
    val softLimitB: Int = 40,
    val freqBalanceA: Int = 160,
    val freqBalanceB: Int = 160,
    val pulseBalanceA: Int = 0,
    val pulseBalanceB: Int = 0
)

@Serializable
enum class RuleTriggerSource(val label: String) {
    PAWPRINT_EVENT("爪印事件触发 (0x5A)"),
    PAWPRINT_BUTTON("爪印按钮按下 (D0)"),
    PAWPRINT_ACCEL("爪印加速度超阈值 (D0)"),
    CIVET_PRESSURE_ABOVE("灵猫气压高于阈值 (kPa)"),
    OPOSSUM_BUTTON("负鼠物理按键按下 (D0)")
}

@Serializable
enum class RuleActionType(val label: String) {
    ADD_STRENGTH("增加通道强度"),
    SUB_STRENGTH("降低通道强度"),
    SET_STRENGTH_TEMP("临时切换强度（持续后恢复）"),
    SWITCH_WAVEFORM("切换波形"),
    START_OUTPUT("开始输出"),
    PAUSE_OUTPUT("暂停输出"),
    EMERGENCY_ZERO("紧急归零"),
    OPOSSUM_VIBRATE("负鼠马达振动")
}

@Serializable
data class AccessoryRule(
    val id: String,
    val name: String,
    val enabled: Boolean = true,
    val sourceAddress: String = "*",
    val triggerSource: RuleTriggerSource = RuleTriggerSource.PAWPRINT_EVENT,
    val eventId: Int = 0,
    val thresholdValue: Float = 10f,
    val buttonName: String = "A",
    val targetScope: String = "SELECTED", // "SELECTED", "ALL", or group name / device id
    val targetChannel: String = "AB", // "A", "B", "AB"
    val actionType: RuleActionType = RuleActionType.ADD_STRENGTH,
    val actionValue: Int = 2,
    val waveformId: String = "pulse_burst",
    val durationSec: Int = 3,
    val cooldownMs: Long = 500L
)

@Serializable
data class AnchorNodeConfig(
    val id: String,
    val label: String,
    val x: Float,
    val y: Float,
    val ip: String = "",
    val lastSeenMs: Long = 0L
)

@Serializable
data class SceneStep(
    val durationSec: Int = 5,
    val waveformId: String = "breathe",
    val deltaStrengthA: Int = 0,
    val deltaStrengthB: Int = 0,
    val freqMultiplier: Float = 1.0f,
    val widthScale: Float = 1.0f
)

@Serializable
data class AutomationScene(
    val id: String,
    val name: String,
    val loop: Boolean = true,
    val steps: List<SceneStep> = emptyList()
)

@Serializable
data class PersistedAppData(
    val settings: AppSettings = AppSettings(),
    val profiles: Map<String, SavedDeviceProfile> = emptyMap(),
    val groups: List<String> = listOf("默认组", "A组", "B组", "VIP"),
    val rules: List<AccessoryRule> = defaultRules(),
    val scenes: List<AutomationScene> = defaultScenes(),
    val customWaveformsJson: String = "[]"
)

fun defaultRules(): List<AccessoryRule> = listOf(
    AccessoryRule(
        id = "rule_paw_plus",
        name = "爪印事件 3 -> 选中设备 A/B 强度 +2",
        enabled = true,
        triggerSource = RuleTriggerSource.PAWPRINT_EVENT,
        eventId = 3,
        actionType = RuleActionType.ADD_STRENGTH,
        actionValue = 2
    ),
    AccessoryRule(
        id = "rule_civet_edge",
        name = "灵猫气压 ≥ 12 kPa -> 切换轻柔呼吸波",
        enabled = true,
        triggerSource = RuleTriggerSource.CIVET_PRESSURE_ABOVE,
        thresholdValue = 12f,
        actionType = RuleActionType.SWITCH_WAVEFORM,
        waveformId = "gentle_wave",
        cooldownMs = 1500L
    ),
    AccessoryRule(
        id = "rule_opossum_home",
        name = "负鼠 HOME 键 -> 全部紧急归零",
        enabled = true,
        triggerSource = RuleTriggerSource.OPOSSUM_BUTTON,
        buttonName = "HOME",
        targetScope = "ALL",
        actionType = RuleActionType.EMERGENCY_ZERO,
        cooldownMs = 300L
    )
)

fun defaultScenes(): List<AutomationScene> = listOf(
    AutomationScene(
        id = "scene_warmup",
        name = "渐进序列示例",
        loop = true,
        steps = listOf(
            SceneStep(durationSec = 8, waveformId = "breathe", freqMultiplier = 0.8f, widthScale = 0.7f),
            SceneStep(durationSec = 6, waveformId = "tide", freqMultiplier = 1.0f, widthScale = 0.9f),
            SceneStep(durationSec = 5, waveformId = "pulse_burst", freqMultiplier = 1.2f, widthScale = 1.0f)
        )
    ),
    AutomationScene(
        id = "scene_rhythm",
        name = "群控节拍律动",
        loop = true,
        steps = listOf(
            SceneStep(durationSec = 4, waveformId = "heartbeat", freqMultiplier = 1.0f, widthScale = 0.85f),
            SceneStep(durationSec = 4, waveformId = "escalator", freqMultiplier = 1.15f, widthScale = 1.0f),
            SceneStep(durationSec = 3, waveformId = "gentle_wave", freqMultiplier = 0.9f, widthScale = 0.65f)
        )
    )
)
