package com.coyotehub.app.transport

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.ParcelUuid
import android.os.SystemClock
import com.coyotehub.app.data.DeviceType
import com.coyotehub.app.protocol.DglabUuids
import com.coyotehub.app.data.TransportKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.ArrayDeque
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * 生产级 Android 12+ BLE 多连接传输层：
 * - 扫描限流保护（严格避免 30 秒内 >=5 次启动触发静默失败 status=6）
 * - 占空比轮询扫描，减少与 100ms 推流竞争射频时间
 * - 每台设备独立串行 GATT 初始化队列（MTU 144、高连接优先级、CCCD、电量、版本）
 * - 断连立即 close()，避免触达 Android 30 个 GATT_MAX_APPS 客户端泄露
 * - 支持 WRITE_TYPE_NO_RESPONSE 降低 10Hz 群控延迟
 */
class AndroidBleTransport(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onEvent: (TransportEvent) -> Unit
) : DeviceTransport {

    override val kind: TransportKind = TransportKind.ANDROID_BLE

    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val adapter: BluetoothAdapter? get() = bluetoothManager?.adapter

    private val scanStartTimestamps = ArrayDeque<Long>()
    private var throttleHits = 0
    private var scanLoopJob: Job? = null
    private var activeScanCallback: ScanCallback? = null

    private data class ConnSlot(
        val address: String,
        val typeHint: DeviceType,
        val gatt: BluetoothGatt,
        var resolvedType: DeviceType = typeHint,
        var initComplete: Boolean = false,
        val opQueue: ArrayDeque<() -> Boolean> = ArrayDeque(),
        var opInFlight: Boolean = false,
        var lastWriteStartMs: Long = 0L,
        var services: Map<UUID, Map<UUID, BluetoothGattCharacteristic>> = emptyMap()
    )

    private val connections = ConcurrentHashMap<String, ConnSlot>()
    private var highPriorityEnabled = true

    fun setHighConnectionPriority(enabled: Boolean) {
        highPriorityEnabled = enabled
    }

    @SuppressLint("MissingPermission")
    override fun startScanning(probeUnnamed: Boolean, dutyWindowSec: Int, pauseIntervalSec: Int) {
        stopScanning()
        val btAdapter = adapter
        if (btAdapter == null || !btAdapter.isEnabled) {
            onEvent(TransportEvent.ScanState("蓝牙未开启", throttleHits))
            onEvent(TransportEvent.Log("WARN", "BLE", "系统蓝牙不可用或未开启"))
            return
        }

        scanLoopJob = scope.launch(Dispatchers.Default) {
            val windowMs = dutyWindowSec.coerceIn(5, 25) * 1000L
            val pauseMs = pauseIntervalSec.coerceIn(5, 60) * 1000L
            while (isActive) {
                if (!canStartScanNow()) {
                    throttleHits++
                    onEvent(TransportEvent.ScanState("限流避让中", throttleHits))
                    delay(8000L)
                    continue
                }
                startOneScan(probeUnnamed)
                onEvent(TransportEvent.ScanState(if (probeUnnamed) "扫描中(含无名探测)" else "扫描中", throttleHits))
                delay(windowMs)
                stopOneScan()
                onEvent(TransportEvent.ScanState("休眠避让(保推流)", throttleHits))
                delay(pauseMs)
            }
        }
    }

    private fun canStartScanNow(): Boolean {
        val now = SystemClock.elapsedRealtime()
        while (scanStartTimestamps.isNotEmpty() && now - scanStartTimestamps.first() > 30_500L) {
            scanStartTimestamps.removeFirst()
        }
        // 保守限制在 30 秒内最多 4 次，给系统留余量
        return scanStartTimestamps.size < 4
    }

    @SuppressLint("MissingPermission")
    private fun startOneScan(probeUnnamed: Boolean) {
        val scanner = adapter?.bluetoothLeScanner ?: return
        val filters = if (probeUnnamed) {
            emptyList()
        } else {
            buildList {
                DglabUuids.KNOWN_NAMES.forEach { name ->
                    add(ScanFilter.Builder().setDeviceName(name).build())
                }
                add(ScanFilter.Builder().setServiceUuid(ParcelUuid(DglabUuids.SERVICE_CTRL_180C)).build())
                add(ScanFilter.Builder().setServiceUuid(ParcelUuid(DglabUuids.V2_SERVICE_PWM_180B)).build())
            }
        }

        val settings = ScanSettings.Builder()
            .setScanMode(
                if (connections.isEmpty()) ScanSettings.SCAN_MODE_LOW_LATENCY
                else ScanSettings.SCAN_MODE_BALANCED
            )
            .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
            .build()

        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val dev = result.device ?: return
                val addr = dev.address ?: return
                val advName = result.scanRecord?.deviceName ?: runCatching { dev.name }.getOrNull().orEmpty()
                val detected = DglabUuids.detectTypeByName(advName)
                val serviceUuids = result.scanRecord?.serviceUuids?.map { it.uuid }.orEmpty()
                val has180C = serviceUuids.contains(DglabUuids.SERVICE_CTRL_180C)
                val has180B = serviceUuids.contains(DglabUuids.V2_SERVICE_PWM_180B)

                val finalType = when {
                    detected != null -> detected
                    has180B -> DeviceType.COYOTE_V2
                    has180C -> DeviceType.UNKNOWN_CANDIDATE
                    probeUnnamed && advName.isBlank() && result.rssi >= -82 -> DeviceType.UNKNOWN_CANDIDATE
                    else -> return
                }

                onEvent(
                    TransportEvent.Discovered(
                        transport = TransportKind.ANDROID_BLE,
                        address = addr,
                        name = advName,
                        type = finalType,
                        rssi = result.rssi
                    )
                )
            }

            override fun onScanFailed(errorCode: Int) {
                if (errorCode == 6) throttleHits++
                onEvent(TransportEvent.ErrorEvent(null, errorCode, "BLE 扫描失败 code=$errorCode"))
                onEvent(TransportEvent.ScanState("扫描异常($errorCode)", throttleHits))
            }
        }

        runCatching {
            scanStartTimestamps.addLast(SystemClock.elapsedRealtime())
            scanner.startScan(filters, settings, cb)
            activeScanCallback = cb
        }.onFailure {
            onEvent(TransportEvent.Log("ERROR", "BLE", "启动扫描异常: ${it.message}"))
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopOneScan() {
        val cb = activeScanCallback ?: return
        activeScanCallback = null
        runCatching { adapter?.bluetoothLeScanner?.stopScan(cb) }
    }

    override fun stopScanning() {
        scanLoopJob?.cancel()
        scanLoopJob = null
        stopOneScan()
        onEvent(TransportEvent.ScanState("已停止", throttleHits))
    }

    @SuppressLint("MissingPermission")
    override fun connect(address: String, typeHint: DeviceType) {
        if (connections.containsKey(address)) return
        val btAdapter = adapter ?: run {
            onEvent(TransportEvent.ErrorEvent(address, -1, "蓝牙适配器不可用"))
            return
        }
        val device = runCatching { btAdapter.getRemoteDevice(address) }.getOrNull() ?: run {
            onEvent(TransportEvent.ErrorEvent(address, -2, "无效蓝牙地址: $address"))
            return
        }

        onEvent(TransportEvent.Connecting(address, TransportKind.ANDROID_BLE))

        val callback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                val slot = connections[address]
                if (status != BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_DISCONNECTED) {
                    if (status == 133) {
                        onEvent(TransportEvent.ErrorEvent(address, 133, "GATT 133 错误（可能达到并发上限或蓝牙栈拥堵）"))
                    }
                    cleanupConnection(address, "断开 status=$status")
                    return
                }
                when (newState) {
                    BluetoothProfile.STATE_CONNECTED -> {
                        onEvent(TransportEvent.Log("INFO", "BLE", "$address 已建立 GATT 连接，开始请求优先级与发现服务"))
                        if (highPriorityEnabled) {
                            runCatching { gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH) }
                        }
                        if (slot != null) {
                            enqueueOp(slot) { gatt.requestMtu(144) }
                            enqueueOp(slot) { gatt.discoverServices() }
                        } else {
                            gatt.discoverServices()
                        }
                    }
                    BluetoothProfile.STATE_DISCONNECTED -> {
                        cleanupConnection(address, "设备断开 (status=$status)")
                    }
                }
            }

            override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    onEvent(TransportEvent.MtuChanged(address, mtu))
                }
                connections[address]?.let { finishOp(it) }
            }

            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                val slot = connections[address] ?: return
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    finishOp(slot)
                    cleanupConnection(address, "服务发现失败 status=$status")
                    return
                }
                val svcMap = gatt.services.associate { svc ->
                    svc.uuid to svc.characteristics.associateBy { it.uuid }
                }
                slot.services = svcMap

                val has180B = svcMap.containsKey(DglabUuids.V2_SERVICE_PWM_180B)
                val has180C = svcMap.containsKey(DglabUuids.SERVICE_CTRL_180C)
                val hasVersion = svcMap[DglabUuids.SERVICE_INFO_180A]?.containsKey(DglabUuids.CHAR_VERSION_1501) == true

                if (!has180B && !has180C) {
                    finishOp(slot)
                    cleanupConnection(address, "非 DG-LAB 支持设备（无 0x180C / 0x180B 服务）")
                    return
                }

                if (slot.resolvedType == DeviceType.UNKNOWN_CANDIDATE) {
                    slot.resolvedType = when {
                        has180B -> DeviceType.COYOTE_V2
                        hasVersion -> DeviceType.OPOSSUM
                        else -> DeviceType.COYOTE_V3
                    }
                }

                // 配置 CCCD 通知 + 初始读取
                if (has180C) {
                    svcMap[DglabUuids.SERVICE_CTRL_180C]?.get(DglabUuids.CHAR_NOTIFY_150B)?.let { notifyChar ->
                        enqueueOp(slot) { enableNotify(gatt, notifyChar) }
                    }
                    svcMap[DglabUuids.SERVICE_INFO_180A]?.get(DglabUuids.CHAR_BATTERY_1500)?.let { batChar ->
                        enqueueOp(slot) { gatt.readCharacteristic(batChar) }
                    }
                    if (hasVersion) {
                        svcMap[DglabUuids.SERVICE_INFO_180A]?.get(DglabUuids.CHAR_VERSION_1501)?.let { verChar ->
                            enqueueOp(slot) { gatt.readCharacteristic(verChar) }
                        }
                    }
                } else if (has180B) {
                    svcMap[DglabUuids.V2_SERVICE_PWM_180B]?.get(DglabUuids.V2_CHAR_PWM_AB2_1504)?.let { ab2 ->
                        enqueueOp(slot) { enableNotify(gatt, ab2) }
                        enqueueOp(slot) { gatt.readCharacteristic(ab2) }
                    }
                    svcMap[DglabUuids.V2_SERVICE_BATTERY_180A]?.get(DglabUuids.V2_CHAR_BATTERY_1500)?.let { bat ->
                        enqueueOp(slot) { gatt.readCharacteristic(bat) }
                    }
                }

                slot.initComplete = true
                finishOp(slot)
                onEvent(TransportEvent.Connected(address, TransportKind.ANDROID_BLE, slot.resolvedType))
            }

            override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
                connections[address]?.let { finishOp(it) }
            }

            @Deprecated("Deprecated in API 33, kept for compatibility with OEM quirks")
            override fun onCharacteristicRead(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && status == BluetoothGatt.GATT_SUCCESS) {
                    handleCharacteristicRead(address, characteristic.uuid, characteristic.value ?: ByteArray(0))
                }
                connections[address]?.let { finishOp(it) }
            }

            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
                status: Int
            ) {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    handleCharacteristicRead(address, characteristic.uuid, value)
                }
                connections[address]?.let { finishOp(it) }
            }

            @Deprecated("Deprecated in API 33, kept for compatibility")
            override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    onEvent(TransportEvent.Notification(address, characteristic.uuid, characteristic.value ?: ByteArray(0)))
                }
            }

            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray
            ) {
                onEvent(TransportEvent.Notification(address, characteristic.uuid, value))
            }

            override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
                val slot = connections[address]
                val latency = if (slot != null && slot.lastWriteStartMs > 0) {
                    (SystemClock.elapsedRealtime() - slot.lastWriteStartMs).toFloat()
                } else 0f
                onEvent(TransportEvent.WriteResult(address, status == BluetoothGatt.GATT_SUCCESS, latency))
                slot?.let { finishOp(it) }
            }

            override fun onReadRemoteRssi(gatt: BluetoothGatt, rssi: Int, status: Int) {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    onEvent(TransportEvent.RssiUpdate(address, rssi))
                }
            }
        }

        val gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
        if (gatt != null) {
            connections[address] = ConnSlot(address, typeHint, gatt)
        } else {
            onEvent(TransportEvent.ErrorEvent(address, -3, "connectGatt 返回 null"))
        }
    }

    private fun handleCharacteristicRead(address: String, uuid: UUID, value: ByteArray) {
        if (value.isEmpty()) return
        when (uuid) {
            DglabUuids.CHAR_BATTERY_1500, DglabUuids.V2_CHAR_BATTERY_1500 -> {
                onEvent(TransportEvent.Battery(address, value[0].toInt() and 0xFF))
            }
            DglabUuids.CHAR_VERSION_1501 -> {
                onEvent(TransportEvent.FirmwareVersion(address, value[0].toInt() and 0xFF))
            }
            else -> {
                onEvent(TransportEvent.Notification(address, uuid, value))
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun enableNotify(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic): Boolean {
        gatt.setCharacteristicNotification(characteristic, true)
        val cccd = characteristic.getDescriptor(DglabUuids.CCCD) ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothGatt.GATT_SUCCESS
        } else {
            @Suppress("DEPRECATION")
            cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            @Suppress("DEPRECATION")
            gatt.writeDescriptor(cccd)
        }
    }

    private fun enqueueOp(slot: ConnSlot, op: () -> Boolean) {
        synchronized(slot.opQueue) {
            slot.opQueue.addLast(op)
            if (!slot.opInFlight) {
                runNextOp(slot)
            }
        }
    }

    private fun finishOp(slot: ConnSlot) {
        synchronized(slot.opQueue) {
            slot.opInFlight = false
            runNextOp(slot)
        }
    }

    private fun runNextOp(slot: ConnSlot) {
        val next = slot.opQueue.pollFirst() ?: return
        slot.opInFlight = true
        val ok = runCatching { next() }.getOrDefault(false)
        if (!ok) {
            slot.opInFlight = false
            if (slot.opQueue.isNotEmpty()) runNextOp(slot)
        }
    }

    @SuppressLint("MissingPermission")
    override fun write(
        address: String,
        serviceUuid: UUID,
        charUuid: UUID,
        data: ByteArray,
        withoutResponse: Boolean
    ): Boolean {
        val slot = connections[address] ?: return false
        val ch = slot.services[serviceUuid]?.get(charUuid) ?: return false
        val supportsNoResp = (ch.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
        val writeType = if (withoutResponse && supportsNoResp) {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        }

        // 高频 100ms 写包防堆积：如果队列中积压过多则丢弃最旧未发写包
        synchronized(slot.opQueue) {
            if (slot.opQueue.size > 6) {
                slot.opQueue.pollFirst()
            }
        }

        enqueueOp(slot) {
            slot.lastWriteStartMs = SystemClock.elapsedRealtime()
            val ok = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                slot.gatt.writeCharacteristic(ch, data, writeType) == BluetoothGatt.GATT_SUCCESS
            } else {
                ch.writeType = writeType
                @Suppress("DEPRECATION")
                ch.value = data
                @Suppress("DEPRECATION")
                slot.gatt.writeCharacteristic(ch)
            }
            if (!ok) {
                onEvent(TransportEvent.WriteResult(address, false, 0f))
            }
            ok
        }
        return true
    }

    @SuppressLint("MissingPermission")
    override fun readBattery(address: String, type: DeviceType) {
        val slot = connections[address] ?: return
        val svcUuid = if (type == DeviceType.COYOTE_V2) DglabUuids.V2_SERVICE_BATTERY_180A else DglabUuids.SERVICE_INFO_180A
        val charUuid = if (type == DeviceType.COYOTE_V2) DglabUuids.V2_CHAR_BATTERY_1500 else DglabUuids.CHAR_BATTERY_1500
        val ch = slot.services[svcUuid]?.get(charUuid) ?: return
        enqueueOp(slot) { slot.gatt.readCharacteristic(ch) }
    }

    @SuppressLint("MissingPermission")
    override fun readRssi(address: String) {
        connections[address]?.let { runCatching { it.gatt.readRemoteRssi() } }
    }

    @SuppressLint("MissingPermission")
    override fun disconnect(address: String) {
        val slot = connections[address] ?: return
        runCatching { slot.gatt.disconnect() }
        cleanupConnection(address, "主动断开")
    }

    @SuppressLint("MissingPermission")
    private fun cleanupConnection(address: String, reason: String) {
        val slot = connections.remove(address)
        if (slot != null) {
            runCatching { slot.gatt.close() }
        }
        onEvent(TransportEvent.Disconnected(address, reason))
    }

    @SuppressLint("MissingPermission")
    override fun closeAll() {
        stopScanning()
        connections.keys.toList().forEach { disconnect(it) }
    }
}
