package com.baotube.app

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.SystemClock

/**
 * Hai vệt sáng chạy vòng quanh viền (hình tròn hoặc chữ nhật bo góc), ngược chiều nhau.
 * Chỉ để vẽ lên (foreground) của một View; View đó tự gọi invalidate() để chuyển động.
 * cornerPx < 0 nghĩa là hình tròn.
 */
class OrbitDrawable(
    private val density: Float,
    private val cornerPx: Float,
    private val secondsPerLap: Float = 3f,
    /** true: chỉ chạy một lần (hai tia xuất phát cùng chỗ, đối xứng, gặp nhau ở phía đối diện) rồi tắt. */
    private val once: Boolean = false
) : Drawable() {

    /** Tắt thì không vẽ gì (dùng khi nút đang ẩn nhường chỗ cho vệt sáng ở chỗ khác). */
    var active = true

    private var t0 = SystemClock.uptimeMillis()
    private var started = !once
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val path = Path()
    private val seg = Path()
    private val measure = PathMeasure()
    private val rect = RectF()
    private var pathW = 0
    private var pathH = 0
    private var len = 0f

    private val steps = 16            // số đoạn nhỏ tạo đuôi mờ dần
    private val tailFraction = 0.17f  // độ dài đuôi so với chu vi

    /** Chế độ một lần: chạy lại từ đầu. */
    fun restart() { t0 = SystemClock.uptimeMillis(); started = true }

    /** Chế độ một lần: còn đang chạy không (để View biết cần vẽ lại). */
    fun running(): Boolean = once && started && (SystemClock.uptimeMillis() - t0) < secondsPerLap * 1000f

    private fun rebuild() {
        val inset = 1.6f * density
        rect.set(inset, inset, bounds.width() - inset, bounds.height() - inset)
        path.reset()
        if (cornerPx < 0f) path.addOval(rect, Path.Direction.CW)
        else path.addRoundRect(rect, cornerPx, cornerPx, Path.Direction.CW)
        measure.setPath(path, false)
        len = measure.length
        pathW = bounds.width(); pathH = bounds.height()
    }

    private fun piece(from: Float, to: Float) {
        // đoạn [from, to] trên đường viền, có xử lý vòng qua điểm đầu
        var a = from % len; if (a < 0) a += len
        val b = a + (to - from)
        seg.reset()
        if (b <= len) {
            measure.getSegment(a, b, seg, true)
        } else {
            measure.getSegment(a, len, seg, true)
            measure.getSegment(0f, b - len, seg, true)
        }
    }

    private fun streak(c: Canvas, head: Float, dir: Int) {
        val tail = len * tailFraction
        val step = tail / steps
        for (i in 0 until steps) {
            val k = 1f - i / steps.toFloat()                 // 1 ở đầu, nhỏ dần về đuôi
            val a = (255f * k * k).toInt().coerceIn(0, 255)
            paint.color = Color.argb(a, 200, 255, 225)
            paint.strokeWidth = (1.4f + 1.6f * k) * density
            val p0 = head - dir * i * step
            val p1 = head - dir * (i + 1) * step
            piece(minOf(p0, p1), maxOf(p0, p1))
            c.drawPath(seg, paint)
        }
    }

    override fun draw(canvas: Canvas) {
        if (!active) return
        if (bounds.width() <= 0 || bounds.height() <= 0) return
        if (bounds.width() != pathW || bounds.height() != pathH) rebuild()
        if (len <= 0f) return
        val t = (SystemClock.uptimeMillis() - t0) / 1000f
        val f: Float
        if (once) {
            if (!started || t >= secondsPerLap) return
            f = t / secondsPerLap * 0.5f      // chạy nửa vòng mỗi tia thì gặp nhau
        } else {
            f = (t / secondsPerLap) % 1f
        }
        streak(canvas, f * len, 1)               // chạy thuận chiều kim đồng hồ
        streak(canvas, (1f - f) * len, -1)       // chạy ngược lại, hai vệt gặp nhau mỗi nửa vòng
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
