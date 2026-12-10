package io.github.rt993.firetvjellyfin.util

import android.content.Context
import android.view.animation.LinearInterpolator
import androidx.core.content.ContextCompat
import com.agrawalsuneet.loaderspack.loaders.CurvesLoader
import io.github.rt993.firetvjellyfin.R

/**
 * The app's loading spinner, a CurvesLoader in the app's teal. Used on the splash while the home
 * prefetch runs, and on the player while the stream loads. Add the returned view to a container.
 */
fun Context.createLoader(): CurvesLoader =
    CurvesLoader(
        this,
        4,
        100,
        10,
        10,
        160.0f,
        ContextCompat.getColor(this, R.color.loader_color),
    ).apply {
        animDuration = 1000
        interpolator = LinearInterpolator()
    }
