package io.github.rt993.firetvjellyfin.ui.playback

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * The playback scrubber, in the style of the liquid splash: the watched part is a wobbling stream
 * of blue (dark navy at the start, the splash blue at the head), the head is a glossy blob that
 * breathes, and while playing it flicks off droplets that fall back into the stream. Seeking
 * springs the head to its new place, stretching it in the direction of travel.
 *
 * Plain View drawing (no blur or layers), so it's cheap on a Fire TV. It only animates while it's
 * actually on screen: once the playback overlay hides, it stops asking for frames.
 */
class LiquidProgressBar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    /** Droplets are only thrown while playing; paused, the stream just ripples slowly. */
    var isPlaying = false
        set(value) {
            field = value
            invalidate()
        }

    private val d = resources.displayMetrics.density

    // Progress, as a fraction of the duration: where it should be, and where the head is drawn
    // (springing towards the target).
    private var target = 0f
    private var shown = 0f
    private var velocity = 0f
    private var buffered = 0f
    private var initialised = false

    private var timeMs = 0f
    private var lastFrameUptime = 0L
    private var nextDropAtMs = 400f
    private val random = Random(7)

    private class Droplet(var x: Float, var y: Float, var vx: Float, var vy: Float, val r: Float) {
        var age = 0f
    }
    private val droplets = ArrayList<Droplet>()

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33FFFFFF }
    private val bufferedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x30FFFFFF }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = 0x55FFFFFF
    }
    private val headPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dropPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = HEAD }
    private val specularPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xB8FFFFFF.toInt() }

    // Gradients are built once in unit space and positioned with a matrix each frame.
    private val fillShader = LinearGradient(0f, 0f, 1f, 0f, intArrayOf(TAIL, MID, HEAD), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
    private val headShader = RadialGradient(-0.3f, -0.35f, 1.35f, intArrayOf(HEAD_LIGHT, HEAD, HEAD_EDGE), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
    private val shaderMatrix = Matrix()

    private val path = Path()
    private val neck = Path()
    private val rect = RectF()

    init {
        fillPaint.shader = fillShader
        headPaint.shader = headShader
        glowPaint.color = HEAD
        glossPaint.strokeWidth = 1.2f * d
    }

    /** [fraction] and [bufferedFraction] are 0..1 of the duration. */
    fun setProgress(fraction: Float, bufferedFraction: Float) {
        target = fraction.coerceIn(0f, 1f)
        buffered = bufferedFraction.coerceIn(0f, 1f)
        if (!initialised) {
            shown = target
            initialised = true
        }
        invalidate()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible) {
            lastFrameUptime = 0L
            invalidate()
        }
    }

    /** Previews step the animation themselves with [advance] instead of using the clock. */
    var manualClock = false

    override fun onDraw(canvas: Canvas) {
        if (manualClock) {
            drawFrame(canvas)
            return
        }
        val now = SystemClock.uptimeMillis()
        val dt = if (lastFrameUptime == 0L) 16f else (now - lastFrameUptime).coerceIn(0L, 50L).toFloat()
        lastFrameUptime = now
        advance(dt)
        drawFrame(canvas)
        if (isShown) postInvalidateOnAnimation() else lastFrameUptime = 0L
    }

    /** Steps the animation by [dtMs]. Public so previews can drive it frame by frame. */
    fun advance(dtMs: Float) {
        timeMs += dtMs
        val dt = dtMs / 1000f

        // A slightly under-damped spring: seeks overshoot a touch and settle, like liquid.
        val gap = target - shown
        if (abs(gap) < 0.0005f && abs(velocity) < 0.001f) {
            shown = target
            velocity = 0f
        } else {
            velocity += (SPRING_K * gap - SPRING_DAMPING * velocity) * dt
            shown += velocity * dt
        }

        val (headX, cy, headR) = headGeometry()
        if (isPlaying && timeMs >= nextDropAtMs && droplets.size < 3 && width > 0) {
            val r = (1.8f + random.nextFloat() * 1.0f) * d
            droplets += Droplet(
                x = headX - headR * 0.2f,
                y = cy - headR * 0.6f,
                vx = -(0.02f + random.nextFloat() * 0.05f) * d,
                vy = -(0.06f + random.nextFloat() * 0.035f) * d,
                r = r,
            )
            nextDropAtMs = timeMs + 650f + random.nextFloat() * 700f
        }
        val iterator = droplets.iterator()
        while (iterator.hasNext()) {
            val drop = iterator.next()
            drop.age += dtMs
            drop.vy += GRAVITY * d * dtMs
            drop.x += drop.vx * dtMs
            drop.y += drop.vy * dtMs
            // Back in the stream: it merges (same colour), so it can just go.
            if (drop.vy > 0 && drop.y >= cy - FILL_HALF * d * 0.4f) iterator.remove()
        }
    }

    private fun left() = paddingLeft + HEAD_R * d * 1.3f
    private fun right() = width - paddingRight - HEAD_R * d * 1.3f

    private data class Head(val x: Float, val cy: Float, val r: Float)

    private fun headGeometry(): Head {
        val l = left()
        val x = l + (right() - l) * shown.coerceIn(0f, 1f)
        val cy = height / 2f
        val breathe = 1f + (if (isPlaying) 0.07f else 0.04f) * sin(timeMs * 0.0045f)
        return Head(x, cy, HEAD_R * d * breathe)
    }

    fun drawFrame(canvas: Canvas) {
        if (width == 0) return
        val l = left()
        val r = right()
        val (headX, cy, headR) = headGeometry()

        // Track and buffered range.
        val trackHalf = 2f * d
        rect.set(l - trackHalf, cy - trackHalf, r + trackHalf, cy + trackHalf)
        canvas.drawRoundRect(rect, trackHalf, trackHalf, trackPaint)
        val bufferedX = l + (r - l) * buffered
        if (bufferedX > headX) {
            rect.set(headX, cy - trackHalf, bufferedX + trackHalf, cy + trackHalf)
            canvas.drawRoundRect(rect, trackHalf, trackHalf, bufferedPaint)
        }

        // Glow under the head.
        for (ring in GLOW_RINGS.indices) {
            glowPaint.alpha = GLOW_ALPHAS[ring]
            canvas.drawCircle(headX, cy, headR * GLOW_RINGS[ring], glowPaint)
        }

        // The stream: a band whose edges ripple, more towards the head, flowing towards it.
        val half = FILL_HALF * d
        val span = (headX - l).coerceAtLeast(1f)
        val flow = timeMs * (if (isPlaying) 0.006f else 0.0018f)
        path.reset()
        path.moveTo(l, cy - half)
        val step = 4f * d
        var x = l
        while (x < headX) {
            path.lineTo(x, cy - half - ripple(x, l, span, flow))
            x += step
        }
        path.lineTo(headX, cy - half - ripple(headX, l, span, flow))
        x = headX
        while (x > l) {
            path.lineTo(x, cy + half + ripple(x, l, span, flow + 1.7f) * 0.7f)
            x -= step
        }
        path.lineTo(l, cy + half)
        path.close()
        shaderMatrix.setScale(span, 1f)
        shaderMatrix.postTranslate(l, 0f)
        fillShader.setLocalMatrix(shaderMatrix)
        canvas.drawCircle(l, cy, half, fillPaint)
        canvas.drawPath(path, fillPaint)

        // A thin highlight along the top of the stream, for a wet look.
        if (span > 12f * d) {
            canvas.drawLine(l + 4f * d, cy - half * 0.45f, headX - headR * 1.4f, cy - half * 0.45f, glossPaint)
        }

        // Gooey join between the stream and the head.
        metaball(headX - headR * 1.9f, cy, half * 1.05f, headX, cy, headR, 0.55f)
        canvas.drawPath(neck, fillPaint)

        // Droplets, each still tied to the head by a neck while it's close.
        for (drop in droplets) {
            metaball(headX, cy, headR, drop.x, drop.y, drop.r, 0.45f)
            canvas.drawPath(neck, dropPaint)
            canvas.drawCircle(drop.x, drop.y, drop.r, dropPaint)
        }

        // The head, stretched along the direction it's moving while it springs to a seek.
        val stretch = (abs(velocity) * (r - l) / (d * 900f)).coerceAtMost(0.7f)
        val sx = 1f + stretch
        val sy = 1f / sqrt(sx)
        canvas.save()
        canvas.translate(headX, cy)
        canvas.scale(sx, sy)
        shaderMatrix.setScale(headR, headR)
        headShader.setLocalMatrix(shaderMatrix)
        canvas.drawCircle(0f, 0f, headR, headPaint)
        canvas.drawCircle(-headR * 0.32f, -headR * 0.38f, headR * 0.26f, specularPaint)
        canvas.restore()
    }

    private fun ripple(x: Float, left: Float, span: Float, phase: Float): Float {
        val toward = ((x - left) / span).coerceIn(0f, 1f)
        val amp = (0.35f + 0.9f * toward) * d
        return amp * sin((x - left) / (13f * d) - phase) * 0.5f + amp * 0.5f * sin((x - left) / (5.5f * d) - phase * 1.6f) * 0.4f
    }

    /**
     * The classic metaball bridge between two circles, into [neck] (empty if they're too far
     * apart or one contains the other).
     */
    private fun metaball(x1: Float, y1: Float, r1: Float, x2: Float, y2: Float, r2: Float, v: Float) {
        neck.reset()
        val dist = hypot(x2 - x1, y2 - y1)
        val maxDist = r1 + r2 * 3.2f
        if (dist > maxDist || dist <= abs(r1 - r2)) return
        val u1: Float
        val u2: Float
        if (dist < r1 + r2) {
            u1 = acos(((r1 * r1 + dist * dist - r2 * r2) / (2 * r1 * dist)).coerceIn(-1f, 1f))
            u2 = acos(((r2 * r2 + dist * dist - r1 * r1) / (2 * r2 * dist)).coerceIn(-1f, 1f))
        } else {
            u1 = 0f
            u2 = 0f
        }
        val between = atan2(y2 - y1, x2 - x1)
        val maxSpread = acos(((r1 - r2) / dist).coerceIn(-1f, 1f))
        val pi = PI.toFloat()
        val a1 = between + u1 + (maxSpread - u1) * v
        val a2 = between - u1 - (maxSpread - u1) * v
        val a3 = between + pi - u2 - (pi - u2 - maxSpread) * v
        val a4 = between - pi + u2 + (pi - u2 - maxSpread) * v
        val p1x = x1 + r1 * cos(a1); val p1y = y1 + r1 * sin(a1)
        val p2x = x1 + r1 * cos(a2); val p2y = y1 + r1 * sin(a2)
        val p3x = x2 + r2 * cos(a3); val p3y = y2 + r2 * sin(a3)
        val p4x = x2 + r2 * cos(a4); val p4y = y2 + r2 * sin(a4)
        val total = r1 + r2
        val handle = min(v * 2.4f, hypot(p3x - p1x, p3y - p1y) / total) * min(1f, dist * 2 / total)
        val h1 = r1 * handle
        val h2 = r2 * handle
        val half = pi / 2
        neck.moveTo(p1x, p1y)
        neck.cubicTo(
            p1x + h1 * cos(a1 - half), p1y + h1 * sin(a1 - half),
            p3x + h2 * cos(a3 + half), p3y + h2 * sin(a3 + half),
            p3x, p3y,
        )
        neck.lineTo(p4x, p4y)
        neck.cubicTo(
            p4x + h2 * cos(a4 - half), p4y + h2 * sin(a4 - half),
            p2x + h1 * cos(a2 + half), p2y + h1 * sin(a2 + half),
            p2x, p2y,
        )
        neck.close()
    }

    private companion object {
        // The splash and loader blues.
        const val TAIL = 0xFF0A3A6E.toInt()
        const val MID = 0xFF1E6FBF.toInt()
        const val HEAD = 0xFF2A86D6.toInt()
        const val HEAD_LIGHT = 0xFF6BB8F5.toInt()
        const val HEAD_EDGE = 0xFF185DA3.toInt()

        // A soft glow under the head, as stacked translucent rings (no blur needed).
        val GLOW_RINGS = floatArrayOf(3.0f, 2.4f, 1.9f, 1.5f)
        val GLOW_ALPHAS = intArrayOf(14, 18, 24, 30)

        const val HEAD_R = 7f // dp
        const val FILL_HALF = 3f // dp: the stream is 6dp thick
        const val GRAVITY = 0.00042f // dp per ms²

        const val SPRING_K = 90f
        const val SPRING_DAMPING = 14f
    }
}
