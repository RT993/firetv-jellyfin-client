package io.github.rt993.firetvjellyfin.ui.splash

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val Charcoal = Color(0xFF0B0D12)
private val OffWhite = Color(0xFFF5F7FA)
private val Accent = Color(0xFFFF3B5C)

// A crisp decelerate: fast off the mark, settles without overshoot.
private val CrispDecelerate = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

private const val LINE_GROW_MS = 300
private const val SPLIT_START_MS = 220L
private const val SPLIT_MS = 200
private const val LETTERS_START_MS = 250L
private const val LETTERS_END_MS = 750L
private const val LETTER_STAGGER_MS = 35L
private const val COLLAPSE_START_MS = 650L
private const val COLLAPSE_MS = 170
private const val DOT_START_MS = 780L
private const val DOT_MS = 170
private const val HOLD_MS = 150L

private val DotSize = 12.dp
private val DotGap = 14.dp
private val SignalStroke = 2.dp

/**
 * A "tune-in" splash reveal for the [wordmark], about 1100 ms long, then [onFinished]:
 *
 * - 0–300 ms: a thin accent signal line grows outward from the centre.
 * - 220–420 ms: it splits into a top and a bottom edge, opening a window.
 * - 250–750 ms: the letters rise into that window one by one (35 ms apart) while the extra
 *   spacing between them closes from 6 sp to 0.
 * - 650–820 ms: both edges slide right and collapse into the accent dot beside the wordmark.
 * - 780–950 ms: the dot pops in (0.6 → 1.08 → 1.0).
 * - 950–1100 ms: hold on the final lockup.
 *
 * Every animated value is read only inside `graphicsLayer` or `drawWithContent`, so a frame
 * redraws without recomposing or re-measuring. The letter-spacing change is done with per-letter
 * translation for the same reason: animating real letterSpacing would re-measure the text on
 * every frame.
 */
@Composable
fun TuneInSplash(
    wordmark: String,
    modifier: Modifier = Modifier,
    fontFamily: FontFamily = FontFamily.Default,
    fontSize: Float = 44f,
    onFinished: () -> Unit = {},
) {
    val letters = remember(wordmark) { wordmark.map { it.toString() } }
    val lineGrow = remember { Animatable(0f) }
    val split = remember { Animatable(0f) }
    val spacing = remember { Animatable(0f) }
    val collapse = remember { Animatable(0f) }
    val dot = remember { Animatable(0f) }
    val letterProgress = remember(wordmark) { letters.map { Animatable(0f) } }
    val finished by rememberUpdatedState(onFinished)

    LaunchedEffect(wordmark) {
        // Each letter's rise is sized so the last one still lands by LETTERS_END_MS.
        val staggerSpan = LETTER_STAGGER_MS * (letters.size - 1).coerceAtLeast(0)
        val letterMs = (LETTERS_END_MS - LETTERS_START_MS - staggerSpan).coerceAtLeast(160L).toInt()
        coroutineScope {
            launch { lineGrow.animateTo(1f, tween(LINE_GROW_MS, easing = FastOutSlowInEasing)) }
            launch {
                delay(SPLIT_START_MS)
                split.animateTo(1f, tween(SPLIT_MS, easing = FastOutSlowInEasing))
            }
            launch {
                delay(LETTERS_START_MS)
                spacing.animateTo(1f, tween((LETTERS_END_MS - LETTERS_START_MS).toInt(), easing = CrispDecelerate))
            }
            letterProgress.forEachIndexed { index, progress ->
                launch {
                    delay(LETTERS_START_MS + index * LETTER_STAGGER_MS)
                    progress.animateTo(1f, tween(letterMs, easing = CrispDecelerate))
                }
            }
            launch {
                delay(COLLAPSE_START_MS)
                collapse.animateTo(1f, tween(COLLAPSE_MS, easing = FastOutSlowInEasing))
            }
            launch {
                delay(DOT_START_MS)
                dot.animateTo(
                    1f,
                    keyframes {
                        durationMillis = DOT_MS
                        0.6f at 0
                        1.08f at 100 using FastOutSlowInEasing
                        1f at DOT_MS
                    },
                )
            }
        }
        delay(HOLD_MS)
        finished()
    }

    val textStyle = TextStyle(color = OffWhite, fontFamily = fontFamily, fontSize = fontSize.sp)

    Box(modifier.fillMaxSize().background(Charcoal), contentAlignment = Alignment.Center) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.drawWithContent {
                    val centerX = size.width / 2f
                    val centerY = size.height / 2f
                    // Half-height of the window the letters rise into; 0 until the line splits.
                    val open = (size.height / 2f + 4.dp.toPx()) * split.value
                    clipRect(top = centerY - open, bottom = centerY + open) {
                        this@drawWithContent.drawContent()
                    }

                    val c = collapse.value
                    if (c < 1f) {
                        val halfWidth = centerX * lineGrow.value
                        // Where the edges collapse to: the centre of the accent dot.
                        val dotX = size.width + DotGap.toPx() + DotSize.toPx() / 2f
                        val left = lerp(centerX - halfWidth, dotX, c)
                        val right = lerp(centerX + halfWidth, dotX, c)
                        val topY = lerp(centerY - open, centerY, c)
                        val bottomY = lerp(centerY + open, centerY, c)
                        val stroke = SignalStroke.toPx()
                        val color = Accent.copy(alpha = 1f - c)
                        drawLine(color, Offset(left, topY), Offset(right, topY), stroke, StrokeCap.Round)
                        if (open > 0f) {
                            drawLine(color, Offset(left, bottomY), Offset(right, bottomY), stroke, StrokeCap.Round)
                        }
                    }
                },
            ) {
                Row {
                    val middle = (letters.size - 1) / 2f
                    letters.forEachIndexed { index, letter ->
                        BasicText(
                            text = letter,
                            style = textStyle,
                            modifier = Modifier.graphicsLayer {
                                val p = letterProgress[index].value
                                // Extra spacing that closes from 6 sp to 0, spread out from the centre.
                                translationX = (index - middle) * 6.sp.toPx() * (1f - spacing.value)
                                translationY = (1f - p) * size.height
                                alpha = p
                            },
                        )
                    }
                }
            }
            Spacer(Modifier.width(DotGap))
            Box(
                Modifier
                    .size(DotSize)
                    .graphicsLayer {
                        val s = dot.value
                        scaleX = s
                        scaleY = s
                        alpha = if (s > 0f) 1f else 0f
                    }
                    .background(Accent, CircleShape),
            )
        }
    }
}

/** Tap anywhere to replay the animation. */
@Preview(widthDp = 960, heightDp = 540, showBackground = true, backgroundColor = 0xFF0B0D12)
@Composable
private fun TuneInSplashPreview() {
    var replay by remember { mutableIntStateOf(0) }
    Box(Modifier.fillMaxSize().clickable { replay++ }) {
        key(replay) {
            TuneInSplash(wordmark = "TREEHOUSE")
        }
    }
}
