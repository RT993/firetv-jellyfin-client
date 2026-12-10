package io.github.rt993.firetvjellyfin.util

import android.animation.ObjectAnimator
import android.view.View
import android.view.animation.LinearInterpolator

/**
 * Spins this view forever, one full turn per [duration] ms. Keep the returned animator to [cancel]
 * it when the spinner is hidden.
 */
fun View.spin(duration: Long = 1700L): ObjectAnimator =
    ObjectAnimator.ofFloat(this, View.ROTATION, 0f, 360f).apply {
        this.duration = duration
        repeatCount = ObjectAnimator.INFINITE
        interpolator = LinearInterpolator()
        start()
    }
