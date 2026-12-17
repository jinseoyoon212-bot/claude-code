package dev.glass.browser

import android.animation.ObjectAnimator
import android.animation.TimeInterpolator
import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import android.view.ViewPropertyAnimator
import android.view.animation.PathInterpolator
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * iOS(SwiftUI/UIKit)와 같은 방식으로 정의한 스프링: response(초) + dampingFraction.
 * 실제 감쇠 진동 방정식을 풀어 쓰고, 애니메이션 길이는 목표의 0.1% 안에 들어오는 시간으로 계산한다.
 * → 길이를 따로 정하지 않아도 iOS 와 같은 속도·여운으로 움직인다.
 */
class IosSpring(response: Float, private val damping: Float) : TimeInterpolator {
    private val w0 = (2.0 * Math.PI / response).toFloat()
    private val wd = if (damping < 1f) w0 * sqrt(1f - damping * damping) else 0f
    val duration: Long

    private fun x(t: Float): Float = if (damping < 1f) {
        1f - exp(-damping * w0 * t) * (cos(wd * t) + (damping * w0 / wd) * sin(wd * t))
    } else {
        1f - exp(-w0 * t) * (1f + w0 * t)
    }

    init {
        // 마지막으로 |1 - x| >= 0.001 인 시점 + 한 프레임
        var last = 0f
        var t = 0f
        while (t < 3f) { if (kotlin.math.abs(1f - x(t)) >= 0.001f) last = t; t += 0.004f }
        duration = ((last + 0.016f) * 1000).toLong().coerceAtLeast(120)
    }

    private val total = duration / 1000f
    override fun getInterpolation(f: Float): Float = if (f >= 1f) 1f else x(f * total)
}

/** SwiftUI .smooth — 화면 전환, 시트, 탭 개요 (튕김 없음) */
val SPRING_SMOOTH = IosSpring(0.5f, 1f)
/** SwiftUI .snappy — 바 펼침/접힘, 메뉴, 툴바 (아주 살짝 넘침) */
val SPRING_SNAPPY = IosSpring(0.38f, 0.85f)
/** SwiftUI .bouncy — 유리 버튼 눌림 복원, 강조 */
val SPRING_BOUNCY = IosSpring(0.5f, 0.7f)

/** iOS 스프링으로 애니메이션 (길이는 스프링이 정함) */
fun View.spring(s: IosSpring = SPRING_SNAPPY): ViewPropertyAnimator = anim(s.duration, s)

/** 부드러운 감속 (CSS cubic-bezier(.22,1,.36,1)) */
val SMOOTH: TimeInterpolator = PathInterpolator(0.22f, 1f, 0.36f, 1f)

/** ViewPropertyAnimator 는 지연/리스너가 다음 애니메이션에도 남으므로 매번 초기화해서 사용 */
fun View.anim(duration: Long = 300, interp: TimeInterpolator = SMOOTH): ViewPropertyAnimator =
    animate().setStartDelay(0).setListener(null).setDuration(duration).setInterpolator(interp)

/** 눌렀을 때 젤리처럼 줄어들었다가 스프링으로 복원 */
@SuppressLint("ClickableViewAccessibility")
fun View.pressable(scale: Float = 0.86f) {
    setOnTouchListener { v, e ->
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> v.anim(90).scaleX(scale).scaleY(scale).start()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                v.spring(SPRING_BOUNCY).scaleX(1f).scaleY(1f).start()
        }
        false
    }
}

fun View.bounce(from: Float = 1.25f) {
    scaleX = from; scaleY = from
    spring(SPRING_BOUNCY).scaleX(1f).scaleY(1f).start()
}

fun View.shake() {
    val d = resources.displayMetrics.density
    ObjectAnimator.ofFloat(this, "translationX", 0f, -10 * d, 10 * d, -7 * d, 7 * d, -3 * d, 0f)
        .setDuration(380).start()
}
