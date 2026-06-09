package com.aquacontrol.app

import androidx.compose.animation.core.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.aquacontrol.app.ui.theme.*

// ─────────────────────────────────────────────────────────────────────────────
// PlayerScreen  —  仿抖音全屏播放器（大封面 + 上下滑切歌）
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PlayerScreen(
    vm: MusicViewModel,
    onBack: () -> Unit
) {
    val state by vm.state.collectAsState()
    val playlist = state.currentPlaylist ?: return
    val songs = playlist.songs
    if (songs.isEmpty()) return

    // Pager 以当前播放索引为起点
    val initialPage = state.currentIndex.coerceIn(0, songs.size - 1)
    val pagerState = rememberPagerState(
        initialPage = initialPage,
        pageCount = { songs.size }
    )

    // 同步 Pager 翻页 → 切歌
    LaunchedEffect(pagerState.currentPage) {
        if (pagerState.currentPage != state.currentIndex && pagerState.currentPage < songs.size) {
            vm.play(pagerState.currentPage)
        }
    }

    // 同步 ViewModel 切歌 → Pager
    LaunchedEffect(state.currentIndex) {
        if (state.currentIndex != pagerState.currentPage && state.currentIndex < songs.size) {
            // 防止循环触发：只在页面不同且不是由 Pager 触发时才动画跳转
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF1A1008))
            .navigationBarsPadding()
    ) {
        // ── VerticalPager ───────────────────────────────────────────────
        VerticalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            key = { songs[it].id }
        ) { page ->
            val song = songs[page]
            SingleSongPage(
                song = song,
                isPlaying = state.isPlaying && page == pagerState.currentPage,
                isFavorite = state.favorites.contains(song.id),
                quality = if (page == pagerState.currentPage) state.quality else "320k",
                playMode = if (page == pagerState.currentPage) state.playMode else "list",
                isDownloading = state.isDownloading,
                downloadMessage = state.downloadMessage,
                errorMessage = if (page == pagerState.currentPage) state.errorMessage else "",
                progress = if (page == pagerState.currentPage) state.progress else 0f,
                currentPosition = if (page == pagerState.currentPage) state.currentPosition else 0L,
                totalDuration = if (page == pagerState.currentPage) state.totalDuration else 0L,
                lyrics = if (page == pagerState.currentPage) state.lyrics else emptyList(),
                currentLyricIndex = if (page == pagerState.currentPage) state.currentLyricIndex else -1,
                isLoadingLyrics = if (page == pagerState.currentPage) state.isLoadingLyrics else false,
                onToggleFavorite = { vm.toggleFavorite(song.id) },
                onQualityChange = { vm.setQuality(it) },
                onPlayModeChange = { vm.togglePlayMode() },
                onDownload = { vm.downloadCurrentSong() },
                onClearDownloadMessage = { vm.clearDownloadMessage() },
                onClearErrorMessage = { vm.clearErrorMessage() },
                onPrevious = { vm.previous() },
                onNext = { vm.next() },
                onPlayPause = {
                    if (page == pagerState.currentPage) {
                        if (state.isPlaying) vm.pause() else vm.resume()
                    } else {
                        vm.play(page)
                    }
                },
                onSeekStart = { vm.onSeekStart() },
                onSeekTo = { vm.seekTo(it) },
                onSeekEnd = { vm.onSeekEnd() }
            )
        }

        // ── 顶部导航 ──────────────────────────────────────────────────
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp)
                .align(Alignment.TopCenter),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.Default.KeyboardArrowDown,
                    contentDescription = "收起",
                    tint = Color.White,
                    modifier = Modifier.size(30.dp)
                )
            }
            Spacer(Modifier.weight(1f))
            Text(
                playlist.name,
                color = Color.White.copy(alpha = 0.7f),
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { /* 更多选项 */ }) {
                Icon(Icons.Default.MoreVert, contentDescription = "更多", tint = Color.White.copy(alpha = 0.7f))
            }
        }
    }
}

// ── 单首歌曲页面 ─────────────────────────────────────────────────────────────

