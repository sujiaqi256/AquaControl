package com.aquacontrol.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.aquacontrol.app.ui.theme.*

// ─────────────────────────────────────────────────────────────────────────────
// SearchScreen  —  在线搜索（汽水音乐 + QQ音乐 风格）
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun SearchScreen(
    vm: MusicViewModel,
    onBack: () -> Unit
) {
    val state by vm.state.collectAsState()
    var inputKeyword by remember { mutableStateOf(state.searchKeyword) }
    var showServerSettings by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MusicBg)
            .statusBarsPadding()
    ) {
        // ── 顶部搜索栏 ────────────────────────────────────────────────
        SearchTopBar(
            keyword = inputKeyword,
            onKeywordChange = { inputKeyword = it },
            onSearch = {
                focusManager.clearFocus()
                vm.search(inputKeyword)
            },
            onBack = onBack,
            onSettings = { showServerSettings = !showServerSettings },
            focusRequester = focusRequester,
            enabled = state.serverUrl.isNotEmpty()
        )

        // ── 服务器配置（可折叠） ──────────────────────────────────────
        if (showServerSettings || state.serverUrl.isEmpty()) {
            ServerSettingsCard(
                currentSearchServer = state.serverUrl,
                onSave = { search, url ->
                    vm.setServerUrl(search, url)
                    showServerSettings = false
                }
            )
        }

        // ── 搜索结果 / 空状态 ─────────────────────────────────────────
        Box(modifier = Modifier.weight(1f)) {
            when {
                state.isSearching -> SearchLoading()
                state.searchResults.isNotEmpty() -> {
                    SearchResultList(
                        results = state.searchResults,
                        onPlay = { vm.playSearchResult(it) },
                        onLoadMore = { vm.loadMoreSearchResults() }
                    )
                }
                inputKeyword.isNotEmpty() && !state.isSearching -> EmptySearchResult()
                else -> SearchHint()
            }
        }
    }
}

// ── 顶部搜索栏 ────────────────────────────────────────────────────────────────

