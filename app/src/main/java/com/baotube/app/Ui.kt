package com.baotube.app

import android.content.Context
import android.view.View
import android.view.ViewGroup
import java.util.Locale

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

val VI: Locale = Locale("vi", "VN")

/** Ảnh đại diện có sẵn (biểu tượng) và bảng màu nền của hồ sơ. */
val PROFILE_EMOJIS = listOf("🐯", "🐮", "🐱", "🐶", "🐸", "🐼", "🦊", "🐵")
val PROFILE_COLORS: List<Int> = listOf(
    "#FF8A00", "#FF5A1F", "#E53935", "#EC407A",
    "#AB47BC", "#5C6BC0", "#1E88E5", "#26A69A"
).map { android.graphics.Color.parseColor(it) }

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

fun View.dp(v: Int): Int = context.dp(v)
