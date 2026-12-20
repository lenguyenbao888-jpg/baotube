package com.baotube.app

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView

/** Ảnh đại diện tròn: nền màu + biểu tượng, hoặc ảnh từ link https. */
class AvatarView(ctx: Context) : FrameLayout(ctx) {

    private val emojiView = TextView(ctx).apply { gravity = Gravity.CENTER }
    private val photoView = ImageView(ctx).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        visibility = View.GONE
    }

    init {
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(PROFILE_COLORS[0])
        }
        clipToOutline = true
        addView(emojiView, LayoutParams(MATCH, MATCH))
        addView(photoView, LayoutParams(MATCH, MATCH))
    }

    fun set(emoji: String, color: Int, url: String) {
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
        }
        emojiView.text = emoji
        if (url.startsWith("https://")) {
            // Biểu tượng vẫn nằm dưới: nếu link ảnh lỗi thì vẫn thấy biểu tượng thay vì vòng tròn trống
            emojiView.visibility = View.VISIBLE
            photoView.visibility = View.VISIBLE
            ThumbLoader.load(url, photoView)
        } else {
            photoView.visibility = View.GONE
            emojiView.visibility = View.VISIBLE
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        emojiView.setTextSize(TypedValue.COMPLEX_UNIT_PX, h * 0.52f)
    }
}
