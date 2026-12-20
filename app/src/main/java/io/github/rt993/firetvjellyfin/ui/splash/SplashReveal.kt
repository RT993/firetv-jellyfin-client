package io.github.rt993.firetvjellyfin.ui.splash

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp

private val Charcoal = Color(0xFF0B0D12)
private val Accent = Color(0xFF36D7B7) // the same teal as the loading spinner that can follow
private val MetalTop = Color(0xFFEEF2F7)
private val MetalBottom = Color(0xFF8C97A7)

// Fast off the mark, settles without overshoot.
private val CrispDecelerate = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

/** Total length of the reveal, including the final hold. */
const val SPLASH_REVEAL_MS = 1600

/**
 * The TreeHouse splash: a "signal lock" reveal of the [wordmark], then [onFinished].
 *
 * - 0–780 ms: the red, green and blue channels of the wordmark fade in pulled apart and slide
 *   together; where they overlap they add up to white, like a picture locking into focus. The
 *   word also settles from 112% to 100%.
 * - 600–820 ms: the channels hand over to the final metallic wordmark.
 * - 760–1260 ms: a light sweep glints across the letters.
 * - 880–1240 ms: a thin teal underline draws out from the centre, and a soft glow blooms behind.
 * - 1240–1600 ms: hold on the finished logo.
 *
 * One clock drives everything, and it's only read while drawing, so a frame redraws without
 * recomposing or re-measuring. The word is measured once and drawn whole, so the font keeps its
 * own kerning.
 */
@Composable
fun SplashReveal(
    wordmark: String,
    modifier: Modifier = Modifier,
    fontFamily: FontFamily = FontFamily.Default,
    onFinished: () -> Unit = {},
) {
    val clock = remember { Animatable(0f) }
    val finished by rememberUpdatedState(onFinished)
    LaunchedEffect(Unit) {
        clock.animateTo(SPLASH_REVEAL_MS.toFloat(), tween(SPLASH_REVEAL_MS, easing = LinearEasing))
        finished()
    }
    SplashRevealFrame(wordmark, timeMs = { clock.value }, modifier = modifier, fontFamily = fontFamily)
}

/**
 * One frame of [SplashReveal] at [timeMs]. Split out so the animation can be scrubbed, for
 * previews and for rendering stills, without running a clock.
 */
@Composable
fun SplashRevealFrame(
    wordmark: String,
    timeMs: () -> Float,
    modifier: Modifier = Modifier,
    fontFamily: FontFamily = FontFamily.Default,
) {
    val measurer = rememberTextMeasurer()
    val style = remember(fontFamily) {
        TextStyle(fontFamily = fontFamily, fontSize = 64.sp, letterSpacing = 0.04.em)
    }
    val layout = remember(wordmark, style) { measurer.measure(wordmark, style) }

    // The backdrop and glow, drawn normally.
    Canvas(modifier.fillMaxSize()) {
        drawRect(Charcoal)
        val t = timeMs()
        val bloom = if (t < 1000f) {
            segment(t, 600f, 1000f, FastOutSlowInEasing)
        } else {
            lerp(1f, 0.55f, segment(t, 1000f, 1400f, FastOutSlowInEasing))
        }
        if (bloom > 0f) {
            val radius = layout.size.width * 0.9f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Accent.copy(alpha = 0.16f * bloom), Color.Transparent),
                    center = center,
                    radius = radius,
                ),
                radius = radius,
                center = center,
            )
        }
    }

    // The wordmark, drawn into its own offscreen layer so the channel blending and the light
    // sweep only ever touch the letters, never the backdrop.
    Canvas(
        modifier
            .fillMaxSize()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
    ) {
        val t = timeMs()
        val appear = segment(t, 0f, 320f, LinearOutSlowInEasing)
        val converge = segment(t, 80f, 780f, CrispDecelerate)
        // The final wordmark fades in on top while the channels are still at full strength, and the
        // channels only go once it's fully in, so brightness never dips during the handover.
        val solid = segment(t, 600f, 720f, LinearEasing)
        val channelsOut = segment(t, 720f, 820f, LinearEasing)
        val sweep = segment(t, 760f, 1260f, FastOutSlowInEasing)
        val underline = segment(t, 880f, 1240f, CrispDecelerate)
        val wordScale = lerp(1.12f, 1f, segment(t, 0f, 900f, CrispDecelerate))

        val textWidth = layout.size.width.toFloat()
        val textHeight = layout.size.height.toFloat()
        val topLeft = Offset(center.x - textWidth / 2f, center.y - textHeight / 2f)

        scale(wordScale, pivot = center) {
            // Channel split: red left, blue right, green in the middle, added together.
            val channelAlpha = appear * (1f - channelsOut)
            if (channelAlpha > 0f) {
                val split = (1f - converge) * 18.dp.toPx()
                val lift = split * 0.12f
                drawText(layout, Color.Red, topLeft + Offset(-split, -lift), channelAlpha, blendMode = BlendMode.Plus)
                drawText(layout, Color.Green, topLeft, channelAlpha, blendMode = BlendMode.Plus)
                drawText(layout, Color.Blue, topLeft + Offset(split, lift), channelAlpha, blendMode = BlendMode.Plus)
            }

            // The final wordmark: a cool metallic fade from white at the top to silver.
            if (solid > 0f) {
                drawText(
                    layout,
                    // The text brush is laid out in the text's own coordinates, so 0 is its top edge.
                    brush = Brush.verticalGradient(listOf(MetalTop, MetalBottom), startY = 0f, endY = textHeight),
                    topLeft = topLeft,
                    alpha = solid,
                )
            }

            // Light sweep, clipped to the letters by SrcAtop: a soft diagonal band moving left to right.
            if (sweep > 0f && sweep < 1f) {
                val band = textWidth * 0.18f
                val x = lerp(topLeft.x - band * 2f, topLeft.x + textWidth + band * 2f, sweep)
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(Color.Transparent, Color.White, Color.Transparent),
                        start = Offset(x - band, topLeft.y),
                        end = Offset(x + band, topLeft.y + textHeight),
                    ),
                    topLeft = topLeft,
                    size = Size(textWidth, textHeight),
                    blendMode = BlendMode.SrcAtop,
                )
            }
        }

        // Teal underline drawing out from the centre, with a faint glow under it.
        if (underline > 0f) {
            val halfWidth = textWidth * 0.2f * underline
            val y = center.y + textHeight / 2f + 10.dp.toPx()
            val start = Offset(center.x - halfWidth, y)
            val end = Offset(center.x + halfWidth, y)
            drawLine(Accent.copy(alpha = 0.25f * underline), start, end, 9.dp.toPx(), StrokeCap.Round)
            drawLine(Accent, start, end, 3.dp.toPx(), StrokeCap.Round)
        }
    }
}

/** Progress from 0 to 1 between [start] and [end] ms, eased; 0 before and 1 after. */
private fun segment(t: Float, start: Float, end: Float, easing: Easing): Float =
    easing.transform(((t - start) / (end - start)).coerceIn(0f, 1f))

/** Tap anywhere to replay the animation. */
@Preview(widthDp = 960, heightDp = 540, showBackground = true, backgroundColor = 0xFF0B0D12)
@Composable
private fun SplashRevealPreview() {
    var replay by remember { mutableIntStateOf(0) }
    Box(Modifier.fillMaxSize().clickable { replay++ }) {
        key(replay) {
            SplashReveal(wordmark = "TREEHOUSE")
        }
    }
}
