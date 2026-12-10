package io.github.rt993.firetvjellyfin.util

import android.content.Context
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.unit.dp
import io.github.rt993.firetvjellyfin.R
import kotlin.math.cos
import kotlin.math.sin

/**
 * The app's loading spinner, shown on the splash while the home prefetch runs and on the player
 * while the stream loads. Add the returned view to a container.
 */
fun Context.createLoader(): ComposeView = ComposeView(this).apply {
    setContent { CometSpinner() }
}

/**
 * A comet: a bright head with a trail of smaller, fainter dots behind it, orbiting once every
 * [cycleMillis]. A Compose port of the CSS comet spinner, drawn on a canvas instead of with
 * box-shadows.
 */
@Composable
fun CometSpinner(
    modifier: Modifier = Modifier,
    color: Color = colorResource(R.color.loader_color),
    cycleMillis: Int = 1700,
) {
    val angle by rememberInfiniteTransition(label = "comet").animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(animation = tween(cycleMillis, easing = LinearEasing)),
        label = "comet-angle",
    )
    Canvas(modifier.size(64.dp)) {
        val center = Offset(size.width / 2f, size.height / 2f)
        // Sized so the head stays inside the box at the top of its orbit.
        val orbit = size.minDimension * 0.38f
        val headRadius = size.minDimension * 0.1f
        for ((lagDegrees, scale, alpha) in TRAIL) {
            // 0 degrees is 12 o'clock; the trail sits behind the head, so it is subtracted.
            val radians = Math.toRadians((angle - lagDegrees - 90f).toDouble())
            val position = Offset(
                x = center.x + orbit * cos(radians).toFloat(),
                y = center.y + orbit * sin(radians).toFloat(),
            )
            drawCircle(color = color.copy(alpha = alpha), radius = headRadius * scale, center = position)
        }
    }
}

// (degrees behind the head, size relative to the head, opacity) - the head comes first.
private val TRAIL = listOf(
    Triple(0f, 1f, 1f),
    Triple(10f, 0.85f, 0.7f),
    Triple(20f, 0.7f, 0.5f),
    Triple(30f, 0.6f, 0.34f),
    Triple(42f, 0.5f, 0.2f),
    Triple(56f, 0.4f, 0.1f),
)
