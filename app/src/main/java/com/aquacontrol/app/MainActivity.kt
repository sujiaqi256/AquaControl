package com.aquacontrol.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.core.app.ActivityCompat
import com.aquacontrol.app.ui.theme.AquaControlTheme

class MainActivity : ComponentActivity() {

    private lateinit var protocolEngine: WaterProtocolEngine
    private lateinit var bleManager: WaterBleManager

    // Compose-observable state
    val connectionStatus = mutableStateOf("未连接")
    val isConnected = mutableStateOf(false)
    val isWaterOn = mutableStateOf(false)
    val isScanning = mutableStateOf(false)
    val scanResults = mutableStateListOf<android.bluetooth.BluetoothDevice>()
    val errorMessage = mutableStateOf("")
    val logs = mutableStateListOf<String>()

    // Voice
    private var speechRecognizer: SpeechRecognizer? = null
    val voiceText = mutableStateOf("")
    val isListening = mutableStateOf(false)
    private var pendingWaterOff = false

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        if (perms.all { it.value }) bleManager.startScan()
        else toast("需要蓝牙权限")
    }

    private val audioPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startVoiceListening() else toast("需要麦克风权限")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        protocolEngine = WaterProtocolEngine(this)
        bleManager = WaterBleManager(this, protocolEngine)
        bleManager.callback = object : WaterBleManager.WaterBleCallback {
            override fun onStateChanged() {
                runOnUiThread {
                    connectionStatus.value = bleManager.connectionStatus
                    isConnected.value = bleManager.isConnected
                    isScanning.value = bleManager.isScanning
                    isWaterOn.value = bleManager.isWaterOn
                }
            }

            override fun onDeviceFound(device: android.bluetooth.BluetoothDevice) {
                runOnUiThread {
                    if (scanResults.none { it.address == device.address }) {
                        scanResults.add(device)
                    }
                }
            }

            override fun onError(message: String) {
                runOnUiThread {
                    errorMessage.value = message
                    toast(message)
                }
            }

            override fun onWaterStateChanged(isOn: Boolean) {
                runOnUiThread {
                    isWaterOn.value = isOn
                    toast(if (isOn) "热水已开启" else "热水已关闭")
                }
            }

            override fun onLog(message: String) {
                runOnUiThread {
                    logs.add(message)
                    if (logs.size > 100) logs.removeAt(0)
                }
            }
        }

        initSpeechRecognizer()

        setContent {
            AquaControlTheme {
                AppNavigation(
                    onToggleWater = { bleManager.toggleWater() },
                    onToggleVoice = { toggleVoice() },
                    onDisconnect = { bleManager.disconnect() },
                    onScan = {
                        errorMessage.value = ""
                        scanResults.clear()
                        if (bleManager.hasPermissions()) {
                            bleManager.startScan()
                        } else {
                            permissionLauncher.launch(
                                arrayOf(
                                    Manifest.permission.BLUETOOTH_SCAN,
                                    Manifest.permission.BLUETOOTH_CONNECT,
                                    Manifest.permission.ACCESS_FINE_LOCATION
                                )
                            )
                        }
                    }
                )
            }
        }
    }

    fun connectDevice(device: android.bluetooth.BluetoothDevice) {
        bleManager.connectDevice(device)
    }

    // ── Voice Recognition ─────────────────────────────────────────────────

    private fun initSpeechRecognizer() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) return
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onResults(results: Bundle) {
                    val text = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: return
                    voiceText.value = text
                    isListening.value = false
                    handleVoiceCommand(text)
                }
                override fun onError(error: Int) { isListening.value = false }
                override fun onReadyForSpeech(p: Bundle) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(v: Float) {}
                override fun onBufferReceived(b: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onPartialResults(p: Bundle) {}
                override fun onEvent(t: Int, p: Bundle?) {}
            })
        }
    }

    private fun toggleVoice() {
        if (isListening.value) {
            speechRecognizer?.stopListening()
            isListening.value = false
        } else {
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED
            ) {
                audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                return
            }
            startVoiceListening()
        }
    }

    private fun startVoiceListening() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        isListening.value = true
        speechRecognizer?.startListening(intent)
    }

    private fun handleVoiceCommand(text: String) {
        when {
            text.contains("开水") || text.contains("开热水") -> {
                if (!isWaterOn.value) {
                    bleManager.toggleWater()
                    toast("语音：开启热水")
                }
                pendingWaterOff = false
            }
            text.contains("关水") || text.contains("关热水") -> {
                if (!pendingWaterOff) {
                    pendingWaterOff = true
                    toast("请再说一次「关水」确认")
                } else {
                    if (isWaterOn.value) bleManager.toggleWater()
                    pendingWaterOff = false
                }
            }
            else -> {
                pendingWaterOff = false
                toast("未识别：$text")
            }
        }
    }

    // ── Utilities ─────────────────────────────────────────────────────────

    private fun toast(msg: String) = runOnUiThread {
        Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
    }

    override fun onDestroy() {
        super.onDestroy()
        bleManager.disconnect()
        protocolEngine.destroy()
        speechRecognizer?.destroy()
    }
}
