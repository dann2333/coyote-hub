package com.coyotehub.app.core

import android.content.Context
import android.os.SystemClock
import com.coyotehub.app.audio.AudioReactiveEngine
import com.coyotehub.app.data.AccessoryRule
import com.coyotehub.app.data.AppSettings
import com.coyotehub.app.data.AutoDiscoveryAction
import com.coyotehub.app.data.AutomationScene
import com.coyotehub.app.data.BenchmarkSnapshot
import com.coyotehub.app.data.ChannelWaveformConfig
import com.coyotehub.app.data.ConnectActionPolicy
import com.coyotehub.app.data.ConnectionState
import com.coyotehub.app.data.DeviceType
import com.coyotehub.app.data.GroupStrengthMode
import com.coyotehub.app.data.HardwareWheelPolicy
import com.coyotehub.app.data.LogEntry
import com.coyotehub.app.data.ManagedDevice
import com.coyotehub.app.data.PersistedAppData
import com.coyotehub.app.data.ReconnectPolicy
import com.coyotehub.app.data.RuleActionType
import com.coyotehub.app.data.SavedDeviceProfile
import com.coyotehub.app.data.SceneStep
import com.coyotehub.app.data.SettingsRepository
import com.coyotehub.app.data.TransportKind
import com.coyotehub.app.data.TransportMode
import com.coyotehub.app.localization.AnchorLocalizationEngine
import com.coyotehub.app.localization.KalmanRssiFilter
import com.coyotehub.app.protocol.CivetProtocol
import com.coyotehub.app.protocol.CoyoteV2Protocol
import com.coyotehub.app.protocol.CoyoteV3Protocol
import com.coyotehub.app.protocol.DglabUuids
import com.coyotehub.app.protocol.OpossumProtocol
import com.coyotehub.app.protocol.PawprintProtocol
import com.coyotehub.app.transport.AndroidBleTransport
import com.coyotehub.app.transport.DeviceTransport
import com.coyotehub.app.transport.LanGatewayTransport
import com.coyotehub.app.transport.SimulatedTransport
import com.coyotehub.app.transport.TransportEvent
import com.coyotehub.app.transport.UsbSerialGatewayTransport
import com.coyotehub.app.waveform.BuiltInWaveforms
import com.coyotehub.app.waveform.ScriptEngine
import com.coyotehub.app.waveform.WaveformCodec
import com.coyotehub.app.waveform.WaveformPattern
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * CoyoteHub 群控中枢：统一管理所有传输后端、100ms 相位同步时钟、安全策略、规则联动、定位与压测
 */
