package io.github.rt993.firetvjellyfin.ui.playback

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.SystemClock
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Background for the player's pill buttons (Skip Intro, Skip Recap, Play Now, the track picker
 * rows), in the style of the liquid splash.
 *
 * Unfocused it's a dark glass pill with a thin blue edge. On focus, blue liquid floods in from the
 * left with a wavy, bulging front, then one shine sweeps across it; losing focus drains it back
 * out. Only animates during those transitions - a settled pill is a still drawing.
 *
 * Stateful, so each view needs its own instance.
 */
class LiquidPillDrawable(context: Context) : Drawable() {

    private val d = context.resources.displayMetrics.density

    /** For previews: a fixed clock instead of [SystemClock]. */
    var manualTimeMs: Long? = null

    private var focused = false
    private var level = 0f // 0 = empty, 1 = full
    private var fromLevel = 0f
    private var transitionStart = -1L
    private var shineStart = -1L

    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x8C0B0D12.toInt() }
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0x803D9BE8.toInt()
    }
    private val focusedEdgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xFF8CC8F7.toInt()
    }
    private val liquidPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x1EFFFFFF }
    private val shinePaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val liquidShader = LinearGradient(0f, 0f, 1f, 0f, intArrayOf(TAIL, HEAD), null, Shader.TileMode.CLAMP)
    private val shineShader = LinearGradient(0f, 0f, 1f, 0f, intArrayOf(0x00FFFFFF, 0x55FFFFFF, 0x00FFFFFF), null, Shader.TileMode.CLAMP)
    private val matrix = Matrix()

    private val rect = RectF()
    private val pill = Path()
    private val wave = Path()
    private val liquid = Path()
    private val gloss = Path()

    init {
        liquidPaint.shader = liquidShader
        shinePaint.shader = shineShader
        edgePaint.strokeWidth = 1f * d
        focusedEdgePaint.strokeWidth = 1.5f * d
    }

    private fun now() = manualTimeMs ?: SystemClock.uptimeMillis()

    override fun isStateful() = true

    override fun onStateChange(state: IntArray): Boolean {
        val nowFocused = state.contains(android.R.attr.state_focused)
        if (nowFocused == focused) return false
        focused = nowFocused
        fromLevel = level
        transitionStart = now()
        shineStart = -1L
        invalidateSelf()
        return true
    }

    /** Jumps straight to the settled look, without animating (for previews and first layout). */
    fun settle() {
        level = if (focused) 1f else 0f
        transitionStart = -1L
        invalidateSelf()
    }

    private fun easeInOut(t: Float) = if (t < 0.5f) 4f * t * t * t else 1f - (-2f * t + 2f).pow(3) / 2f

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val t = now()
        var animating = false

        if (transitionStart >= 0) {
            val duration = if (focused) FILL_MS else DRAIN_MS
            val p = ((t - transitionStart) / duration.toFloat()).coerceIn(0f, 1f)
            val goal = if (focused) 1f else 0f
            level = fromLevel + (goal - fromLevel) * easeInOut(p)
            if (p >= 1f) {
                transitionStart = -1L
                if (focused) shineStart = t
            } else {
                animating = true
            }
        }

        val inset = 0.75f * d
        rect.set(b.left + inset, b.top + inset, b.right - inset, b.bottom - inset)
        val radius = rect.height() / 2f
        pill.reset()
        pill.addRoundRect(rect, radius, radius, Path.Direction.CW)
        canvas.drawPath(pill, basePaint)

        if (level > 0.001f) {
            matrix.setScale(rect.width(), 1f)
            matrix.postTranslate(rect.left, 0f)
            liquidShader.setLocalMatrix(matrix)
            if (level >= 0.999f) {
                canvas.drawPath(pill, liquidPaint)
            } else {
                buildWave(t, rect)
                liquid.reset()
                liquid.op(pill, wave, Path.Op.INTERSECT)
                canvas.drawPath(liquid, liquidPaint)
            }

            // Wet-look highlight along the top of the liquid.
            val glossRight = rect.left + (rect.width() * level) - radius * 0.6f
            if (glossRight > rect.left + radius) {
                gloss.reset()
                val gTop = rect.top + rect.height() * 0.13f
                val gBottom = rect.top + rect.height() * 0.3f
                val gr = (gBottom - gTop) / 2f
                gloss.addRoundRect(RectF(rect.left + radius * 0.7f, gTop, glossRight, gBottom), gr, gr, Path.Direction.CW)
                canvas.drawPath(gloss, glossPaint)
            }
        }

        // One shine pass after the liquid has filled the pill.
        if (shineStart >= 0 && focused) {
            val p = ((t - shineStart) / SHINE_MS.toFloat()).coerceIn(0f, 1f)
            if (p < 1f) {
                val band = rect.height() * 1.6f
                val x = rect.left - band + (rect.width() + band * 2f) * p
                matrix.setScale(band, 1f)
                matrix.postTranslate(x - band / 2f, 0f)
                shineShader.setLocalMatrix(matrix)
                liquid.reset()
                wave.reset()
                wave.addRect(x - band / 2f, rect.top, x + band / 2f, rect.bottom, Path.Direction.CW)
                liquid.op(pill, wave, Path.Op.INTERSECT)
                canvas.drawPath(liquid, shinePaint)
                animating = true
            } else {
                shineStart = -1L
            }
        }

        canvas.drawPath(pill, if (focused) focusedEdgePaint else edgePaint)

        if (animating && manualTimeMs == null) invalidateSelf()
    }

    /** The liquid's region: everything left of a wavy front that bulges forward in the middle. */
    private fun buildWave(t: Long, r: RectF) {
        val h = r.height()
        val front = r.left - h * 0.6f + (r.width() + h * 1.2f) * level
        val phase = t * 0.012f
        wave.reset()
        wave.moveTo(r.left - h, r.top - h)
        val steps = 16
        for (i in 0..steps) {
            val f = i / steps.toFloat()
            val y = r.top - 2f + (h + 4f) * f
            val bulge = sin(f * PI.toFloat()) * h * 0.45f
            val ripple = sin(f * 2f * PI.toFloat() * 1.3f + phase) * h * 0.12f
            wave.lineTo(max(r.left - h, front + bulge + ripple - h * 0.45f), y)
        }
        wave.lineTo(r.left - h, r.bottom + h)
        wave.close()
    }

    override fun setAlpha(alpha: Int) {
        basePaint.alpha = min(alpha, 0x8C)
        liquidPaint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        liquidPaint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    private companion object {
        // The splash and loader blues.
        const val TAIL = 0xFF0F4C8C.toInt()
        const val HEAD = 0xFF2A86D6.toInt()

        const val FILL_MS = 420L
        const val DRAIN_MS = 260L
        const val SHINE_MS = 700L
    }
}
