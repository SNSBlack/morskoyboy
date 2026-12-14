package ru.kirill.battleship

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.StateListAnimator
import android.animation.ValueAnimator
import android.os.Build
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.TextView

internal val easeOut = PathInterpolator(0.18f, 0.78f, 0.32f, 1f)

internal fun motionEnabled() =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.O || ValueAnimator.areAnimatorsEnabled()

internal fun View.reveal(shift: Int = 10, duration: Long = 255, delay: Long = 0, fromAlpha: Float = 0f) {
    if (!motionEnabled()) return
    animate().cancel()
    alpha = fromAlpha
    translationY = context.dp(shift).toFloat()
    animate().alpha(1f).translationY(0f)
        .setInterpolator(easeOut).setStartDelay(delay).setDuration(duration).start()
}

internal fun TextView.updateText(value: CharSequence) {
    if (text.toString() == value.toString()) return
    val hadText = text.isNotEmpty()
    text = value
    if (hadText) reveal(shift = 3, duration = 180, fromAlpha = 0.65f)
}

internal fun View.pressMotion(): StateListAnimator = StateListAnimator().apply {
    fun scaleTo(scale: Float, time: Long) = AnimatorSet().apply {
        playTogether(
            ObjectAnimator.ofFloat(this@pressMotion, View.SCALE_X, scale),
            ObjectAnimator.ofFloat(this@pressMotion, View.SCALE_Y, scale)
        )
        duration = time
        interpolator = easeOut
    }
    addState(intArrayOf(android.R.attr.state_enabled, android.R.attr.state_pressed), scaleTo(0.96f, 90))
    addState(intArrayOf(), scaleTo(1f, 170))
}
