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
    val favorites: Set<String> = emptySet(),
    // 在线搜索相关
    val serverUrl: String = "",
    val searchResults: List<Song> = emptyList(),
    val isSearching: Boolean = false,
    val searchKeyword: String = "",
    val showSearch: Boolean = false
) {
    val currentPlaylist: Playlist? get() = playlists.find { it.id == currentPlaylistId } ?: playlists.firstOrNull()
    val currentSong: Song? get() = currentPlaylist?.songs?.getOrNull(currentIndex)
}

class MusicViewModel(app: Application) : AndroidViewModel(app) {
    companion object {
        private const val TAG = "MusicViewModel"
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
        if (!playlistsFile.exists()) return
        runCatching {
            val type = object : TypeToken<List<Playlist>>() {}.type
            val lists: List<Playlist> = Gson().fromJson(playlistsFile.readText(), type)
            _state.update { it.copy(playlists = lists) }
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
                val url = lxApi?.getMusicUrl(song.id, source = song.source)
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
                }
            }
            return
        }
        // 记录歌曲时长（毫秒），先用 API 值，后面 onPrepared 会用 MediaPlayer 实际值覆盖
        currentSongDuration = if (song.duration > 0) song.duration else 0L
        _state.update { it.copy(currentIndex = index, isPlaying = true) }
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
                    _state.update { it.copy(isPlaying = false) }
                    true
                }
                setOnPreparedListener {
                    // 以 MediaPlayer 实际时长为准（流媒体 URL 返回的音频才是真实长度）
                    currentSongDuration = it.duration.toLong()
                    it.start()
                }
                setOnCompletionListener { next() }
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
        val size = _state.value.currentPlaylist?.songs?.size ?: return
        play((_state.value.currentIndex + 1) % size)
    }

    fun previous() {
        val size = _state.value.currentPlaylist?.songs?.size ?: return
        play((_state.value.currentIndex - 1 + size) % size)
    }

    fun setVolume(v: Float) {
        val vol = v.coerceIn(0f, 1f)
        mediaPlayer?.setVolume(vol, vol)
        _state.update { it.copy(volume = vol) }
    }

    fun toggleFavorite(songId: String) {
        val favs = _state.value.favorites.toMutableSet()
        if (favs.contains(songId)) favs.remove(songId) else favs.add(songId)
        _state.update { it.copy(favorites = favs) }
        favFile.writeText(Gson().toJson(favs))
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
        // 默认服务器地址
        val defaultSearch = "http://120.25.106.168:3000"
        val defaultUrl = "http://120.25.106.168:8080"

        var searchServer = defaultSearch
        var urlServer = defaultUrl

        if (settingsFile.exists()) {
            runCatching {
                val json = settingsFile.readText()
                val obj = Gson().fromJson(json, SettingsData::class.java)
                if (obj.searchServer.isNotEmpty()) searchServer = obj.searchServer
                if (obj.urlServer.isNotEmpty()) urlServer = obj.urlServer
            }
        }

        _state.update { it.copy(serverUrl = searchServer) }
        lxApi = LxMusicApi(searchServerUrl = searchServer, urlServerUrl = urlServer)
        settingsFile.writeText(Gson().toJson(SettingsData(searchServer, urlServer)))
    }

    fun setServerUrl(searchUrl: String, urlServer: String) {
        val s = searchUrl.trim()
        val u = urlServer.trim()
        _state.update { it.copy(serverUrl = s) }
        lxApi = LxMusicApi(searchServerUrl = s, urlServerUrl = u)
        settingsFile.writeText(Gson().toJson(SettingsData(s, u)))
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
            val results = api.search(keyword, offset = 0, limit = searchPageSize)
            android.util.Log.d("MusicViewModel", "搜索完成，结果数: ${results.size}")
            searchPage = 1
            _state.update { it.copy(searchResults = results, isSearching = false) }
        }
    }

    /** 加载更多搜索结果 */
    fun loadMoreSearchResults() {
        val api = lxApi ?: return
        val keyword = _state.value.searchKeyword
        if (keyword.isBlank() || isLoadingMore) return
        isLoadingMore = true
        viewModelScope.launch {
            val results = api.search(keyword, offset = searchPage * searchPageSize, limit = searchPageSize)
            if (results.isNotEmpty()) {
                searchPage++
                _state.update { state ->
                    state.copy(searchResults = state.searchResults + results)
                }
            }
            isLoadingMore = false
        }
    }

    /** 获取播放链接并播放搜索结果 */
    fun playSearchResult(index: Int) {
        val api = lxApi ?: return
        val song = _state.value.searchResults.getOrNull(index) ?: return
        _state.update { it.copy(isSearching = true) }
        viewModelScope.launch {
            // 从搜索服务获取播放链接（网易云 ID）
            val url = api.getMusicUrl(song.id, source = song.source)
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
                            _state.update { it.copy(isPlaying = false) }
                            true
                        }
                        setOnPreparedListener {
                            currentSongDuration = it.duration.toLong()
                            it.start()
                        }
                        setOnCompletionListener { next() }
                        prepareAsync()
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Play failed: ${e.message}")
                    _state.update { it.copy(isPlaying = false) }
                    null
                }
                startProgressTracking()
            } else {
                _state.update { it.copy(isSearching = false) }
            }
        }
    }

    /** 将搜索结果添加到指定歌单 */
    fun addToPlaylist(song: Song, playlistId: String) {
        val api = lxApi ?: return
        viewModelScope.launch {
            val url = api.getMusicUrl(song.id, source = song.source)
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

    /** 下载歌曲到本地 */
    fun downloadSong(song: Song) {
        val api = lxApi ?: return
        val app = getApplication<Application>()
        viewModelScope.launch {
            val url = api.getMusicUrl(song.id, source = song.source) ?: return@launch
            val songWithUrl = song.copy(onlineUrl = url)
            val dest = "${app.getExternalFilesDir(null)}/Music/${song.title}.mp3"
            api.downloadSong(songWithUrl, dest)
        }
    }

    data class SettingsData(
        val searchServer: String = "",
        val urlServer: String = ""
    )

    override fun onCleared() {
        mediaPlayer?.release()
        progressJob?.cancel()
    }
}