@Composable
private fun SingleSongPage(
    song: Song,
    isPlaying: Boolean,
    isFavorite: Boolean,
    quality: String,
    playMode: String,
    isDownloading: Boolean,
    downloadMessage: String,
    errorMessage: String,
    progress: Float,
    currentPosition: Long,
    totalDuration: Long,
    lyrics: List<LyricLine>,
    currentLyricIndex: Int,
    isLoadingLyrics: Boolean,
    onToggleFavorite: () -> Unit,
    onQualityChange: (String) -> Unit,
    onPlayModeChange: () -> Unit,
    onDownload: () -> Unit,
    onClearDownloadMessage: () -> Unit,
    onClearErrorMessage: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onPlayPause: () -> Unit,
    onSeekStart: () -> Unit,
    onSeekTo: (Float) -> Unit,
    onSeekEnd: () -> Unit
) {
    // 根据歌曲 hash 生成稳定的渐变色（每首歌颜色不同）
    val songColors = remember(song.id) {
        val hash = song.id.hashCode()
        val hue1 = (hash and 0xFF) % 360f
        val hue2 = (hash shr 8 and 0xFF) % 360f
        listOf(
            hslToColor(hue1, 0.35f, 0.12f),
            hslToColor(hue2, 0.30f, 0.08f),
            Color(0xFF0D0806)
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0D0806))
    ) {
        // ── 默认渐变背景（始终显示，不依赖封面） ──────────────────────
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            songColors[0].copy(alpha = 0.6f),
                            songColors[1].copy(alpha = 0.4f),
                            songColors[2]
                        ),
                        radius = 900f
                    )
                )
        )

        // ── 模糊封面背景（有封面时叠加） ─────────────────────────────
        if (song.coverUrl.isNotEmpty()) {
            AsyncImage(
                model = song.coverUrl,
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .blur(50.dp),
                contentScale = ContentScale.Crop,
                alpha = 0.3f
            )
        }

        // ── 微光粒子装饰 ─────────────────────────────────────────────
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.02f),
                            Color.Transparent,
                            Color.Transparent,
                            Color.White.copy(alpha = 0.01f)
                        )
                    )
                )
        )

        // ── 底部渐变遮罩（让文字更易读） ────────────────────────────
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(320.dp)
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color(0xFF0D0806).copy(alpha = 0.5f),
                            Color(0xFF0D0806).copy(alpha = 0.85f)
                        )
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = 12.dp),
            verticalArrangement = Arrangement.Bottom
        ) {
            // ── 大封面 + 歌词区域（占据中间大部分空间） ────────────────
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 32.dp, vertical = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                // 圆角大封面
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.85f)
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(20.dp))
                        .background(
                            Brush.radialGradient(
                                colors = listOf(
                                    Color(0xFF3A2A1E),
                                    Color(0xFF1A1008)
                                )
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (song.coverUrl.isNotEmpty()) {
                        AsyncImage(
                            model = song.coverUrl,
                            contentDescription = "专辑封面",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        // 无封面时的精美占位
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(80.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.08f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Default.MusicNote,
                                    contentDescription = null,
                                    tint = Color.White.copy(alpha = 0.35f),
                                    modifier = Modifier.size(40.dp)
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            Text(
                                song.title,
                                color = Color.White.copy(alpha = 0.4f),
                                fontSize = 13.sp,
                                maxLines = 2,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                        }
                    }
                    // 音符图标（左上角）
                    Text(
                        "♪",
                        color = Color.White.copy(alpha = 0.5f),
                        fontSize = 18.sp,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(12.dp)
                    )
                }
            }

            // ── 歌词显示（在歌名上方） ──────────────────────────────
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(72.dp)
                    .padding(horizontal = 24.dp),
                contentAlignment = Alignment.Center
            ) {
                when {
                    isLoadingLyrics -> {
                        CircularProgressIndicator(
                            color = Color.White.copy(alpha = 0.4f),
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp
                        )
                    }
                    lyrics.isEmpty() -> {
                        Text(
                            "暂无歌词",
                            color = Color.White.copy(alpha = 0.25f),
                            fontSize = 13.sp
                        )
                    }
                    else -> {
                        val currentText = lyrics.getOrNull(currentLyricIndex)?.text ?: ""
                        val nextText = lyrics.getOrNull(currentLyricIndex + 1)?.text ?: ""
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                currentText,
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                            if (nextText.isNotEmpty()) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    nextText,
                                    color = Color.White.copy(alpha = 0.35f),
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // ── 歌曲信息 ──────────────────────────────────────────────
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 28.dp)
            ) {
                // 歌名 + 标签
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        song.title,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 22.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (song.source.isNotEmpty()) {
                        Spacer(Modifier.width(8.dp))
                        QualityTag(
                            quality = quality,
                            onClick = {
                                val next = when (quality) {
                                    "128k" -> "320k"
                                    "320k" -> "flac"
                                    "flac" -> "flac24bit"
                                    else -> "128k"
                                }
                                onQualityChange(next)
                            }
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))

                // 歌手
                Text(
                    song.artist,
                    color = Color.White.copy(alpha = 0.6f),
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // ── 操作按钮行（爱心、评论、分享、加歌单、更多） ──────────
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 爱心 + 计数
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clickable(onClick = onToggleFavorite)
                        .padding(horizontal = 12.dp)
                ) {
                    Icon(
                        if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = "收藏",
                        tint = if (isFavorite) MusicLikeColor else Color.White,
                        modifier = Modifier.size(30.dp)
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        if (isFavorite) "已喜欢" else "喜欢",
                        color = Color.White.copy(alpha = 0.6f),
                        fontSize = 11.sp
                    )
                }

                // 评论（占位）
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(horizontal = 12.dp)
                ) {
                    @Suppress("DEPRECATION")
                    Icon(
                        Icons.Default.Comment,
                        contentDescription = "评论",
                        tint = Color.White,
                        modifier = Modifier.size(30.dp)
                    )
                    Spacer(Modifier.height(2.dp))
                    Text("0", color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp)
                }

                // 分享
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(horizontal = 12.dp)
                ) {
                    Icon(
                        Icons.Default.Share,
                        contentDescription = "分享",
                        tint = Color.White,
                        modifier = Modifier.size(30.dp)
                    )
                    Spacer(Modifier.height(2.dp))
                    Text("分享", color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp)
                }

                Spacer(Modifier.weight(1f))

                // 下载
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clickable(enabled = !isDownloading) { onDownload() }
                        .padding(horizontal = 12.dp)
                ) {
                    if (isDownloading) {
                        CircularProgressIndicator(
                            color = Color.White.copy(alpha = 0.6f),
                            modifier = Modifier.size(28.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            Icons.Default.FileDownload,
                            contentDescription = "下载",
                            tint = Color.White,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text("下载", color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp)
                }

                // 更多
                IconButton(onClick = { /* 更多 */ }, modifier = Modifier.size(40.dp)) {
                    Icon(
                        Icons.Default.MoreVert,
                        contentDescription = "更多",
                        tint = Color.White,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            // ── 进度条 ────────────────────────────────────────────────
            ProgressSection(
                progress = progress,
                currentPosition = currentPosition,
                totalDuration = totalDuration,
                onSeekStart = onSeekStart,
                onSeekTo = onSeekTo,
                onSeekEnd = onSeekEnd
            )

            Spacer(Modifier.height(8.dp))

            // ── 下载提示 ──────────────────────────────────────────────
            if (downloadMessage.isNotEmpty()) {
                LaunchedEffect(downloadMessage) {
                    kotlinx.coroutines.delay(3000)
                    onClearDownloadMessage()
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.15f))
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        downloadMessage,
                        color = Color.White.copy(alpha = 0.8f),
                        fontSize = 13.sp
                    )
                }
                Spacer(Modifier.height(8.dp))
            }

            // ── 错误提示 ──────────────────────────────────────────────
            if (errorMessage.isNotEmpty()) {
                LaunchedEffect(errorMessage) {
                    kotlinx.coroutines.delay(4000)
                    onClearErrorMessage()
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0x33FF4444))
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        errorMessage,
                        color = Color(0xFFFF6B6B),
                        fontSize = 13.sp
                    )
                }
                Spacer(Modifier.height(8.dp))
            }

            // ── 底部播放控制 ──────────────────────────────────────────
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 播放模式
                IconButton(onClick = onPlayModeChange, modifier = Modifier.size(40.dp)) {
                    val (icon, label) = when (playMode) {
                        "single" -> Icons.Default.RepeatOne to "单曲循环"
                        "shuffle" -> Icons.Default.Shuffle to "随机播放"
                        else -> Icons.Default.Repeat to "列表循环"
                    }
                    Icon(
                        icon,
                        contentDescription = label,
                        tint = Color.White.copy(alpha = 0.7f),
                        modifier = Modifier.size(22.dp)
                    )
                }

                Spacer(Modifier.weight(1f))

                // 上一曲
                IconButton(onClick = onPrevious, modifier = Modifier.size(48.dp)) {
                    Icon(
                        Icons.Default.SkipPrevious,
                        contentDescription = "上一曲",
                        tint = Color.White.copy(alpha = 0.7f),
                        modifier = Modifier.size(32.dp)
                    )
                }

                Spacer(Modifier.weight(1f))

                // 播放/暂停
                Box(
                    modifier = Modifier
                        .size(60.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                        .clickable(onClick = onPlayPause),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (isPlaying) "暂停" else "播放",
                        tint = Color(0xFF1A1008),
                        modifier = Modifier.size(32.dp)
                    )
                }

                Spacer(Modifier.weight(1f))

                // 下一曲
                IconButton(onClick = onNext, modifier = Modifier.size(48.dp)) {
                    Icon(
                        Icons.Default.SkipNext,
                        contentDescription = "下一曲",
                        tint = Color.White.copy(alpha = 0.7f),
                        modifier = Modifier.size(32.dp)
                    )
                }

                Spacer(Modifier.weight(1f))

                // 占位（与播放模式对称）
                Spacer(Modifier.size(40.dp))
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

