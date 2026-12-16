package dev.glass.browser

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.widget.FrameLayout

/**
 * 리퀴드 글래스 표면.
 *
 * 1. backdrop 뷰(웹페이지 등)를 RenderNode 에 다시 그려서 이 뷰 뒤의 내용을 얻고
 * 2. 블러 + AGSL 굴절 셰이더(Android 13+)를 RenderEffect 체인으로 적용
 *    - 가장자리로 갈수록 배경이 안쪽으로 휘어지는 렌즈 굴절
 *    - RGB 채널을 조금씩 다르게 샘플링하는 색수차
 * 3. 그 위에 틴트, 상단 광택, 터치를 따라가는 스페큘러, 그라디언트 림 라이트를 덧그림
 *
 * Android 12 는 블러만, 그 이하는 반투명 틴트로 자연스럽게 대체된다.
 */
class GlassView(context: Context) : FrameLayout(context) {

    var backdrop: View? = null
    var cornerRadius = dp(28f)
        set(v) { field = v; invalidateOutline(); invalidate() }
    var tint = 0x99FFFFFF.toInt()
    var dark = false
    var blurRadius = dp(12f)
    var refraction = dp(10f)
    var bezel = dp(22f)
    /** true 면 자식에게 터치를 넘기지 않음 (접힌 상태의 바) */
    var interceptAll = false

