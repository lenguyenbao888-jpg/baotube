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
 * Nền động cho ngăn kéo: đốm sáng lấp lánh trôi chậm + hoa mai, hoa đào rơi.
 * Chỉ vẽ lại khi có người gọi invalidate (ngăn kéo đang mở), nên đóng lại là không tốn pin.
 */
class AmbientDrawable(private val density: Float, private val cornerPx: Float) : Drawable() {

    private val t0 = SystemClock.uptimeMillis()
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val clip = Path()
    private val rect = RectF()
    private var shader: LinearGradient? = null
    private var shaderH = 0f

    private class Spark(val x: Float, val y: Float, val r: Float, val driftX: Float, val driftY: Float, val speed: Float, val phase: Float)
    private class Petal(val x: Float, val speed: Float, val phase: Float, val size: Float, val sway: Float, val spin: Float, val mai: Boolean)

    private val sparks: List<Spark> = run {
        val r = java.util.Random(11)
        List(24) {
            Spark(
                x = r.nextFloat(), y = r.nextFloat(),
                r = 1.0f + r.nextFloat() * 2.0f,                 // dp
                driftX = (r.nextFloat() - 0.5f) * 30f,           // dp
                driftY = (r.nextFloat() - 0.5f) * 40f,
                speed = 0.35f + r.nextFloat() * 0.7f,            // tốc độ nhấp nháy
                phase = r.nextFloat() * 2f * PI.toFloat()
            )
        }
    }

    private val petals: List<Petal> = run {
        val r = java.util.Random(5)
        List(9) { i ->
            Petal(
                x = 0.06f + 0.88f * ((i * 0.618f) % 1f),
                speed = 0.034f + r.nextFloat() * 0.022f,         // rơi hết màn hình ~18–30 giây
                phase = r.nextFloat(),
                size = 6f + r.nextFloat() * 4f,                  // dp
                sway = 10f + r.nextFloat() * 14f,
                spin = 25f + r.nextFloat() * 40f,                // độ/giây
                mai = i % 2 == 0                                  // chẵn: hoa mai vàng, lẻ: hoa đào hồng
            )
        }
    }

    override fun draw(canvas: Canvas) {
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        if (w <= 0f || h <= 0f) return
        val t = (SystemClock.uptimeMillis() - t0) / 1000f

        clip.reset()
        rect.set(0f, 0f, w, h)
        clip.addRoundRect(rect, floatArrayOf(0f, 0f, cornerPx, cornerPx, cornerPx, cornerPx, 0f, 0f), Path.Direction.CW)
        canvas.save()
        canvas.clipPath(clip)

        if (shader == null || shaderH != h) {
            shader = LinearGradient(0f, 0f, 0f, h, Color.parseColor("#0A1F14"), Color.BLACK, Shader.TileMode.CLAMP)
            shaderH = h
        }
        bg.shader = shader
        canvas.drawRect(0f, 0f, w, h, bg)

        // 1) Đốm sáng lấp lánh, trôi rất chậm
        for (s in sparks) {
            val tw = 0.5f + 0.5f * sin(t * s.speed + s.phase)             // 0..1
            val cx = s.x * w + sin(t * 0.08f + s.phase) * s.driftX * density
            val cy = s.y * h + sin(t * 0.06f + s.phase * 1.7f) * s.driftY * density
            val r = s.r * density
            dot.color = Color.argb((tw * 28f).toInt(), 150, 255, 190)       // quầng sáng
            canvas.drawCircle(cx, cy, r * 3.2f, dot)
            dot.color = Color.argb((60f + tw * 120f).toInt(), 220, 255, 235) // lõi
            canvas.drawCircle(cx, cy, r, dot)
        }

        // 2) Hoa mai / hoa đào rơi
        for (p in petals) {
            val f = (t * p.speed + p.phase) % 1f                            // 0 = đỉnh, 1 = đáy
            val sz = p.size * density
            val y = -sz * 3f + f * (h + sz * 6f)
            val x = p.x * w + sin(t * 0.7f + p.phase * 2f * PI.toFloat()) * p.sway * density
            val fade = when {
                f < 0.08f -> f / 0.08f
                f > 0.85f -> (1f - f) / 0.15f
                else -> 1f
            }
            val a = (fade * 150f).toInt().coerceIn(0, 255)
            flower(canvas, x, y, sz, t * p.spin + p.phase * 360f, a, p.mai)
        }
        canvas.restore()
    }

    /** Một bông hoa 5 cánh: mai = vàng, đào = hồng. */
    private fun flower(c: Canvas, x: Float, y: Float, s: Float, deg: Float, alpha: Int, mai: Boolean) {
        c.save()
        c.translate(x, y)
        c.rotate(deg)
        dot.color = if (mai) Color.argb(alpha, 255, 214, 79) else Color.argb(alpha, 255, 172, 196)
        for (k in 0 until 5) {
            c.save()
            c.rotate(72f * k)
            rect.set(-s * 0.36f, -s * 1.05f, s * 0.36f, -s * 0.1f)
            c.drawOval(rect, dot)
            c.restore()
        }
        dot.color = Color.argb(alpha, 255, 240, 200)                          // nhụy
        c.drawCircle(0f, 0f, s * 0.22f, dot)
        c.restore()
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.OPAQUE
}
