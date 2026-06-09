package com.aquacontrol.app

import android.app.Application
import android.media.MediaPlayer
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class Playlist(
    val id: String,
    val name: String,
    val songs: List<Song> = emptyList()
)

data class MusicPlayerState(
    val playlists: List<Playlist> = emptyList(),
    val currentPlaylistId: String = "",
    val currentIndex: Int = 0,
    val isPlaying: Boolean = false,
    val progress: Float = 0f,
    val currentPosition: Long = 0L,  // 当前播放位置（毫秒）
    val totalDuration: Long = 0L,     // 总时长（毫秒）
    val volume: Float = 1f,
    val quality: String = "320k",
    val playMode: String = "list",  // list=列表循环, single=单曲循环, shuffle=随机
    val favorites: Set<String> = emptySet(),
    val isDownloading: Boolean = false,
    val downloadMessage: String = "",
    // 在线搜索相关
    val serverUrl: String = "",
    val searchResults: List<Song> = emptyList(),
    val isSearching: Boolean = false,
    val searchKeyword: String = "",
    val showSearch: Boolean = false,
    // 歌词相关
    val lyrics: List<LyricLine> = emptyList(),
    val currentLyricIndex: Int = -1,
    val isLoadingLyrics: Boolean = false,
    // 错误提示
    val errorMessage: String = ""
) {
    val currentPlaylist: Playlist? get() = playlists.find { it.id == currentPlaylistId } ?: playlists.firstOrNull()
    val currentSong: Song? get() = currentPlaylist?.songs?.getOrNull(currentIndex)
}

// 歌词数据类
data class LyricLine(
    val time: Long,  // 时间戳（毫秒）
    val text: String,
    val isActive: Boolean = false
)

class MusicViewModel(app: Application) : AndroidViewModel(app) {
    companion object {
        private const val TAG = "MusicViewModel"
        const val FAVORITES_PLAYLIST_ID = "favorites_auto"
    }

    private val _state = MutableStateFlow(MusicPlayerState())
    val state = _state.asStateFlow()

    private var mediaPlayer: MediaPlayer? = null
    private var progressJob: Job? = null

    private val favFile = File(app.filesDir, "favorites.json")
    private val playlistsFile = File(app.filesDir, "playlists.json")
    private val settingsFile = File(app.filesDir, "music_settings.json")

    private var lxApi: LxMusicApi? = null

    // 当前播放歌曲的时长（毫秒）
    private var currentSongDuration: Long = 0L
    // 用户是否正在拖动进度条
    var isSeeking = false
        private set

    // 用于协程的搜索取消
    private var searchJob: Job? = null

    // 搜索分页
    private var searchPage = 0
    private val searchPageSize = 30
    private var isLoadingMore = false

    init {
        loadFavorites()
        loadPlaylists()
        loadSettings()
    }

    fun loadPlaylists() {
        if (!playlistsFile.exists()) {
            ensureFavoritesPlaylist()
            return
        }
        runCatching {
            val type = object : TypeToken<List<Playlist>>() {}.type
            val lists: List<Playlist> = Gson().fromJson(playlistsFile.readText(), type)
            _state.update { it.copy(playlists = lists) }
        }
        ensureFavoritesPlaylist()
    }

    /** 确保"我的喜欢"歌单存在（固定在最前面） */
    private fun ensureFavoritesPlaylist() {
        val playlists = _state.value.playlists.toMutableList()
        val favIdx = playlists.indexOfFirst { it.id == FAVORITES_PLAYLIST_ID }
        if (favIdx < 0) {
            // 根据已收藏的歌曲重建"我的喜欢"歌单
            val favSongs = playlists.flatMap { it.songs }
                .filter { _state.value.favorites.contains(it.id) }
                .distinctBy { it.id }
            playlists.add(0, Playlist(
                id = FAVORITES_PLAYLIST_ID,
                name = "我的喜欢",
                songs = favSongs
            ))
            _state.update { it.copy(playlists = playlists) }
            playlistsFile.writeText(Gson().toJson(playlists))
        } else if (favIdx > 0) {
            // 确保"我的喜欢"在最前面
            val fav = playlists.removeAt(favIdx)
            playlists.add(0, fav)
            _state.update { it.copy(playlists = playlists) }
            playlistsFile.writeText(Gson().toJson(playlists))
        }
    }