    private val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shinePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(1.1f) }
    private val specPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val m1 = Matrix()
    private val m2 = Matrix()

    private val node: RenderNode? = if (Build.VERSION.SDK_INT >= 29) RenderNode("glass") else null
    private val shader: RuntimeShader? = if (Build.VERSION.SDK_INT >= 33) {
        try { RuntimeShader(AGSL) } catch (_: Throwable) { null }
    } else null

    private var drawing = false
    private var specX = 0f
    private var specY = 0f
    private var specAlpha = 0f

    private var recorded = false
    private var effectKey = ""

    /**
     * 뒤 내용이 바뀔 때마다(스크롤 등) 배경 RenderNode 만 다시 녹화한다.
     * 이 뷰를 invalidate 하지 않아도 디스플레이 리스트가 노드를 참조하므로 화면에 반영되고,
     * 60fps 무한 재그리기 루프도 생기지 않는다.
     */
    private val preDraw = ViewTreeObserver.OnPreDrawListener {
        if (isShown) recordBackdrop()
        true
    }

    init {
        setWillNotDraw(false)
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, cornerRadius)
                outline.alpha = 0.55f
            }
        }
    }

    private fun dp(v: Float) = v * resources.displayMetrics.density

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnPreDrawListener(preDraw)
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnPreDrawListener(preDraw)
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val hi = if (dark) 150 else 235
        rimPaint.shader = LinearGradient(
            0f, 0f, w.toFloat(), h.toFloat(),
            intArrayOf(Color.argb(hi, 255, 255, 255), Color.argb(18, 255, 255, 255),
                Color.argb(18, 255, 255, 255), Color.argb(hi * 2 / 3, 255, 255, 255)),
            floatArrayOf(0f, 0.32f, 0.68f, 1f), Shader.TileMode.CLAMP
        )
        shinePaint.shader = LinearGradient(
            0f, 0f, 0f, h * 0.62f,
            Color.argb(if (dark) 34 else 80, 255, 255, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP
        )
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = interceptAll || super.onInterceptTouchEvent(ev)

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        // 손가락 위치에 스페큘러 하이라이트
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                specX = ev.x; specY = ev.y
                if (ev.actionMasked == MotionEvent.ACTION_DOWN) animateSpec(1f) else invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> animateSpec(0f)
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun animateSpec(to: Float) {
        android.animation.ValueAnimator.ofFloat(specAlpha, to).apply {
            duration = if (to > 0) 160 else 520
            interpolator = SMOOTH
            addUpdateListener { specAlpha = it.animatedValue as Float; invalidate() }
        }.start()
    }

    override fun onDraw(canvas: Canvas) {
        if (drawing) return
        val r = cornerRadius
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        drawBackdrop(canvas)
        tintPaint.color = tint
        canvas.drawRoundRect(rect, r, r, tintPaint)
        canvas.drawRoundRect(rect, r, r, shinePaint)
        if (specAlpha > 0.01f) {
            specPaint.shader = RadialGradient(
                specX, specY, dp(130f),
                Color.argb((specAlpha * (if (dark) 70 else 150)).toInt(), 255, 255, 255),
                Color.TRANSPARENT, Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(rect, r, r, specPaint)
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (drawing) return
        val i = rimPaint.strokeWidth / 2
        rect.set(i, i, width - i, height - i)
        canvas.drawRoundRect(rect, cornerRadius - i, cornerRadius - i, rimPaint)
    }

    private fun drawBackdrop(canvas: Canvas) {
        if (!canvas.isHardwareAccelerated) return
        if (!recorded) recordBackdrop()
        val n = node
        if (recorded && n != null && Build.VERSION.SDK_INT >= 29) canvas.drawRenderNode(n)
    }

    private fun recordBackdrop() {
        recorded = false
        val src = backdrop ?: return
        val n = node ?: return
        if (Build.VERSION.SDK_INT < 31 || !isHardwareAccelerated || drawing) return
        if (src.width == 0 || width == 0 || height == 0 || !src.isShown) return

        // backdrop 좌표계 → 이 뷰 좌표계 (스케일/이동 애니메이션 중에도 정확히 맞도록 전체 행렬 사용)
        src.transformMatrixToGlobal(m1)
        transformMatrixToGlobal(m2)
        if (!m2.invert(m2)) return
        m1.postConcat(m2)

        n.setPosition(0, 0, width, height)
        val rc = n.beginRecording(width, height)
        drawing = true
        try {
            rc.concat(m1)
            src.draw(rc)
        } catch (_: Throwable) {
            return
        } finally {
            drawing = false
            n.endRecording()
        }

        val key = "$width:$height:$cornerRadius:$blurRadius:$refraction:$bezel"
        if (key != effectKey) {
            effectKey = key
            n.setRenderEffect(buildEffect())
        }
        recorded = true
    }

    @android.annotation.TargetApi(31)
    private fun buildEffect(): RenderEffect {
        val blur = RenderEffect.createBlurEffect(blurRadius, blurRadius, Shader.TileMode.CLAMP)
        val sh = shader ?: return blur
        if (refraction <= 0f || Build.VERSION.SDK_INT < 33) return blur
        return try {
            sh.setFloatUniform("size", width.toFloat(), height.toFloat())
            sh.setFloatUniform("radius", cornerRadius)
            sh.setFloatUniform("bezel", bezel)
            sh.setFloatUniform("strength", refraction)
            RenderEffect.createChainEffect(RenderEffect.createRuntimeShaderEffect(sh, "content"), blur)
        } catch (_: Throwable) {
            blur // 셰이더를 지원하지 않는 기기 → 블러만
        }
    }

    companion object {
        /** 둥근 사각형 SDF 로 가장자리 법선을 구해, 가장자리일수록 강하게 안쪽에서 샘플링(렌즈 굴절) + 색수차 */
        private const val AGSL = """
            uniform shader content;
            uniform float2 size;
            uniform float radius;
            uniform float bezel;
            uniform float strength;

            float sdRound(float2 p, float2 b, float r) {
                float2 q = abs(p) - b + float2(r, r);
                return min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0, 0.0))) - r;
            }

            half4 main(float2 xy) {
                float2 c = size * 0.5;
                float2 p = xy - c;
                float r = min(radius, min(c.x, c.y));
                float d = sdRound(p, c, r);
                float t = clamp(1.0 + d / bezel, 0.0, 1.0);
                float2 g = float2(
                    sdRound(p + float2(1.0, 0.0), c, r) - sdRound(p - float2(1.0, 0.0), c, r),
                    sdRound(p + float2(0.0, 1.0), c, r) - sdRound(p - float2(0.0, 1.0), c, r));
                float gl = length(g);
                float2 n = gl > 0.0001 ? g / gl : float2(0.0, 0.0);
                float k = t * t * (3.0 - 2.0 * t);
                k = k * k * strength;
                float2 o = n * k;
                half4 cg = content.eval(xy - o);
                half4 cr = content.eval(xy - o * 1.14);
                half4 cb = content.eval(xy - o * 0.86);
                half3 col = half3(cr.r, cg.g, cb.b);
                col += half3(0.09 * k / max(strength, 1.0));
                return half4(col, cg.a);
            }
        """
    }
}
