package com.aquacontrol.app

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.app.ActivityCompat
import java.util.UUID

/**
 * Manages BLE connection and water heater protocol communication.
 * Protocol implementation matches the HTML source from waterctl project.
 */
class WaterBleManager(
    private val context: Context,
    private val protocolEngine: WaterProtocolEngine
) {
    companion object {
        private const val TAG = "WaterBle"
        val SERVICE_UUID: UUID = UUID.fromString("0000f1f0-0000-1000-8000-00805f9b34fb")
        val WRITE_UUID: UUID = UUID.fromString("0000f1f1-0000-1000-8000-00805f9b34fb")
        val NOTIFY_UUID: UUID = UUID.fromString("0000f1f2-0000-1000-8000-00805f9b34fb")
        val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        private const val SCAN_TIMEOUT_MS = 10_000L
        private const val NOTIFICATION_TIMEOUT_MS = 15_000L
    }

    // BLE state
    private val bluetoothAdapter: BluetoothAdapter? by lazy {
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager?)?.adapter
    }
    private var gatt: BluetoothGatt? = null
    private var writeChar: BluetoothGattCharacteristic? = null
    private var notifyChar: BluetoothGattCharacteristic? = null
    private var currentDeviceName = ""
    private var currentDevice: BluetoothDevice? = null

    // UI-facing state
    val scanResults = mutableListOf<BluetoothDevice>()
    var connectionStatus = "未连接"
    var isConnected = false
    var isWaterOn = false
    var isScanning = false
    var errorMessage = ""

    private val mainHandler = Handler(Looper.getMainLooper())
    private val scanTimeout = Runnable { stopScan() }
    private val notifTimeout = Runnable {
        Log.w(TAG, "NOTIFICATION TIMEOUT - no response from device")
        callback?.onError("等待设备响应超时")
        disconnect()
    }

    var callback: WaterBleCallback? = null

    interface WaterBleCallback {
        fun onStateChanged()
        fun onDeviceFound(device: BluetoothDevice)
        fun onError(message: String)
        fun onWaterStateChanged(isOn: Boolean)
        fun onLog(message: String)
    }

    private fun log(msg: String) {
        Log.d(TAG, msg)
        callback?.onLog(msg)
    }

    // ── Scan ──────────────────────────────────────────────────────────────

    fun hasPermissions(): Boolean {
        val perms = arrayOf(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.ACCESS_FINE_LOCATION
        )
        return perms.all {
            ActivityCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
    }

    @SuppressLint("MissingPermission")
    fun startScan() {
        if (!hasPermissions()) return
        scanResults.clear()
        isScanning = true
        connectionStatus = "扫描中..."
        log("开始扫描BLE设备...")
        callback?.onStateChanged()
        bluetoothAdapter?.bluetoothLeScanner?.startScan(scanCallback)
        mainHandler.postDelayed(scanTimeout, SCAN_TIMEOUT_MS)
    }

    @SuppressLint("MissingPermission")
    fun stopScan() {
        isScanning = false
        if (!isConnected) connectionStatus = "未连接"
        mainHandler.removeCallbacks(scanTimeout)
        try {
            bluetoothAdapter?.bluetoothLeScanner?.stopScan(scanCallback)
        } catch (_: Exception) {}
        callback?.onStateChanged()
    }

    private val scanCallback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device = result.device
            if (device.name != null && scanResults.none { it.address == device.address }) {
                log("发现设备: ${device.name} [${device.address}]")
                scanResults.add(device)
                callback?.onDeviceFound(device)
            }
        }
    }

    // ── Connect ───────────────────────────────────────────────────────────

    @SuppressLint("MissingPermission")
    fun connectDevice(device: BluetoothDevice) {
        stopScan()
        currentDevice = device
        currentDeviceName = device.name ?: ""
        connectionStatus = "连接中：$currentDeviceName"
        log("正在连接: $currentDeviceName [${device.address}], bondState=${device.bondState}")
        callback?.onStateChanged()

        // Remove any stale bond from previous failed attempts
        if (device.bondState != BluetoothDevice.BOND_NONE) {
            log("清除旧配对信息...")
            try {
                val method = device.javaClass.getMethod("removeBond")
                method.invoke(device)
            } catch (e: Exception) { log("removeBond: ${e.message}") }
        }

        gatt = device.connectGatt(context, false, gattCallback)
    }

    private val bondReceiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(ctx: Context, intent: Intent) {
            if (intent.action == BluetoothDevice.ACTION_BOND_STATE_CHANGED) {
                val device = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                }
                val bondState = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.BOND_NONE)
                val prevBondState = intent.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, BluetoothDevice.BOND_NONE)
                log("配对状态变化: ${device?.address} $prevBondState -> $bondState")
            }
        }
    }

    private var receiverRegistered = false

    @SuppressLint("MissingPermission")
    private fun registerBondReceiver() {
        if (!receiverRegistered) {
            try {
                val filter = IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    context.registerReceiver(bondReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
                } else {
                    context.registerReceiver(bondReceiver, filter)
                }
                receiverRegistered = true
            } catch (_: Exception) {}
        }
    }

    @SuppressLint("MissingPermission")
    fun disconnect() {
        log("断开连接")
        mainHandler.removeCallbacks(notifTimeout)
        gatt?.disconnect()
        gatt?.close()
        gatt = null
        isConnected = false
        isWaterOn = false
        connectionStatus = "未连接"
        writeChar = null
        notifyChar = null
        currentDevice = null
        if (receiverRegistered) {
            try { context.unregisterReceiver(bondReceiver) } catch (_: Exception) {}
            receiverRegistered = false
        }
        callback?.onStateChanged()
    }

    // ── GATT Callback ─────────────────────────────────────────────────────

    private var waitingForCccd = false

    private val gattCallback = object : BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            log("连接状态变化: status=$status, newState=$newState")
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                log("已连接，开始发现服务...")
                gatt.discoverServices()
                mainHandler.post {
                    connectionStatus = "已连接：$currentDeviceName"
                    isConnected = true
                    callback?.onStateChanged()
                }
            } else {
                log("连接断开 (status=$status)")
                mainHandler.post {
                    connectionStatus = "连接断开"
                    isConnected = false
                    isWaterOn = false
                    writeChar = null
                    callback?.onStateChanged()
                    callback?.onWaterStateChanged(false)
                }
            }
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            log("服务发现完成, status=$status, 服务数量=${gatt.services.size}")

            // Log all services and characteristics for debugging
            for (service in gatt.services) {
                log("  服务: ${service.uuid}")
                for (char in service.characteristics) {
                    log("    特征: ${char.uuid} 属性: ${char.properties}")
                }
            }

            val service = gatt.getService(SERVICE_UUID)
            if (service == null) {
                log("ERROR: 未找到目标服务 $SERVICE_UUID")
                mainHandler.post {
                    callback?.onError("未找到水控器服务 (0xF1F0)")
                    disconnect()
                }
                return
            }

            writeChar = service.getCharacteristic(WRITE_UUID)
            val nChar = service.getCharacteristic(NOTIFY_UUID)
            notifyChar = nChar

            log("writeChar: ${writeChar?.uuid} 属性: ${writeChar?.properties}")
            log("notifyChar: ${nChar?.uuid} 属性: ${nChar?.properties}")

            if (writeChar == null || nChar == null) {
                log("ERROR: writeChar或notifyChar为空")
                mainHandler.post {
                    callback?.onError("未找到写入/通知特征值")
                    disconnect()
                }
                return
            }

            // Step 1: Enable notifications via Android API
            val notifyRegistered = gatt.setCharacteristicNotification(nChar, true)
            log("setCharacteristicNotification: $notifyRegistered")

            // Step 2: Write CCCD descriptor
            val cccd = nChar.getDescriptor(CCCD_UUID)
            log("CCCD描述符: ${cccd?.uuid}")
            if (cccd != null) {
                waitingForCccd = true
                // Try indication value (0x0200) instead of notification (0x0100)
                // Some devices use indications even if property says NOTIFY
                val cccdValue = BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                log("写入CCCD值: ${toHex(cccdValue)} (indication)")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val result = gatt.writeDescriptor(cccd, cccdValue)
                    log("writeDescriptor result: $result")
                } else {
                    @Suppress("DEPRECATION")
                    cccd.value = cccdValue
                    @Suppress("DEPRECATION")
                    val result = gatt.writeDescriptor(cccd)
                    log("writeDescriptor result: $result")
                }
                // Handshake will be sent in onDescriptorWrite callback
            } else {
                log("WARNING: 无CCCD描述符, 直接发送握手")
                sendHandshake()
            }
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray
        ) {
            log("<<< onCharacteristicChanged(API33) (${value.size}字节): ${toHex(value)}")
            try {
                handleNotification(value)
            } catch (e: Exception) {
                log("ERROR in handleNotification: ${e.message}")
            }
        }

        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic
        ) {
            val value = characteristic.value ?: run {
                log("<<< onCharacteristicChanged(legacy) value is null!")
                return
            }
            log("<<< onCharacteristicChanged(legacy) (${value.size}字节): ${toHex(value)}")
            try {
                handleNotification(value)
            } catch (e: Exception) {
                log("ERROR in handleNotification: ${e.message}")
            }
        }

        override fun onDescriptorWrite(
            gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int
        ) {
            log("描述符写入完成: uuid=${descriptor.uuid}, status=$status")
            if (waitingForCccd && descriptor.uuid == CCCD_UUID) {
                waitingForCccd = false
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    log("CCCD写入成功, 请求高优先级连接...")
                    try { gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH) } catch (_: Exception) {}
                    log("立即发送握手")
                    sendHandshake()
                } else {
                    log("ERROR: CCD写入失败 status=$status, 仍然尝试发送握手")
                    sendHandshake()
                }
            }
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            log("MTU变更: mtu=$mtu, status=$status")
        }

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int
        ) {
            log("特征写入完成: uuid=${characteristic.uuid}, status=$status")
        }
    }

    // ── Protocol ──────────────────────────────────────────────────────────

    private fun startNotificationTimeout() {
        mainHandler.removeCallbacks(notifTimeout)
        mainHandler.postDelayed(notifTimeout, NOTIFICATION_TIMEOUT_MS)
    }

    private fun handleNotification(data: ByteArray) {
        // Filter AT+ responses (matches HTML behavior)
        if (data.size >= 3 && data[0] == 'A'.code.toByte() && data[1] == 'T'.code.toByte() && data[2] == '+'.code.toByte()) {
            log("忽略AT+响应: ${toHex(data)}")
            return
        }

        if (data.size < 4) {
            log("数据太短(${data.size}字节), 忽略")
            return
        }

        // Normalize: HTML expects byte[3] as command, but raw data may have
        // different offsets depending on how the device sends it.
        var n = data
        val first = n[0].toInt() and 0xFF
        log("原始首字节: 0x${first.toString(16).uppercase()}, 数据: ${toHex(n)}")

        if (first != 0xFD && first != 0x09) {
            log("未知首字节 0x${first.toString(16)}, 忽略")
            return
        }
        if (first == 0x09) {
            n = byteFromInt(0xFD, 0xFD) + n
            log("规范化后: ${toHex(n)}")
        }
        if (n.size < 4) return

        val cmd = n[3].toInt() and 0xFF
        log("命令字节: 0x${cmd.toString(16).uppercase()} (完整数据: ${toHex(n)})")

        when (cmd) {
            0xB0, 0xB1 -> {
                log("收到握手响应(0xB0/B1), 等待500ms后发送开水命令")
                startNotificationTimeout()
                mainHandler.postDelayed({ sendWaterOn() }, 500)
            }

            0xAE -> {
                log("收到认证挑战(0xAE), 开始计算认证响应...")
                startNotificationTimeout()
                Thread {
                    val response = protocolEngine.buildAuthResponse(n, currentDeviceName)
                    if (response != null) {
                        log(">>> 认证响应计算完成: ${toHex(response)}")
                        mainHandler.post {
                            sendRaw(response)
                            log(">>> 已发送认证响应")
                        }
                    } else {
                        log("ERROR: 认证响应计算失败!")
                        mainHandler.post { callback?.onError("认证计算失败") }
                    }
                }.start()
            }

            0xAF -> {
                val result = if (n.size > 5) n[5].toInt() and 0xFF else 0
                log("收到认证结果(0xAF), result=0x${result.toString(16).uppercase()}")
                when (result) {
                    0x55 -> {
                        log("认证成功(0x55), 300ms后发送开水命令")
                        mainHandler.postDelayed({
                            sendWaterOn()
                            mainHandler.post {
                                isWaterOn = true
                                callback?.onWaterStateChanged(true)
                            }
                        }, 300)
                    }
                    0x01, 0x02, 0x04 -> {
                        log("密钥错误(result=0x${result.toString(16)}), 重试 toggle...")
                        mainHandler.postDelayed({
                            sendRaw(buildNtCommand(currentDeviceName, isOff = true))
                        }, 300)
                    }
                    else -> {
                        log("未知认证结果: 0x${result.toString(16)}, 仍然尝试开水")
                        mainHandler.postDelayed({ sendWaterOn() }, 300)
                    }
                }
            }

            0xB2 -> {
                log("开水确认(0xB2)!")
                mainHandler.removeCallbacks(notifTimeout)
                mainHandler.post {
                    isWaterOn = true
                    callback?.onWaterStateChanged(true)
                }
            }

            0xB3 -> {
                log("关水/断开信号(0xB3)")
                mainHandler.removeCallbacks(notifTimeout)
                mainHandler.post {
                    isWaterOn = false
                    callback?.onWaterStateChanged(false)
                }
                sendRaw(byteFromInt(0xFE, 0xFE, 0x09, 0xB3, 0x00, 0x00))
                disconnect()
            }

            0xB4 -> {
                log("关水确认(0xB4)")
                mainHandler.post {
                    isWaterOn = false
                    callback?.onWaterStateChanged(false)
                }
            }

            0xBA -> {
                log("收到0xBA, 回复sr")
                sendRaw(byteFromInt(0xFE, 0xFE, 0x09, 0xBA, 0x00, 0x00))
            }

            0xBC -> {
                log("收到0xBC, 回复or")
                sendRaw(byteFromInt(0xFE, 0xFE, 0x09, 0xBC, 0x00, 0x00))
            }

            0xC8 -> {
                log("ERROR: 水控器拒绝连接(0xC8)")
                mainHandler.post { callback?.onError("水控器拒绝连接") }
                disconnect()
            }

            else -> {
                log("未知命令: 0x${cmd.toString(16).uppercase()}")
            }
        }
    }

    // ── Command builders (pure Kotlin, no JS needed) ──────────────────────

    private fun sendHandshake() {
        val handshake = byteFromInt(0xFE, 0xFE, 0x09, 0xB0, 0x01, 0x01, 0x00, 0x00)
        log(">>> 发送握手: ${toHex(handshake)}")
        startNotificationTimeout()
        sendRaw(handshake)
    }

    private fun sendWaterOn() {
        val cmd = buildNtCommand(currentDeviceName, isOff = false)
        log(">>> 发送开水命令: ${toHex(cmd)}")
        log("    设备名='$currentDeviceName', 末5='${currentDeviceName.takeLast(5)}'")
        sendRaw(cmd)
    }

    private fun sendWaterOff() {
        // HTML: nr = [254, 254, 9, 179, 0, 0] — 固定 B3 命令，不用 buildNtCommand
        val cmd = byteFromInt(0xFE, 0xFE, 0x09, 0xB3, 0x00, 0x00)
        log(">>> 发送关水命令: ${toHex(cmd)}")
        sendRaw(cmd)
    }

    fun toggleWater() {
        if (isWaterOn) {
            log("toggleWater: 当前开水状态, 关水")
            sendWaterOff()
        } else {
            log("toggleWater: 当前关水状态, 重新握手")
            sendHandshake()
        }
    }

    // ── Raw BLE write ─────────────────────────────────────────────────────

    @SuppressLint("MissingPermission")
    private fun sendRaw(cmd: ByteArray) {
        val char = writeChar ?: run {
            log("ERROR: writeChar为空, 无法发送")
            return
        }
        log("BLE写入(${cmd.size}字节): ${toHex(cmd)}")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val result = gatt?.writeCharacteristic(char, cmd, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
            log("writeCharacteristic result: $result")
        } else {
            @Suppress("DEPRECATION")
            char.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            @Suppress("DEPRECATION")
            char.value = cmd
            @Suppress("DEPRECATION")
            val result = gatt?.writeCharacteristic(char)
            log("writeCharacteristic result: $result")
        }
    }

    // ── Protocol helper functions (ported from HTML/JS) ────────────────────

    private fun ne(t: Int): Int = if (t <= 0) 0 else (t % 10) or (ne(t / 10) shl 4)

    private fun byteFromInt(vararg values: Int): ByteArray =
        ByteArray(values.size) { values[it].toByte() }

    private fun crc16(s: String): Int {
        var e = 4119
        for (n in s.indices) {
            e = e xor s[n].code
            for (r in 0 until 8) {
                e = if ((e and 1) == 1) (e shr 1) xor 40961 else (e shr 1)
            }
        }
        return e
    }

    private fun randomNonce(): ByteArray {
        val t = (Math.random() * 9999 + 1).toInt()
        return byteArrayOf(ne(t shr 8).toByte(), ne(t and 0xFF).toByte())
    }

    private fun currentTimestamp(): ByteArray {
        val cal = java.util.Calendar.getInstance()
        return byteArrayOf(
            ne(cal.get(java.util.Calendar.YEAR) % 100).toByte(),
            ne(cal.get(java.util.Calendar.MONTH) + 1).toByte(),
            ne(cal.get(java.util.Calendar.DAY_OF_MONTH)).toByte(),
            ne(cal.get(java.util.Calendar.HOUR_OF_DAY)).toByte(),
            ne(cal.get(java.util.Calendar.MINUTE)).toByte(),
            ne(cal.get(java.util.Calendar.SECOND)).toByte()
        )
    }

    /**
     * Build water-on/off command (0xB2).
     * Equivalent to Nt(name, isOff) in the HTML source.
     */
    private fun buildNtCommand(deviceName: String, isOff: Boolean): ByteArray {
        val nameHash = crc16(deviceName.takeLast(5))
        val flag = if (isOff) 0x0B else 0xFF
        val nonce = randomNonce()
        val ts = currentTimestamp()

        val payload = byteFromInt(
            0x01,                       // fixed
            nameHash and 0xFF,
            (nameHash shr 8) and 0xFF,
            flag,
            0x00,                       // padding
            nonce[0].toInt() and 0xFF, nonce[1].toInt() and 0xFF,
            ts[0].toInt() and 0xFF, ts[1].toInt() and 0xFF, ts[2].toInt() and 0xFF,
            ts[3].toInt() and 0xFF, ts[4].toInt() and 0xFF, ts[5].toInt() and 0xFF,
            0x0F, 0x27, 0x00           // fixed trailer: 15, 39, 0
        )
        return byteFromInt(0xFE, 0xFE, 0x09, 0xB2) + payload
    }

    private fun toHex(bytes: ByteArray): String =
        bytes.joinToString(" ") { String.format("%02X", it.toInt() and 0xFF) }
}
