package io.github.rt993.firetvjellyfin.ui.home

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * The top menu's focus highlight as a blob of the splash's blue liquid. When focus moves, the
 * edge on the side it's moving towards springs there quickly and the other edge follows more
 * slowly, so the blob stretches - pinching in the middle - and then wobbles as it settles. It
 * leaves a few droplets behind as it goes.
 *
 * [LiquidNavMotion] is the physics, stepped once per frame; [drawLiquidNavHighlight] draws it.
 * Both are plain code so previews can step them frame by frame.
 */
class LiquidNavMotion {
    var left = 0f; private set
    var right = 0f; private set
    private var leftV = 0f
    private var rightV = 0f
    private var targetLeft = 0f
    private var targetRight = 0f
    private var direction = 0 // -1 moving left, 1 moving right
    private var placed = false
    private val random = Random(31)

    class Drop(var x: Float, var y: Float, val vx: Float, val vy: Float, val r: Float) {
        var age = 0f
    }
    val drops = ArrayList<Drop>()

    /** Points the highlight at the item spanning [newLeft]..[newRight] (px, in the bar's space). */
    fun moveTo(newLeft: Float, newRight: Float, height: Float) {
        if (!placed) {
            left = newLeft; right = newRight; targetLeft = newLeft; targetRight = newRight
            placed = true
            return
        }
        if (newLeft == targetLeft && newRight == targetRight) return
        val oldCenter = (targetLeft + targetRight) / 2f
        direction = if ((newLeft + newRight) / 2f >= oldCenter) 1 else -1
        targetLeft = newLeft
        targetRight = newRight
        // A few droplets pinched off the trailing end, chasing after the blob.
        val trailX = if (direction > 0) left else right
        repeat(3) { i ->
            drops += Drop(
                x = trailX + direction * height * 0.1f,
                y = height * (0.35f + random.nextFloat() * 0.3f),
                vx = direction * height * (2.5f + random.nextFloat() * 3.5f),
                vy = height * (random.nextFloat() - 0.5f) * 1.2f,
                r = height * (0.09f + 0.05f * (2 - i) / 2f),
            )
        }
    }

    /** True while anything is still moving (the caller keeps asking for frames until then). */
    val isMoving: Boolean
        get() = drops.isNotEmpty() || abs(leftV) + abs(rightV) > 1f ||
            abs(left - targetLeft) + abs(right - targetRight) > 0.5f

    fun step(dtSeconds: Float) {
        val dt = dtSeconds.coerceIn(0f, 0.05f)
        // The leading edge is stiff and quick; the trailing one soft, so the blob stretches.
        val leadK = 320f
        val trailK = 120f
        val (leftK, rightK) = if (direction >= 0) trailK to leadK else leadK to trailK
        fun damping(k: Float) = 2f * sqrt(k) * 0.62f
        leftV += (leftK * (targetLeft - left) - damping(leftK) * leftV) * dt
        rightV += (rightK * (targetRight - right) - damping(rightK) * rightV) * dt
        left += leftV * dt
        right += rightV * dt
        if (right < left + 1f) right = left + 1f

        val iterator = drops.iterator()
        while (iterator.hasNext()) {
            val d = iterator.next()
            d.age += dt
            d.x += d.vx * dt
            d.y += d.vy * dt
            if (d.age > DROP_LIFE_S) iterator.remove()
        }
    }

    /** How far the blob is stretched beyond the width it's heading for (0 = settled). */
    val stretch: Float
        get() = ((right - left) / (targetRight - targetLeft).coerceAtLeast(1f) - 1f).coerceIn(0f, 2f)

    companion object {
        const val DROP_LIFE_S = 0.42f
    }
}

private val Navy = Color(0xFF0A3A6E)
private val Blue = Color(0xFF2A86D6)
private val Light = Color(0xFF4DA6F0)

/** Draws [motion]'s blob across the full height of this draw scope. */
fun DrawScope.drawLiquidNavHighlight(motion: LiquidNavMotion) {
    val h = size.height
    val left = motion.left
    val right = motion.right
    if (right - left < 1f) return
    val r = h / 2f
    val pinch = (motion.stretch * 0.32f).coerceAtMost(0.28f) * h
    val mid = (left + right) / 2f

    fun capsule(inset: Float): Path = Path().apply {
        val t = inset
        val b = h - inset
        val rr = (b - t) / 2f
        val l = left + inset
        val rt = right - inset
        if (rt - l <= rr * 2f) {
            addOval(Rect(l, t, rt, b))
            return@apply
        }
        moveTo(l + rr, t)
        quadraticTo(mid, t + pinch, rt - rr, t)
        arcTo(Rect(rt - 2 * rr, t, rt, b), -90f, 180f, false)
        quadraticTo(mid, b - pinch, l + rr, b)
        arcTo(Rect(l, t, l + 2 * rr, b), 90f, 180f, false)
        close()
    }

    // Soft glow under the blob.
    drawPath(capsule(-h * 0.12f), Blue.copy(alpha = 0.16f))

    // The liquid: dark navy at the left, the splash blue towards the right, lighter at the very end.
    val body = capsule(0f)
    drawPath(
        body,
        Brush.horizontalGradient(listOf(Navy, Blue, Light), startX = left, endX = right),
    )

    // Wet-look gloss along the top, and a thin bright rim.
    val glossTop = h * 0.14f
    val glossBottom = h * 0.36f
    if (right - left > h * 1.4f) {
        val gloss = Path().apply {
            addRoundRect(
                androidx.compose.ui.geometry.RoundRect(
                    left = left + r * 0.7f, top = glossTop, right = right - r * 0.7f, bottom = glossBottom,
                    radiusX = (glossBottom - glossTop) / 2f, radiusY = (glossBottom - glossTop) / 2f,
                ),
            )
        }
        drawPath(gloss, Color.White.copy(alpha = 0.16f))
    }
    drawPath(body, Color(0xFF8CC8F7).copy(alpha = 0.55f), style = Stroke(width = h * 0.03f))

    // Droplets shed by the last move.
    for (d in motion.drops) {
        val life = 1f - d.age / LiquidNavMotion.DROP_LIFE_S
        drawCircle(Blue.copy(alpha = 0.9f * life), radius = d.r * (0.4f + 0.6f * life), center = Offset(d.x, d.y))
    }
}
