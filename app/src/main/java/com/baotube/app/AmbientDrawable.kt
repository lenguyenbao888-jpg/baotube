package com.baotube.app

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.SystemClock
import kotlin.math.PI
import kotlin.math.sin

/**
 * Nền động cho ngăn kéo: màu xanh đổi chậm + vài nốt nhạc mờ bay lên.
 * Chỉ vẽ lại khi có người gọi invalidate (ngăn kéo đang mở), nên đóng lại là không tốn pin.
 */
class AmbientDrawable(private val density: Float, private val cornerPx: Float) : Drawable() {

    private val t0 = SystemClock.uptimeMillis()
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val note = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; strokeCap = Paint.Cap.ROUND }
    private val clip = Path()
    private val path = Path()
    private val rect = RectF()

    // Bảng màu đỉnh ngăn kéo: xanh lá đậm -> xanh ngọc -> xanh đen -> quay lại
    private val tops = intArrayOf(
        Color.parseColor("#0C3A20"), Color.parseColor("#0A3B35"),
        Color.parseColor("#082A33"), Color.parseColor("#0C3A20")
    )
    private val bottoms = intArrayOf(
        Color.parseColor("#000000"), Color.parseColor("#02100F"),
        Color.parseColor("#020A10"), Color.parseColor("#000000")
    )

    private class Note(val x: Float, val speed: Float, val phase: Float, val size: Float, val kind: Int, val sway: Float)

    private val notes: List<Note> = run {
        val r = java.util.Random(7)
        List(11) { i ->
            Note(
                x = 0.08f + 0.84f * ((i * 0.618f) % 1f),
                speed = 0.018f + r.nextFloat() * 0.016f,   // chu kỳ ~ 30–55 giây
                phase = r.nextFloat(),
                size = 9f + r.nextFloat() * 8f,            // dp
                kind = i % 2,
                sway = 8f + r.nextFloat() * 12f
            )
        }
    }

    private fun lerp(a: Int, b: Int, f: Float): Int = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * f).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * f).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f).toInt()
    )

    private fun pick(arr: IntArray, pos: Float): Int {
        val n = arr.size - 1
        val p = (pos % 1f) * n
        val i = p.toInt().coerceIn(0, n - 1)
        return lerp(arr[i], arr[i + 1], p - i)
    }

    override fun draw(canvas: Canvas) {
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        if (w <= 0f || h <= 0f) return
        val t = (SystemClock.uptimeMillis() - t0) / 1000f

        // bo tròn góc phải của ngăn kéo
        clip.reset()
        rect.set(0f, 0f, w, h)
        clip.addRoundRect(rect, floatArrayOf(0f, 0f, cornerPx, cornerPx, cornerPx, cornerPx, 0f, 0f), Path.Direction.CW)
        canvas.save()
        canvas.clipPath(clip)

        val pos = t / 28f   // một vòng đổi màu ~28 giây
        bg.shader = LinearGradient(0f, 0f, 0f, h, pick(tops, pos), pick(bottoms, pos), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, bg)

        for (n in notes) {
            val f = (t * n.speed + n.phase) % 1f           // 0 = đáy, 1 = đỉnh
            val s = n.size * density
            val y = h + s * 3f - f * (h + s * 6f)
            val x = n.x * w + sin(t * 0.5f + n.phase * 2f * PI.toFloat()) * n.sway * density
            // hiện dần ở đáy, tan dần ở đỉnh
            val fade = when {
                f < 0.12f -> f / 0.12f
                f > 0.75f -> (1f - f) / 0.25f
                else -> 1f
            }
            note.color = Color.argb((fade * 46f).toInt().coerceIn(0, 255), 255, 255, 255)
            note.strokeWidth = s * 0.16f
            if (n.kind == 0) single(canvas, x, y, s) else double(canvas, x, y, s)
        }
        canvas.restore()
    }

    private fun head(c: Canvas, x: Float, y: Float, s: Float) {
        c.save()
        c.rotate(-20f, x, y)
        rect.set(x - s * 0.55f, y - s * 0.4f, x + s * 0.55f, y + s * 0.4f)
        c.drawOval(rect, note)
        c.restore()
    }

    private fun single(c: Canvas, x: Float, y: Float, s: Float) {
        head(c, x, y, s)
        val sx = x + s * 0.5f
        note.style = Paint.Style.STROKE
        c.drawLine(sx, y, sx, y - s * 2.4f, note)
        path.reset()
        path.moveTo(sx, y - s * 2.4f)
        path.quadTo(sx + s * 0.9f, y - s * 1.9f, sx + s * 0.7f, y - s * 1.1f)
        c.drawPath(path, note)
        note.style = Paint.Style.FILL
    }

    private fun double(c: Canvas, x: Float, y: Float, s: Float) {
        val x2 = x + s * 1.5f
        head(c, x, y, s)
        head(c, x2, y - s * 0.2f, s)
        val s1 = x + s * 0.5f
        val s2 = x2 + s * 0.5f
        note.style = Paint.Style.STROKE
        c.drawLine(s1, y, s1, y - s * 2.4f, note)
        c.drawLine(s2, y - s * 0.2f, s2, y - s * 2.6f, note)
        note.strokeWidth = s * 0.34f
        c.drawLine(s1, y - s * 2.4f, s2, y - s * 2.6f, note)
        note.style = Paint.Style.FILL
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.OPAQUE
}
