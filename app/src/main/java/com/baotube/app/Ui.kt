package com.baotube.app

import android.content.Context
import android.view.View
import android.view.ViewGroup
import java.util.Locale

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

val VI: Locale = Locale("vi", "VN")

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

fun View.dp(v: Int): Int = context.dp(v)
