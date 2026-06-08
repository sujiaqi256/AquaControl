package com.aquacontrol.app

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import com.aquacontrol.app.ui.theme.*

@Composable
fun HomeScreen(
    onGoMusic: () -> Unit,
    onToggleWater: () -> Unit,
    onToggleVoice: () -> Unit,
    onDisconnect: () -> Unit,
    onScan: () -> Unit
) {
    // 从 MainActivity 获取状态
    val activity = LocalContext.current as? MainActivity ?: return
    val connectionStatus by activity.connectionStatus
    val isConnected by activity.isConnected
    val isWaterOn by activity.isWaterOn
    val isScanning by activity.isScanning
    val voiceText by activity.voiceText
    val isListening by activity.isListening
    val errorMessage by activity.errorMessage
    val scanResults = activity.scanResults
    val logs = activity.logs

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(GradientStart, GradientMiddle, GradientEnd)
                )
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(16.dp))

            // 标题
            Text(
                "AquaControl",
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
            Text(
                "宿舍热水智能控制",
                fontSize = 14.sp,
                color = Color.White.copy(alpha = 0.7f)
            )
            Spacer(Modifier.height(20.dp))

            // 状态卡片
            StatusCard(
                isConnected = isConnected,
                connectionStatus = connectionStatus
            )

            // 错误信息
            if (errorMessage.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                ErrorCard(errorMessage)
            }

            Spacer(Modifier.height(32.dp))

            if (isConnected) {
                // 已连接状态
                ConnectedContent(
                    isWaterOn = isWaterOn,
                    isListening = isListening,
                    voiceText = voiceText,
                    onToggleWater = onToggleWater,
                    onToggleVoice = onToggleVoice,
                    onDisconnect = onDisconnect,
                    onGoMusic = onGoMusic
                )
            } else {
                // 未连接状态
                DisconnectedContent(
                    isScanning = isScanning,
                    scanResults = scanResults,
                    onScan = onScan,
                    onConnect = { activity.connectDevice(it) }
                )
            }

            // 调试日志
            Spacer(Modifier.height(12.dp))
            DebugLogSection(logs)
        }
    }
}

@Composable
private fun StatusCard(isConnected: Boolean, connectionStatus: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (isConnected) SuccessGreen else Color.White.copy(alpha = 0.15f)
        ),
        shape = RoundedCornerShape(16.dp)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                if (isConnected) Icons.Default.CheckCircle else Icons.Default.Warning,
                contentDescription = null,
                tint = Color.White
            )
            Spacer(Modifier.width(12.dp))
            Text(
                connectionStatus,
                color = Color.White,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun ErrorCard(errorMessage: String) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = ErrorRed.copy(alpha = 0.8f)
        ),
        shape = RoundedCornerShape(12.dp)
    ) {
        Text(
            errorMessage,
            color = Color.White,
            modifier = Modifier.padding(12.dp),
            fontSize = 13.sp
        )
    }
}

@Composable
private fun ConnectedContent(
    isWaterOn: Boolean,
    isListening: Boolean,
    voiceText: String,
    onToggleWater: () -> Unit,
    onToggleVoice: () -> Unit,
    onDisconnect: () -> Unit,
    onGoMusic: () -> Unit
) {
    // 热水按钮
    WaterButton(isOn = isWaterOn, onClick = onToggleWater)
    Spacer(Modifier.height(24.dp))

    // 语音控制按钮
    VoiceButton(isListening = isListening, onClick = onToggleVoice)
    if (voiceText.isNotEmpty()) {
        Spacer(Modifier.height(12.dp))
        Card(
            colors = CardDefaults.cardColors(
                containerColor = Color.White.copy(alpha = 0.15f)
            ),
            shape = RoundedCornerShape(12.dp)
        ) {
            Text(
                "「$voiceText」",
                color = Color.White,
                modifier = Modifier.padding(12.dp),
                fontSize = 14.sp
            )
        }
    }

    Spacer(Modifier.height(16.dp))

    // 操作按钮
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(
            onClick = onDisconnect,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
        ) {
            Text("断开连接")
        }
        Button(
            onClick = onGoMusic,
            colors = ButtonDefaults.buttonColors(containerColor = AquaSecondary)
        ) {
            Icon(Icons.Default.MusicNote, contentDescription = null)
            Spacer(Modifier.width(4.dp))
            Text("音乐")
        }
    }
}

