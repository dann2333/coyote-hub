package com.coyotehub.app.core

import com.coyotehub.app.data.AccessoryRule
import com.coyotehub.app.data.RuleTriggerSource
import java.util.concurrent.ConcurrentHashMap

/**
 * 配件联动规则引擎：将爪印事件、灵猫气压、负鼠按键映射到单台/分组/选中/全部设备动作
 */
class AccessoryRuleEngine(
    private val onExecuteRule: (AccessoryRule, sourceAddress: String, param: Int) -> Unit
) {
    private val lastFiredAt = ConcurrentHashMap<String, Long>()
    private var rules: List<AccessoryRule> = emptyList()

    fun updateRules(newRules: List<AccessoryRule>) {
        rules = newRules
    }

    fun onPawprintEvent(address: String, eventId: Int, param: Int) {
        val now = System.currentTimeMillis()
        rules.forEach { rule ->
            if (!rule.enabled) return@forEach
            if (rule.triggerSource != RuleTriggerSource.PAWPRINT_EVENT) return@forEach
            if (!matchesSource(rule, address)) return@forEach
            if (rule.eventId != 0 && rule.eventId != eventId) return@forEach
            tryFire(rule, address, param, now)
        }
    }

    fun onPawprintRaw(address: String, pressed: Boolean, acceleration: Int) {
        val now = System.currentTimeMillis()
        rules.forEach { rule ->
            if (!rule.enabled || !matchesSource(rule, address)) return@forEach
            when (rule.triggerSource) {
                RuleTriggerSource.PAWPRINT_BUTTON -> if (pressed) tryFire(rule, address, 255, now)
                RuleTriggerSource.PAWPRINT_ACCEL -> if (acceleration >= rule.thresholdValue) {
                    tryFire(rule, address, acceleration.coerceIn(0, 255), now)
                }
                else -> Unit
            }
        }
    }

    fun onCivetPressure(address: String, pressureKpa: Float) {
        val now = System.currentTimeMillis()
        rules.forEach { rule ->
            if (!rule.enabled || !matchesSource(rule, address)) return@forEach
            if (rule.triggerSource != RuleTriggerSource.CIVET_PRESSURE_ABOVE) return@forEach
            if (pressureKpa >= rule.thresholdValue) {
                tryFire(rule, address, (pressureKpa * 10).toInt().coerceIn(0, 255), now)
            }
        }
    }

    fun onOpossumButtons(address: String, pressedButtons: Set<String>) {
        if (pressedButtons.isEmpty()) return
        val now = System.currentTimeMillis()
        rules.forEach { rule ->
            if (!rule.enabled || !matchesSource(rule, address)) return@forEach
            if (rule.triggerSource != RuleTriggerSource.OPOSSUM_BUTTON) return@forEach
            if (pressedButtons.contains(rule.buttonName)) {
                tryFire(rule, address, 255, now)
            }
        }
    }

    private fun matchesSource(rule: AccessoryRule, address: String): Boolean =
        rule.sourceAddress == "*" || rule.sourceAddress.equals(address, ignoreCase = true)

    private fun tryFire(rule: AccessoryRule, address: String, param: Int, now: Long) {
        val last = lastFiredAt[rule.id] ?: 0L
        if (now - last < rule.cooldownMs.coerceAtLeast(100L)) return
        lastFiredAt[rule.id] = now
        onExecuteRule(rule, address, param)
    }
}