// ── 进度条区域 ────────────────────────────────────────────────────────────────

@Composable
private fun ProgressSection(
    progress: Float,
    currentPosition: Long,
    totalDuration: Long,
    onSeekStart: () -> Unit,
    onSeekTo: (Float) -> Unit,
    onSeekEnd: () -> Unit
) {
    val sliderInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }

    LaunchedEffect(sliderInteraction) {
        sliderInteraction.interactions.collect { interaction ->
            when (interaction) {
                is androidx.compose.foundation.interaction.DragInteraction.Start -> onSeekStart()
                is androidx.compose.foundation.interaction.DragInteraction.Stop,
                is androidx.compose.foundation.interaction.DragInteraction.Cancel -> onSeekEnd()
            }
        }
    }

    Column(modifier = Modifier.padding(horizontal = 20.dp)) {
        Slider(
            value = progress,
            onValueChange = onSeekTo,
            interactionSource = sliderInteraction,
            modifier = Modifier.fillMaxWidth(),
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = Color.White,
                inactiveTrackColor = Color.White.copy(alpha = 0.2f),
                activeTickColor = Color.Transparent,
                inactiveTickColor = Color.Transparent
            )
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                formatDuration(currentPosition),
                color = Color.White.copy(alpha = 0.5f),
                fontSize = 11.sp
            )
            Text(
                formatDuration(totalDuration),
                color = Color.White.copy(alpha = 0.5f),
                fontSize = 11.sp
            )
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