@Composable
private fun DisconnectedContent(
    isScanning: Boolean,
    scanResults: List<android.bluetooth.BluetoothDevice>,
    onScan: () -> Unit,
    onConnect: (android.bluetooth.BluetoothDevice) -> Unit
) {
    // 扫描按钮
    Button(
        onClick = onScan,
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp),
        colors = ButtonDefaults.buttonColors(containerColor = AquaPrimary),
        shape = RoundedCornerShape(16.dp)
    ) {
        Icon(Icons.Default.Bluetooth, contentDescription = null, tint = Color.White)
        Spacer(Modifier.width(8.dp))
        Text(
            if (isScanning) "扫描中..." else "扫描热水器设备",
            color = Color.White,
            fontSize = 16.sp
        )
    }

    Spacer(Modifier.height(8.dp))

    // 设备列表
    if (scanResults.isNotEmpty()) {
        Text("发现设备：", color = Color.White, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(8.dp))
        LazyColumn(modifier = Modifier.fillMaxWidth()) {
            itemsIndexed(scanResults) { _, device ->
                DeviceCard(device = device, onClick = { onConnect(device) })
            }
        }
    }
}

@Composable
private fun DeviceCard(
    device: android.bluetooth.BluetoothDevice,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        onClick = onClick,
        colors = CardDefaults.cardColors(
            containerColor = Color.White.copy(alpha = 0.15f)
        ),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Default.Bluetooth,
                contentDescription = null,
                tint = AquaPrimary
            )
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    device.name ?: "未知设备",
                    color = Color.White,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    device.address,
                    color = Color.White.copy(alpha = 0.6f),
                    fontSize = 12.sp
                )
            }
        }
    }
}

@Composable
private fun WaterButton(isOn: Boolean, onClick: () -> Unit) {
    val infiniteTransition = rememberInfiniteTransition(label = "wave")
    val scale by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (isOn) 1.08f else 1f,
        animationSpec = infiniteRepeatable(
            tween(800, easing = FastOutSlowInEasing),
            RepeatMode.Reverse
        ),
        label = "scale"
    )
    val alpha by infiniteTransition.animateFloat(
        initialValue = 0.3f,
        targetValue = if (isOn) 0f else 0.3f,
        animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse),
        label = "alpha"
    )

    Box(contentAlignment = Alignment.Center) {
        if (isOn) {
            Box(
                modifier = Modifier
                    .size(200.dp)
                    .scale(scale)
                    .clip(CircleShape)
                    .background(AquaPrimary.copy(alpha = alpha))
            )
        }
        Box(
            modifier = Modifier
                .size(160.dp)
                .clip(CircleShape)
                .background(
                    if (isOn) Brush.radialGradient(listOf(AquaPrimary, AquaPrimaryDark))
                    else Brush.radialGradient(listOf(Color(0xFF546E7A), Color(0xFF263238)))
                )
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    if (isOn) "🚿" else "🚫",
                    fontSize = 44.sp
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    if (isOn) "热水中" else "已关闭",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
            }
        }
    }
}

@Composable
private fun VoiceButton(isListening: Boolean, onClick: () -> Unit) {
    val infiniteTransition = rememberInfiniteTransition(label = "voice")
    val scale by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (isListening) 1.2f else 1f,
        animationSpec = infiniteRepeatable(tween(600), RepeatMode.Reverse),
        label = "voiceScale"
    )

    Button(
        onClick = onClick,
        modifier = Modifier.scale(if (isListening) scale else 1f),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (isListening) ErrorRed else AquaSecondary
        ),
        shape = RoundedCornerShape(50)
    ) {
        Icon(
            if (isListening) Icons.Default.MicOff else Icons.Default.Mic,
            contentDescription = null,
            tint = Color.White
        )
        Spacer(Modifier.width(8.dp))
        Text(
            if (isListening) "聆听中..." else "语音控制",
            color = Color.White
        )
    }
}

@Composable
private fun DebugLogSection(logs: List<String>) {
    var showLogs by remember { mutableStateOf(false) }

    TextButton(onClick = { showLogs = !showLogs }) {
        Text(
            if (showLogs) "隐藏日志" else "显示日志",
            color = Color.White.copy(alpha = 0.6f),
            fontSize = 12.sp
        )
    }

    if (showLogs && logs.isNotEmpty()) {
        Card(
            colors = CardDefaults.cardColors(
                containerColor = Color.Black.copy(alpha = 0.5f)
            ),
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 200.dp)
        ) {
            LazyColumn(modifier = Modifier.padding(8.dp)) {
                itemsIndexed(logs) { _, logLine ->
                    Text(
                        logLine,
                        color = Color(0xFF81C784),
                        fontSize = 10.sp,
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                        lineHeight = 14.sp
                    )
                }
            }
        }
    }
}
