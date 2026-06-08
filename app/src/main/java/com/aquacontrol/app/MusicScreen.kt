package com.aquacontrol.app

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.aquacontrol.app.ui.theme.*
import kotlinx.coroutines.launch

// ─────────────────────────────────────────────────────────────────────────────
// MusicScreen  —  歌单列表主页（汽水音乐 + QQ音乐 融合风格）
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun MusicScreen(
    vm: MusicViewModel,
    onSearch: () -> Unit,
    onOpenPlayer: () -> Unit
) {
    val state by vm.state.collectAsState()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    var showImport by remember { mutableStateOf(false) }
    var importName by remember { mutableStateOf("") }
    var importText by remember { mutableStateOf("") }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            PlaylistDrawer(
                playlists = state.playlists,
                currentPlaylistId = state.currentPlaylist?.id ?: "",
                onSelectPlaylist = {
                    vm.selectPlaylist(it)
                    scope.launch { drawerState.close() }
                },
                onDeletePlaylist = { vm.deletePlaylist(it) },
                onImport = { showImport = true },
                onClose = { scope.launch { drawerState.close() } }
            )
        }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MusicBg)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {

                // ── 顶部栏 ──────────────────────────────────────────────
                MusicTopBar(
                    title = state.currentPlaylist?.name ?: "音乐",
                    songCount = state.currentPlaylist?.songs?.size ?: 0,
                    onMenu = { scope.launch { drawerState.open() } },
                    onAdd = { showImport = true },
                    onSearch = onSearch
                )

                // ── 歌曲列表 ─────────────────────────────────────────────
                val songs = state.currentPlaylist?.songs ?: emptyList()
                if (songs.isEmpty()) {
                    MusicEmptyPlaceholder(modifier = Modifier.weight(1f))
                } else {
                    // 播放全部按钮
                    PlayAllBar(
                        count = songs.size,
                        onPlayAll = { vm.play(0) }
                    )
                    SongList(
                        songs = songs,
                        currentIndex = state.currentIndex,
                        isPlaying = state.isPlaying,
                        favorites = state.favorites,
                        onPlay = { vm.play(it) },
                        onToggleFavorite = { vm.toggleFavorite(it) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // ── 底部 Mini 播放栏 ──────────────────────────────────────
            state.currentSong?.let { song ->
                MiniPlayBar(
                    song = song,
                    isPlaying = state.isPlaying,
                    progress = state.progress,
                    onPlayPause = { if (state.isPlaying) vm.pause() else vm.resume() },
                    onNext = { vm.next() },
                    onClick = onOpenPlayer,
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }
        }
    }

    // ── 导入歌单对话框 ──────────────────────────────────────────────────
    if (showImport) {
        ImportPlaylistDialog(
            importName = importName,
            importText = importText,
            onNameChange = { importName = it },
            onTextChange = { importText = it },
            onImport = {
                val name = importName.ifEmpty { "歌单${state.playlists.size + 1}" }
                val ok = vm.importPlaylist(name, importText)
                if (ok) {
                    showImport = false
                    importName = ""
                    importText = ""
                }
                ok
            },
            onDismiss = { showImport = false }
        )
    }
}

// ── 左侧抽屉：歌单列表 ────────────────────────────────────────────────────────

@Composable
private fun PlaylistDrawer(
    playlists: List<Playlist>,
    currentPlaylistId: String,
    onSelectPlaylist: (String) -> Unit,
    onDeletePlaylist: (String) -> Unit,
    onImport: () -> Unit,
    onClose: () -> Unit
) {
    ModalDrawerSheet(
        drawerContainerColor = MusicBg2,
        modifier = Modifier.width(280.dp)
    ) {
        // 抽屉头
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(listOf(MusicAccent2.copy(alpha = 0.3f), Color.Transparent))
                )
                .padding(horizontal = 20.dp, vertical = 28.dp)
        ) {
            Column {
                Text(
                    "我的歌单",
                    color = MusicTextPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "${playlists.size} 个歌单",
                    color = MusicTextSecondary,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }

        HorizontalDivider(color = MusicBorder, thickness = 0.5.dp)

        LazyColumn(modifier = Modifier.weight(1f)) {
            // "我的喜欢"固定在最上方
            val favoritesPlaylist = playlists.find { it.id == MusicViewModel.FAVORITES_PLAYLIST_ID }
            val otherPlaylists = playlists.filter { it.id != MusicViewModel.FAVORITES_PLAYLIST_ID }

            if (favoritesPlaylist != null) {
                item {
                    val isSelected = favoritesPlaylist.id == currentPlaylistId
                    DrawerFavoritesItem(
                        playlist = favoritesPlaylist,
                        isSelected = isSelected,
                        onClick = { onSelectPlaylist(favoritesPlaylist.id) }
                    )
                }
                item {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                        color = MusicBorder,
                        thickness = 0.5.dp
                    )
                }
            }

            itemsIndexed(otherPlaylists) { _, playlist ->
                val isSelected = playlist.id == currentPlaylistId
                DrawerPlaylistItem(
                    playlist = playlist,
                    isSelected = isSelected,
                    onClick = { onSelectPlaylist(playlist.id) },
                    onDelete = { onDeletePlaylist(playlist.id) }
                )
            }
        }

        HorizontalDivider(color = MusicBorder, thickness = 0.5.dp)

        // 导入按钮
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onImport)
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MusicAccent.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Add, contentDescription = null, tint = MusicAccent, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(14.dp))
            Text("导入新歌单", color = MusicAccent, fontSize = 15.sp)
        }
    }
}

