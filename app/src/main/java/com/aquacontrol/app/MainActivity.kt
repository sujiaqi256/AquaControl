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
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private lateinit var protocolEngine: WaterProtocolEngine
    private lateinit var bleManager: WaterBleManager

    // Compose-observable state
    private val _connectionStatus = mutableStateOf("未连接")
    private val _isConnected = mutableStateOf(false)
    private val _isWaterOn = mutableStateOf(false)
    private val _isScanning = mutableStateOf(false)
    private val _scanResults = mutableStateListOf<android.bluetooth.BluetoothDevice>()
    private val _errorMessage = mutableStateOf("")
    private val _logs = mutableStateListOf<String>()

    // Voice
    private var speechRecognizer: SpeechRecognizer? = null
    private val _voiceText = mutableStateOf("")
    private val _isListening = mutableStateOf(false)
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
                    _connectionStatus.value = bleManager.connectionStatus
                    _isConnected.value = bleManager.isConnected
                    _isScanning.value = bleManager.isScanning
                    _isWaterOn.value = bleManager.isWaterOn
                }
            }

            override fun onDeviceFound(device: android.bluetooth.BluetoothDevice) {
                runOnUiThread {
                    if (_scanResults.none { it.address == device.address }) {
                        _scanResults.add(device)
                    }
                }
            }

            override fun onError(message: String) {
                runOnUiThread {
                    _errorMessage.value = message
                    toast(message)
                }
            }

            override fun onWaterStateChanged(isOn: Boolean) {
                runOnUiThread {
                    _isWaterOn.value = isOn
                    toast(if (isOn) "热水已开启" else "热水已关闭")
                }
            }

            override fun onLog(message: String) {
                runOnUiThread {
                    _logs.add(message)
                    if (_logs.size > 100) _logs.removeAt(0)
                }
            }
        }

        initSpeechRecognizer()
        setContent { MaterialTheme { AppNavigation() } }
    }

    // ── Navigation ────────────────────────────────────────────────────────

    @Composable
    fun AppNavigation() {
        val navController = rememberNavController()
        val musicVm: MusicViewModel = viewModel()
        NavHost(navController, startDestination = "home") {
            composable("home") { HomeScreen(onGoMusic = { navController.navigate("music") }) }
            composable("music") {
                MusicScreen(
                    vm = musicVm,
                    onBack = { navController.popBackStack() },
                    onSearch = { navController.navigate("search") }
                )
            }
            composable("search") {
                SearchScreen(
                    vm = musicVm,
                    onBack = { navController.popBackStack() }
                )
            }
        }
    }

    // ── Home Screen ───────────────────────────────────────────────────────

    @Composable
    fun HomeScreen(onGoMusic: () -> Unit) {
        val status by _connectionStatus
        val connected by _isConnected
        val waterOn by _isWaterOn
        val scanning by _isScanning
        val voice by _voiceText
        val listening by _isListening
        val error by _errorMessage

        Box(modifier = Modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(Color(0xFF1A237E), Color(0xFF283593), Color(0xFF1565C0)))
        )) {
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(16.dp))
                Text("AquaControl", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Text("宿舍热水智能控制", fontSize = 14.sp, color = Color.White.copy(alpha = 0.7f))
                Spacer(Modifier.height(20.dp))

                // Status card
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = if (connected) Color(0xFF4CAF50) else Color.White.copy(alpha = 0.15f)
                    ),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            if (connected) Icons.Default.CheckCircle else Icons.Default.Warning,
                            contentDescription = null, tint = Color.White
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(status, color = Color.White, fontWeight = FontWeight.Medium)
                    }
                }

                // Error display
                if (error.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFFE53935).copy(alpha = 0.8f)),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(error, color = Color.White, modifier = Modifier.padding(12.dp), fontSize = 13.sp)
                    }
                }

                Spacer(Modifier.height(32.dp))

                if (connected) {
                    // Water control
                    WaterButton(isOn = waterOn, onClick = { bleManager.toggleWater() })
                    Spacer(Modifier.height(24.dp))

                    // Voice control
                    VoiceButton(isListening = listening, onClick = { toggleVoice() })
                    if (voice.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.15f)),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("「$voice」", color = Color.White, modifier = Modifier.padding(12.dp), fontSize = 14.sp)
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(
                            onClick = { bleManager.disconnect() },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                        ) { Text("断开连接") }
                        Button(
                            onClick = onGoMusic,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7E57C2))
                        ) {
                            Icon(Icons.Default.MusicNote, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("音乐")
                        }
                    }
                } else {
                    // Scan button
                    Button(
                        onClick = {
                            _errorMessage.value = ""
                            _scanResults.clear()
                            if (bleManager.hasPermissions()) bleManager.startScan()
                            else permissionLauncher.launch(arrayOf(
                                Manifest.permission.BLUETOOTH_SCAN,
                                Manifest.permission.BLUETOOTH_CONNECT,
                                Manifest.permission.ACCESS_FINE_LOCATION
                            ))
                        },
                        modifier = Modifier.fillMaxWidth().height(56.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF42A5F5)),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Icon(Icons.Default.Bluetooth, contentDescription = null, tint = Color.White)
                        Spacer(Modifier.width(8.dp))
                        Text(if (scanning) "扫描中..." else "扫描热水器设备", color = Color.White, fontSize = 16.sp)
                    }

                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onGoMusic,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                    ) {
                        Icon(Icons.Default.MusicNote, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("音乐播放器")
                    }

                    Spacer(Modifier.height(16.dp))

                    // Device list
                    if (_scanResults.isNotEmpty()) {
                        Text("发现设备：", color = Color.White, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(8.dp))
                        LazyColumn(modifier = Modifier.fillMaxWidth()) {
                            itemsIndexed(_scanResults) { _, device ->
                                Card(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                    onClick = { bleManager.connectDevice(device) },
                                    colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.15f)),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(16.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Default.Bluetooth, contentDescription = null, tint = Color(0xFF42A5F5))
                                        Spacer(Modifier.width(12.dp))
                                        Column {
                                            Text(device.name ?: "未知设备", color = Color.White, fontWeight = FontWeight.Medium)
                                            Text(device.address, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Debug logs (always visible at bottom)
                Spacer(Modifier.height(12.dp))
                var showLogs by remember { mutableStateOf(false) }
                TextButton(onClick = { showLogs = !showLogs }) {
                    Text(if (showLogs) "隐藏日志" else "显示日志", color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp)
                }
                if (showLogs && _logs.isNotEmpty()) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color.Black.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(max = 200.dp)
                    ) {
                        LazyColumn(modifier = Modifier.padding(8.dp)) {
                            itemsIndexed(_logs) { _, logLine ->
                                Text(logLine, color = Color(0xFF81C784), fontSize = 10.sp,
                                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                                    lineHeight = 14.sp)
                            }
                        }
                    }
                }
            }
        }
    }

    // ── Water Button ──────────────────────────────────────────────────────

    @Composable
    fun WaterButton(isOn: Boolean, onClick: () -> Unit) {
        val infiniteTransition = rememberInfiniteTransition(label = "wave")
        val scale by infiniteTransition.animateFloat(
            initialValue = 1f, targetValue = if (isOn) 1.08f else 1f,
            animationSpec = infiniteRepeatable(tween(800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "scale"
        )
        val alpha by infiniteTransition.animateFloat(
            initialValue = 0.3f, targetValue = if (isOn) 0f else 0.3f,
            animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse),
            label = "alpha"
        )
        Box(contentAlignment = Alignment.Center) {
            if (isOn) {
                Box(modifier = Modifier.size(200.dp).scale(scale).clip(CircleShape)
                    .background(Color(0xFF42A5F5).copy(alpha = alpha)))
            }
            Box(
                modifier = Modifier.size(160.dp).clip(CircleShape)
                    .background(
                        if (isOn) Brush.radialGradient(listOf(Color(0xFF42A5F5), Color(0xFF1565C0)))
                        else Brush.radialGradient(listOf(Color(0xFF546E7A), Color(0xFF263238)))
                    )
                    .clickable(onClick = onClick),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (isOn) "🚿" else "🚫", fontSize = 44.sp)
                    Spacer(Modifier.height(6.dp))
                    Text(if (isOn) "热水中" else "已关闭", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
            }
        }
    }

    // ── Voice Button ──────────────────────────────────────────────────────

    @Composable
    fun VoiceButton(isListening: Boolean, onClick: () -> Unit) {
        val infiniteTransition = rememberInfiniteTransition(label = "voice")
        val scale by infiniteTransition.animateFloat(
            initialValue = 1f, targetValue = if (isListening) 1.2f else 1f,
            animationSpec = infiniteRepeatable(tween(600), RepeatMode.Reverse),
            label = "voiceScale"
        )
        Button(
            onClick = onClick,
            modifier = Modifier.scale(if (isListening) scale else 1f),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (isListening) Color(0xFFE53935) else Color(0xFF7E57C2)
            ),
            shape = RoundedCornerShape(50)
        ) {
            Icon(if (isListening) Icons.Default.MicOff else Icons.Default.Mic, contentDescription = null, tint = Color.White)
            Spacer(Modifier.width(8.dp))
            Text(if (isListening) "聆听中..." else "语音控制", color = Color.White)
        }
    }

    // ── Voice Recognition ─────────────────────────────────────────────────

    private fun initSpeechRecognizer() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) return
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onResults(results: Bundle) {
                    val text = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: return
                    _voiceText.value = text
                    _isListening.value = false
                    handleVoiceCommand(text)
                }
                override fun onError(error: Int) { _isListening.value = false }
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
        if (_isListening.value) {
            speechRecognizer?.stopListening()
            _isListening.value = false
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
        _isListening.value = true
        speechRecognizer?.startListening(intent)
    }

    private fun handleVoiceCommand(text: String) {
        when {
            text.contains("开水") || text.contains("开热水") -> {
                if (!_isWaterOn.value) {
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
                    if (_isWaterOn.value) bleManager.toggleWater()
                    pendingWaterOff = false
                }
            }
            else -> {
                pendingWaterOff = false
                toast("未识别：$text")
            }
        }
    }

    // ── Music Screen (unchanged) ──────────────────────────────────────────

    @Composable
    fun MusicScreen(vm: MusicViewModel, onBack: () -> Unit, onSearch: () -> Unit = {}) {
        val state by vm.state.collectAsState()
        val drawerState = rememberDrawerState(DrawerValue.Closed)
        val scope = rememberCoroutineScope()
        var showImport by remember { mutableStateOf(false) }
        var importName by remember { mutableStateOf("") }
        var importText by remember { mutableStateOf("") }
        var showPlayer by remember { mutableStateOf(false) }

        ModalNavigationDrawer(drawerState = drawerState, drawerContent = {
            ModalDrawerSheet(drawerContainerColor = Color(0xFF1A1A2E), modifier = Modifier.width(280.dp)) {
                Spacer(Modifier.height(24.dp))
                Text("我的歌单", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 20.dp))
                Spacer(Modifier.height(12.dp))
                LazyColumn {
                    itemsIndexed(state.playlists) { _, playlist ->
                        val isSelected = playlist.id == (state.currentPlaylist?.id ?: "")
                        Row(modifier = Modifier.fillMaxWidth()
                            .background(if (isSelected) Color.White.copy(alpha = 0.1f) else Color.Transparent)
                            .clickable { vm.selectPlaylist(playlist.id); scope.launch { drawerState.close() } }
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.QueueMusic, contentDescription = null,
                                tint = if (isSelected) Color(0xFF42A5F5) else Color.White.copy(alpha = 0.6f))
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(playlist.name, color = if (isSelected) Color(0xFF42A5F5) else Color.White,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${playlist.songs.size}首", color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp)
                            }
                            IconButton(onClick = { vm.deletePlaylist(playlist.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "删除",
                                    tint = Color.White.copy(alpha = 0.4f), modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                    item {
                        Row(modifier = Modifier.fillMaxWidth()
                            .clickable { showImport = true }
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Add, contentDescription = null, tint = Color(0xFF42A5F5))
                            Spacer(Modifier.width(12.dp))
                            Text("导入新歌单", color = Color(0xFF42A5F5))
                        }
                    }
                }
            }
        }) {
            Box(modifier = Modifier.fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF1A1A2E), Color(0xFF16213E), Color(0xFF0F3460))))) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "返回", tint = Color.White) }
                        IconButton(onClick = { scope.launch { drawerState.open() } }) { Icon(Icons.Default.Menu, contentDescription = "歌单", tint = Color.White) }
                        Text(state.currentPlaylist?.name ?: "音乐播放器", color = Color.White, fontSize = 18.sp,
                            fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        IconButton(onClick = { showImport = true }) { Icon(Icons.Default.Add, contentDescription = "导入", tint = Color.White) }
                        IconButton(onClick = onSearch) { Icon(Icons.Default.Search, contentDescription = "搜索", tint = Color.White) }
                    }
                    val songs = state.currentPlaylist?.songs ?: emptyList()
                    if (songs.isEmpty()) {
                        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Default.MusicNote, contentDescription = null,
                                    tint = Color.White.copy(alpha = 0.3f), modifier = Modifier.size(72.dp))
                                Spacer(Modifier.height(12.dp))
                                Text("点左上角菜单选择歌单，或点 + 导入",
                                    color = Color.White.copy(alpha = 0.5f), fontSize = 14.sp)
                            }
                        }
                    } else {
                        LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()
                            .padding(bottom = if (state.currentSong != null) 72.dp else 0.dp)) {
                            itemsIndexed(songs) { index, song ->
                                val isCurrent = index == state.currentIndex
                                val isFav = state.favorites.contains(song.id)
                                Row(modifier = Modifier.fillMaxWidth()
                                    .background(if (isCurrent) Color.White.copy(alpha = 0.1f) else Color.Transparent)
                                    .clickable { vm.play(index) }
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Box(modifier = Modifier.size(48.dp).clip(RoundedCornerShape(8.dp))
                                        .background(Color.White.copy(alpha = 0.1f)),
                                        contentAlignment = Alignment.Center) {
                                        if (song.coverUrl.isNotEmpty()) AsyncImage(model = song.coverUrl, contentDescription = null,
                                            modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                        else Text("${index + 1}", color = Color.White.copy(alpha = 0.5f), fontSize = 14.sp)
                                        if (isCurrent && state.isPlaying) Box(modifier = Modifier.fillMaxSize()
                                            .background(Color.Black.copy(alpha = 0.4f)), contentAlignment = Alignment.Center) {
                                            Icon(Icons.Default.VolumeUp, contentDescription = null,
                                                tint = Color(0xFF42A5F5), modifier = Modifier.size(20.dp))
                                        }
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(song.title, color = if (isCurrent) Color(0xFF42A5F5) else Color.White,
                                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(song.artist, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    IconButton(onClick = { vm.toggleFavorite(song.id) }) {
                                        Icon(if (isFav) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                            contentDescription = "收藏",
                                            tint = if (isFav) Color(0xFFE91E63) else Color.White.copy(alpha = 0.4f),
                                            modifier = Modifier.size(20.dp))
                                    }
                                }
                            }
                        }
                    }
                }
                state.currentSong?.let { song ->
                    Card(modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter).clickable { showPlayer = true },
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E3A5F)),
                        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)) {
                        Column {
                            LinearProgressIndicator(progress = { state.progress },
                                modifier = Modifier.fillMaxWidth().height(2.dp),
                                color = Color(0xFF42A5F5), trackColor = Color.White.copy(alpha = 0.1f))
                            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Box(modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp))
                                    .background(Color.White.copy(alpha = 0.1f)), contentAlignment = Alignment.Center) {
                                    if (song.coverUrl.isNotEmpty()) AsyncImage(model = song.coverUrl, contentDescription = null,
                                        modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                    else Icon(Icons.Default.MusicNote, contentDescription = null,
                                        tint = Color.White.copy(alpha = 0.5f))
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(song.title, color = Color.White, fontWeight = FontWeight.Medium,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                                    Text(song.artist, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                IconButton(onClick = { vm.previous() }) {
                                    Icon(Icons.Default.SkipPrevious, contentDescription = null, tint = Color.White)
                                }
                                IconButton(onClick = { if (state.isPlaying) vm.pause() else vm.resume() }) {
                                    Icon(if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                        contentDescription = null, tint = Color.White)
                                }
                                IconButton(onClick = { vm.next() }) {
                                    Icon(Icons.Default.SkipNext, contentDescription = null, tint = Color.White)
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showPlayer) {
            state.currentSong?.let { song ->
                AlertDialog(onDismissRequest = { showPlayer = false }, containerColor = Color(0xFF1A1A2E),
                    title = null, text = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                            Box(modifier = Modifier.size(160.dp).clip(RoundedCornerShape(16.dp))
                                .background(Color.White.copy(alpha = 0.1f)), contentAlignment = Alignment.Center) {
                                if (song.coverUrl.isNotEmpty()) AsyncImage(model = song.coverUrl, contentDescription = null,
                                    modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                else Icon(Icons.Default.MusicNote, contentDescription = null,
                                    tint = Color.White.copy(alpha = 0.4f), modifier = Modifier.size(64.dp))
                            }
                            Spacer(Modifier.height(16.dp))
                            Text(song.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(song.artist, color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp)
                            Spacer(Modifier.height(16.dp))
                            val sliderInteraction = remember { MutableInteractionSource() }
                            LaunchedEffect(sliderInteraction) {
                                sliderInteraction.interactions.collect { interaction ->
                                    when (interaction) {
                                        is DragInteraction.Start -> vm.onSeekStart()
                                        is DragInteraction.Stop -> vm.onSeekEnd()
                                        is DragInteraction.Cancel -> vm.onSeekEnd()
                                    }
                                }
                            }
                            Slider(
                                value = state.progress,
                                onValueChange = { vm.seekTo(it) },
                                interactionSource = sliderInteraction,
                                modifier = Modifier.fillMaxWidth(),
                                colors = SliderDefaults.colors(thumbColor = Color(0xFF42A5F5), activeTrackColor = Color(0xFF42A5F5))
                            )
                            // 时间显示
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                val currentMin = state.currentPosition / 1000 / 60
                                val currentSec = state.currentPosition / 1000 % 60
                                val totalMin = state.totalDuration / 1000 / 60
                                val totalSec = state.totalDuration / 1000 % 60
                                Text(
                                    "%d:%02d".format(currentMin, currentSec),
                                    color = Color.White.copy(alpha = 0.7f),
                                    fontSize = 12.sp
                                )
                                Text(
                                    "%d:%02d".format(totalMin, totalSec),
                                    color = Color.White.copy(alpha = 0.7f),
                                    fontSize = 12.sp
                                )
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { vm.previous() }) {
                                    Icon(Icons.Default.SkipPrevious, contentDescription = null, tint = Color.White, modifier = Modifier.size(40.dp))
                                }
                                Box(modifier = Modifier.size(60.dp).clip(CircleShape).background(Color(0xFF42A5F5))
                                    .clickable { if (state.isPlaying) vm.pause() else vm.resume() },
                                    contentAlignment = Alignment.Center) {
                                    Icon(if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                        contentDescription = null, tint = Color.White, modifier = Modifier.size(36.dp))
                                }
                                IconButton(onClick = { vm.next() }) {
                                    Icon(Icons.Default.SkipNext, contentDescription = null, tint = Color.White, modifier = Modifier.size(40.dp))
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.VolumeDown, contentDescription = null,
                                    tint = Color.White.copy(alpha = 0.6f))
                                Slider(value = state.volume, onValueChange = { vm.setVolume(it) },
                                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                                    colors = SliderDefaults.colors(thumbColor = Color(0xFF7E57C2), activeTrackColor = Color(0xFF7E57C2)))
                                Icon(Icons.Default.VolumeUp, contentDescription = null,
                                    tint = Color.White.copy(alpha = 0.6f))
                            }
                        }
                    },
                    confirmButton = { TextButton(onClick = { showPlayer = false }) { Text("关闭", color = Color.White) } })
            }
        }

        if (showImport) {
            AlertDialog(onDismissRequest = { showImport = false }, containerColor = Color(0xFF1A1A2E),
                title = { Text("导入歌单", color = Color.White) }, text = {
                    Column {
                        OutlinedTextField(value = importName, onValueChange = { importName = it },
                            label = { Text("歌单名称") }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedLabelColor = Color(0xFF42A5F5), focusedBorderColor = Color(0xFF42A5F5)))
                        Spacer(Modifier.height(8.dp))
                        Text("JSON格式：[{\"id\":\"1\",\"title\":\"歌名\",\"artist\":\"歌手\",\"coverUrl\":\"\",\"audioPath\":\"文件路径\"}]",
                            fontSize = 10.sp, color = Color.Gray)
                        Spacer(Modifier.height(4.dp))
                        OutlinedTextField(value = importText, onValueChange = { importText = it },
                            label = { Text("粘贴 JSON") },
                            modifier = Modifier.fillMaxWidth().height(140.dp), maxLines = 8,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedLabelColor = Color(0xFF42A5F5), focusedBorderColor = Color(0xFF42A5F5)))
                    }
                }, confirmButton = {
                    TextButton(onClick = {
                        val name = importName.ifEmpty { "歌单${state.playlists.size + 1}" }
                        val ok = vm.importPlaylist(name, importText)
                        toast(if (ok) "导入成功！" else "JSON格式有误")
                        if (ok) { showImport = false; importName = ""; importText = "" }
                    }) { Text("导入", color = Color(0xFF42A5F5)) }
                }, dismissButton = {
                    TextButton(onClick = { showImport = false }) { Text("取消", color = Color.Gray) }
                })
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
