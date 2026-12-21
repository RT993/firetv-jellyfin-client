package io.github.rt993.firetvjellyfin.ui.playback

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * The 10-second skip icon, drawn as liquid like the loader: a circular arrow made of a beaded
 * blue stream that thickens towards a rounded arrowhead. The "10" label sits on top of it (a
 * separate TextView in the layout).
 *
 * [spin] plays the press animation: the stream swirls once around in the skip direction, drawing
 * in and stretching out again like the loader's arcs, and flicks a few droplets off the head.
 * Idle, it's a still drawing - it only asks for frames while a spin is running.
 */
class LiquidSkipIcon @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    /** 1 for forward (clockwise), -1 for rewind (anticlockwise, mirrored). */
    var direction = 1
        set(value) {
            field = if (value < 0) -1 else 1
            invalidate()
        }

    /** Previews step the animation themselves with [advance] instead of using the clock. */
    var manualClock = false

    private var spinMs = -1f // -1: not spinning
    private var lastFrameUptime = 0L

    private class Droplet(var x: Float, var y: Float, val vx: Float, val vy: Float, val r: Float) {
        var age = 0f
    }
    private val droplets = ArrayList<Droplet>()

    private val beadPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL_AND_STROKE
        strokeJoin = Paint.Join.ROUND
        color = HEAD
    }
    private val specularPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99FFFFFF.toInt() }
    private val arrow = Path()

    /** Plays the press animation from the start (restarting it if one is already running). */
    fun spin() {
        spinMs = 0f
        droplets.clear()
        lastFrameUptime = 0L
        invalidate()
    }

    fun advance(dtMs: Float) {
        if (spinMs >= 0f) {
            val before = spinMs
            spinMs += dtMs
            if (before < DROP_AT_MS && spinMs >= DROP_AT_MS) throwDroplets()
            if (spinMs >= SPIN_MS) spinMs = -1f
        }
        val iterator = droplets.iterator()
        while (iterator.hasNext()) {
            val drop = iterator.next()
            drop.age += dtMs
            drop.x += drop.vx * dtMs
            drop.y += drop.vy * dtMs
            if (drop.age >= DROP_LIFE_MS) iterator.remove()
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (!manualClock) {
            val now = SystemClock.uptimeMillis()
            val dt = if (lastFrameUptime == 0L) 16f else (now - lastFrameUptime).coerceIn(0L, 50L).toFloat()
            lastFrameUptime = now
            advance(dt)
        }
        drawFrame(canvas)
        if (!manualClock && (spinMs >= 0f || droplets.isNotEmpty())) postInvalidateOnAnimation() else lastFrameUptime = 0L
    }

    private fun easeOutCubic(t: Float) = 1f - (1f - t).pow(3)

    /** Where the head is (radians, screen angles, clockwise-positive) and how long the stream is. */
    private fun pose(): Pair<Float, Float> {
        val p = if (spinMs >= 0f) (spinMs / SPIN_MS).coerceIn(0f, 1f) else 0f
        val head = HEAD_ANGLE + (2f * PI.toFloat()) * easeOutCubic(p)
        val length = ARC_LENGTH * (1f - 0.55f * sin(PI.toFloat() * p))
        return head to length
    }

    private fun throwDroplets() {
        val size = min(width, height).toFloat()
        if (size <= 0f) return
        val (head, _) = pose()
        val ringR = size * RING
        val hx = ringR * cos(head)
        val hy = ringR * sin(head)
        // Thrown along the tangent (clockwise in the unmirrored drawing) and a little outwards.
        for (i in 0 until 3) {
            val spread = 0.25f + i * 0.22f
            val speed = size * (0.0011f + i * 0.0003f)
            val angle = head + PI.toFloat() / 2f - spread
            droplets += Droplet(hx, hy, cos(angle) * speed, sin(angle) * speed, size * (0.05f - i * 0.011f))
        }
    }

    fun drawFrame(canvas: Canvas) {
        val size = min(width - paddingLeft - paddingRight, height - paddingTop - paddingBottom).toFloat()
        if (size <= 0f) return
        val cx = paddingLeft + (width - paddingLeft - paddingRight) / 2f
        val cy = paddingTop + (height - paddingTop - paddingBottom) / 2f
        val ringR = size * RING
        val (head, length) = pose()
        val beadPhase = if (spinMs >= 0f) spinMs * 0.02f else 0f

        canvas.save()
        canvas.translate(cx, cy)
        if (direction < 0) canvas.scale(-1f, 1f)

        // The stream, tail first so the head sits on top: overlapping circles that thicken
        // towards the head, swelling and pinching along the way like beads of liquid.
        for (i in 0..SEGMENTS) {
            val f = i / SEGMENTS.toFloat() // 0 = tail, 1 = head
            val angle = head - length * (1f - f)
            val bead = 1f + 0.22f * sin(f * 9f * PI.toFloat() - beadPhase)
            val r = size * (TAIL_R + (HEAD_R - TAIL_R) * f.pow(1.4f)) * bead
            beadPaint.color = lerpColor(TAIL, HEAD, f)
            canvas.drawCircle(ringR * cos(angle), ringR * sin(angle), r, beadPaint)
        }

        // Arrowhead: a rounded triangle pointing along the stream (clockwise).
        val hx = ringR * cos(head)
        val hy = ringR * sin(head)
        val tx = -sin(head) // tangent, clockwise
        val ty = cos(head)
        val nx = cos(head) // normal, outwards
        val ny = sin(head)
        val tip = size * 0.13f
        val back = size * 0.02f
        val wide = size * 0.12f
        arrowPaint.strokeWidth = size * 0.05f
        arrow.reset()
        arrow.moveTo(hx + tx * tip, hy + ty * tip)
        arrow.lineTo(hx - tx * back + nx * wide, hy - ty * back + ny * wide)
        arrow.lineTo(hx - tx * back - nx * wide, hy - ty * back - ny * wide)
        arrow.close()
        canvas.drawPath(arrow, arrowPaint)
        canvas.drawCircle(hx - nx * size * 0.03f - tx * size * 0.01f, hy - ny * size * 0.03f - ty * size * 0.01f, size * 0.022f, specularPaint)

        for (drop in droplets) {
            val life = 1f - drop.age / DROP_LIFE_MS
            beadPaint.color = HEAD
            canvas.drawCircle(drop.x, drop.y, drop.r * (0.4f + 0.6f * life), beadPaint)
        }
        canvas.restore()
    }

    private fun lerpColor(a: Int, b: Int, t: Float): Int {
        fun ch(shift: Int) = (((a shr shift) and 0xFF) + (((b shr shift) and 0xFF) - ((a shr shift) and 0xFF)) * t).toInt()
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    private companion object {
        // The splash/loader blues, a step lighter so a small icon still reads over video.
        const val TAIL = 0xFF14508F.toInt()
        const val HEAD = 0xFF3D9BE8.toInt()

        // All as fractions of the icon's size.
        const val RING = 0.36f
        const val TAIL_R = 0.012f
        const val HEAD_R = 0.06f

        const val SEGMENTS = 110
        // The head sits at the top; the stream runs back from it for most of the circle.
        val HEAD_ANGLE = (-PI / 2 + 0.35).toFloat()
        val ARC_LENGTH = (2 * PI * 0.78).toFloat()

        const val SPIN_MS = 650f
        const val DROP_AT_MS = 380f
        const val DROP_LIFE_MS = 420f
    }
}