class GroupController(
    private val context: Context,
    private val repository: SettingsRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _appData = MutableStateFlow(PersistedAppData())
    val appData: StateFlow<PersistedAppData> = _appData.asStateFlow()

    private val _devices = MutableStateFlow<List<ManagedDevice>>(emptyList())
    val devices: StateFlow<List<ManagedDevice>> = _devices.asStateFlow()

    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val logs: StateFlow<List<LogEntry>> = _logs.asStateFlow()

    private val _benchmark = MutableStateFlow(BenchmarkSnapshot())
    val benchmark: StateFlow<BenchmarkSnapshot> = _benchmark.asStateFlow()

    private val _customWaveforms = MutableStateFlow<List<WaveformPattern>>(emptyList())
    val customWaveforms: StateFlow<List<WaveformPattern>> = _customWaveforms.asStateFlow()

    private val _wheelLockAlert = MutableStateFlow<String?>(null)
    val wheelLockAlert: StateFlow<String?> = _wheelLockAlert.asStateFlow()

    private val _activeScanning = MutableStateFlow(false)
    val activeScanning: StateFlow<Boolean> = _activeScanning.asStateFlow()

    private val deviceMap = ConcurrentHashMap<String, ManagedDevice>()
    private val rssiFilters = ConcurrentHashMap<String, KalmanRssiFilter>()
    private val v3Sequencers = ConcurrentHashMap<String, CoyoteV3Protocol.StrengthSequencer>()
    private val fadeStartAt = ConcurrentHashMap<String, Long>()
    private val identifyUntil = ConcurrentHashMap<String, Long>()
    private val manualDisconnects = ConcurrentHashMap.newKeySet<String>()
    private val lastSavedOutput = ConcurrentHashMap<String, Pair<Boolean, Boolean>>()
    private val opossumDisplayDebounce = ConcurrentHashMap<String, Job>()
    private val opossumSeq = ConcurrentHashMap<String, Int>()
    private val logBuffer = ArrayDeque<LogEntry>()

    // 后端传输层
    val bleTransport = AndroidBleTransport(context, scope, ::handleTransportEvent)
    val simTransport = SimulatedTransport(scope, ::handleTransportEvent)
    val usbTransport = UsbSerialGatewayTransport(context, scope, ::handleTransportEvent)
    val lanTransport = LanGatewayTransport(
        onEvent = ::handleTransportEvent,
        onConnectionStatus = { connected ->
            _benchmark.value = _benchmark.value.copy(lanGatewayConnected = connected)
        }
    )

    val audioEngine = AudioReactiveEngine(scope)
    val localizationEngine = AnchorLocalizationEngine(scope, ::addLog)
    val scriptEngine = ScriptEngine(scope, ::applySceneStep)
    private val ruleEngine = AccessoryRuleEngine(::executeRule)

    private var tickJob: Job? = null
    private var rssiPollJob: Job? = null
    private var tickCounter = 0L
    private var lastTickRealtimeMs = 0L
    private var maxConnectedObserved = 0
    private var gatt133Count = 0
    private var scanThrottleHits = 0
    private var recentJitters = ArrayDeque<Float>()
    private var rootAvailable = false
    private var initialized = false

    val settings: AppSettings get() = _appData.value.settings

    fun initialize() {
        if (initialized) return
        initialized = true
        rootAvailable = RootHelper.isRootAvailable()
        localizationEngine.bindDeviceProvider { _devices.value }

        scope.launch {
            val loaded = repository.load()
            _appData.value = loaded
            _customWaveforms.value = WaveformCodec.importCustomList(loaded.customWaveformsJson)
            ruleEngine.updateRules(loaded.rules)
            bleTransport.setHighConnectionPriority(loaded.settings.requestHighConnectionPriority)
            localizationEngine.updateSettings(loaded.settings)
            updateBenchmarkMeta()

            if (loaded.settings.lanGatewayEnabled && loaded.settings.lanGatewayUrl.isNotBlank()) {
                lanTransport.connectGateway(loaded.settings.lanGatewayUrl)
            }
            if (loaded.settings.usbGatewayEnabled) {
                usbTransport.attachIfPermitted(loaded.settings.usbBaudRate)
            }
            if (loaded.settings.backgroundKeepAliveEnabled) {
                BleForegroundService.startOrUpdate(context, 0)
            }
            addLog("INFO", "SYS", "CoyoteHub 初始化完成 | Root=${if (rootAvailable) "已检测到" else "未检测到"} | 模式=${loaded.settings.transportMode.title}")
            startMasterTickLoop()
            startRssiPollLoop()
            if (loaded.settings.autoDiscoveryEnabled) {
                startDiscovery()
            }
        }
    }

    private fun activeTransports(): List<DeviceTransport> = when (settings.transportMode) {
        TransportMode.SIMULATOR -> listOf(simTransport)
        TransportMode.ANDROID_BLE_ONLY -> listOf(bleTransport)
        TransportMode.HYBRID_ALL -> buildList {
            add(bleTransport)
            if (settings.usbGatewayEnabled) add(usbTransport)
            if (settings.lanGatewayEnabled) add(lanTransport)
        }
    }

    private fun transportFor(kind: TransportKind): DeviceTransport = when (kind) {
        TransportKind.ANDROID_BLE -> bleTransport
        TransportKind.USB_OTG -> usbTransport
        TransportKind.LAN_GATEWAY -> lanTransport
        TransportKind.SIMULATOR -> simTransport
    }

    fun startDiscovery() {
        _activeScanning.value = true
        activeTransports().forEach { t ->
            t.startScanning(
                probeUnnamed = settings.probeUnnamedCandidates,
                dutyWindowSec = settings.scanDutyWindowSec,
                pauseIntervalSec = settings.scanPauseIntervalSec
            )
        }
        addLog("INFO", "SCAN", "已启动自动发现（动作=${settings.autoDiscoveryAction.title}）")
    }

    fun stopDiscovery() {
        _activeScanning.value = false
        listOf(bleTransport, simTransport, usbTransport, lanTransport).forEach { it.stopScanning() }
        addLog("INFO", "SCAN", "已停止扫描")
    }

    fun switchTransportMode(mode: TransportMode) {
        stopDiscovery()
        listOf(bleTransport, simTransport, usbTransport, lanTransport).forEach { it.closeAll() }
        deviceMap.clear()
        publishDevices()
        updateSettings { it.copy(transportMode = mode) }
        addLog("INFO", "SYS", "已切换后端模式: ${mode.title}")
        if (settings.autoDiscoveryEnabled) {
            scope.launch {
                delay(200L)
                startDiscovery()
            }
        }
    }

    fun connectDevice(address: String) {
        val dev = deviceMap[address] ?: return
        manualDisconnects.remove(address)
        transportFor(dev.transport).connect(address, dev.type)
    }

    fun disconnectDevice(address: String) {
        val dev = deviceMap[address] ?: return
        manualDisconnects.add(address)
        transportFor(dev.transport).disconnect(address)
    }

    fun connectAllDiscovered() {
        deviceMap.values
            .filter { it.connectionState == ConnectionState.DISCOVERED || it.connectionState == ConnectionState.DISCONNECTED }
            .forEach { connectDevice(it.address) }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val nextSettings = transform(_appData.value.settings)
        val next = _appData.value.copy(settings = nextSettings)
        _appData.value = next
        bleTransport.setHighConnectionPriority(nextSettings.requestHighConnectionPriority)
        localizationEngine.updateSettings(nextSettings)
        if (nextSettings.backgroundKeepAliveEnabled) {
            BleForegroundService.startOrUpdate(context, connectedCount())
        } else {
            BleForegroundService.stop(context)
        }
        scope.launch { repository.save(next) }
    }

    fun updateDeviceProfile(address: String, alias: String? = null, groupName: String? = null, colorTag: Long? = null, type: DeviceType? = null) {
        val dev = deviceMap[address] ?: return
        val updated = dev.copy(
            alias = alias ?: dev.alias,
            groupName = groupName ?: dev.groupName,
            colorTag = colorTag ?: dev.colorTag,
            type = type ?: dev.type
        )
        deviceMap[address] = updated
        publishDevices()

        val profile = SavedDeviceProfile(
            address = address,
            alias = updated.alias,
            type = updated.type,
            groupName = updated.groupName,
            colorTag = updated.colorTag,
            softLimitA = updated.softLimitA,
            softLimitB = updated.softLimitB,
            freqBalanceA = updated.freqBalanceA,
            freqBalanceB = updated.freqBalanceB,
            pulseBalanceA = updated.pulseBalanceA,
            pulseBalanceB = updated.pulseBalanceB
        )
        scope.launch {
            repository.update { data ->
                val newGroups = if (updated.groupName !in data.groups) data.groups + updated.groupName else data.groups
                val updatedData = data.copy(
                    profiles = data.profiles + (address to profile),
                    groups = newGroups
                )
                _appData.value = updatedData
                updatedData
            }
        }
    }

    fun addGroup(name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        scope.launch {
            repository.update { data ->
                if (clean in data.groups) data else data.copy(groups = data.groups + clean).also { _appData.value = it }
            }
        }
    }

    fun toggleSelect(address: String) {
        deviceMap[address]?.let {
            deviceMap[address] = it.copy(selected = !it.selected)
            publishDevices()
        }
    }

    fun selectAll(onlyOnline: Boolean = false) {
        deviceMap.keys.forEach { k ->
            val d = deviceMap[k] ?: return@forEach
            val pick = !onlyOnline || d.connectionState == ConnectionState.CONNECTED
            deviceMap[k] = d.copy(selected = pick)
        }
        publishDevices()
    }

    fun invertSelection() {
        deviceMap.keys.forEach { k ->
            val d = deviceMap[k] ?: return@forEach
            deviceMap[k] = d.copy(selected = !d.selected)
        }
        publishDevices()
    }

    fun selectByGroup(groupName: String) {
        deviceMap.keys.forEach { k ->
            val d = deviceMap[k] ?: return@forEach
            deviceMap[k] = d.copy(selected = d.groupName == groupName)
        }
        publishDevices()
    }

    fun clearSelection() {
        deviceMap.keys.forEach { k ->
            deviceMap[k]?.let { deviceMap[k] = it.copy(selected = false) }
        }
        publishDevices()
    }

    fun dismissWheelLockAlert() {
        _wheelLockAlert.value = null
    }

    // ==================== 强度与软上限控制 ====================

    fun applySingleStrengthDelta(address: String, channel: String, delta: Int) {
        val d = deviceMap[address] ?: return
        if (d.connectionState != ConnectionState.CONNECTED) return
        val newTargetA = if (channel == "A" || channel == "AB") (d.targetStrengthA + delta).coerceIn(0, d.softLimitA) else d.targetStrengthA
        val newTargetB = if (channel == "B" || channel == "AB") (d.targetStrengthB + delta).coerceIn(0, d.softLimitB) else d.targetStrengthB
        deviceMap[address] = d.copy(
            targetStrengthA = newTargetA,
            targetStrengthB = newTargetB,
            pausedByWheelLock = false,
            zeroCommandSent = false
        )
        sendStrengthDeltaOrAbsolute(d, channel, delta, absolute = false)
        publishDevices()
    }

    fun applySingleStrengthAbsolute(address: String, channel: String, value: Int) {
        val d = deviceMap[address] ?: return
        if (d.connectionState != ConnectionState.CONNECTED) return
        val vA = if (channel == "A" || channel == "AB") value.coerceIn(0, d.softLimitA) else d.targetStrengthA
        val vB = if (channel == "B" || channel == "AB") value.coerceIn(0, d.softLimitB) else d.targetStrengthB
        deviceMap[address] = d.copy(
            targetStrengthA = vA,
            targetStrengthB = vB,
            pausedByWheelLock = false,
            zeroCommandSent = false
        )
        sendStrengthDeltaOrAbsolute(d, channel, value, absolute = true)
        publishDevices()
    }

    fun applyGroupStrengthDelta(channel: String, delta: Int) {
        if (settings.groupStrengthMode == GroupStrengthMode.INDEPENDENT_ONLY) {
            addLog("WARN", "GRP", "当前为「仅独立控制」模式，群控强度联动已禁用")
            return
        }
        selectedOnlineDevices().forEach { d ->
            applySingleStrengthDelta(d.address, channel, delta)
        }
    }

    fun applyGroupStrengthAbsoluteOrPercent(channel: String, valueOrPercent: Int) {
        when (settings.groupStrengthMode) {
            GroupStrengthMode.INDEPENDENT_ONLY -> {
                addLog("WARN", "GRP", "当前为「仅独立控制」模式，已忽略群控滑块")
            }
            GroupStrengthMode.PERCENT_OF_LIMIT -> {
                val pct = valueOrPercent.coerceIn(0, 100) / 100f
                selectedOnlineDevices().forEach { d ->
                    val a = (d.softLimitA * pct).roundToInt()
                    val b = (d.softLimitB * pct).roundToInt()
                    if (channel == "A" || channel == "AB") applySingleStrengthAbsolute(d.address, "A", a)
                    if (channel == "B" || channel == "AB") applySingleStrengthAbsolute(d.address, "B", b)
                }
            }
            GroupStrengthMode.ABSOLUTE_UNIFIED -> {
                selectedOnlineDevices().forEach { d ->
                    applySingleStrengthAbsolute(d.address, channel, valueOrPercent)
                }
            }
            GroupStrengthMode.RELATIVE_CLAMPED -> {
                // 滑块在相对模式下也按目标值各自软上限截断发送
                selectedOnlineDevices().forEach { d ->
                    applySingleStrengthAbsolute(d.address, channel, valueOrPercent)
                }
            }
        }
    }

    private fun sendStrengthDeltaOrAbsolute(d: ManagedDevice, channel: String, value: Int, absolute: Boolean) {
        when (d.type) {
            DeviceType.COYOTE_V3 -> {
                val seq = v3Sequencers.getOrPut(d.address) { CoyoteV3Protocol.StrengthSequencer() }
                if (channel == "A" || channel == "AB") {
                    if (absolute) seq.absoluteTargetA = value.coerceIn(0, d.softLimitA)
                    else {
                        val clamped = (d.strengthA + value).coerceIn(0, d.softLimitA) - d.strengthA
                        seq.accumulatedDeltaA += clamped
                    }
                }
                if (channel == "B" || channel == "AB") {
                    if (absolute) seq.absoluteTargetB = value.coerceIn(0, d.softLimitB)
                    else {
                        val clamped = (d.strengthB + value).coerceIn(0, d.softLimitB) - d.strengthB
                        seq.accumulatedDeltaB += clamped
                    }
                }
            }
            DeviceType.COYOTE_V2 -> {
                val nextA = when {
                    channel != "A" && channel != "AB" -> d.strengthA
                    absolute -> value.coerceIn(0, d.softLimitA)
                    else -> (d.strengthA + value).coerceIn(0, d.softLimitA)
                }
                val nextB = when {
                    channel != "B" && channel != "AB" -> d.strengthB
                    absolute -> value.coerceIn(0, d.softLimitB)
                    else -> (d.strengthB + value).coerceIn(0, d.softLimitB)
                }
                val pkt = CoyoteV2Protocol.buildStrengthPacket(nextA, nextB)
                transportFor(d.transport).write(
                    d.address,
                    DglabUuids.V2_SERVICE_PWM_180B,
                    DglabUuids.V2_CHAR_PWM_AB2_1504,
                    pkt,
                    withoutResponse = false
                )
                deviceMap[d.address]?.let {
                    deviceMap[d.address] = it.copy(strengthA = nextA, strengthB = nextB)
                }
            }
            DeviceType.OPOSSUM -> {
                val stepVal = if (absolute) ((value / 10) * 10).coerceIn(0, 200) else ((abs(value) / 10).coerceAtLeast(1) * 10)
                val op = when {
                    absolute -> OpossumProtocol.StrengthOp.SET_ABSOLUTE
                    value >= 0 -> OpossumProtocol.StrengthOp.INCREASE
                    else -> OpossumProtocol.StrengthOp.DECREASE
                }
                val pkt = if (d.opossum.firmwareVersion <= 3) {
                    val curA = d.opossum.strengthA
                    val curB = d.opossum.strengthB
                    val nA = if (channel == "A" || channel == "AB") {
                        if (absolute) stepVal else (curA + if (value >= 0) stepVal else -stepVal).coerceIn(0, 200)
                    } else null
                    val nB = if (channel == "B" || channel == "AB") {
                        if (absolute) stepVal else (curB + if (value >= 0) stepVal else -stepVal).coerceIn(0, 200)
                    } else null
                    OpossumProtocol.buildStrengthB3Legacy(nA, nB)
                } else {
                    val s = (opossumSeq[d.address] ?: 0) + 1
                    opossumSeq[d.address] = s and 0xFF
                    OpossumProtocol.buildStrengthB3V4(
                        seq = s and 0xFF,
                        opA = if (channel == "A" || channel == "AB") op else OpossumProtocol.StrengthOp.UNCHANGED,
                        valueA = if (channel == "A" || channel == "AB") stepVal else 0,
                        opB = if (channel == "B" || channel == "AB") op else OpossumProtocol.StrengthOp.UNCHANGED,
                        valueB = if (channel == "B" || channel == "AB") stepVal else 0
                    )
                }
                transportFor(d.transport).write(d.address, DglabUuids.SERVICE_CTRL_180C, DglabUuids.CHAR_WRITE_150A, pkt, false)
            }
            else -> Unit
        }
    }

    fun applySoftLimitsAndBalance(
        address: String,
        limitA: Int,
        limitB: Int,
        freqBalA: Int,
        freqBalB: Int,
        pulseBalA: Int,
        pulseBalB: Int
    ) {
        val d = deviceMap[address] ?: return
        val updated = d.copy(
            softLimitA = limitA.coerceIn(0, 200),
            softLimitB = limitB.coerceIn(0, 200),
            freqBalanceA = freqBalA.coerceIn(0, 255),
            freqBalanceB = freqBalB.coerceIn(0, 255),
            pulseBalanceA = pulseBalA.coerceIn(0, 255),
            pulseBalanceB = pulseBalB.coerceIn(0, 255)
        )
        deviceMap[address] = updated
        publishDevices()

        if (d.type == DeviceType.COYOTE_V3 && d.connectionState == ConnectionState.CONNECTED) {
            val bf = CoyoteV3Protocol.buildBF(
                updated.softLimitA, updated.softLimitB,
                updated.freqBalanceA, updated.freqBalanceB,
                updated.pulseBalanceA, updated.pulseBalanceB
            )
            transportFor(d.transport).write(
                d.address,
                DglabUuids.SERVICE_CTRL_180C,
                DglabUuids.CHAR_WRITE_150A,
                bf,
                withoutResponse = false
            )
            addLog("INFO", "BF", "${d.displayTitle} 已下发软上限 A=${updated.softLimitA}/B=${updated.softLimitB} 平衡=${updated.freqBalanceA}/${updated.pulseBalanceA}")
        }
        updateDeviceProfile(address)
    }

    // ==================== 波形 / 播放 / 识别 / 急停 ====================

    fun setGroupPlaying(playing: Boolean, channel: String = "AB") {
        val now = SystemClock.elapsedRealtime()
        selectedOnlineDevices().forEach { d ->
            if (playing && d.pausedByWheelLock) return@forEach
            val nextWaveA = if (channel == "A" || channel == "AB") d.waveA.copy(playing = playing) else d.waveA
            val nextWaveB = if (channel == "B" || channel == "AB") d.waveB.copy(playing = playing) else d.waveB
            deviceMap[d.address] = d.copy(
                waveA = nextWaveA,
                waveB = nextWaveB,
                opossum = if (d.type == DeviceType.OPOSSUM) d.opossum.copy(
                    playingA = nextWaveA.playing,
                    playingB = nextWaveB.playing
                ) else d.opossum
            )
            if (playing) fadeStartAt[d.address] = now
        }
        publishDevices()
    }

    fun setDevicePlaying(address: String, channel: String, playing: Boolean) {
        val d = deviceMap[address] ?: return
        val nextWaveA = if (channel == "A" || channel == "AB") d.waveA.copy(playing = playing) else d.waveA
        val nextWaveB = if (channel == "B" || channel == "AB") d.waveB.copy(playing = playing) else d.waveB
        deviceMap[address] = d.copy(
            waveA = nextWaveA,
            waveB = nextWaveB,
            pausedByWheelLock = if (playing) false else d.pausedByWheelLock,
            opossum = if (d.type == DeviceType.OPOSSUM) d.opossum.copy(
                playingA = nextWaveA.playing,
                playingB = nextWaveB.playing
            ) else d.opossum
        )
        if (playing) fadeStartAt[address] = SystemClock.elapsedRealtime()
        publishDevices()
    }

    fun setGroupWaveform(patternId: String, channel: String = "AB") {
        selectedOnlineDevices().forEach { d ->
            deviceMap[d.address] = d.copy(
                waveA = if (channel == "A" || channel == "AB") d.waveA.copy(patternId = patternId) else d.waveA,
                waveB = if (channel == "B" || channel == "AB") d.waveB.copy(patternId = patternId) else d.waveB
            )
        }
        publishDevices()
    }

    fun updateGroupWaveformTuning(channel: String, freqMultiplier: Float, widthScale: Float) {
        selectedOnlineDevices().forEach { d ->
            deviceMap[d.address] = d.copy(
                waveA = if (channel == "A" || channel == "AB") d.waveA.copy(freqMultiplier = freqMultiplier, widthScale = widthScale) else d.waveA,
                waveB = if (channel == "B" || channel == "AB") d.waveB.copy(freqMultiplier = freqMultiplier, widthScale = widthScale) else d.waveB
            )
        }
        publishDevices()
    }

    /** 发送短促低强度识别脉冲，方便现场分辨哪台设备对应哪张卡片 */
    fun identifyDevice(address: String) {
        val d = deviceMap[address] ?: return
        if (d.connectionState != ConnectionState.CONNECTED) return
        val until = SystemClock.elapsedRealtime() + settings.identifyDurationMs.coerceIn(300, 2000)
        identifyUntil[address] = until
        addLog("INFO", "ID", "向 ${d.displayTitle} 发送单台识别脉冲（${settings.identifyDurationMs}ms）")
        if (d.type == DeviceType.PAWPRINT_V1 || d.type == DeviceType.PAWPRINT_V2) {
            val blink = PawprintProtocol.buildShoulderLightBlink(1, 5, PawprintProtocol.BlinkSpeed.FAST)
            transportFor(d.transport).write(d.address, DglabUuids.SERVICE_CTRL_180C, DglabUuids.CHAR_WRITE_150A, blink, false)
            scope.launch {
                delay(1500L)
                val stop = PawprintProtocol.buildShoulderLightBlink(1, 1, PawprintProtocol.BlinkSpeed.STOP)
                transportFor(d.transport).write(d.address, DglabUuids.SERVICE_CTRL_180C, DglabUuids.CHAR_WRITE_150A, stop, false)
            }
        }
    }

    /**
     * 最高优先级：全局一键急停 / 全部归零（清空队列并明确标记已下发与待回报确认）
     */
    fun emergencyStopAll(reason: String = "用户点击全局急停") {
        scriptEngine.stop()
        audioEngine.stop()
        identifyUntil.clear()
        fadeStartAt.clear()

        deviceMap.values.forEach { d ->
            if (d.connectionState != ConnectionState.CONNECTED) return@forEach
            when (d.type) {
                DeviceType.COYOTE_V3 -> {
                    val seq = v3Sequencers.getOrPut(d.address) { CoyoteV3Protocol.StrengthSequencer() }
                    val (orderNo, pA, pB) = seq.forceZero()
                    val pkt = CoyoteV3Protocol.buildB0(
                        orderNo, pA.first, pB.first, 0, 0,
                        CoyoteV3Protocol.ChannelPulse.silenced(),
                        CoyoteV3Protocol.ChannelPulse.silenced()
                    )
                    transportFor(d.transport).write(d.address, DglabUuids.SERVICE_CTRL_180C, DglabUuids.CHAR_WRITE_150A, pkt, false)
                    deviceMap[d.address] = d.copy(
                        targetStrengthA = 0, targetStrengthB = 0,
                        zeroCommandSent = true, pendingZeroConfirm = true,
                        waveA = d.waveA.copy(playing = false),
                        waveB = d.waveB.copy(playing = false),
                        recentPulseA = listOf(0, 0, 0, 0),
                        recentPulseB = listOf(0, 0, 0, 0)
                    )
                }
                DeviceType.COYOTE_V2 -> {
                    val t = transportFor(d.transport)
                    t.write(d.address, DglabUuids.V2_SERVICE_PWM_180B, DglabUuids.V2_CHAR_PWM_AB2_1504, CoyoteV2Protocol.buildStrengthPacket(0, 0), false)
                    t.write(d.address, DglabUuids.V2_SERVICE_PWM_180B, DglabUuids.V2_CHAR_PWM_A34_1506, CoyoteV2Protocol.buildWavePacket(CoyoteV2Protocol.WaveXYZ(0, 0, 0)), true)
                    t.write(d.address, DglabUuids.V2_SERVICE_PWM_180B, DglabUuids.V2_CHAR_PWM_B34_1505, CoyoteV2Protocol.buildWavePacket(CoyoteV2Protocol.WaveXYZ(0, 0, 0)), true)
                    deviceMap[d.address] = d.copy(
                        strengthA = 0, strengthB = 0, targetStrengthA = 0, targetStrengthB = 0,
                        zeroCommandSent = true, pendingZeroConfirm = false,
                        waveA = d.waveA.copy(playing = false),
                        waveB = d.waveB.copy(playing = false),
                        recentPulseA = listOf(0, 0, 0, 0),
                        recentPulseB = listOf(0, 0, 0, 0)
                    )
                }
                DeviceType.OPOSSUM -> {
                    val pkt = if (d.opossum.firmwareVersion <= 3) OpossumProtocol.buildStrengthB3Legacy(0, 0)
                    else OpossumProtocol.buildStrengthB3V4(0, OpossumProtocol.StrengthOp.SET_ABSOLUTE, 0, OpossumProtocol.StrengthOp.SET_ABSOLUTE, 0)
                    val vib0 = OpossumProtocol.buildVibrationB0(IntArray(4), IntArray(4))
                    val t = transportFor(d.transport)
                    t.write(d.address, DglabUuids.SERVICE_CTRL_180C, DglabUuids.CHAR_WRITE_150A, vib0, true)
                    t.write(d.address, DglabUuids.SERVICE_CTRL_180C, DglabUuids.CHAR_WRITE_150A, pkt, false)
                    deviceMap[d.address] = d.copy(
                        opossum = d.opossum.copy(playingA = false, playingB = false, strengthA = 0, strengthB = 0)
                    )
                }
                else -> Unit
            }
        }
        publishDevices()
        addLog("WARN", "STOP", "已触发全局急停：$reason")
    }

    // ==================== 配件专用指令 ====================

    fun writeRawAccessoryCommand(address: String, bytes: ByteArray, note: String) {
        val d = deviceMap[address] ?: return
        transportFor(d.transport).write(d.address, DglabUuids.SERVICE_CTRL_180C, DglabUuids.CHAR_WRITE_150A, bytes, false)
        addLog("INFO", d.type.shortLabel, "${d.displayTitle}: $note")
    }

    fun toggleCivetStream(address: String, enabled: Boolean) {
        val d = deviceMap[address] ?: return
        writeRawAccessoryCommand(address, CivetProtocol.buildSetReporting(enabled, d.civet.indicatorColor), if (enabled) "开启气压上报" else "停止气压上报")
        deviceMap[address] = d.copy(civet = d.civet.copy(streaming = enabled))
        publishDevices()
    }

    fun resetCivetPressure(address: String) {
        writeRawAccessoryCommand(address, CivetProtocol.buildResetPressure(), "气压归零重置")
    }

    fun rotateCivetScreen(address: String) {
        val d = deviceMap[address] ?: return
        val next = if (d.civet.screenRotate == 1) 3 else 1
        writeRawAccessoryCommand(address, CivetProtocol.buildRotateScreen(next), "屏幕翻转 -> $next")
        deviceMap[address] = d.copy(civet = d.civet.copy(screenRotate = next))
        publishDevices()
    }

    // ==================== 自定义波形 / 规则 / 剧本 ====================

    fun saveCustomWaveform(pattern: WaveformPattern) {
        val next = _customWaveforms.value.filterNot { it.id == pattern.id } + pattern.copy(builtIn = false)
        _customWaveforms.value = next
        val serialized = WaveformCodec.exportListJson(next)
        scope.launch {
            repository.update { data ->
                data.copy(customWaveformsJson = serialized).also { _appData.value = it }
            }
        }
        addLog("INFO", "WAVE", "已保存自定义波形: ${pattern.name}")
    }

    fun deleteCustomWaveform(id: String) {
        val next = _customWaveforms.value.filterNot { it.id == id }
        _customWaveforms.value = next
        val serialized = WaveformCodec.exportListJson(next)
        scope.launch {
            repository.update { data -> data.copy(customWaveformsJson = serialized).also { _appData.value = it } }
        }
    }

    fun saveRules(rules: List<AccessoryRule>) {
        ruleEngine.updateRules(rules)
        scope.launch {
            repository.update { data -> data.copy(rules = rules).also { _appData.value = it } }
        }
    }

    fun saveScene(scene: AutomationScene) {
        scope.launch {
            repository.update { data ->
                val list = data.scenes.filterNot { it.id == scene.id } + scene
                data.copy(scenes = list).also { _appData.value = it }
            }
        }
    }

    private fun applySceneStep(step: SceneStep) {
        setGroupWaveform(step.waveformId)
        updateGroupWaveformTuning("AB", step.freqMultiplier, step.widthScale)
        if (step.deltaStrengthA != 0) applyGroupStrengthDelta("A", step.deltaStrengthA)
        if (step.deltaStrengthB != 0) applyGroupStrengthDelta("B", step.deltaStrengthB)
        setGroupPlaying(true, "AB")
    }

    private fun executeRule(rule: AccessoryRule, sourceAddress: String, param: Int) {
        val targets = when (rule.targetScope) {
            "ALL" -> deviceMap.values.filter { it.connectionState == ConnectionState.CONNECTED }
            "SELECTED" -> selectedOnlineDevices()
            else -> deviceMap.values.filter {
                it.connectionState == ConnectionState.CONNECTED &&
                    (it.groupName == rule.targetScope || it.address == rule.targetScope)
            }
        }
        addLog("INFO", "RULE", "触发规则「${rule.name}」来源=${sourceAddress.takeLast(5)} 参数=$param 目标=${targets.size}台")

        when (rule.actionType) {
            RuleActionType.ADD_STRENGTH -> targets.forEach { applySingleStrengthDelta(it.address, rule.targetChannel, rule.actionValue) }
            RuleActionType.SUB_STRENGTH -> targets.forEach { applySingleStrengthDelta(it.address, rule.targetChannel, -rule.actionValue) }
            RuleActionType.SET_STRENGTH_TEMP -> {
                val backup = targets.associate { it.address to (it.targetStrengthA to it.targetStrengthB) }
                targets.forEach { applySingleStrengthAbsolute(it.address, rule.targetChannel, rule.actionValue) }
                scope.launch {
                    delay(rule.durationSec.coerceAtLeast(1) * 1000L)
                    backup.forEach { (addr, pair) ->
                        applySingleStrengthAbsolute(addr, "A", pair.first)
                        applySingleStrengthAbsolute(addr, "B", pair.second)
                    }
                }
            }
            RuleActionType.SWITCH_WAVEFORM -> {
                targets.forEach { d ->
                    deviceMap[d.address] = d.copy(
                        waveA = d.waveA.copy(patternId = rule.waveformId, playing = true),
                        waveB = d.waveB.copy(patternId = rule.waveformId, playing = true)
                    )
                }
                publishDevices()
            }
            RuleActionType.START_OUTPUT -> targets.forEach { setDevicePlaying(it.address, rule.targetChannel, true) }
            RuleActionType.PAUSE_OUTPUT -> targets.forEach { setDevicePlaying(it.address, rule.targetChannel, false) }
            RuleActionType.EMERGENCY_ZERO -> emergencyStopAll("规则触发：${rule.name}")
            RuleActionType.OPOSSUM_VIBRATE -> targets.filter { it.type == DeviceType.OPOSSUM }.forEach {
                applySingleStrengthAbsolute(it.address, rule.targetChannel, rule.actionValue)
                setDevicePlaying(it.address, rule.targetChannel, true)
            }
        }
    }

    // ==================== 100ms 统一主时钟与轮询 ====================

    private fun startMasterTickLoop() {
        if (tickJob?.isActive == true) return
        lastTickRealtimeMs = SystemClock.elapsedRealtime()
        tickJob = scope.launch(Dispatchers.Default) {
            while (isActive) {
                val start = SystemClock.elapsedRealtime()
                val delta = start - lastTickRealtimeMs
                lastTickRealtimeMs = start
                if (tickCounter > 0) {
                    val jitter = abs(delta - 100f)
                    synchronized(recentJitters) {
                        if (recentJitters.size >= 40) recentJitters.removeFirst()
                        recentJitters.addLast(jitter)
                    }
                }
                runOneTick(start)
                tickCounter++
                if (tickCounter % 10 == 0L) updateBenchmarkMeta()

                val elapsed = SystemClock.elapsedRealtime() - start
                delay((100L - elapsed).coerceAtLeast(15L))
            }
        }
    }

    private fun runOneTick(nowMs: Long) {
        val customList = _customWaveforms.value
        val audioFrame = audioEngine.frame.value
        val phaseTick = if (settings.phaseSyncEnabled) tickCounter else tickCounter

        deviceMap.values.forEach { d ->
            if (d.connectionState != ConnectionState.CONNECTED) return@forEach
            val localTick = if (settings.phaseSyncEnabled) phaseTick else (phaseTick + d.address.hashCode().and(0x0F))

            when (d.type) {
                DeviceType.COYOTE_V3 -> tickCoyoteV3(d, localTick, nowMs, customList, audioFrame)
                DeviceType.COYOTE_V2 -> tickCoyoteV2(d, localTick, nowMs, customList, audioFrame)
                DeviceType.OPOSSUM -> tickOpossum(d, localTick, customList, audioFrame)
                else -> Unit
            }
        }
        if (tickCounter % 2L == 0L) {
            publishDevices()
        }
    }

    private fun tickCoyoteV3(
        d: ManagedDevice,
        tick: Long,
        nowMs: Long,
        customList: List<WaveformPattern>,
        audio: com.coyotehub.app.audio.AudioFrame
    ) {
        val seq = v3Sequencers.getOrPut(d.address) { CoyoteV3Protocol.StrengthSequencer() }
        val (orderNo, modeA, modeB) = seq.nextPacketParams(nowMs)

        val identifying = (identifyUntil[d.address] ?: 0L) > nowMs
        val fadeDuration = settings.fadeInMillis.coerceAtLeast(0).toFloat()
        val fadeFactor = fadeStartAt[d.address]?.let { start ->
            if (fadeDuration <= 0f) 1f else ((nowMs - start) / fadeDuration).coerceIn(0f, 1f)
        } ?: 1f

        val pulseA = when {
            identifying -> CoyoteV3Protocol.ChannelPulse(intArrayOf(20, 20, 20, 20), intArrayOf(35, 35, 0, 0))
            d.waveA.playing && audio.active -> {
                val f = CoyoteV3Protocol.compressFrequency(audio.suggestedFreqMs)
                val w = audio.suggestedPulseWidth.coerceIn(0, 100)
                CoyoteV3Protocol.ChannelPulse(intArrayOf(f, f, f, f), intArrayOf(w, w, w, w))
            }
            d.waveA.playing -> BuiltInWaveforms.findById(d.waveA.patternId, customList)
                .sampleV3Packet(tick, d.waveA.freqMultiplier, d.waveA.widthScale, fadeFactor)
            else -> CoyoteV3Protocol.ChannelPulse.silenced()
        }

        val pulseB = when {
            identifying -> CoyoteV3Protocol.ChannelPulse.silenced()
            d.waveB.playing && audio.active -> {
                val f = CoyoteV3Protocol.compressFrequency(audio.suggestedFreqMs)
                val w = audio.suggestedPulseWidth.coerceIn(0, 100)
                CoyoteV3Protocol.ChannelPulse(intArrayOf(f, f, f, f), intArrayOf(w, w, w, w))
            }
            d.waveB.playing -> BuiltInWaveforms.findById(d.waveB.patternId, customList)
                .sampleV3Packet(tick, d.waveB.freqMultiplier, d.waveB.widthScale, fadeFactor)
            else -> CoyoteV3Protocol.ChannelPulse.silenced()
        }

        val shouldSend = orderNo != 0 || d.waveA.playing || d.waveB.playing || identifying
        if (!shouldSend) {
            if (d.recentPulseA.any { it > 0 } || d.recentPulseB.any { it > 0 }) {
                deviceMap[d.address] = d.copy(recentPulseA = listOf(0, 0, 0, 0), recentPulseB = listOf(0, 0, 0, 0))
            }
            return
        }

        val pkt = CoyoteV3Protocol.buildB0(
            sequenceNumber = orderNo,
            modeA = modeA.first,
            modeB = modeB.first,
            strengthA = modeA.second,
            strengthB = modeB.second,
            pulseA = pulseA,
            pulseB = pulseB
        )
        transportFor(d.transport).write(
            d.address,
            DglabUuids.SERVICE_CTRL_180C,
            DglabUuids.CHAR_WRITE_150A,
            pkt,
            withoutResponse = settings.useWriteWithoutResponse && orderNo == 0
        )

        deviceMap[d.address]?.let { latest ->
            deviceMap[d.address] = latest.copy(
                recentPulseA = if (d.waveA.playing || identifying) pulseA.intensities.toList() else listOf(0, 0, 0, 0),
                recentPulseB = if (d.waveB.playing) pulseB.intensities.toList() else listOf(0, 0, 0, 0),
                packetsSent = latest.packetsSent + 1
            )
        }
    }

    private fun tickCoyoteV2(
        d: ManagedDevice,
        tick: Long,
        nowMs: Long,
        customList: List<WaveformPattern>,
        audio: com.coyotehub.app.audio.AudioFrame
    ) {
        val identifying = (identifyUntil[d.address] ?: 0L) > nowMs
        if (!d.waveA.playing && !d.waveB.playing && !identifying) return

        val fadeDuration = settings.fadeInMillis.coerceAtLeast(0).toFloat()
        val fadeFactor = fadeStartAt[d.address]?.let { start ->
            if (fadeDuration <= 0f) 1f else ((nowMs - start) / fadeDuration).coerceIn(0f, 1f)
        } ?: 1f

        val t = transportFor(d.transport)
        var previewA = listOf(0, 0, 0, 0)
        var previewB = listOf(0, 0, 0, 0)

        if (d.waveA.playing || identifying) {
            val pulse = if (identifying) {
                CoyoteV3Protocol.ChannelPulse(intArrayOf(20, 20, 20, 20), intArrayOf(35, 35, 0, 0))
            } else if (audio.active) {
                val f = CoyoteV3Protocol.compressFrequency(audio.suggestedFreqMs)
                val w = audio.suggestedPulseWidth.coerceIn(0, 100)
                CoyoteV3Protocol.ChannelPulse(intArrayOf(f, f, f, f), intArrayOf(w, w, w, w))
            } else {
                BuiltInWaveforms.findById(d.waveA.patternId, customList)
                    .sampleV3Packet(tick, d.waveA.freqMultiplier, d.waveA.widthScale, fadeFactor)
            }
            val xyz = CoyoteV2Protocol.fromV3Params(pulse.frequencies[0], pulse.intensities.average().roundToInt())
            t.write(d.address, DglabUuids.V2_SERVICE_PWM_180B, DglabUuids.V2_CHAR_PWM_A34_1506, CoyoteV2Protocol.buildWavePacket(xyz), true)
            previewA = pulse.intensities.toList()
        }

        if (d.waveB.playing) {
            val pulse = if (audio.active) {
                val f = CoyoteV3Protocol.compressFrequency(audio.suggestedFreqMs)
                val w = audio.suggestedPulseWidth.coerceIn(0, 100)
                CoyoteV3Protocol.ChannelPulse(intArrayOf(f, f, f, f), intArrayOf(w, w, w, w))
            } else {
                BuiltInWaveforms.findById(d.waveB.patternId, customList)
                    .sampleV3Packet(tick, d.waveB.freqMultiplier, d.waveB.widthScale, fadeFactor)
            }
            val xyz = CoyoteV2Protocol.fromV3Params(pulse.frequencies[0], pulse.intensities.average().roundToInt())
            t.write(d.address, DglabUuids.V2_SERVICE_PWM_180B, DglabUuids.V2_CHAR_PWM_B34_1505, CoyoteV2Protocol.buildWavePacket(xyz), true)
            previewB = pulse.intensities.toList()
        }

        deviceMap[d.address]?.let { latest ->
            deviceMap[d.address] = latest.copy(
                recentPulseA = previewA,
                recentPulseB = previewB,
                packetsSent = latest.packetsSent + 1
            )
        }
    }

    private fun tickOpossum(
        d: ManagedDevice,
        tick: Long,
        customList: List<WaveformPattern>,
        audio: com.coyotehub.app.audio.AudioFrame
    ) {
        if (!d.opossum.playingA && !d.opossum.playingB) return
        val vibA = when {
            !d.opossum.playingA -> IntArray(4)
            audio.active -> IntArray(4) { audio.suggestedPulseWidth }
            else -> BuiltInWaveforms.findById(d.waveA.patternId, customList).sampleVibration(tick, d.waveA.widthScale)
        }
        val vibB = when {
            !d.opossum.playingB -> IntArray(4)
            audio.active -> IntArray(4) { audio.suggestedPulseWidth }
            else -> BuiltInWaveforms.findById(d.waveB.patternId, customList).sampleVibration(tick, d.waveB.widthScale)
        }
        val pkt = OpossumProtocol.buildVibrationB0(vibA, vibB)
        transportFor(d.transport).write(d.address, DglabUuids.SERVICE_CTRL_180C, DglabUuids.CHAR_WRITE_150A, pkt, true)
        deviceMap[d.address]?.let { latest ->
            deviceMap[d.address] = latest.copy(
                opossum = latest.opossum.copy(motorLevelA = vibA.last(), motorLevelB = vibB.last()),
                packetsSent = latest.packetsSent + 1
            )
        }
    }

    private fun startRssiPollLoop() {
        if (rssiPollJob?.isActive == true) return
        rssiPollJob = scope.launch(Dispatchers.Default) {
            while (isActive) {
                if (settings.anchorEnabled || !settings.rssiSimulateAnchors) {
                    deviceMap.values.filter { it.connectionState == ConnectionState.CONNECTED }.forEach { d ->
                        transportFor(d.transport).readRssi(d.address)
                    }
                }
                delay(1500L)
            }
        }
    }

    // ==================== 传输事件回调处理 ====================

    private fun handleTransportEvent(event: TransportEvent) {
        when (event) {
            is TransportEvent.Discovered -> onDiscovered(event)
            is TransportEvent.Connecting -> {
                deviceMap[event.address]?.let {
                    deviceMap[event.address] = it.copy(connectionState = ConnectionState.CONNECTING)
                    publishDevices()
                }
            }
            is TransportEvent.Connected -> onConnected(event)
            is TransportEvent.Disconnected -> onDisconnected(event)
            is TransportEvent.Notification -> onNotification(event)
            is TransportEvent.Battery -> {
                deviceMap[event.address]?.let {
                    deviceMap[event.address] = it.copy(battery = event.percent)
                    publishDevices()
                }
            }
            is TransportEvent.FirmwareVersion -> {
                deviceMap[event.address]?.let {
                    deviceMap[event.address] = it.copy(opossum = it.opossum.copy(firmwareVersion = event.versionByte))
                    addLog("INFO", "VER", "${it.displayTitle} 固件版本字节: 0x${"%02X".format(event.versionByte)}")
                    publishDevices()
                }
            }
            is TransportEvent.RssiUpdate -> updateRssi(event.address, event.rssi)
            is TransportEvent.MtuChanged -> {
                deviceMap[event.address]?.let {
                    deviceMap[event.address] = it.copy(mtu = event.mtu)
                    publishDevices()
                }
            }
            is TransportEvent.WriteResult -> {
                deviceMap[event.address]?.let { d ->
                    val avg = if (d.avgWriteMs == 0f) event.latencyMs else d.avgWriteMs * 0.8f + event.latencyMs * 0.2f
                    deviceMap[event.address] = d.copy(
                        avgWriteMs = avg,
                        packetsFailed = if (event.ok) d.packetsFailed else d.packetsFailed + 1
                    )
                }
            }
            is TransportEvent.ErrorEvent -> {
                if (event.code == 133) {
                    gatt133Count++
                    if (settings.rootAutoRecoverBtOn133 && rootAvailable && gatt133Count % 4 == 0) {
                        scope.launch {
                            addLog("WARN", "ROOT", "检测到多次 GATT 133，尝试 Root 重启蓝牙栈恢复")
                            RootHelper.restartBluetoothStack()
                        }
                    }
                }
                event.address?.let { addr ->
                    deviceMap[addr]?.let {
                        deviceMap[addr] = it.copy(lastError = event.message)
                    }
                }
                addLog("ERROR", "BLE", event.message)
                updateBenchmarkMeta()
            }
            is TransportEvent.ScanState -> {
                scanThrottleHits = maxOf(scanThrottleHits, event.throttleHits)
                _benchmark.value = _benchmark.value.copy(
                    activeScanState = event.state,
                    scanThrottleHits = scanThrottleHits
                )
            }
            is TransportEvent.Log -> addLog(event.level, event.tag, event.message)
        }
    }

    private fun onDiscovered(ev: TransportEvent.Discovered) {
        val now = System.currentTimeMillis()
        updateRssi(ev.address, ev.rssi)
        val existing = deviceMap[ev.address]
        val profile = _appData.value.profiles[ev.address]

        if (existing == null) {
            val resolvedType = profile?.type ?: ev.type
            val newDev = ManagedDevice(
                id = ev.address,
                address = ev.address,
                advertisedName = ev.name,
                alias = profile?.alias.orEmpty(),
                type = resolvedType,
                transport = ev.transport,
                connectionState = ConnectionState.DISCOVERED,
                rssi = ev.rssi,
                filteredRssi = ev.rssi.toFloat(),
                colorTag = profile?.colorTag ?: 0xFF00E5FF,
                groupName = profile?.groupName ?: "默认组",
                selected = resolvedType.isStimulator, // 双通道主机发现后默认勾选
                softLimitA = profile?.softLimitA ?: if (resolvedType == DeviceType.COYOTE_V2) settings.defaultV2LimitA else settings.defaultLimitA,
                softLimitB = profile?.softLimitB ?: if (resolvedType == DeviceType.COYOTE_V2) settings.defaultV2LimitB else settings.defaultLimitB,
                freqBalanceA = profile?.freqBalanceA ?: settings.defaultFreqBalanceA,
                freqBalanceB = profile?.freqBalanceB ?: settings.defaultFreqBalanceB,
                pulseBalanceA = profile?.pulseBalanceA ?: settings.defaultPulseBalanceA,
                pulseBalanceB = profile?.pulseBalanceB ?: settings.defaultPulseBalanceB,
                lastSeenMs = now
            )
            deviceMap[ev.address] = newDev
            addLog("INFO", "DISC", "发现新设备 [${resolvedType.shortLabel}] ${newDev.displayTitle} RSSI=${ev.rssi}")
            publishDevices()

            // 自动接管：开机即纳管并保持 0 强度静音
            val shouldAutoConnect = settings.autoDiscoveryAction == AutoDiscoveryAction.AUTO_TAKEOVER_ZERO &&
                resolvedType != DeviceType.UNKNOWN_CANDIDATE &&
                !manualDisconnects.contains(ev.address) &&
                (ev.transport != TransportKind.ANDROID_BLE || connectedBleCount() < settings.maxConcurrentBleConnections)

            if (shouldAutoConnect) {
                connectDevice(ev.address)
            }
        } else {
            deviceMap[ev.address] = existing.copy(lastSeenMs = now, rssi = ev.rssi)
        }
    }

    private fun onConnected(ev: TransportEvent.Connected) {
        val prev = deviceMap[ev.address] ?: return
        val resolved = ev.resolvedType ?: prev.type
        val wasPlaying = lastSavedOutput[ev.address]
        val shouldRestore = settings.reconnectPolicy == ReconnectPolicy.AUTO_RESUME_WITH_FADE &&
            settings.autoResumeRiskConfirmed && wasPlaying != null

        val updated = prev.copy(
            type = resolved,
            connectionState = ConnectionState.CONNECTED,
            lastError = null,
            waveA = prev.waveA.copy(playing = shouldRestore && (wasPlaying?.first == true)),
            waveB = prev.waveB.copy(playing = shouldRestore && (wasPlaying?.second == true))
        )
        deviceMap[ev.address] = updated
        if (shouldRestore) fadeStartAt[ev.address] = SystemClock.elapsedRealtime()

        val online = connectedCount()
        if (online > maxConnectedObserved) maxConnectedObserved = online
        if (settings.backgroundKeepAliveEnabled) {
            BleForegroundService.startOrUpdate(context, online)
        }
        addLog("INFO", "CONN", "已连接 [${resolved.shortLabel}] ${updated.displayTitle}（当前在线 $online 台）")

        // 按设备类型和用户配置执行连接后默认动作
        val t = transportFor(updated.transport)
        when (resolved) {
            DeviceType.COYOTE_V3 -> {
                if (settings.connectActionPolicy == ConnectActionPolicy.ZERO_AND_APPLY_LIMITS) {
                    applySoftLimitsAndBalance(
                        updated.address,
                        updated.softLimitA, updated.softLimitB,
                        updated.freqBalanceA, updated.freqBalanceB,
                        updated.pulseBalanceA, updated.pulseBalanceB
                    )
                }
                if (settings.connectActionPolicy != ConnectActionPolicy.STANDBY_NO_WRITE &&
                    settings.reconnectPolicy == ReconnectPolicy.RESET_ZERO_STANDBY
                ) {
                    val seq = v3Sequencers.getOrPut(updated.address) { CoyoteV3Protocol.StrengthSequencer() }
                    val (orderNo, pA, pB) = seq.forceZero()
                    val pkt = CoyoteV3Protocol.buildB0(
                        orderNo, pA.first, pB.first, 0, 0,
                        CoyoteV3Protocol.ChannelPulse.silenced(),
                        CoyoteV3Protocol.ChannelPulse.silenced()
                    )
                    t.write(updated.address, DglabUuids.SERVICE_CTRL_180C, DglabUuids.CHAR_WRITE_150A, pkt, false)
                    deviceMap[updated.address] = updated.copy(
                        targetStrengthA = 0, targetStrengthB = 0, zeroCommandSent = true, pendingZeroConfirm = true
                    )
                }
            }
            DeviceType.COYOTE_V2 -> {
                // V2 必须先写 0A D0 07 配置步长
                t.write(updated.address, DglabUuids.V2_SERVICE_PWM_180B, DglabUuids.V2_CHAR_STRENGTH_CONFIG_1507, CoyoteV2Protocol.STRENGTH_CONFIG_BYTES, false)
                if (settings.connectActionPolicy != ConnectActionPolicy.STANDBY_NO_WRITE &&
                    settings.reconnectPolicy == ReconnectPolicy.RESET_ZERO_STANDBY
                ) {
                    t.write(updated.address, DglabUuids.V2_SERVICE_PWM_180B, DglabUuids.V2_CHAR_PWM_AB2_1504, CoyoteV2Protocol.buildStrengthPacket(0, 0), false)
                    deviceMap[updated.address] = updated.copy(strengthA = 0, strengthB = 0, targetStrengthA = 0, targetStrengthB = 0)
                }
            }
            DeviceType.PAWPRINT_V1, DeviceType.PAWPRINT_V2 -> {
                // 爪印连接后 5 秒内必须写入 0x50 否则会自动断开
                t.write(updated.address, DglabUuids.SERVICE_CTRL_180C, DglabUuids.CHAR_WRITE_150A, PawprintProtocol.buildNoTrigger(1), false)
                addLog("INFO", "PAW", "${updated.displayTitle} 已发送初始 0x50 无触发保活指令")
            }
            DeviceType.CIVET -> {
                t.write(updated.address, DglabUuids.SERVICE_CTRL_180C, DglabUuids.CHAR_WRITE_150A, CivetProtocol.buildSetReporting(true, 1), false)
                deviceMap[updated.address] = updated.copy(civet = updated.civet.copy(streaming = true))
            }
            DeviceType.OPOSSUM -> {
                t.write(updated.address, DglabUuids.SERVICE_CTRL_180C, DglabUuids.CHAR_WRITE_150A, OpossumProtocol.buildConfig(1, true), false)
                if (settings.reconnectPolicy == ReconnectPolicy.RESET_ZERO_STANDBY) {
                    val zero = OpossumProtocol.buildStrengthB3V4(0, OpossumProtocol.StrengthOp.SET_ABSOLUTE, 0, OpossumProtocol.StrengthOp.SET_ABSOLUTE, 0)
                    t.write(updated.address, DglabUuids.SERVICE_CTRL_180C, DglabUuids.CHAR_WRITE_150A, zero, false)
                }
                scheduleOpossumDisplayUpdate(updated.address, 0, 0)
            }
            else -> Unit
        }

        publishDevices()
        updateBenchmarkMeta()
    }

    private fun onDisconnected(ev: TransportEvent.Disconnected) {
        val prev = deviceMap[ev.address] ?: return
        lastSavedOutput[ev.address] = prev.waveA.playing to prev.waveB.playing
        deviceMap[ev.address] = prev.copy(
            connectionState = ConnectionState.DISCONNECTED,
            waveA = prev.waveA.copy(playing = false),
            waveB = prev.waveB.copy(playing = false),
            recentPulseA = listOf(0, 0, 0, 0),
            recentPulseB = listOf(0, 0, 0, 0)
        )
        publishDevices()
        updateBenchmarkMeta()
        addLog("WARN", "DISC", "${prev.displayTitle} 已断开: ${ev.reason}")

        if (settings.autoReconnectEnabled && !manualDisconnects.contains(ev.address)) {
            scope.launch {
                delay(4000L)
                val latest = deviceMap[ev.address] ?: return@launch
                if (latest.connectionState == ConnectionState.DISCONNECTED && !manualDisconnects.contains(ev.address)) {
                    connectDevice(ev.address)
                }
            }
        }
    }

    private fun onNotification(ev: TransportEvent.Notification) {
        val d = deviceMap[ev.address] ?: return
        when (d.type) {
            DeviceType.COYOTE_V3 -> {
                CoyoteV3Protocol.parseB1(ev.data)?.let { b1 ->
                    val seq = v3Sequencers.getOrPut(d.address) { CoyoteV3Protocol.StrengthSequencer() }
                    seq.onB1Received(b1)
                    handleStrengthFeedback(d, b1.strengthA, b1.strengthB, isHardwareOrigin = b1.sequenceNumber == 0)
                }
            }
            DeviceType.COYOTE_V2 -> {
                if (ev.characteristicUuid == DglabUuids.V2_CHAR_PWM_AB2_1504) {
                    CoyoteV2Protocol.parseStrengthPacket(ev.data)?.let { ab ->
                        val changedExternally = ab.strengthA != d.targetStrengthA || ab.strengthB != d.targetStrengthB
                        handleStrengthFeedback(d, ab.strengthA, ab.strengthB, isHardwareOrigin = changedExternally)
                    }
                }
            }
            DeviceType.PAWPRINT_V1, DeviceType.PAWPRINT_V2 -> {
                when (val msg = PawprintProtocol.parseMessage(ev.data)) {
                    is PawprintProtocol.IncomingMessage.Status51 -> {
                        val realType = if (msg.deviceTypeCode == 0x05) DeviceType.PAWPRINT_V2 else d.type
                        deviceMap[d.address] = d.copy(
                            type = realType,
                            battery = if (msg.battery <= 100) msg.battery else d.battery,
                            pawprint = d.pawprint.copy(indicatorColor = msg.color, firmwareTypeCode = msg.deviceTypeCode)
                        )
                    }
                    is PawprintProtocol.IncomingMessage.EventTrigger5A -> {
                        deviceMap[d.address] = d.copy(
                            pawprint = d.pawprint.copy(lastEventId = msg.eventId, lastEventParam = msg.param, lastEventActive = true)
                        )
                        ruleEngine.onPawprintEvent(d.address, msg.eventId, msg.param)
                    }
                    is PawprintProtocol.IncomingMessage.EventClear5B -> {
                        deviceMap[d.address] = d.copy(pawprint = d.pawprint.copy(lastEventActive = false))
                    }
                    is PawprintProtocol.IncomingMessage.ParamUpdate5C -> {
                        deviceMap[d.address] = d.copy(pawprint = d.pawprint.copy(lastEventId = msg.eventId, lastEventParam = msg.param))
                    }
                    is PawprintProtocol.IncomingMessage.RawTelemetryD0 -> {
                        deviceMap[d.address] = d.copy(
                            pawprint = d.pawprint.copy(
                                pressed = msg.pressed,
                                acceleration = msg.acceleration,
                                angleX = msg.angleX,
                                angleY = msg.angleY,
                                angleZ = msg.angleZ,
                                extVoltageRaw = msg.extVoltageRaw,
                                d0Streaming = true
                            )
                        )
                        ruleEngine.onPawprintRaw(d.address, msg.pressed, msg.acceleration)
                    }
                    is PawprintProtocol.IncomingMessage.AutoAngleResultF1 -> {
                        val rangeStr = "X[${msg.xMin},${msg.xMax}] Y[${msg.yMin},${msg.yMax}] Z[${msg.zMin},${msg.zMax}]"
                        deviceMap[d.address] = d.copy(pawprint = d.pawprint.copy(autoAngleRange = rangeStr))
                        addLog("INFO", "PAW", "${d.displayTitle} 角度自动检测完成: $rangeStr")
                    }
                    is PawprintProtocol.IncomingMessage.AutoLightResultF1 -> {
                        val rangeStr = "%.1f ~ %.1f".format(msg.lightMin, msg.lightMax)
                        deviceMap[d.address] = d.copy(pawprint = d.pawprint.copy(autoLightRange = rangeStr))
                        addLog("INFO", "PAW", "${d.displayTitle} 光敏自动检测完成: $rangeStr")
                    }
                    null -> Unit
                }
            }
            DeviceType.CIVET -> {
                CivetProtocol.parseD0(ev.data)?.let { p ->
                    deviceMap[d.address] = d.copy(
                        civet = d.civet.copy(indicatorColor = p.indicatorColor, pressureKpa = p.pressureKpa, streaming = true)
                    )
                    ruleEngine.onCivetPressure(d.address, p.pressureKpa)
                }
            }
            DeviceType.OPOSSUM -> {
                OpossumProtocol.parseB3(ev.data)?.let { b3 ->
                    deviceMap[d.address] = d.copy(opossum = d.opossum.copy(strengthA = b3.strengthA, strengthB = b3.strengthB))
                    scheduleOpossumDisplayUpdate(d.address, b3.strengthA, b3.strengthB)
                }
                OpossumProtocol.parseD0(ev.data)?.let { d0 ->
                    deviceMap[d.address] = d.copy(opossum = d.opossum.copy(pressedButtons = d0.pressedButtons))
                    ruleEngine.onOpossumButtons(d.address, d0.pressedButtons)
                }
            }
            else -> Unit
        }
        publishDevices()
    }

    /**
     * 物理旋钮策略处理（硬件下调时同步并暂停，不反向拉高）
     */
    private fun handleStrengthFeedback(d: ManagedDevice, reportedA: Int, reportedB: Int, isHardwareOrigin: Boolean) {
        val zeroConfirmed = d.pendingZeroConfirm && reportedA == 0 && reportedB == 0
        if (!isHardwareOrigin) {
            deviceMap[d.address] = d.copy(
                strengthA = reportedA,
                strengthB = reportedB,
                pendingZeroConfirm = if (zeroConfirmed) false else d.pendingZeroConfirm
            )
            return
        }

        when (settings.hardwareWheelPolicy) {
            HardwareWheelPolicy.ALLOW_BOTH_SYNC -> {
                deviceMap[d.address] = d.copy(
                    strengthA = reportedA,
                    strengthB = reportedB,
                    targetStrengthA = reportedA,
                    targetStrengthB = reportedB,
                    pendingZeroConfirm = if (zeroConfirmed) false else d.pendingZeroConfirm
                )
            }
            HardwareWheelPolicy.ALLOW_DECREASE_ONLY -> {
                val upA = reportedA > d.targetStrengthA
                val upB = reportedB > d.targetStrengthB
                if (upA || upB) {
                    if (upA) sendStrengthDeltaOrAbsolute(d, "A", d.targetStrengthA, absolute = true)
                    if (upB) sendStrengthDeltaOrAbsolute(d, "B", d.targetStrengthB, absolute = true)
                    addLog("INFO", "WHEEL", "${d.displayTitle} 拦截了物理旋钮上调，已回退至 A=${d.targetStrengthA}/B=${d.targetStrengthB}")
                }
                deviceMap[d.address] = d.copy(
                    strengthA = if (upA) d.targetStrengthA else reportedA,
                    strengthB = if (upB) d.targetStrengthB else reportedB,
                    targetStrengthA = if (upA) d.targetStrengthA else reportedA,
                    targetStrengthB = if (upB) d.targetStrengthB else reportedB
                )
            }
            HardwareWheelPolicy.LOCK_TARGET_PAUSE_ON_DOWN -> {
                val upA = reportedA > d.targetStrengthA
                val upB = reportedB > d.targetStrengthB
                val downA = reportedA < d.targetStrengthA
                val downB = reportedB < d.targetStrengthB
                if (upA || upB) {
                    if (upA) sendStrengthDeltaOrAbsolute(d, "A", d.targetStrengthA, absolute = true)
                    if (upB) sendStrengthDeltaOrAbsolute(d, "B", d.targetStrengthB, absolute = true)
                    addLog("WARN", "WHEEL", "${d.displayTitle} 主控锁定拦截硬件上调")
                }
                if (downA || downB) {
                    // 硬件下调事件：同步下降并暂停输出，不反向拉高
                    deviceMap[d.address] = d.copy(
                        strengthA = reportedA,
                        strengthB = reportedB,
                        targetStrengthA = reportedA,
                        targetStrengthB = reportedB,
                        pausedByWheelLock = true,
                        waveA = d.waveA.copy(playing = false),
                        waveB = d.waveB.copy(playing = false)
                    )
                    _wheelLockAlert.value = "「${d.displayTitle}」检测到物理旋钮下调（A=$reportedA / B=$reportedB），已同步并暂停输出。"
                    addLog("WARN", "WHEEL", _wheelLockAlert.value.orEmpty())
                } else {
                    deviceMap[d.address] = d.copy(strengthA = d.targetStrengthA, strengthB = d.targetStrengthB)
                }
            }
        }
    }

    private fun scheduleOpossumDisplayUpdate(address: String, a: Int, b: Int) {
        opossumDisplayDebounce[address]?.cancel()
        opossumDisplayDebounce[address] = scope.launch {
            delay(180L)
            val d = deviceMap[address] ?: return@launch
            if (d.connectionState != ConnectionState.CONNECTED) return@launch
            val pkt = OpossumProtocol.buildDisplayB2(a, b)
            transportFor(d.transport).write(d.address, DglabUuids.SERVICE_CTRL_180C, DglabUuids.CHAR_WRITE_150A, pkt, false)
        }
    }

    private fun updateRssi(address: String, rawRssi: Int) {
        localizationEngine.ingestLocalRssi(address, rawRssi)
        val filter = rssiFilters.getOrPut(address) { KalmanRssiFilter() }
        val smooth = filter.update(rawRssi.toFloat())
        deviceMap[address]?.let {
            deviceMap[address] = it.copy(rssi = rawRssi, filteredRssi = smooth)
        }
    }

    private fun selectedOnlineDevices(): List<ManagedDevice> =
        deviceMap.values.filter { it.selected && it.connectionState == ConnectionState.CONNECTED }

    private fun connectedCount(): Int =
        deviceMap.values.count { it.connectionState == ConnectionState.CONNECTED }

    private fun connectedBleCount(): Int =
        deviceMap.values.count { it.connectionState == ConnectionState.CONNECTED && it.transport == TransportKind.ANDROID_BLE }

    private fun publishDevices() {
        _devices.value = deviceMap.values.sortedWith(
            compareByDescending<ManagedDevice> { it.connectionState == ConnectionState.CONNECTED }
                .thenByDescending { it.type.isStimulator }
                .thenByDescending { it.rssi }
        )
    }

    private fun updateBenchmarkMeta() {
        val jitList = synchronized(recentJitters) { recentJitters.toList() }
        val avgJit = if (jitList.isEmpty()) 0f else jitList.average().toFloat()
        val maxJit = jitList.maxOrNull() ?: 0f
        val actualHz = 1000f / (100f + avgJit)
        _benchmark.value = _benchmark.value.copy(
            running = tickJob?.isActive == true,
            connectedCount = connectedCount(),
            maxConnectedObserved = maxConnectedObserved,
            actualTickHz = actualHz,
            avgJitterMs = avgJit,
            maxJitterMs = maxJit,
            totalPacketsSent = deviceMap.values.sumOf { it.packetsSent },
            totalPacketsFailed = deviceMap.values.sumOf { it.packetsFailed },
            gatt133Count = gatt133Count,
            scanThrottleHits = scanThrottleHits,
            rootAvailable = rootAvailable,
            usbDevicesDetected = usbTransport.detectGatewayDevices().size
        )
    }

    fun addLog(level: String, tag: String, message: String) {
        val entry = LogEntry(level = level, tag = tag, message = message)
        synchronized(logBuffer) {
            if (logBuffer.size >= 160) logBuffer.removeFirst()
            logBuffer.addLast(entry)
            _logs.value = logBuffer.toList().reversed()
        }
    }

    fun clearLogs() {
        synchronized(logBuffer) {
            logBuffer.clear()
            _logs.value = emptyList()
        }
    }

    fun shutdown() {
        emergencyStopAll("应用退出")
        tickJob?.cancel()
        rssiPollJob?.cancel()
        localizationEngine.shutdown()
        listOf(bleTransport, simTransport, usbTransport, lanTransport).forEach { it.closeAll() }
    }
}
