package com.coyotehub.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.coyotehub.app.CoyoteHubApp
import com.coyotehub.app.core.GroupController
import com.coyotehub.app.core.RootHelper
import com.coyotehub.app.data.AccessoryRule
import com.coyotehub.app.data.AppSettings
import com.coyotehub.app.data.AutomationScene
import com.coyotehub.app.data.DeviceType
import com.coyotehub.app.data.TransportMode
import com.coyotehub.app.waveform.WaveformCodec
import com.coyotehub.app.waveform.WaveformPattern
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class MainViewModel(application: Application) : AndroidViewModel(application) {
    val controller: GroupController = (application as CoyoteHubApp).groupController
    private val repository = (application as CoyoteHubApp).settingsRepository

    val appData = controller.appData
    val devices = controller.devices
    val logs = controller.logs
    val benchmark = controller.benchmark
    val customWaveforms = controller.customWaveforms
    val wheelLockAlert = controller.wheelLockAlert
    val activeScanning = controller.activeScanning
    val audioFrame = controller.audioEngine.frame
    val sceneState = controller.scriptEngine.state
    val anchors = controller.localizationEngine.anchors
    val localizedTargets = controller.localizationEngine.targets
    val localIp = controller.localizationEngine.localIp

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    fun showMessage(msg: String) {
        _toastMessage.value = msg
    }

    fun clearMessage() {
        _toastMessage.value = null
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) = controller.updateSettings(transform)
    fun switchTransportMode(mode: TransportMode) = controller.switchTransportMode(mode)
    fun toggleScanning() {
        if (activeScanning.value) controller.stopDiscovery() else controller.startDiscovery()
    }

    fun exportAllConfig(): String = repository.exportJson(appData.value)

    fun importWaveformText(raw: String): Boolean {
        val res = WaveformCodec.importFromText(raw)
        return res.onSuccess {
            controller.saveCustomWaveform(it)
            showMessage("成功导入波形：${it.name}")
        }.onFailure {
            showMessage("导入失败：${it.message}")
        }.isSuccess
    }

    fun runRootDozeWhitelist() {
        viewModelScope.launch {
            val (ok, out) = RootHelper.whitelistAppFromDoze(getApplication<Application>().packageName)
            showMessage(if (ok) "Root 白名单设置成功" else "执行失败: $out")
            controller.addLog(if (ok) "INFO" else "ERROR", "ROOT", "Doze 白名单: $out")
        }
    }

    fun runRootRestartBluetooth() {
        viewModelScope.launch {
            val (ok, out) = RootHelper.restartBluetoothStack()
            showMessage(if (ok) "已触发蓝牙栈重启恢复" else "执行失败: $out")
            controller.addLog(if (ok) "WARN" else "ERROR", "ROOT", "蓝牙栈重启: $out")
        }
    }

    fun setRootHciLog(enabled: Boolean) {
        viewModelScope.launch {
            val (ok, out) = RootHelper.setHciSnoopLog(enabled)
            if (ok) updateSettings { it.copy(rootEnableHciSnoopLog = enabled) }
            showMessage(if (ok) "HCI btsnoop 日志已${if (enabled) "开启" else "关闭"}（重启蓝牙生效）" else "设置失败: $out")
        }
    }

    fun calibrateRssiAt1m(deviceAddress: String) {
        val tx = controller.localizationEngine.calibrateAt1Meter(deviceAddress)
        if (tx != null) {
            updateSettings { it.copy(rssiTxPowerAt1m = tx) }
            showMessage("已校准 1m 基准功率 TxPower = ${"%.1f".format(tx)} dBm")
        } else {
            showMessage("未找到该设备的本机 RSSI 采样")
        }
    }

    fun saveRules(rules: List<AccessoryRule>) = controller.saveRules(rules)
    fun saveScene(scene: AutomationScene) = controller.saveScene(scene)
    fun saveWaveform(pattern: WaveformPattern) = controller.saveCustomWaveform(pattern)
    fun deleteWaveform(id: String) = controller.deleteCustomWaveform(id)

    fun simulateWheel(address: String, deltaA: Int, deltaB: Int) {
        controller.simTransport.simulateHardwareWheel(address, deltaA, deltaB)
    }

    fun simulateOpossumButton(address: String, bitPos: Int) {
        controller.simTransport.simulateOpossumButton(address, bitPos)
    }

    fun updateDeviceProfile(address: String, alias: String?, groupName: String?, type: DeviceType?) {
        controller.updateDeviceProfile(address, alias = alias, groupName = groupName, type = type)
    }
}
