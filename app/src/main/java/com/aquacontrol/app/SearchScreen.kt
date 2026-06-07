package com.aquacontrol.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    vm: MusicViewModel,
    onBack: () -> Unit
) {
    val state by vm.state.collectAsState()
    var inputKeyword by remember { mutableStateOf(state.searchKeyword) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("搜索音乐") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
        ) {
            // 服务器地址输入
            if (state.serverUrl.isEmpty()) {
                var searchInput by remember { mutableStateOf("") }
                var urlInput by remember { mutableStateOf("") }
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    )
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            "请先配置服务器地址",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = searchInput,
                            onValueChange = { searchInput = it },
                            label = { Text("搜索服务地址 (端口 3000)") },
                            placeholder = { Text("http://你的IP:3000") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = urlInput,
                            onValueChange = { urlInput = it },
                            label = { Text("播放链接服务地址 (端口 8080)") },
                            placeholder = { Text("http://你的IP:8080") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = { vm.setServerUrl(searchInput, urlInput) },
                            modifier = Modifier.align(Alignment.End)
                        ) {
                            Text("保存")
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }

            // 搜索框
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = inputKeyword,
                    onValueChange = { inputKeyword = it },
                    label = { Text("搜索歌名或歌手") },
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
                Spacer(modifier = Modifier.width(8.dp))
                IconButton(
                    onClick = { vm.search(inputKeyword) },
                    enabled = inputKeyword.isNotBlank() && state.serverUrl.isNotEmpty()
                ) {
                    Icon(Icons.Default.Search, contentDescription = "搜索")
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // 加载状态
            if (state.isSearching) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            }

            // 搜索结果
            if (state.searchResults.isNotEmpty()) {
                Text(
                    "找到 ${state.searchResults.size} 首歌",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))

                LazyColumn {
                    itemsIndexed(state.searchResults) { index, song ->
                        // 滑到底部自动加载更多
                        if (index == state.searchResults.size - 1) {
                            LaunchedEffect(Unit) {
                                vm.loadMoreSearchResults()
                            }
                        }

                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .clickable { vm.playSearchResult(index) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // 序号
                                Text(
                                    "${index + 1}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.outline,
                                    modifier = Modifier.width(30.dp)
                                )

                                // 播放图标
                                IconButton(onClick = { vm.playSearchResult(index) }) {
                                    Icon(
                                        Icons.Default.PlayArrow,
                                        contentDescription = "播放",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }

                                // 歌曲信息
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(horizontal = 8.dp)
                                ) {
                                    Text(
                                        song.title,
                                        style = MaterialTheme.typography.bodyLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        song.artist,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (song.duration > 0) {
                                        val min = song.duration / 1000 / 60
                                        val sec = song.duration / 1000 % 60
                                        Text(
                                            "%d:%02d".format(min, sec),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.outline
                                        )
                                    }
                                }

                                // 来源标签
                                Text(
                                    song.source.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.outline
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