@Composable
private fun DrawerFavoritesItem(
    playlist: Playlist,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isSelected) MusicAccent.copy(alpha = 0.08f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 心形图标
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(
                    if (isSelected) MusicLikeColor.copy(alpha = 0.2f)
                    else MusicLikeColor.copy(alpha = 0.1f)
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.Favorite,
                contentDescription = null,
                tint = if (isSelected) MusicLikeColor else MusicLikeColor.copy(alpha = 0.7f),
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                "我的喜欢",
                color = if (isSelected) MusicLikeColor else MusicTextPrimary,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Bold,
                fontSize = 14.sp,
                maxLines = 1
            )
            Text(
                "${playlist.songs.size} 首",
                color = MusicTextHint,
                fontSize = 12.sp
            )
        }
        if (isSelected) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(MusicLikeColor)
            )
        }
    }
}

@Composable
private fun DrawerPlaylistItem(
    playlist: Playlist,
    isSelected: Boolean,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isSelected) MusicAccent.copy(alpha = 0.08f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 歌单图标
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (isSelected) MusicAccent.copy(alpha = 0.2f) else MusicBg3),
            contentAlignment = Alignment.Center
        ) {
            @Suppress("DEPRECATION")
            Icon(
                Icons.Default.QueueMusic,
                contentDescription = null,
                tint = if (isSelected) MusicAccent else MusicTextSecondary,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                playlist.name,
                color = if (isSelected) MusicAccent else MusicTextPrimary,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                "${playlist.songs.size} 首",
                color = MusicTextHint,
                fontSize = 12.sp
            )
        }
        if (isSelected) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(MusicAccent)
            )
            Spacer(Modifier.width(8.dp))
        }
        IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
            Icon(
                Icons.Default.Delete,
                contentDescription = "删除",
                tint = MusicTextHint,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

// ── 顶部栏 ────────────────────────────────────────────────────────────────────

@Composable
private fun MusicTopBar(
    title: String,
    songCount: Int,
    onMenu: () -> Unit,
    onAdd: () -> Unit,
    onSearch: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onMenu) {
            Icon(Icons.Default.Menu, contentDescription = "歌单", tint = MusicTextPrimary)
        }
        Column(modifier = Modifier.weight(1f).padding(start = 4.dp)) {
            Text(
                title,
                color = MusicTextPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (songCount > 0) {
                Text(
                    "$songCount 首歌曲",
                    color = MusicTextSecondary,
                    fontSize = 12.sp
                )
            }
        }
        IconButton(onClick = onAdd) {
            Icon(Icons.Default.Add, contentDescription = "导入", tint = MusicTextSecondary)
        }
        IconButton(onClick = onSearch) {
            Icon(Icons.Default.Search, contentDescription = "搜索", tint = MusicTextSecondary)
        }
    }
}

