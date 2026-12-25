package com.coyotehub.app.localization

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * 1D 卡尔曼滤波器：平滑室内 BLE RSSI 的多径抖动
 */
class KalmanRssiFilter(
    private val processNoiseQ: Float = 0.25f,
    private val measurementNoiseR: Float = 4.0f
) {
    private var initialized = false
    private var estimate = -65f
    private var errorCov = 1f

    fun update(measurement: Float): Float {
        if (!initialized) {
            estimate = measurement
            initialized = true
            return estimate
        }
        val predCov = errorCov + processNoiseQ
        val gain = predCov / (predCov + measurementNoiseR)
        estimate += gain * (measurement - estimate)
        errorCov = (1f - gain) * predCov
        return estimate
    }

    val value: Float get() = estimate
}

data class AnchorObservation(
    val anchorId: String,
    val anchorLabel: String,
    val x: Float,
    val y: Float,
    val rssi: Float,
    val distanceM: Float,
    val timestampMs: Long
)

data class Point2D(val x: Float, val y: Float)

sealed class LocalizationQuality(val label: String) {
    data object Insufficient : LocalizationQuality("基站不足（需≥2台）")
    data object DualMirror : LocalizationQuality("双机镜像候选（±侧）")
    data object DualFrontLocked : LocalizationQuality("双机前向半平面锁定")
    data object MultiLocked : LocalizationQuality("多机三角唯一锁定")
}

data class LocalizedTarget(
    val deviceAddress: String,
    val displayName: String,
    val primaryPoint: Point2D?,
    val mirrorPoint: Point2D?, // 双基站时另一侧对称解
    val rmseErrorM: Float,
    val anchorCount: Int,
    val quality: LocalizationQuality,
    val observations: List<AnchorObservation>
)

object LocalizationMath {

    /**
     * 对数距离路径损耗模型：d = 10^((TxPower - RSSI) / (10 * n))
     */
    fun rssiToDistance(rssi: Float, txPowerAt1m: Float, pathLossExponent: Float): Float {
        val n = pathLossExponent.coerceIn(1.5f, 4.5f)
        val exp = (txPowerAt1m - rssi) / (10f * n)
        return 10.0.pow(exp.toDouble()).toFloat().coerceIn(0.15f, 25f)
    }

    /**
     * 根据 1m 处实测 RSSI 反推 TxPower 校准值
     */
    fun calibrateTxPowerAt1m(measuredRssiAt1m: Float): Float = measuredRssiAt1m.coerceIn(-90f, -20f)

    /**
     * 对单个目标的多基站观测求解相对二维坐标
     */
    fun solvePosition(
        deviceAddress: String,
        displayName: String,
        observations: List<AnchorObservation>,
        frontHalfPlaneOnly: Boolean = false
    ): LocalizedTarget {
        if (observations.size < 2) {
            return LocalizedTarget(
                deviceAddress = deviceAddress,
                displayName = displayName,
                primaryPoint = null,
                mirrorPoint = null,
                rmseErrorM = 0f,
                anchorCount = observations.size,
                quality = LocalizationQuality.Insufficient,
                observations = observations
            )
        }

        if (observations.size == 2) {
            return solveTwoAnchors(deviceAddress, displayName, observations[0], observations[1], frontHalfPlaneOnly)
        }

        return solveMultiAnchorsWLS(deviceAddress, displayName, observations)
    }

