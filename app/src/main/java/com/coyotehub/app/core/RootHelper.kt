package com.coyotehub.app.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 可选 Root 增强工具（免 Root 环境下所有功能完全正常运行）
 * 提供：Root 检测、系统后台白名单/Doze 辅助、顽固 GATT 133 蓝牙服务重启、HCI btsnoop 日志开关
 */
object RootHelper {

    fun isRootAvailable(): Boolean {
        val paths = listOf(
            "/system/bin/su",
            "/system/xbin/su",
            "/sbin/su",
            "/system/sd/xbin/su",
            "/system/bin/failsafe/su",
            "/data/local/su",
            "/data/local/bin/su",
            "/data/local/xbin/su"
        )
        return paths.any { File(it).exists() }
    }

    suspend fun runSu(command: String): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        runCatching {
            val proc = ProcessBuilder("su", "-c", command)
                .redirectErrorStream(true)
                .start()
            val output = proc.inputStream.bufferedReader().readText().trim()
            val code = proc.waitFor()
            (code == 0) to output
        }.getOrElse { false to (it.message ?: "执行失败") }
    }

    suspend fun whitelistAppFromDoze(packageName: String): Pair<Boolean, String> =
        runSu("dumpsys deviceidle whitelist +$packageName && cmd appops set $packageName RUN_IN_BACKGROUND allow && cmd appops set $packageName RUN_ANY_IN_BACKGROUND allow")

    suspend fun restartBluetoothStack(): Pair<Boolean, String> =
        runSu("svc bluetooth disable && sleep 2 && svc bluetooth enable")

    suspend fun setHciSnoopLog(enabled: Boolean): Pair<Boolean, String> =
        runSu(
            if (enabled) "setprop persist.bluetooth.btsnooplogmode full"
            else "setprop persist.bluetooth.btsnooplogmode disabled"
        )
}
