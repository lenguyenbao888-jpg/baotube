package com.baotube.app

import android.os.Handler
import android.os.Looper

/**
 * Trạng thái video đang phát, dùng chung giữa MainActivity (WebView) và PlaybackService (thông báo).
 * Lệnh từ thông báo đi ngược lại WebView qua [handler].
 */
object Media {
    @Volatile var videoId = ""
    @Volatile var title = ""
    @Volatile var artist = ""
    @Volatile var artUrl = ""
    @Volatile var playing = false
    @Volatile var posMs = 0L
    @Volatile var durMs = 0L
    @Volatile var serviceRunning = false

    /** Do MainActivity đặt; chạy trên luồng chính. Lệnh: "play", "pause", "seek:<giây>". */
    @Volatile var handler: ((String) -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())

    fun send(cmd: String) {
        val h = handler ?: return
        main.post { h(cmd) }
    }
}
