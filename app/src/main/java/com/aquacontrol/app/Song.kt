package com.aquacontrol.app

data class Song(
    val id: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val coverUrl: String = "",      // 网络封面URL 或 本地路径
    val audioPath: String = "",     // 本地音频文件路径
    val onlineUrl: String = "",     // 在线播放链接
    val source: String = "",        // 音源标识 (kw/kg/tx/wy/mg)
    val duration: Long = 0L,
    val isFavorite: Boolean = false
)