    private fun solveTwoAnchors(
        address: String,
        displayName: String,
        a: AnchorObservation,
        b: AnchorObservation,
        frontHalfPlaneOnly: Boolean
    ): LocalizedTarget {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val d = hypot(dx, dy)
        if (d < 0.05f) {
            return LocalizedTarget(address, displayName, Point2D(a.x, a.y), null, 0f, 2, LocalizationQuality.Insufficient, listOf(a, b))
        }
        val r0 = a.distanceM.coerceAtLeast(0.1f)
        val r1 = b.distanceM.coerceAtLeast(0.1f)

        // 若两圆因误差不相交或内含，按比例沿基线插值并给出平滑交点
        if (d > r0 + r1 || d < abs(r0 - r1)) {
            val ratio = (r0 / (r0 + r1)).coerceIn(0.05f, 0.95f)
            val mid = Point2D(a.x + dx * ratio, a.y + dy * ratio)
            val residual = abs(d - (r0 + r1)).coerceAtMost(abs(d - abs(r0 - r1)))
            return LocalizedTarget(
                deviceAddress = address,
                displayName = displayName,
                primaryPoint = mid,
                mirrorPoint = null,
                rmseErrorM = residual / 2f,
                anchorCount = 2,
                quality = if (frontHalfPlaneOnly) LocalizationQuality.DualFrontLocked else LocalizationQuality.DualMirror,
                observations = listOf(a, b)
            )
        }

        val along = (r0 * r0 - r1 * r1 + d * d) / (2f * d)
        val hSq = max(0f, r0 * r0 - along * along)
        val h = sqrt(hSq)

        val px = a.x + along * (dx / d)
        val py = a.y + along * (dy / d)
        val perpX = -dy / d
        val perpY = dx / d

        val p1 = Point2D(px + h * perpX, py + h * perpY)
        val p2 = Point2D(px - h * perpX, py - h * perpY)

        return if (frontHalfPlaneOnly) {
            // 选取位于基线正向左手法向（默认房间内侧 y 较大）的一侧
            val chosen = if (p1.y >= p2.y) p1 else p2
            LocalizedTarget(
                deviceAddress = address,
                displayName = displayName,
                primaryPoint = chosen,
                mirrorPoint = null,
                rmseErrorM = 0f,
                anchorCount = 2,
                quality = LocalizationQuality.DualFrontLocked,
                observations = listOf(a, b)
            )
        } else {
            LocalizedTarget(
                deviceAddress = address,
                displayName = displayName,
                primaryPoint = p1,
                mirrorPoint = p2,
                rmseErrorM = 0f,
                anchorCount = 2,
                quality = LocalizationQuality.DualMirror,
                observations = listOf(a, b)
            )
        }
    }

    /**
     * 3 台及以上基站：加权高斯-牛顿 / 阻尼最小二乘（WLS Multilateration）
     * 越近的基站权重越高，抵抗远距离多径衰减
     */
    private fun solveMultiAnchorsWLS(
        address: String,
        displayName: String,
        observations: List<AnchorObservation>
    ): LocalizedTarget {
        val weights = observations.map { obs ->
            val r = max(0.35f, obs.distanceM)
            1f / (r * r)
        }
        val wSum = weights.sum().coerceAtLeast(1e-6f)
        var x = observations.indices.sumOf { (observations[it].x * weights[it]).toDouble() }.toFloat() / wSum
        var y = observations.indices.sumOf { (observations[it].y * weights[it]).toDouble() }.toFloat() / wSum

        val damping = 0.05f
        repeat(28) {
            var h00 = damping
            var h01 = 0f
            var h11 = damping
            var g0 = 0f
            var g1 = 0f

            for (i in observations.indices) {
                val obs = observations[i]
                val w = weights[i]
                val dx = x - obs.x
                val dy = y - obs.y
                val dist = hypot(dx, dy).coerceAtLeast(0.01f)
                val residual = dist - obs.distanceM
                val jx = dx / dist
                val jy = dy / dist

                h00 += w * jx * jx
                h01 += w * jx * jy
                h11 += w * jy * jy
                g0 += w * jx * residual
                g1 += w * jy * residual
            }

            val det = h00 * h11 - h01 * h01
            if (abs(det) < 1e-6f) return@repeat
            val stepX = (h11 * g0 - h01 * g1) / det
            val stepY = (-h01 * g0 + h00 * g1) / det
            x -= stepX.coerceIn(-1.5f, 1.5f)
            y -= stepY.coerceIn(-1.5f, 1.5f)
        }

        val mse = observations.map { obs ->
            val err = hypot(x - obs.x, y - obs.y) - obs.distanceM
            err * err
        }.average()

        return LocalizedTarget(
            deviceAddress = address,
            displayName = displayName,
            primaryPoint = Point2D(x, y),
            mirrorPoint = null,
            rmseErrorM = sqrt(mse).toFloat(),
            anchorCount = observations.size,
            quality = LocalizationQuality.MultiLocked,
            observations = observations
        )
    }
}
