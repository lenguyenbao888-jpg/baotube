package com.baotube.app

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject

/** Cài đặt chỉ lưu trên máy (SharedPreferences), không gửi đi đâu. */
object Prefs {
    private lateinit var sp: SharedPreferences

    fun init(ctx: Context) {
        if (!::sp.isInitialized) {
            sp = ctx.applicationContext.getSharedPreferences("baotube", Context.MODE_PRIVATE)
        }
    }

    var blockAds: Boolean
        get() = sp.getBoolean("blockAds", true)
        set(v) = sp.edit().putBoolean("blockAds", v).apply()

    var backgroundPlay: Boolean
        get() = sp.getBoolean("backgroundPlay", true)
        set(v) = sp.edit().putBoolean("backgroundPlay", v).apply()

    var showShorts: Boolean
        get() = sp.getBoolean("showShorts", false)
        set(v) = sp.edit().putBoolean("showShorts", v).apply()

    var showComments: Boolean
        get() = sp.getBoolean("showComments", false)
        set(v) = sp.edit().putBoolean("showComments", v).apply()

    var showYou: Boolean
        get() = sp.getBoolean("showYou", false)
        set(v) = sp.edit().putBoolean("showYou", v).apply()

    var listLayout: Boolean
        get() = sp.getBoolean("listLayout", false)
        set(v) = sp.edit().putBoolean("listLayout", v).apply()

    /** Nút cài đặt nổi: dính cạnh phải hay trái, và vị trí dọc (0..1). */
    var fabRight: Boolean
        get() = sp.getBoolean("fabRight", true)
        set(v) = sp.edit().putBoolean("fabRight", v).apply()

    var fabY: Float
        get() = sp.getFloat("fabY", 0.35f)
        set(v) = sp.edit().putFloat("fabY", v).apply()

    /** Lần cuối bạn chọn kiểu phát nào (true = ngẫu nhiên), dùng khi bấm Bài sau ở thông báo. */
    fun queueShuffle(): Boolean = sp.getBoolean("queueShuffle", false)
    fun setQueueShuffle(v: Boolean) = sp.edit().putBoolean("queueShuffle", v).apply()

    /** Phát danh sách Đã lưu: lặp lại khi hết danh sách. */
    var queueRepeat: Boolean
        get() = sp.getBoolean("queueRepeat", false)
        set(v) = sp.edit().putBoolean("queueRepeat", v).apply()

    /** Cá nhân: chỉ lưu trên máy. */
    var nickname: String
        get() = sp.getString("nickname", "") ?: ""
        set(v) = sp.edit().putString("nickname", v).apply()

    var avatarIdx: Int
        get() = sp.getInt("avatarIdx", 0).coerceIn(0, PROFILE_EMOJIS.size - 1)
        set(v) = sp.edit().putInt("avatarIdx", v).apply()

    var colorIdx: Int
        get() = sp.getInt("colorIdx", 0).coerceIn(0, PROFILE_COLORS.size - 1)
        set(v) = sp.edit().putInt("colorIdx", v).apply()

    var avatarUrl: String
        get() = sp.getString("avatarUrl", "") ?: ""
        set(v) = sp.edit().putString("avatarUrl", v).apply()

    fun toJson(): String = JSONObject()
        .put("blockAds", blockAds)
        .put("backgroundPlay", backgroundPlay)
        .put("showShorts", showShorts)
        .put("showComments", showComments)
        .put("showYou", showYou)
        .put("listLayout", listLayout)
        .toString()
}
