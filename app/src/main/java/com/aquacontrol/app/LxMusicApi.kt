package com.aquacontrol.app

import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 音乐 API 客户端
 * 搜索: NeteaseCloudMusicApi (端口 3000)
 * 播放链接: lx-music-api-server (端口 8080)
 */
class LxMusicApi(
    private var searchServerUrl: String,   // 搜索服务器地址
    private var urlServerUrl: String       // 播放链接服务器地址
) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val gson = Gson()

    /** 更新服务器地址 */
    fun setSearchServer(url: String) { searchServerUrl = url.trimEnd('/') }
    fun setUrlServer(url: String) { urlServerUrl = url.trimEnd('/') }

    /** 搜索歌曲（酷我音乐，从 App 直接请求） */
    suspend fun search(keyword: String, offset: Int = 0, limit: Int = 30): List<Song> {
        return withContext(Dispatchers.IO) {
            try {
                val page = (offset / limit)
                val url = "http://search.kuwo.cn/r.s?client=kt&all=$keyword&pn=$page&rn=$limit&uid=2574109560&ver=kwplayer_ar_8.5.4.2&vipver=1&ft=music&cluster=0&strategy=2012&encoding=utf8&rformat=json&mobi=1&issubtitle=1"
                android.util.Log.d("LxMusicApi", "酷我搜索: $url")
                val request = Request.Builder().url(url)
                    .header("User-Agent", "kwplayer_ar_8.5.4.2")
                    .header("Referer", "http://m.kuwo.cn/")
                    .get().build()
                val response = client.newCall(request).execute()
                val body = response.body?.string() ?: "{}"
                android.util.Log.d("LxMusicApi", "酷我搜索响应: ${body.take(500)}")
                val result = gson.fromJson(body, KuwoSearchResponse::class.java)
                val songs = result.abslist?.map { it.toSong() } ?: emptyList()
                android.util.Log.d("LxMusicApi", "酷我搜索到 ${songs.size} 首歌")
                songs
            } catch (e: Exception) {
                android.util.Log.e("LxMusicApi", "酷我搜索失败: ${e.message}", e)
                emptyList()
            }
        }
    }

    /** 获取播放链接（通过托管 API + 酷我音源，能拿完整歌曲） */
    suspend fun getMusicUrl(songId: String, source: String = "kw", quality: String = "320k"): String? {
        return withContext(Dispatchers.IO) {
            try {
                val url = "https://lxmusicapi.onrender.com/url/$source/$songId/$quality"
                android.util.Log.d("LxMusicApi", "获取播放链接: $url")
                val request = Request.Builder().url(url)
                    .header("X-Request-Key", "share-v3")
                    .get().build()
                val response = client.newCall(request).execute()
                val body = response.body?.string() ?: return@withContext null
                android.util.Log.d("LxMusicApi", "播放链接响应: ${body.take(200)}")
                val result = gson.fromJson(body, HostedMusicUrlResponse::class.java)
                result.url.ifEmpty { null }
            } catch (e: Exception) {
                android.util.Log.e("LxMusicApi", "获取播放链接失败: ${e.message}", e)
                null
            }
        }
    }

    private suspend fun getMusicUrlFromServer(songId: String, source: String, quality: String): String? {
        return withContext(Dispatchers.IO) {
            try {
                val url = "$urlServerUrl/url?source=$source&songId=$songId&quality=$quality"
                val request = Request.Builder().url(url).get().build()
                val response = client.newCall(request).execute()
                val body = response.body?.string() ?: return@withContext null
                val result = gson.fromJson(body, MusicUrlResponse::class.java)
                result.url.ifEmpty { null }
            } catch (e: Exception) {
                null
            }
        }
    }

    private suspend fun getMusicUrlFromHosted(songId: String, source: String, quality: String): String? {
        return withContext(Dispatchers.IO) {
            try {
                val url = "https://lxmusicapi.onrender.com/url/$source/$songId/$quality"
                val request = Request.Builder().url(url)
                    .header("X-Request-Key", "share-v3")
                    .get().build()
                val response = client.newCall(request).execute()
                val body = response.body?.string() ?: return@withContext null
                val result = gson.fromJson(body, HostedMusicUrlResponse::class.java)
                result.url.ifEmpty { null }
            } catch (e: Exception) {
                null
            }
        }
    }

    /** 获取歌词（网易云 API，通过歌名搜索匹配 ID） */
    suspend fun getLyric(songId: String, songName: String = "", artist: String = ""): String? {
        return withContext(Dispatchers.IO) {
            try {
                // 用歌名+歌手搜索网易云，拿到网易云的 song ID
                val keyword = if (artist.isNotEmpty()) "$songName $artist" else songName
                if (keyword.isBlank()) return@withContext null
                val searchUrl = "$searchServerUrl/search?keywords=${java.net.URLEncoder.encode(keyword, "UTF-8")}&type=1&limit=5"
                val searchReq = Request.Builder().url(searchUrl).get().build()
                val searchResp = client.newCall(searchReq).execute()
                val searchBody = searchResp.body?.string() ?: "{}"
                val searchResult = gson.fromJson(searchBody, NeteaseSearchResponse::class.java)
                // 找最匹配的（名称完全一致优先）
                val neteaseId = searchResult.result?.songs?.firstOrNull { it.name == songName }?.id
                    ?: searchResult.result?.songs?.firstOrNull()?.id
                    ?: return@withContext null
                // 用网易云 ID 获取歌词
                val url = "$searchServerUrl/lyric?id=$neteaseId"
                val request = Request.Builder().url(url).get().build()
                val response = client.newCall(request).execute()
                val body = response.body?.string() ?: return@withContext null
                val result = gson.fromJson(body, NeteaseLyricResponse::class.java)
                result.lrc?.lyric
            } catch (e: Exception) {
                e.printStackTrace()
                null
            }
        }
    }

    /** 获取封面图片 URL */
    suspend fun getCoverUrl(songId: String): String? {
        return withContext(Dispatchers.IO) {
            try {
                val url = "$searchServerUrl/song/detail?ids=$songId"
                val request = Request.Builder().url(url).get().build()
                val response = client.newCall(request).execute()
                val body = response.body?.string() ?: return@withContext null
                val result = gson.fromJson(body, NeteaseDetailResponse::class.java)
                result.songs?.firstOrNull()?.al?.picUrl
            } catch (e: Exception) {
                e.printStackTrace()
                null
            }
        }
    }

    /** 下载歌曲到本地 */
    suspend fun downloadSong(song: Song, destPath: String): String? {
        return withContext(Dispatchers.IO) {
            try {
                val url = song.onlineUrl
                if (url.isEmpty()) return@withContext null
                val request = Request.Builder().url(url).get().build()
                val response = client.newCall(request).execute()
                val body = response.body ?: return@withContext null
                val file = java.io.File(destPath)
                file.parentFile?.mkdirs()
                file.outputStream().use { out ->
                    body.byteStream().use { inp ->
                        inp.copyTo(out)
                    }
                }
                destPath
            } catch (e: Exception) {
                e.printStackTrace()
                null
            }
        }
    }

    // ── 酷我音乐搜索数据类 ─────────────────────────────────────

    data class KuwoSearchResponse(
        val abslist: List<KuwoSong>? = null,
        val TOTAL: String = "0"
    )

    data class KuwoSong(
        val MUSICRID: String = "",
        val SONGNAME: String = "",
        val ARTIST: String = "",
        val ALBUM: String = "",
        val ALBUMPIC: String = "",
        val web_albumpic_short: String = "",
        val hts_MVPIC: String = "",
        val DURATION: String = "0"
    ) {
        fun toSong(): Song {
            val rid = MUSICRID.removePrefix("MUSIC_")
            // 封面 URL 优先级：ALBUMPIC > hts_MVPIC(MV图，可用) > web_albumpic_short(CDN，已失效)
            val cover = when {
                ALBUMPIC.isNotEmpty() && ALBUMPIC.startsWith("http") -> ALBUMPIC
                hts_MVPIC.isNotEmpty() -> hts_MVPIC
                web_albumpic_short.isNotEmpty() -> "https://img2.kuwo.cn/albumcover/$web_albumpic_short"
                else -> ""
            }
            return Song(
                id = rid,
                title = SONGNAME.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">"),
                artist = ARTIST.replace("&amp;", "&"),
                album = ALBUM,
                coverUrl = cover,
                source = "kw",
                duration = DURATION.toLongOrNull()?.times(1000) ?: 0L
            )
        }
    }

    // ── 酷我歌词数据类 ─────────────────────────────────────

    data class KuwoLyricResponse(
        val data: KuwoLyricData? = null,
        val status: Int = 0
    )

    data class KuwoLyricData(
        val lrclist: List<KuwoLyricLine>? = null
    )

    data class KuwoLyricLine(
        val time: String = "0",
        val lineLyric: String = ""
    )

    // ── 网易云音乐 API 数据类 ─────────────────────────────────────

    data class NeteaseSearchResponse(
        val result: NeteaseSearchResult? = null
    )

    data class NeteaseSearchResult(
        val songs: List<NeteaseSong>? = null
    )

    data class NeteaseSong(
        val id: Long = 0,
        val name: String = "",
        val artists: List<NeteaseArtist>? = null,
        val album: NeteaseAlbum? = null,
        val duration: Long = 0L
    ) {
        fun toSong(): Song {
            return Song(
                id = id.toString(),
                title = name,
                artist = artists?.joinToString("/") { it.name } ?: "",
                album = album?.name ?: "",
                coverUrl = album?.picUrl ?: "",
                source = "wy",
                duration = duration
            )
        }
    }

    data class NeteaseArtist(val name: String = "")

    data class NeteaseAlbum(
        val name: String = "",
        val picUrl: String = ""
    )

    data class NeteaseLyricResponse(
        val lrc: NeteaseLrc? = null
    )

    data class NeteaseLrc(val lyric: String = "")

    data class NeteaseDetailResponse(
        val songs: List<NeteaseDetailSong>? = null
    )

    data class NeteaseDetailSong(val al: NeteaseAlbum? = null)

    // ── 网易云播放链接数据类 ─────────────────────────────────────

    data class NeteaseSongUrlResponse(
        val code: Int = 0,
        val data: List<NeteaseSongUrlData>? = null
    )

    data class NeteaseSongUrlData(
        val id: Long = 0,
        val url: String? = null,
        val fee: Int = 0,
        val freeTrialInfo: NeteaseFreeTrial? = null
    )

    data class NeteaseFreeTrial(
        val start: Int = 0,
        val end: Int = 0
    )

    // ── 播放链接 API 数据类 ─────────────────────────────────────

    data class MusicUrlResponse(
        val code: Int = 0,
        val message: String = "",
        val url: String = ""
    )

    // 托管 API 响应格式: {"code":0,"msg":"success","url":"..."}
    data class HostedMusicUrlResponse(
        val code: Int = -1,
        val msg: String = "",
        val url: String = ""
    )
}