// ── 音质标签 ──────────────────────────────────────────────────────────────────

@Composable
private fun QualityTag(
    quality: String,
    onClick: () -> Unit
) {
    val label = when (quality) {
        "128k" -> "标准"
        "320k" -> "高品质"
        "flac" -> "无损"
        "flac24bit" -> "Hi-Res"
        else -> quality
    }
    val color = when (quality) {
        "flac", "flac24bit" -> Color(0xFFFFD700)  // 金色
        "320k" -> Color.White.copy(alpha = 0.7f)
        else -> Color.White.copy(alpha = 0.5f)
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(Color.White.copy(alpha = 0.15f))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            label,
            color = color,
            fontSize = 10.sp
        )
    }
}

/** HSL 转 Color（用于生成每首歌独特的背景色） */
private fun hslToColor(hue: Float, saturation: Float, lightness: Float): Color {
    val c = (1f - kotlin.math.abs(2f * lightness - 1f)) * saturation
    val x = c * (1f - kotlin.math.abs((hue / 60f) % 2f - 1f))
    val m = lightness - c / 2f
    val (r, g, b) = when {
        hue < 60f  -> Triple(c, x, 0f)
        hue < 120f -> Triple(x, c, 0f)
        hue < 180f -> Triple(0f, c, x)
        hue < 240f -> Triple(0f, x, c)
        hue < 300f -> Triple(x, 0f, c)
        else       -> Triple(c, 0f, x)
    }
    return Color(
        red = (r + m).coerceIn(0f, 1f),
        green = (g + m).coerceIn(0f, 1f),
        blue = (b + m).coerceIn(0f, 1f)
    )
}
