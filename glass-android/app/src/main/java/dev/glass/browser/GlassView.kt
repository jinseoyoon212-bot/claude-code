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
import kotlin.math.abs

/**
 * 리퀴드 글래스 표면 (iOS 26 Safari 의 탭 막대와 같은 재질).
 *
 * 1. backdrop 뷰(웹페이지 등)를 이 뷰보다 [margin] 만큼 넓게 RenderNode 에 다시 그린다.
 *    가장자리 굴절이 유리 바깥의 내용까지 끌어올 수 있어야 하기 때문이다.
 * 2. 약한 블러 + AGSL 렌즈 셰이더(Android 13+)
 *    - 둥근 베젤 높이맵의 기울기로 굴절: 가장자리일수록 바깥 내용이 휘어 들어와 두께감이 생김
 *    - 가장자리에서만 RGB 를 다르게 굴절시키는 분산(색수차)
 *    - 채도·밝기를 올리는 vibrancy
 * 3. 그 위에 옅은 틴트, 셰이더로 그린 림 하이라이트(광원 방향에 따라 밝기가 달라지는 테두리와 안쪽 반사),
 *    터치 위치의 발광을 덧그린다.
 * 4. 누르면 유리가 부풀고 손가락 쪽으로 늘어났다가 스프링으로 돌아온다.
 *
 * Android 12 는 블러 + 그라디언트 테두리, 그 이하는 반투명 틴트로 대체된다.
 */
class GlassView(context: Context) : FrameLayout(context) {

