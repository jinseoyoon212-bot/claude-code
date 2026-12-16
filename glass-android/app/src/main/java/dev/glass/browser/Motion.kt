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
 * 감쇠 스프링 보간기. damping < 1 이면 목표를 살짝 넘었다가 돌아오는 '젤리' 느낌.
 * 1 - e^(-ζωt) (cos ωd t + ζω/ωd sin ωd t)
 */
class Spring(private val damping: Float = 0.62f, private val stiffness: Float = 13f) : TimeInterpolator {
    private val wd = stiffness * sqrt(1f - damping * damping)
    override fun getInterpolation(t: Float): Float {
        if (t >= 1f) return 1f
        val decay = exp(-damping * stiffness * t)
        return 1f - decay * (cos(wd * t) + (damping * stiffness / wd) * sin(wd * t))
    }
}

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
                v.anim(480, Spring(0.42f)).scaleX(1f).scaleY(1f).start()
        }
        false
    }
}

fun View.bounce(from: Float = 1.25f) {
    scaleX = from; scaleY = from
    anim(520, Spring(0.38f)).scaleX(1f).scaleY(1f).start()
}

fun View.shake() {
    val d = resources.displayMetrics.density
    ObjectAnimator.ofFloat(this, "translationX", 0f, -10 * d, 10 * d, -7 * d, 7 * d, -3 * d, 0f)
        .setDuration(380).start()
}
