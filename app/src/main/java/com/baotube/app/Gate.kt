package com.baotube.app

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import java.security.MessageDigest
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Khóa mã kích hoạt: lần đầu mở app phải nhập đúng mã, sau đó máy nhớ.
 * Mã không được ghi nguyên văn trong app, chỉ ghi dạng băm một chiều (PBKDF2).
 */
object Gate {
    private const val HASH = "62162f8d0b6b6db2f3bc3ea1e644d5a836432d3b67e92989a0da1a7f2954d99b"
    private val SALT = "BiEmTube.gate.v1".toByteArray()
    private const val ITER = 120000
    private const val MAX_TRIES = 5
    private const val LOCK_MS = 5 * 60 * 1000L

    private fun sp(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences("baotube_gate", Context.MODE_PRIVATE)

    fun unlocked(ctx: Context): Boolean = sp(ctx).getBoolean("ok", false)

    /** Số giây còn bị khóa do nhập sai nhiều lần (0 nếu không bị khóa). */
    fun lockedSeconds(ctx: Context): Int {
        val until = sp(ctx).getLong("until", 0L)
        val now = System.currentTimeMillis()
        return if (until > now) ((until - now) / 1000 + 1).toInt() else 0
    }

    private fun hash(code: String): String {
        val spec = PBEKeySpec(code.toCharArray(), SALT, ITER, 256)
        val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return bytes.joinToString("") { "%02x".format(it) }
    }

    /** true nếu đúng mã (và đã ghi nhớ). Sai nhiều lần liên tiếp thì khóa vài phút. */
    fun tryCode(ctx: Context, input: String): Boolean {
        if (lockedSeconds(ctx) > 0) return false
        val s = sp(ctx)
        val ok = MessageDigest.isEqual(hash(input.trim()).toByteArray(), HASH.toByteArray())
        if (ok) {
            s.edit().putBoolean("ok", true).putInt("fails", 0).putLong("until", 0L).apply()
            return true
        }
        val fails = s.getInt("fails", 0) + 1
        if (fails >= MAX_TRIES) {
            s.edit().putInt("fails", 0).putLong("until", System.currentTimeMillis() + LOCK_MS).apply()
        } else {
            s.edit().putInt("fails", fails).apply()
        }
        return false
    }
}