// ── 播放全部栏 ────────────────────────────────────────────────────────────────

@Composable
private fun PlayAllBar(
    count: Int,
    onPlayAll: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onPlayAll)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(
                    Brush.linearGradient(listOf(MusicAccent2, MusicAccent))
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.PlayArrow,
                contentDescription = null,
                tint = Color.Black,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            "播放全部",
            color = MusicTextPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium
        )
        Spacer(Modifier.width(6.dp))
        Text(
            "($count)",
            color = MusicTextSecondary,
            fontSize = 13.sp
        )
    }
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        color = MusicBorder,
        thickness = 0.5.dp
    )
}

// ── 歌曲列表 ──────────────────────────────────────────────────────────────────

@Composable
private fun SongList(
    songs: List<Song>,
    currentIndex: Int,
    isPlaying: Boolean,
    favorites: Set<String>,
    onPlay: (Int) -> Unit,
    onToggleFavorite: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(modifier = modifier.padding(bottom = 76.dp)) {
        itemsIndexed(songs) { index, song ->
            SongListItem(
                song = song,
                index = index,
                isCurrent = index == currentIndex,
                isPlaying = isPlaying && index == currentIndex,
                isFavorite = favorites.contains(song.id),
                onClick = { onPlay(index) },
                onToggleFavorite = { onToggleFavorite(song.id) }
            )
        }
    }
}

@Composable
private fun SongListItem(
    song: Song,
    index: Int,
    isCurrent: Boolean,
    isPlaying: Boolean,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isCurrent) MusicAccent.copy(alpha = 0.06f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 序号 / 播放动效
        Box(
            modifier = Modifier.width(28.dp),
            contentAlignment = Alignment.Center
        ) {
            if (isPlaying) {
                PlayingBarsIndicator()
            } else {
                Text(
                    "${index + 1}",
                    color = if (isCurrent) MusicAccent else MusicTextHint,
                    fontSize = 13.sp
                )
            }
        }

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

        // 歌名 + 歌手
        Column(modifier = Modifier.weight(1f)) {
            Text(
                song.title,
                color = if (isCurrent) MusicAccent else MusicTextPrimary,
                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                song.artist,
                color = MusicTextSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp)
            )
        }

        // 时长
        if (song.duration > 0) {
            Text(
                formatDuration(song.duration),
                color = MusicTextHint,
                fontSize = 12.sp,
                modifier = Modifier.padding(end = 4.dp)
            )
        }

        // 收藏
        IconButton(onClick = onToggleFavorite, modifier = Modifier.size(36.dp)) {
            Icon(
                if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                contentDescription = "收藏",
                tint = if (isFavorite) MusicLikeColor else MusicTextHint,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

// 跳动音波（三条竖线）
@Composable
private fun PlayingBarsIndicator() {
    val infiniteTransition = rememberInfiniteTransition(label = "bars")
    val bar1 by infiniteTransition.animateFloat(
        initialValue = 0.3f, targetValue = 1f,
        animationSpec = infiniteRepeatable(
            androidx.compose.animation.core.tween(400),
            androidx.compose.animation.core.RepeatMode.Reverse
        ), label = "b1"
    )
    val bar2 by infiniteTransition.animateFloat(
        initialValue = 1f, targetValue = 0.3f,
        animationSpec = infiniteRepeatable(
            androidx.compose.animation.core.tween(500, delayMillis = 100),
            androidx.compose.animation.core.RepeatMode.Reverse
        ), label = "b2"
    )
    val bar3 by infiniteTransition.animateFloat(
        initialValue = 0.5f, targetValue = 1f,
        animationSpec = infiniteRepeatable(
            androidx.compose.animation.core.tween(350, delayMillis = 200),
            androidx.compose.animation.core.RepeatMode.Reverse
        ), label = "b3"
    )
    Row(
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom,
        modifier = Modifier.height(16.dp)
    ) {
        listOf(bar1, bar2, bar3).forEach { scale ->
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxHeight(scale)
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(MusicAccent)
            )
        }
    }
}

// ── 底部 Mini 播放栏 ──────────────────────────────────────────────────────────

@Composable
private fun MiniPlayBar(
    song: Song,
    isPlaying: Boolean,
    progress: Float,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MusicBg2)
            .clickable(onClick = onClick)
    ) {
        // 进度线
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
                .background(MusicBorder)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress.coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .background(
                        Brush.horizontalGradient(listOf(MusicAccent2, MusicAccent))
                    )
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 封面
            Box(
                modifier = Modifier
                    .size(42.dp)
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
                    Icon(Icons.Default.MusicNote, contentDescription = null, tint = MusicTextHint)
                }
            }

            Spacer(Modifier.width(12.dp))

            // 歌名
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    song.title,
                    color = MusicTextPrimary,
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    song.artist,
                    color = MusicTextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // 控制按钮
            IconButton(onClick = onPlayPause) {
                Icon(
                    if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = null,
                    tint = MusicTextPrimary,
                    modifier = Modifier.size(28.dp)
                )
            }
            IconButton(onClick = onNext) {
                Icon(
                    Icons.Default.SkipNext,
                    contentDescription = null,
                    tint = MusicTextPrimary,
                    modifier = Modifier.size(26.dp)
                )
            }
        }
    }
}