    var backdrop: View? = null
    var cornerRadius = dp(28f)
        set(v) { field = v; invalidateOutline(); invalidate() }
    var tint = 0x66FFFFFF
    var dark = false
        set(v) { if (field != v) { field = v; updatePaints(); invalidate() } }
    var blurRadius = dp(4.5f)
    var refraction = dp(14f)
    var bezel = dp(20f)
    /** 누르고 있을 때 커지는 비율 (0 = 커지지 않음) */
    var liquidPress = 0f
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
    private val rimShader: RuntimeShader? = if (Build.VERSION.SDK_INT >= 33) {
        try { RuntimeShader(RIM) } catch (_: Throwable) { null }
    } else null
    private val rimShaderPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    /** 굴절이 유리 바깥을 샘플링할 수 있도록 배경을 더 넓게 녹화하는 여백 */
    private val margin get() = (refraction * 1.6f + blurRadius * 2f).toInt()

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
        // iOS 유리의 그림자: 방향성 그림자는 옅게, 주변 그림자는 넓게 → 부드럽게 퍼지는 그림자
        if (Build.VERSION.SDK_INT >= 28) {
            outlineSpotShadowColor = Color.argb(105, 0, 0, 0)
            outlineAmbientShadowColor = Color.argb(255, 0, 0, 0)
        }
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
        updatePaints()
    }

    private fun updatePaints() {
        val w = width; val h = height
        if (w == 0 || h == 0) return
        val hi = if (dark) 150 else 235
        rimPaint.shader = LinearGradient(
            0f, 0f, w.toFloat(), h.toFloat(),
            intArrayOf(Color.argb(hi, 255, 255, 255), Color.argb(18, 255, 255, 255),
                Color.argb(18, 255, 255, 255), Color.argb(hi * 2 / 3, 255, 255, 255)),
            floatArrayOf(0f, 0.32f, 0.68f, 1f), Shader.TileMode.CLAMP
        )
        shinePaint.shader = LinearGradient(
            0f, 0f, 0f, h * 0.62f,
            Color.argb(if (dark) 14 else 38, 255, 255, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP
        )
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = interceptAll || super.onInterceptTouchEvent(ev)

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        // 손가락 위치에서 유리가 빛나고, 유리 전체가 부풀며 손가락 쪽으로 살짝 늘어남
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                specX = ev.x; specY = ev.y
                if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
                    animateSpec(1f)
                    if (liquidPress > 0f && isEnabled) {
                        pivotX = width / 2f; pivotY = height / 2f
                        spring(SPRING_SNAPPY).scaleX(1f + liquidPress).scaleY(1f + liquidPress).translationX(0f).start()
                    }
                } else {
                    invalidate()
                    if (liquidPress > 0f && isEnabled && width > 0) {
                        // 손가락이 유리 밖으로 나가면 그 방향으로 늘어나며 따라감 (젤리)
                        val nx = ((ev.x - width / 2f) / (width / 2f)).coerceIn(-2.5f, 2.5f)
                        val over = (abs(nx) - 1f).coerceAtLeast(0f)
                        val s = 1f + liquidPress
                        scaleX = s + over * liquidPress * 0.6f
                        scaleY = s - over * liquidPress * 0.25f
                        translationX = (ev.x - width / 2f) * 0.06f
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                animateSpec(0f)
                if (liquidPress > 0f) spring(SPRING_BOUNCY).scaleX(1f).scaleY(1f).translationX(0f).start()
            }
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
                specX, specY, maxOf(dp(90f), width * 0.55f),
                intArrayOf(Color.argb((specAlpha * (if (dark) 60 else 120)).toInt(), 255, 255, 255),
                    Color.argb((specAlpha * (if (dark) 18 else 40)).toInt(), 255, 255, 255), Color.TRANSPARENT),
                floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(rect, r, r, specPaint)
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (drawing) return
        val rs = rimShader
        if (rs != null && Build.VERSION.SDK_INT >= 33 && canvas.isHardwareAccelerated && width > 0) {
            drawRim(canvas, rs)
            return
        }
        val i = rimPaint.strokeWidth / 2
        rect.set(i, i, width - i, height - i)
        canvas.drawRoundRect(rect, cornerRadius - i, cornerRadius - i, rimPaint)
    }

    @android.annotation.TargetApi(33)
    private fun drawRim(canvas: Canvas, rs: RuntimeShader) {
        rs.setFloatUniform("size", width.toFloat(), height.toFloat())
        rs.setFloatUniform("radius", cornerRadius)
        rs.setFloatUniform("px", resources.displayMetrics.density)
        rs.setFloatUniform("dark", if (dark) 1f else 0f)
        rs.setFloatUniform("glow", specAlpha)
        rimShaderPaint.shader = rs
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), rimShaderPaint)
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

        val pad = margin
        n.setPosition(-pad, -pad, width + pad, height + pad)
        val rc = n.beginRecording(width + pad * 2, height + pad * 2)
        drawing = true
        try {
            rc.translate(pad.toFloat(), pad.toFloat())
            rc.concat(m1)
            src.draw(rc)
        } catch (_: Throwable) {
            return
        } finally {
            drawing = false
            n.endRecording()
        }

        val key = "$width:$height:$cornerRadius:$blurRadius:$refraction:$bezel:$dark"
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
            sh.setFloatUniform("origin", margin.toFloat(), margin.toFloat())
            sh.setFloatUniform("size", width.toFloat(), height.toFloat())
            sh.setFloatUniform("radius", cornerRadius)
            sh.setFloatUniform("bezel", minOf(bezel, minOf(width, height) * 0.5f))
            sh.setFloatUniform("strength", refraction)
            sh.setFloatUniform("dark", if (dark) 1f else 0f)
            RenderEffect.createChainEffect(RenderEffect.createRuntimeShaderEffect(sh, "content"), blur)
        } catch (_: Throwable) {
            blur // 셰이더를 지원하지 않는 기기 → 블러만
        }
    }

    companion object {
        /**
         * 렌즈 셰이더. 둥근 사각형 SDF 로 가장자리까지의 거리와 법선을 구한 뒤,
         * 볼록한 베젤(가장자리에서 가파르고 안쪽으로 갈수록 평평한 높이맵)의 기울기만큼 바깥쪽을 샘플링한다.
         * → 유리 가장자리에 바깥 내용이 휘어 들어와 보이고, 가운데는 거의 왜곡 없이 선명하다.
         */
        private const val AGSL = """
            uniform shader content;
            uniform float2 origin;
            uniform float2 size;
            uniform float radius;
            uniform float bezel;
            uniform float strength;
            uniform float dark;

            float sdRound(float2 p, float2 b, float r) {
                float2 q = abs(p) - b + float2(r, r);
                return min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0, 0.0))) - r;
            }

            half4 main(float2 xy) {
                float2 c = size * 0.5;
                float2 p = xy - origin - c;
                float r = min(radius, min(c.x, c.y));
                float d = sdRound(p, c, r);
                if (d > 0.5) return content.eval(xy);
                float2 g = float2(
                    sdRound(p + float2(1.0, 0.0), c, r) - sdRound(p - float2(1.0, 0.0), c, r),
                    sdRound(p + float2(0.0, 1.0), c, r) - sdRound(p - float2(0.0, 1.0), c, r));
                float gl = length(g);
                float2 n = gl > 0.0001 ? g / gl : float2(0.0, 0.0);
                // u: 가장자리 0 → 베젤 안쪽 끝 1
                float u = clamp(-d / bezel, 0.0, 1.0);
                // 스쿼클 베젤 높이맵 h = (1-(1-u)^4)^(1/4) 의 기울기를 부드럽게 근사
                float e = 1.0 - u;
                float slope = e * e * e * (1.0 + 2.0 * u);
                float2 o = n * slope * strength;
                // 분산: 빨강은 덜, 파랑은 더 굴절
                half4 cg = content.eval(xy + o);
                half4 cr = content.eval(xy + o * 0.9);
                half4 cb = content.eval(xy + o * 1.12);
                half3 col = half3(cr.r, cg.g, cb.b);
                // vibrancy: 채도를 올리고, 라이트는 살짝 밝게 / 다크는 살짝 어둡게
                half l = dot(col, half3(0.2126, 0.7152, 0.0722));
                col = clamp(mix(half3(l), col, 1.35), 0.0, 1.0);
                col = mix(col, half3(1.0 - dark), 0.05 + 0.05 * (1.0 - dark));
                // 베젤에 모인 빛
                col += half3(0.10 * slope * (1.0 - 0.6 * dark));
                return half4(col, cg.a);
            }
        """

        /**
         * 림 라이트. 광원(왼쪽 위)을 향한 테두리는 밝게, 반대쪽(오른쪽 아래)은 반사광으로 약하게,
         * 옆면은 거의 보이지 않게. 테두리 바로 안쪽에는 넓고 옅은 반사, 라이트 모드에서는 아래쪽에 아주 옅은 그늘.
         */
        private const val RIM = """
            uniform float2 size;
            uniform float radius;
            uniform float px;
            uniform float dark;
            uniform float glow;

            float sdRound(float2 p, float2 b, float r) {
                float2 q = abs(p) - b + float2(r, r);
                return min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0, 0.0))) - r;
            }

            half4 main(float2 xy) {
                float2 c = size * 0.5;
                float2 p = xy - c;
                float r = min(radius, min(c.x, c.y));
                float d = sdRound(p, c, r);
                float2 g = float2(
                    sdRound(p + float2(1.0, 0.0), c, r) - sdRound(p - float2(1.0, 0.0), c, r),
                    sdRound(p + float2(0.0, 1.0), c, r) - sdRound(p - float2(0.0, 1.0), c, r));
                float gl = length(g);
                float2 n = gl > 0.0001 ? g / gl : float2(0.0, -1.0);
                float2 L = normalize(float2(-0.55, -1.0));
                float facing = dot(n, L);
                float key = pow(max(facing, 0.0), 1.6);
                float back = pow(max(-facing, 0.0), 2.2);
                // 테두리 선 (안쪽 1.3dp)
                float line = smoothstep(-1.3 * px, -0.2 * px, d) * (1.0 - smoothstep(-0.2 * px, 0.6 * px, d));
                // 테두리 안쪽 넓은 반사 (6dp)
                float inner = smoothstep(-7.0 * px, -0.8 * px, d) * (1.0 - smoothstep(-0.8 * px, 0.0, d));
                float hi = line * (0.22 + 0.78 * key + 0.5 * back) + inner * (0.10 * key + 0.05 * back) * (1.0 - 0.5 * dark);
                hi *= (dark > 0.5 ? 0.62 : 0.95);
                hi += line * glow * 0.35;
                float shade = line * pow(max(dot(n, float2(0.0, 1.0)), 0.0), 2.0) * 0.10 * (1.0 - dark);
                shade *= (1.0 - key);
                float a = clamp(hi + shade * (1.0 - hi), 0.0, 1.0);
                return half4(half3(hi), a);
            }
        """
    }
}