    // 导入歌单（追加模式）
    fun importPlaylist(name: String, json: String): Boolean {
        return runCatching {
            val type = object : TypeToken<List<Song>>() {}.type
            val songs: List<Song> = Gson().fromJson(json, type)
            val newPlaylist = Playlist(
                id = System.currentTimeMillis().toString(),
                name = name,
                songs = songs
            )
            val updated = _state.value.playlists + newPlaylist
            _state.update { it.copy(playlists = updated) }
            playlistsFile.writeText(Gson().toJson(updated))
        }.isSuccess
    }

    fun deletePlaylist(playlistId: String) {
        if (playlistId == FAVORITES_PLAYLIST_ID) return // "我的喜欢"不可删除
        val updated = _state.value.playlists.filter { it.id != playlistId }
        _state.update { it.copy(playlists = updated) }
        playlistsFile.writeText(Gson().toJson(updated))
    }

    fun selectPlaylist(playlistId: String) {
        _state.update { it.copy(currentPlaylistId = playlistId, currentIndex = 0) }
    }

    fun play(index: Int) {
        val song = _state.value.currentPlaylist?.songs?.getOrNull(index) ?: return
        // 如果没有播放地址，尝试在线获取
        if (song.onlineUrl.isEmpty() && song.audioPath.isEmpty()) {
            viewModelScope.launch {
                _state.update { it.copy(errorMessage = "") }
                val url = lxApi?.getMusicUrl(song.title, source = song.source)
                if (url != null) {
                    val updated = song.copy(onlineUrl = url)
                    val playlist = _state.value.currentPlaylist ?: return@launch
                    val songs = playlist.songs.toMutableList()
                    songs[index] = updated
                    val updatedPlaylist = playlist.copy(songs = songs)
                    val playlists = _state.value.playlists.toMutableList()
                    val idx = playlists.indexOfFirst { it.id == playlist.id }
                    if (idx >= 0) playlists[idx] = updatedPlaylist
                    _state.update { it.copy(playlists = playlists) }
                    play(index)
                } else {
                    _state.update { it.copy(errorMessage = "获取播放链接失败，该歌曲可能无法播放") }
                }
            }
            return
        }
        // 记录歌曲时长（毫秒），先用 API 值，后面 onPrepared 会用 MediaPlayer 实际值覆盖
        currentSongDuration = if (song.duration > 0) song.duration else 0L
        _state.update { it.copy(currentIndex = index, isPlaying = true) }

        // 加载歌词
        loadLyrics(song.title, song.source)

        mediaPlayer?.release()
        mediaPlayer = try {
            MediaPlayer().apply {
                val uri = when {
                    song.onlineUrl.isNotEmpty() -> Uri.parse(song.onlineUrl)
                    song.audioPath.isNotEmpty() -> Uri.parse(song.audioPath)
                    else -> return
                }
                setDataSource(getApplication(), uri)
                setVolume(_state.value.volume, _state.value.volume)
                setOnErrorListener { _, what, extra ->
                    Log.e(TAG, "MediaPlayer error: what=$what extra=$extra")
                    _state.update { it.copy(isPlaying = false, errorMessage = "播放出错 (code: $what)") }
                    true
                }
                setOnPreparedListener {
                    // 以 MediaPlayer 实际时长为准（流媒体 URL 返回的音频才是真实长度）
                    currentSongDuration = it.duration.toLong()
                    it.start()
                }
                setOnCompletionListener {
                    if (_state.value.playMode == "single") {
                        // 单曲循环：重新播放当前歌曲
                        play(_state.value.currentIndex)
                    } else {
                        next()
                    }
                }
                prepareAsync()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Play failed: ${e.message}")
            _state.update { it.copy(isPlaying = false) }
            null
        }
        startProgressTracking()
    }

    fun pause() {
        mediaPlayer?.pause()
        _state.update { it.copy(isPlaying = false) }
        progressJob?.cancel()
    }

    fun resume() {
        mediaPlayer?.start()
        _state.update { it.copy(isPlaying = true) }
        startProgressTracking()
    }

    fun next() {
        val songs = _state.value.currentPlaylist?.songs ?: return
        val size = songs.size
        if (size == 0) return
        val nextIndex = when (_state.value.playMode) {
            "shuffle" -> (0 until size).random()
            "single" -> _state.value.currentIndex  // 单曲循环：重新播放当前
            else -> (_state.value.currentIndex + 1) % size  // 列表循环
        }
        play(nextIndex)
    }

    fun previous() {
        val songs = _state.value.currentPlaylist?.songs ?: return
        val size = songs.size
        if (size == 0) return
        val prevIndex = when (_state.value.playMode) {
            "shuffle" -> (0 until size).random()
            else -> (_state.value.currentIndex - 1 + size) % size
        }
        play(prevIndex)
    }

    fun setVolume(v: Float) {
        val vol = v.coerceIn(0f, 1f)
        mediaPlayer?.setVolume(vol, vol)
        _state.update { it.copy(volume = vol) }
    }

    fun setQuality(quality: String) {
        _state.update { it.copy(quality = quality) }
    }

    fun togglePlayMode() {
        val next = when (_state.value.playMode) {
            "list" -> "single"
            "single" -> "shuffle"
            else -> "list"
        }
        _state.update { it.copy(playMode = next) }
    }

    // ── 歌词相关 ──────────────────────────────────────────────────────────

    fun loadLyrics(songName: String, source: String = "migu") {
        val api = lxApi ?: return
        _state.update { it.copy(isLoadingLyrics = true, lyrics = emptyList(), currentLyricIndex = -1) }
        viewModelScope.launch {
            try {
                val lyricText = api.getLyric(songName, source)
                // 检查歌曲是否已切换，避免旧歌词覆盖新歌词
                val currentSong = _state.value.currentSong
                if (currentSong?.title == songName) {
                    if (lyricText != null) {
                        val parsedLyrics = parseLrcLyric(lyricText)
                        _state.update { it.copy(lyrics = parsedLyrics, isLoadingLyrics = false) }
                    } else {
                        _state.update { it.copy(lyrics = emptyList(), isLoadingLyrics = false) }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "加载歌词失败: ${e.message}")
                _state.update { it.copy(lyrics = emptyList(), isLoadingLyrics = false) }
            }
        }
    }

    private fun parseLrcLyric(lrcText: String): List<LyricLine> {
        val lyrics = mutableListOf<LyricLine>()
        val pattern = Regex("""\[(\d{2}):(\d{2})\.(\d{2,3})\](.*)""")

        lrcText.lines().forEach { line ->
            val match = pattern.find(line)
            if (match != null) {
                val minutes = match.groupValues[1].toLongOrNull() ?: 0L
                val seconds = match.groupValues[2].toLongOrNull() ?: 0L
                val millis = match.groupValues[3].let { ms ->
                    if (ms.length == 2) ms.toLongOrNull()?.times(10) ?: 0L
                    else ms.toLongOrNull() ?: 0L
                }
                val time = minutes * 60 * 1000 + seconds * 1000 + millis
                val text = match.groupValues[4].trim()
                if (text.isNotEmpty()) {
                    lyrics.add(LyricLine(time = time, text = text))
                }
            }
        }
        return lyrics.sortedBy { it.time }
    }

    fun updateCurrentLyricIndex(currentPosition: Long) {
        val lyrics = _state.value.lyrics
        if (lyrics.isEmpty()) return

        var index = -1
        for (i in lyrics.indices.reversed()) {
            if (currentPosition >= lyrics[i].time) {
                index = i
                break
            }
        }
        if (index != _state.value.currentLyricIndex) {
            _state.update { it.copy(currentLyricIndex = index) }
        }
    }

    fun toggleFavorite(songId: String) {
        val favs = _state.value.favorites.toMutableSet()
        if (favs.contains(songId)) {
            favs.remove(songId)
            removeSongFromFavoritesPlaylist(songId)
        } else {
            favs.add(songId)
            addSongToFavoritesPlaylist(songId)
        }
        _state.update { it.copy(favorites = favs) }
        favFile.writeText(Gson().toJson(favs))
    }

    private fun findSongInAllPlaylists(songId: String): Song? {
        for (pl in _state.value.playlists) {
            val found = pl.songs.find { it.id == songId }
            if (found != null) return found
        }
        return null
    }

    private fun addSongToFavoritesPlaylist(songId: String) {
        val song = findSongInAllPlaylists(songId) ?: return
        val playlists = _state.value.playlists.toMutableList()
        val favIdx = playlists.indexOfFirst { it.id == FAVORITES_PLAYLIST_ID }

        if (favIdx >= 0) {
            val existing = playlists[favIdx]
            if (existing.songs.any { it.id == songId }) return
            playlists[favIdx] = existing.copy(songs = existing.songs + song)
        } else {
            playlists.add(Playlist(
                id = FAVORITES_PLAYLIST_ID,
                name = "我的喜欢",
                songs = listOf(song)
            ))
        }
        _state.update { it.copy(playlists = playlists) }
        playlistsFile.writeText(Gson().toJson(playlists))
    }

    private fun removeSongFromFavoritesPlaylist(songId: String) {
        val playlists = _state.value.playlists.toMutableList()
        val favIdx = playlists.indexOfFirst { it.id == FAVORITES_PLAYLIST_ID }
        if (favIdx < 0) return
        val existing = playlists[favIdx]
        playlists[favIdx] = existing.copy(songs = existing.songs.filter { it.id != songId })
        _state.update { it.copy(playlists = playlists) }
        playlistsFile.writeText(Gson().toJson(playlists))
    }

    /** 直接播放指定歌单中的某首歌（供歌单列表点击使用） */
    fun playSong(song: Song) {
        val playlist = _state.value.currentPlaylist ?: return
        val index = playlist.songs.indexOfFirst { it.id == song.id }
        if (index >= 0) {
            play(index)
        }
    }

    fun onSeekStart() {
        isSeeking = true
    }

    fun seekTo(progress: Float) {
        mediaPlayer?.let {
            val duration = currentSongDuration.takeIf { d -> d > 0 } ?: it.duration.toLong()
            if (duration > 0) {
                it.seekTo((duration * progress).toInt())
            }
            _state.update { s -> s.copy(progress = progress) }
        }
    }

    fun onSeekEnd() {
        isSeeking = false
    }

    private fun startProgressTracking() {
        progressJob?.cancel()
        progressJob = viewModelScope.launch {
            while (true) {
                delay(500)
                // 拖动进度条时不更新，避免覆盖用户拖动位置
                if (isSeeking) continue
                mediaPlayer?.let { mp ->
                    if (mp.isPlaying && currentSongDuration > 0) {
                        val pos = mp.currentPosition.toLong()
                        _state.update { it.copy(
                            progress = pos.toFloat() / currentSongDuration,
                            currentPosition = pos,
                            totalDuration = currentSongDuration
                        ) }
                        // 更新歌词索引
                        updateCurrentLyricIndex(pos)
                    }
                }
            }
        }
    }

    private fun loadFavorites() {
        if (!favFile.exists()) return
        runCatching {
            val type = object : TypeToken<Set<String>>() {}.type
            val favs: Set<String> = Gson().fromJson(favFile.readText(), type)
            _state.update { it.copy(favorites = favs) }
        }
    }

    // ── 服务器设置 ──────────────────────────────────────────────────

    private fun loadSettings() {
        // 默认服务器地址（NeteaseCloudMusicApi Enhanced）
        val defaultServer = "http://120.25.106.168:5000"

        var server = defaultServer

        if (settingsFile.exists()) {
            runCatching {
                val json = settingsFile.readText()
                val obj = Gson().fromJson(json, SettingsData::class.java)
                if (obj.searchServer.isNotEmpty()) server = obj.searchServer
                // 自动更新旧地址（端口3000 -> 5000）
                if (server.contains(":3000")) server = defaultServer
            }
        }

        _state.update { it.copy(serverUrl = server) }
        lxApi = LxMusicApi(serverUrl = server)
        settingsFile.writeText(Gson().toJson(SettingsData(server)))
    }

    fun setServerUrl(url: String) {
        val s = url.trim()
        _state.update { it.copy(serverUrl = s) }
        lxApi = LxMusicApi(serverUrl = s)
        settingsFile.writeText(Gson().toJson(SettingsData(s)))
    }

    // ── 搜索 ──────────────────────────────────────────────────────

    fun updateSearchKeyword(keyword: String) {
        _state.update { it.copy(searchKeyword = keyword) }
    }

    fun toggleSearch() {
        _state.update { it.copy(showSearch = !_state.value.showSearch) }
    }

    fun search(keyword: String) {
        val api = lxApi ?: run {
            android.util.Log.e("MusicViewModel", "lxApi 为 null，无法搜索")
            _state.update { it.copy(searchResults = emptyList()) }
            return
        }
        if (keyword.isBlank()) return
        android.util.Log.d("MusicViewModel", "开始搜索: $keyword, 服务器: ${_state.value.serverUrl}")
        searchPage = 0
        _state.update { it.copy(isSearching = true, searchKeyword = keyword, searchResults = emptyList()) }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            val results = api.search(keyword)
            android.util.Log.d("MusicViewModel", "搜索完成，结果数: ${results.size}")
            searchPage = 1
            _state.update { it.copy(searchResults = results, isSearching = false) }
        }
    }

    /** 加载更多搜索结果（musicdl-api 暂不支持分页） */
    fun loadMoreSearchResults() {
        // musicdl-api 不支持分页，暂时留空
    }

    /** 获取播放链接并播放搜索结果 */
    fun playSearchResult(index: Int) {
        val api = lxApi ?: return
        val song = _state.value.searchResults.getOrNull(index) ?: return
        _state.update { it.copy(isSearching = true, errorMessage = "") }
        viewModelScope.launch {
            // 获取播放链接
            val url = api.getMusicUrl(song.title, source = song.source)
            if (url != null) {
                val onlineSong = song.copy(onlineUrl = url)
                // 临时创建一个播放列表来播放
                val tempPlaylist = Playlist(
                    id = "search_${System.currentTimeMillis()}",
                    name = "搜索结果",
                    songs = _state.value.searchResults.map { s ->
                        if (s.id == song.id) onlineSong else s
                    }
                )
                // 查找已有搜索结果列表，或创建新的
                val existingIndex = _state.value.playlists.indexOfFirst { it.id.startsWith("search_") }
                val updatedPlaylists = if (existingIndex >= 0) {
                    _state.value.playlists.toMutableList().apply { set(existingIndex, tempPlaylist) }
                } else {
                    _state.value.playlists + tempPlaylist
                }
                _state.update {
                    it.copy(
                        playlists = updatedPlaylists,
                        currentPlaylistId = tempPlaylist.id,
                        currentIndex = 0,
                        isPlaying = true,
                        isSearching = false
                    )
                }
                mediaPlayer?.release()
                // 记录歌曲时长
                currentSongDuration = if (onlineSong.duration > 0) onlineSong.duration else 0L
                mediaPlayer = try {
                    MediaPlayer().apply {
                        setDataSource(getApplication(), Uri.parse(url))
                        setVolume(_state.value.volume, _state.value.volume)
                        setOnErrorListener { _, what, extra ->
                            Log.e(TAG, "MediaPlayer error: what=$what extra=$extra")
                            _state.update { it.copy(isPlaying = false, errorMessage = "播放出错 (code: $what)") }
                            true
                        }
                        setOnPreparedListener {
                            currentSongDuration = it.duration.toLong()
                            it.start()
                        }
                        setOnCompletionListener {
                            if (_state.value.playMode == "single") {
                                play(_state.value.currentIndex)
                            } else {
                                next()
                            }
                        }
                        prepareAsync()
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Play failed: ${e.message}")
                    _state.update { it.copy(isPlaying = false) }
                    null
                }
                startProgressTracking()
            } else {
                _state.update { it.copy(isSearching = false, errorMessage = "获取播放链接失败，该歌曲可能无法播放") }
            }
        }
    }

    /** 将搜索结果添加到指定歌单 */
    fun addToPlaylist(song: Song, playlistId: String) {
        val api = lxApi ?: return
        viewModelScope.launch {
            val url = api.getMusicUrl(song.title, source = song.source)
            val songWithUrl = if (url != null) song.copy(onlineUrl = url) else song
            val playlist = _state.value.playlists.find { it.id == playlistId } ?: return@launch
            val updatedPlaylist = playlist.copy(songs = playlist.songs + songWithUrl)
            val updatedPlaylists = _state.value.playlists.map {
                if (it.id == playlistId) updatedPlaylist else it
            }
            _state.update { it.copy(playlists = updatedPlaylists) }
            playlistsFile.writeText(Gson().toJson(updatedPlaylists))
        }
    }

    /** 下载当前歌曲到 Download/Music/ 目录 */
    fun downloadCurrentSong() {
        val song = _state.value.currentSong ?: return
        val api = lxApi ?: return
        val app = getApplication<Application>()
        _state.update { it.copy(isDownloading = true, downloadMessage = "正在获取下载链接...") }
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val url = api.getMusicUrl(song.title, source = song.source)
                if (url == null) {
                    _state.update { it.copy(isDownloading = false, downloadMessage = "获取下载链接失败") }
                    return@launch
                }
                val ext = when (_state.value.quality) {
                    "flac", "flac24bit" -> "flac"
                    else -> "mp3"
                }
                val fileName = "${song.title} - ${song.artist}.$ext"

                _state.update { it.copy(downloadMessage = "正在下载...") }
                val downloadUrl = url
                Log.d(TAG, "下载 URL: $downloadUrl")

                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                    // Android 10+ 用 MediaStore
                    val resolver = app.contentResolver
                    val values = android.content.ContentValues().apply {
                        put(android.provider.MediaStore.Downloads.DISPLAY_NAME, fileName)
                        put(android.provider.MediaStore.Downloads.MIME_TYPE, if (ext == "flac") "audio/flac" else "audio/mpeg")
                        put(android.provider.MediaStore.Downloads.RELATIVE_PATH, "Download/Music")
                    }
                    val uri = resolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    if (uri != null) {
                        // 用 OkHttp 下载字节，再写入 MediaStore
                        val client = okhttp3.OkHttpClient.Builder()
                            .connectTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
                            .readTimeout(60, java.util.concurrent.TimeUnit.SECONDS)
                            .followRedirects(true)
                            .followSslRedirects(true)
                            .build()
                        val request = okhttp3.Request.Builder().url(downloadUrl)
                            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
                            .get().build()
                        val response = client.newCall(request).execute()
                        Log.d(TAG, "下载响应码: ${response.code}")
                        if (!response.isSuccessful) {
                            throw Exception("HTTP ${response.code}")
                        }
                        val body = response.body ?: throw Exception("空响应")
                        resolver.openOutputStream(uri)?.use { out ->
                            body.byteStream().use { inp ->
                                inp.copyTo(out)
                            }
                        } ?: throw Exception("无法写入文件")
                        _state.update { it.copy(isDownloading = false, downloadMessage = "已保存到 Download/Music/$fileName") }
                    } else {
                        _state.update { it.copy(isDownloading = false, downloadMessage = "下载失败：无法创建文件") }
                    }
                } else {
                    // Android 9 及以下
                    val dir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
                    val musicDir = java.io.File(dir, "Music")
                    musicDir.mkdirs()
                    val dest = java.io.File(musicDir, fileName)
                    val client = okhttp3.OkHttpClient.Builder()
                        .connectTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
                        .readTimeout(60, java.util.concurrent.TimeUnit.SECONDS)
                        .followRedirects(true)
                        .followSslRedirects(true)
                        .build()
                    val request = okhttp3.Request.Builder().url(downloadUrl)
                        .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
                        .get().build()
                    val response = client.newCall(request).execute()
                    if (!response.isSuccessful) {
                        throw Exception("HTTP ${response.code}")
                    }
                    val body = response.body ?: throw Exception("空响应")
                    dest.outputStream().use { out ->
                        body.byteStream().use { inp ->
                            inp.copyTo(out)
                        }
                    }
                    _state.update { it.copy(isDownloading = false, downloadMessage = "已保存到 Download/Music/$fileName") }
                }
            } catch (e: Exception) {
                Log.e(TAG, "下载失败: ${e.message}", e)
                _state.update { it.copy(isDownloading = false, downloadMessage = "下载失败: ${e.javaClass.simpleName}: ${e.message}") }
            }
        }
    }

    fun clearDownloadMessage() {
        _state.update { it.copy(downloadMessage = "") }
    }

    fun clearErrorMessage() {
        _state.update { it.copy(errorMessage = "") }
    }

    data class SettingsData(
        val searchServer: String = ""
    )

    override fun onCleared() {
        mediaPlayer?.release()
        progressJob?.cancel()
    }
}