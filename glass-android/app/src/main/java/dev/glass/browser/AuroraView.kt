package dev.glass.browser

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.ImageView
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin

/** 유리 아래로 비치는, 천천히 흘러다니는 오로라 배경 */
class AuroraView(context: Context, private val dark: Boolean) : View(context) {

    private class Blob(val color: Int, val x: Float, val y: Float, val r: Float, val dx: Float, val dy: Float, val speed: Float, val phase: Float)

    private val blobs = if (dark) listOf(
        Blob(0xFF6D5DFC.toInt(), 0.10f, 0.05f, 0.75f, 0.25f, 0.18f, 1.0f, 0f),
        Blob(0xFF00C6FF.toInt(), 0.95f, 0.15f, 0.62f, -0.22f, 0.25f, 0.8f, 1.7f),
        Blob(0xFFFF4FA3.toInt(), 0.40f, 1.00f, 0.75f, -0.18f, -0.2f, 0.7f, 3.1f),
        Blob(0xFFFFB347.toInt(), 0.90f, 0.95f, 0.45f, -0.28f, -0.1f, 1.2f, 4.4f),
    ) else listOf(
        Blob(0xFF8F7DFF.toInt(), 0.10f, 0.05f, 0.75f, 0.25f, 0.18f, 1.0f, 0f),
        Blob(0xFF43D2FF.toInt(), 0.95f, 0.15f, 0.62f, -0.22f, 0.25f, 0.8f, 1.7f),
        Blob(0xFFFF8CC6.toInt(), 0.40f, 1.00f, 0.75f, -0.18f, -0.2f, 0.7f, 3.1f),
        Blob(0xFFFFD27A.toInt(), 0.90f, 0.95f, 0.45f, -0.28f, -0.1f, 1.2f, 4.4f),
    )
    private val bg0 = if (dark) 0xFF070A18.toInt() else 0xFFE9EEFC.toInt()
    private val bg1 = if (dark) 0xFF0F1430.toInt() else 0xFFF6F2FF.toInt()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bgPaint = Paint()
    private var t = 0f

    private val animator = ValueAnimator.ofFloat(0f, (2 * PI).toFloat()).apply {
        duration = 30_000
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { t = it.animatedValue as Float; invalidate() }
    }

    var animating: Boolean = false
        set(v) {
            field = v
            if (v) { if (animator.isPaused) animator.resume() else if (!animator.isStarted) animator.start() }
            else animator.pause()
        }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        bgPaint.shader = LinearGradient(0f, 0f, w * 0.4f, h.toFloat(), bg1, bg0, Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val s = max(w, h)
        canvas.drawRect(0f, 0f, w, h, bgPaint)
        for (b in blobs) {
            val cx = w * b.x + s * b.dx * sin(t * b.speed + b.phase)
            val cy = h * b.y + s * b.dy * sin(t * b.speed * 0.8f + b.phase * 1.3f)
            val r = s * b.r * (0.9f + 0.1f * sin(t * 1.3f + b.phase))
            val c = b.color
            paint.shader = RadialGradient(
                cx, cy, r,
                intArrayOf(Color.argb(if (dark) 190 else 200, Color.red(c), Color.green(c), Color.blue(c)),
                    Color.argb(if (dark) 80 else 90, Color.red(c), Color.green(c), Color.blue(c)),
                    Color.argb(0, Color.red(c), Color.green(c), Color.blue(c))),
                floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, r, paint)
        }
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }
}

/** 탭 썸네일: 너비에 맞추고 위쪽 기준으로 잘라냄 */
class TopCropImageView(context: Context) : ImageView(context) {
    init { scaleType = ScaleType.MATRIX }

    override fun setFrame(l: Int, t: Int, r: Int, b: Int): Boolean {
        val changed = super.setFrame(l, t, r, b)
        val d = drawable ?: return changed
        if (d.intrinsicWidth <= 0 || d.intrinsicHeight <= 0) return changed
        val s = max((r - l).toFloat() / d.intrinsicWidth, (b - t).toFloat() / d.intrinsicHeight)
        imageMatrix = Matrix().apply { setScale(s, s) }
        return changed
    }
}