// ── 空状态 ────────────────────────────────────────────────────────────────────

@Composable
private fun MusicEmptyPlaceholder(modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                Icons.Default.LibraryMusic,
                contentDescription = null,
                tint = MusicTextHint,
                modifier = Modifier.size(72.dp)
            )
            Spacer(Modifier.height(16.dp))
            Text("还没有歌单", color = MusicTextSecondary, fontSize = 16.sp)
            Spacer(Modifier.height(6.dp))
            Text(
                "点击左上角菜单选择，或点 + 导入",
                color = MusicTextHint,
                fontSize = 13.sp
            )
        }
    }
}

// ── 导入对话框 ────────────────────────────────────────────────────────────────

@Composable
private fun ImportPlaylistDialog(
    importName: String,
    importText: String,
    onNameChange: (String) -> Unit,
    onTextChange: (String) -> Unit,
    onImport: () -> Boolean,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MusicBg2,
        shape = RoundedCornerShape(16.dp),
        title = {
            Text("导入歌单", color = MusicTextPrimary, fontWeight = FontWeight.Bold)
        },
        text = {
            Column {
                OutlinedTextField(
                    value = importName,
                    onValueChange = onNameChange,
                    label = { Text("歌单名称") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedLabelColor = MusicAccent,
                        focusedBorderColor = MusicAccent,
                        unfocusedBorderColor = MusicBorder,
                        cursorColor = MusicAccent,
                        focusedTextColor = MusicTextPrimary,
                        unfocusedTextColor = MusicTextPrimary
                    )
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "JSON 格式：[{\"id\":\"1\",\"title\":\"歌名\",\"artist\":\"歌手\",\"coverUrl\":\"\",\"audioPath\":\"文件路径\"}]",
                    fontSize = 10.sp,
                    color = MusicTextHint,
                    lineHeight = 14.sp
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = importText,
                    onValueChange = onTextChange,
                    label = { Text("粘贴 JSON") },
                    modifier = Modifier.fillMaxWidth().height(140.dp),
                    maxLines = 8,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedLabelColor = MusicAccent,
                        focusedBorderColor = MusicAccent,
                        unfocusedBorderColor = MusicBorder,
                        cursorColor = MusicAccent,
                        focusedTextColor = MusicTextPrimary,
                        unfocusedTextColor = MusicTextPrimary
                    )
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onImport() }) {
                Text("导入", color = MusicAccent, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = MusicTextSecondary)
            }
        }
    )
}

// ── 工具函数 ──────────────────────────────────────────────────────────────────

private fun formatDuration(ms: Long): String {
    val totalSeconds = ms / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "%d:%02d".format(minutes, seconds)
}
