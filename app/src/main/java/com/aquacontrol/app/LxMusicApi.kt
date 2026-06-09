package com.aquacontrol.app

import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 音乐 API 客户端（基于 musicdl-api）
 * - 搜索：/api/search
 * - 播放链接：/api/playurl
 * - 歌词：/api/lyric
 * - 下载：/api/download
 */
class LxMusicApi(
    private var serverUrl: String  // musicdl-api 服务器地址，如 http://IP:5000
) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private val gson = Gson()

    /** 更新服务器地址 */
    fun setServerUrl(url: String) { serverUrl = url.trimEnd('/') }

    /**
     * 搜索歌曲
     * @param keyword 搜索关键词
     * @param source 音源：netease/kuwo/kugou/migu/qq/soda
     * @return 搜索结果列表
     */
    suspend fun search(keyword: String, source: String = "migu"): List<Song> {
        return withContext(Dispatchers.IO) {
            try {
                val url = "$serverUrl/api/search?keyword=${java.net.URLEncoder.encode(keyword, "UTF-8")}&source=$source"
                android.util.Log.d("LxMusicApi", "搜索: $url")
                val request = Request.Builder().url(url).get().build()
                val response = client.newCall(request).execute()
                val body = response.body?.string() ?: "{}"
                android.util.Log.d("LxMusicApi", "搜索响应: ${body.take(500)}")
                val result = gson.fromJson(body, SearchResponse::class.java)
                val songs = result.data?.map { it.toSong() } ?: emptyList()
                android.util.Log.d("LxMusicApi", "搜索到 ${songs.size} 首歌")
                songs
            } catch (e: Exception) {
                android.util.Log.e("LxMusicApi", "搜索失败: ${e.message}", e)
                emptyList()
            }
        }
    }

    /**
     * 获取播放链接
     * @param songName 歌曲名称
     * @param source 音源
     * @return 播放链接 URL，失败返回 null
     */
    suspend fun getMusicUrl(songName: String, source: String = "migu"): String? {
        return withContext(Dispatchers.IO) {
            try {
                val url = "$serverUrl/api/playurl?keyword=${java.net.URLEncoder.encode(songName, "UTF-8")}&source=$source"
                android.util.Log.d("LxMusicApi", "获取播放链接: $url")
                val request = Request.Builder().url(url).get().build()
                val response = client.newCall(request).execute()
                val body = response.body?.string() ?: "{}"
                android.util.Log.d("LxMusicApi", "播放链接响应: ${body.take(300)}")
                val result = gson.fromJson(body, PlayUrlResponse::class.java)
                val playUrl = result.data?.url
                if (!playUrl.isNullOrEmpty()) {
                    android.util.Log.d("LxMusicApi", "获取成功: $playUrl")
                    return@withContext playUrl
                }
                android.util.Log.e("LxMusicApi", "获取播放链接失败")
                null
            } catch (e: Exception) {
                android.util.Log.e("LxMusicApi", "获取播放链接失败: ${e.message}", e)
                null
            }
        }
    }

    /**
     * 获取歌词
     * @param songName 歌曲名称
     * @param source 音源
     * @return LRC 格式歌词文本，失败返回 null
     */
    suspend fun getLyric(songName: String, source: String = "migu"): String? {
        return withContext(Dispatchers.IO) {
            try {
                val url = "$serverUrl/api/lyric?keyword=${java.net.URLEncoder.encode(songName, "UTF-8")}&source=$source"
                android.util.Log.d("LxMusicApi", "获取歌词: $url")
                val request = Request.Builder().url(url).get().build()
                val response = client.newCall(request).execute()
                val body = response.body?.string() ?: "{}"
                val result = gson.fromJson(body, LyricResponse::class.java)
                result.data?.lyric
            } catch (e: Exception) {
                android.util.Log.e("LxMusicApi", "获取歌词失败: ${e.message}", e)
                null
            }
        }
    }

    // ── 响应数据类 ─────────────────────────────────────

    data class SearchResponse(
        val code: Int = 0,
        val count: Int = 0,
        val data: List<SearchSong>? = null
    )

    data class SearchSong(
        val name: String = "",
        val singers: String = "",
        val source: String = "",
        val ext: String = "mp3",
        val url: String = "",
        val album: String = "",
        val duration: String = "",
        val cover_url: String = "",
        val lyric: String = "",
        val has_url: Boolean = false
    ) {
        fun toSong(): Song {
            // 解析 duration "00:03:21" -> 毫秒
            val durMs = try {
                val parts = duration.split(":")
                if (parts.size == 3) {
                    (parts[0].toLongOrNull() ?: 0) * 3600000 +
                    (parts[1].toLongOrNull() ?: 0) * 60000 +
                    (parts[2].toLongOrNull() ?: 0) * 1000
                } else 0L
            } catch (e: Exception) { 0L }

            return Song(
                id = "${name}_${singers}",
                title = name,
                artist = singers,
                album = album,
                coverUrl = cover_url,
                onlineUrl = url,
                source = source,
                duration = durMs
            )
        }
    }

    data class PlayUrlResponse(
        val code: Int = 0,
        val data: PlayUrlData? = null
    )

    data class PlayUrlData(
        val name: String = "",
        val singers: String = "",
        val url: String = "",
        val ext: String = "mp3",
        val cover_url: String = "",
        val album: String = "",
        val lyric: String = "",
        val duration: String = ""
    )

    data class LyricResponse(
        val code: Int = 0,
        val data: LyricData? = null
    )

    data class LyricData(
        val name: String = "",
        val lyric: String = ""
    )
}
