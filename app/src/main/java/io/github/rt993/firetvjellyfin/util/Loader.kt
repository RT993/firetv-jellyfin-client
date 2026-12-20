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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/**
 * The app's loading spinner, shown on the splash while the home prefetch runs and on the player
 * while the stream loads. Add the returned view to a container.
 */
fun Context.createLoader(): ComposeView = ComposeView(this).apply {
    setContent { LiquidLoader() }
}

/** How long one full loop of [LiquidLoader] takes. */
const val LIQUID_LOADER_CYCLE_MS = 1600

/**
 * The loader's shading, from the reference image's blues: each arc runs from a deep blue at its
 * head to the image's dark navy-blue at its tail.
 */
val LiquidLoaderHead = Color(0xFF2A86D6)
val LiquidLoaderTail = Color(0xFF0A3A6E)

/**
 * A shaded blue "liquid" loader in the splash's style: three tapered arcs of liquid chase each other
 * round a ring, each stretching and shrinking as it goes, with a rounded head thinning to a
 * point, and flicking off small droplets that fly outward and vanish. Loops every
 * [LIQUID_LOADER_CYCLE_MS].
 */
@Composable
fun LiquidLoader(
    modifier: Modifier = Modifier,
    color: Color = LiquidLoaderHead,
    tailColor: Color = LiquidLoaderTail,
    size: Dp = 72.dp,
) {
    val phase by rememberInfiniteTransition(label = "liquid-loader").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(animation = tween(LIQUID_LOADER_CYCLE_MS, easing = LinearEasing)),
        label = "liquid-loader-phase",
    )
    LiquidLoaderFrame(phase = { phase }, modifier = modifier, color = color, tailColor = tailColor, size = size)
}

/**
 * One frame of [LiquidLoader] at [phase] (0 to 1 through a loop). Split out so a frame can be
 * rendered on its own; the phase is only read while drawing, so each frame just redraws.
 */
@Composable
fun LiquidLoaderFrame(
    phase: () -> Float,
    modifier: Modifier = Modifier,
    color: Color = LiquidLoaderHead,
    tailColor: Color = LiquidLoaderTail,
    size: Dp = 72.dp,
) {
    Canvas(modifier.size(size)) { drawLiquidLoader(phase(), color, tailColor) }
}

private const val ARCS = 3
private const val SEGMENTS = 26
private const val DROPLETS_PER_ARC = 2
private const val DROPLET_LIFE = 0.35f // as a fraction of the loop

private fun DrawScope.drawLiquidLoader(p: Float, color: Color, tailColor: Color) {
    val unit = size.minDimension
    val center = Offset(size.width / 2f, size.height / 2f)
    val ring = unit * 0.36f
    val head = unit * 0.05f
    val tail = unit * 0.008f

    for (i in 0 until ARCS) {
        val offset = i / ARCS.toFloat()

        // Arc i: its head angle (in turns) and its length, which breathes as it goes round.
        fun headAt(t: Float) = t + offset + 0.05f * sin(2 * PI * (t + offset)).toFloat()
        val lengthTurns = 0.14f + 0.14f * (0.5f + 0.5f * sin(2 * PI * (p * 2 + offset)).toFloat())

        val headTurns = headAt(p)
        // Drawn tail first, so the brighter head sits on top where segments overlap.
        for (s in SEGMENTS - 1 downTo 0) {
            val f = s / (SEGMENTS - 1f) // 0 at the head, 1 at the tail
            val angle = (headTurns - f * lengthTurns) * 2 * PI - PI / 2
            val radius = head * (1 - f).pow(0.6f) + tail
            drawCircle(
                lerp(color, tailColor, f),
                radius,
                Offset(center.x + ring * cos(angle).toFloat(), center.y + ring * sin(angle).toFloat()),
            )
        }

        // Droplets flicked off the head, flying outward along the ring and shrinking away.
        for (k in 0 until DROPLETS_PER_ARC) {
            val born = (offset + k / DROPLETS_PER_ARC.toFloat() + 0.13f) % 1f
            val age = ((p - born) % 1f + 1f) % 1f
            if (age > DROPLET_LIFE) continue
            val a = age / DROPLET_LIFE
            val angle = (headAt(born) + 0.07f * a) * 2 * PI - PI / 2
            val distance = ring + unit * 0.13f * a
            drawCircle(
                color,
                unit * 0.026f * (1 - a),
                Offset(center.x + distance * cos(angle).toFloat(), center.y + distance * sin(angle).toFloat()),
            )
        }
    }
}