@Composable
private fun SearchTopBar(
    keyword: String,
    onKeywordChange: (String) -> Unit,
    onSearch: () -> Unit,
    onBack: () -> Unit,
    onSettings: () -> Unit,
    focusRequester: FocusRequester,
    enabled: Boolean
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 返回
        IconButton(onClick = onBack) {
            Icon(
                Icons.Default.ArrowBack,
                contentDescription = "返回",
                tint = MusicTextPrimary
            )
        }

        // 搜索输入框
        Box(
            modifier = Modifier
                .weight(1f)
                .height(40.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(MusicBg3)
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Icon(
                Icons.Default.Search,
                contentDescription = null,
                tint = MusicTextHint,
                modifier = Modifier.size(18.dp)
            )
            BasicSearchInput(
                keyword = keyword,
                onKeywordChange = onKeywordChange,
                onSearch = onSearch,
                focusRequester = focusRequester,
                enabled = enabled,
                modifier = Modifier.padding(start = 28.dp).fillMaxWidth()
            )
            if (keyword.isEmpty()) {
                Text(
                    "搜索歌名、歌手",
                    color = MusicTextHint,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(start = 28.dp)
                )
            }
            if (keyword.isNotEmpty()) {
                IconButton(
                    onClick = { onKeywordChange("") },
                    modifier = Modifier.align(Alignment.CenterEnd).size(32.dp)
                ) {
                    Icon(
                        Icons.Default.Cancel,
                        contentDescription = "清除",
                        tint = MusicTextHint,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        // 搜索/设置
        if (keyword.isNotEmpty()) {
            TextButton(onClick = onSearch, enabled = enabled) {
                Text(
                    "搜索",
                    color = if (enabled) MusicAccent else MusicTextHint,
                    fontWeight = FontWeight.SemiBold
                )
            }
        } else {
            IconButton(onClick = onSettings) {
                Icon(Icons.Default.Settings, contentDescription = "设置", tint = MusicTextSecondary)
            }
        }
    }
}

@Composable
private fun BasicSearchInput(
    keyword: String,
    onKeywordChange: (String) -> Unit,
    onSearch: () -> Unit,
    focusRequester: FocusRequester,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    BasicTextField(
        value = keyword,
        onValueChange = onKeywordChange,
        modifier = modifier.focusRequester(focusRequester),
        textStyle = androidx.compose.ui.text.TextStyle(
            color = MusicTextPrimary,
            fontSize = 14.sp
        ),
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        cursorBrush = androidx.compose.ui.graphics.SolidColor(MusicAccent),
        enabled = enabled
    ) { innerTextField -> innerTextField() }
}

// ── 服务器配置卡片 ─────────────────────────────────────────────────────────────

@Composable
private fun ServerSettingsCard(
    currentSearchServer: String,
    onSave: (String, String) -> Unit
) {
    var searchInput by remember { mutableStateOf(currentSearchServer) }
    var urlInput by remember { mutableStateOf("http://120.25.106.168:8080") }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(containerColor = MusicBg2),
        shape = RoundedCornerShape(12.dp),
        border = androidx.compose.foundation.BorderStroke(0.5.dp, MusicBorder)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                "服务器配置",
                color = MusicAccent,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp
            )
            Spacer(Modifier.height(12.dp))

            OutlinedTextField(
                value = searchInput,
                onValueChange = { searchInput = it },
                label = { Text("搜索服务地址") },
                placeholder = { Text("http://IP:3000", color = MusicTextHint) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                colors = musicTextFieldColors()
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = urlInput,
                onValueChange = { urlInput = it },
                label = { Text("播放链接服务地址") },
                placeholder = { Text("http://IP:8080", color = MusicTextHint) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                colors = musicTextFieldColors()
            )
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = { onSave(searchInput, urlInput) },
                modifier = Modifier.align(Alignment.End),
                shape = RoundedCornerShape(20.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MusicAccent)
            ) {
                Text("保存", color = Color.Black, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun musicTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedLabelColor = MusicAccent,
    focusedBorderColor = MusicAccent,
    unfocusedBorderColor = MusicBorder,
    unfocusedLabelColor = MusicTextSecondary,
    cursorColor = MusicAccent,
    focusedTextColor = MusicTextPrimary,
    unfocusedTextColor = MusicTextPrimary
)

// ── 搜索结果列表 ──────────────────────────────────────────────────────────────

@Composable
private fun SearchResultList(
    results: List<Song>,
    onPlay: (Int) -> Unit,
    onLoadMore: () -> Unit
) {
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        item {
            Text(
                "找到 ${results.size} 首",
                color = MusicTextHint,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
            )
        }
        itemsIndexed(results) { index, song ->
            if (index == results.size - 1) {
                LaunchedEffect(Unit) { onLoadMore() }
            }
            SearchResultItem(
                song = song,
                index = index,
                onClick = { onPlay(index) }
            )
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun SearchResultItem(
    song: Song,
    index: Int,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 序号
        Text(
            "${index + 1}",
            color = MusicTextHint,
            fontSize = 13.sp,
            modifier = Modifier.width(28.dp)
        )

        // 封面
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MusicBg3),
            contentAlignment = Alignment.Center
        ) {
            if (song.coverUrl.isNotEmpty()) {
                AsyncImage(
                    model = song.coverUrl,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Icon(
                    Icons.Default.MusicNote,
                    contentDescription = null,
                    tint = MusicTextHint,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        Spacer(Modifier.width(12.dp))

        // 歌曲信息
        Column(modifier = Modifier.weight(1f)) {
            Text(
                song.title,
                color = MusicTextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 3.dp)
            ) {
                // 音源标签
                if (song.source.isNotEmpty()) {
                    Surface(
                        color = MusicAccent.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(3.dp)
                    ) {
                        Text(
                            song.source.uppercase(),
                            color = MusicAccent,
                            fontSize = 10.sp,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    song.artist,
                    color = MusicTextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (song.duration > 0) {
                    Text(
                        " · " + formatDuration(song.duration),
                        color = MusicTextHint,
                        fontSize = 12.sp
                    )
                }
            }
        }

        // 添加到歌单
        IconButton(onClick = { /* 添加到歌单 */ }, modifier = Modifier.size(36.dp)) {
            Icon(
                Icons.Default.PlaylistAdd,
                contentDescription = "添加到歌单",
                tint = MusicTextHint,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

// ── 加载中 / 空状态 / 提示 ────────────────────────────────────────────────────

@Composable
private fun SearchLoading() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(
                color = MusicAccent,
                modifier = Modifier.size(36.dp),
                strokeWidth = 2.dp
            )
            Spacer(Modifier.height(12.dp))
            Text("搜索中...", color = MusicTextSecondary, fontSize = 14.sp)
        }
    }
}

@Composable
private fun EmptySearchResult() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                Icons.Default.SearchOff,
                contentDescription = null,
                tint = MusicTextHint,
                modifier = Modifier.size(60.dp)
            )
            Spacer(Modifier.height(12.dp))
            Text("没有找到相关歌曲", color = MusicTextSecondary, fontSize = 15.sp)
            Spacer(Modifier.height(4.dp))
            Text("换个关键词试试", color = MusicTextHint, fontSize = 13.sp)
        }
    }
}

@Composable
private fun SearchHint() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                Icons.Default.Search,
                contentDescription = null,
                tint = MusicTextHint,
                modifier = Modifier.size(56.dp)
            )
            Spacer(Modifier.height(12.dp))
            Text("输入歌名或歌手名开始搜索", color = MusicTextHint, fontSize = 14.sp)
        }
    }
}

// ── 工具函数 ──────────────────────────────────────────────────────────────────

private fun formatDuration(ms: Long): String {
    val totalSeconds = ms / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "%d:%02d".format(minutes, seconds)
}
