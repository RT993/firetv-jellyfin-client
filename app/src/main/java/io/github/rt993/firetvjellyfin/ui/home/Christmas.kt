package io.github.rt993.firetvjellyfin.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.sin
import kotlin.random.Random

/*
 * Home's Christmas dressing, shown only while Season.isChristmas(): a soft festive tint behind
 * everything, a string of twinkling lights along the top menu, and gentle snow over the screen.
 *
 * All three are plain Canvas drawing. The animated ones read the frame clock inside their draw
 * block, so each frame only redraws that one layer - nothing else on Home recomposes for them.
 * Each takes an optional fixed time for previews.
 */

/** A shared frame clock in milliseconds, or [fixedMs] for previews. */
@Composable
private fun rememberFrameClock(fixedMs: Long?): () -> Long {
    if (fixedMs != null) return { fixedMs }
    var now by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        val start = withFrameMillis { it }
        while (true) withFrameMillis { now = it - start }
    }
    return { now }
}

/** A very faint warm red glow from the top-left and a pine-green one from the bottom-right. */
@Composable
fun ChristmasTint(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        drawRect(
            Brush.radialGradient(
                listOf(Color(0x2EC0392B), Color.Transparent),
                center = Offset(size.width * 0.08f, -size.height * 0.05f),
                radius = size.width * 0.6f,
            ),
        )
        drawRect(
            Brush.radialGradient(
                listOf(Color(0x2E1E8449), Color.Transparent),
                center = Offset(size.width * 0.95f, size.height * 1.05f),
                radius = size.width * 0.65f,
            ),
        )
    }
}

private class Flake(val x: Float, val y: Float, val r: Float, val speed: Float, val sway: Float, val swaySpeed: Float, val phase: Float, val alpha: Float)

/** Gentle snow: small, sparse, slow, and faint enough not to get in the way of the posters. */
@Composable
fun Snowfall(modifier: Modifier = Modifier, fixedTimeMs: Long? = null) {
    val clock = rememberFrameClock(fixedTimeMs)
    val flakes = remember {
        val random = Random(1225)
        List(SNOWFLAKES) {
            val depth = random.nextFloat()
            Flake(
                x = random.nextFloat(),
                y = random.nextFloat(),
                r = 1.2f + depth * 2.6f,
                speed = 0.018f + depth * 0.045f, // screen heights per second
                sway = 6f + random.nextFloat() * 18f,
                swaySpeed = 0.4f + random.nextFloat() * 0.9f,
                phase = random.nextFloat() * 6.28f,
                alpha = 0.25f + depth * 0.45f,
            )
        }
    }
    Canvas(modifier) {
        val t = clock() / 1000f
        val density = density
        for (f in flakes) {
            val y = ((f.y + f.speed * t) % 1.04f - 0.02f) * size.height
            val x = f.x * size.width + sin(t * f.swaySpeed + f.phase) * f.sway * density
            drawCircle(Color(0xFFEAF4FF).copy(alpha = f.alpha), radius = f.r * density, center = Offset(x, y))
        }
    }
}

private val BulbColors = listOf(Color(0xFFFFD27A), Color(0xFFFF6B5E), Color(0xFF7FD1FF), Color(0xFF8BE28B), Color(0xFFFFB347))

/**
 * A string of lights hanging in shallow swags across the width, each bulb glowing and slowly
 * twinkling out of step with its neighbours. Meant to sit over the top edge of the menu bar.
 */
@Composable
fun TwinklingLights(modifier: Modifier = Modifier, fixedTimeMs: Long? = null) {
    val clock = rememberFrameClock(fixedTimeMs)
    Canvas(modifier) {
        val t = clock() / 1000f
        val d = density
        val swags = 9
        val sag = 9f * d
        val top = 4f * d
        val swagWidth = size.width / swags

        // The wire: a dark green line dipping between hooks.
        val wire = Path().apply {
            moveTo(0f, top)
            for (i in 0 until swags) {
                val x0 = i * swagWidth
                quadraticBezierTo(x0 + swagWidth / 2f, top + sag * 2f, x0 + swagWidth, top)
            }
        }
        drawPath(wire, Color(0xCC1F4D2B), style = Stroke(width = 1.6f * d))

        // Bulbs: three per swag, along the curve.
        var n = 0
        for (i in 0 until swags) {
            for (k in 1..3) {
                val f = k / 4f
                val x = i * swagWidth + f * swagWidth
                // Point on the quadratic swag at f: y = top + sag * 4f(1-f) ... matches the curve's depth.
                val y = top + sag * 4f * f * (1f - f) + 5f * d
                val color = BulbColors[n % BulbColors.size]
                val twinkle = 0.55f + 0.45f * sin(t * (1.4f + (n % 5) * 0.35f) + n * 1.7f)
                drawCircle(
                    Brush.radialGradient(listOf(color.copy(alpha = 0.55f * twinkle), Color.Transparent), center = Offset(x, y), radius = 14f * d),
                    radius = 14f * d,
                    center = Offset(x, y),
                )
                drawCircle(color.copy(alpha = 0.6f + 0.4f * twinkle), radius = 3.6f * d, center = Offset(x, y))
                drawCircle(Color.White.copy(alpha = 0.5f * twinkle), radius = 1.3f * d, center = Offset(x - 1f * d, y - 1f * d))
                n++
            }
        }
    }
}

private const val SNOWFLAKES = 70
