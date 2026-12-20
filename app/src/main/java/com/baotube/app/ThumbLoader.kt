package com.baotube.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/** Tải ảnh nhỏ (thumbnail, ảnh đại diện) ở luồng nền, có bộ nhớ đệm. Chỉ nhận link https. */
object ThumbLoader {
    private val cache = LruCache<String, Bitmap>(48)
    private val pool = Executors.newFixedThreadPool(3)
    private val main = Handler(Looper.getMainLooper())

    fun load(url: String, view: ImageView) {
        view.tag = url
        val cached = cache.get(url)
        if (cached != null) {
            view.setImageBitmap(cached)
            return
        }
        view.setImageDrawable(null)
        if (!url.startsWith("https://")) return
        pool.execute {
            try {
                val c = URL(url).openConnection() as HttpURLConnection
                c.connectTimeout = 8000
                c.readTimeout = 8000
                val bmp = c.inputStream.use { BitmapFactory.decodeStream(it) }
                if (bmp != null) {
                    cache.put(url, bmp)
                    main.post { if (view.tag == url) view.setImageBitmap(bmp) }
                }
            } catch (e: Exception) {
                // không tải được thì để trống
            }
        }
    }
}
