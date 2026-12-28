package com.vajra.focus.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

class AuroraSkyView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private data class Star(
        val xRatio: Float,
        val yRatio: Float,
        val radiusPx: Float,
        val phase: Float,
        val baseAlpha: Int
    )

    private val density = resources.displayMetrics.density
    private val stars: List<Star> = generateStars()

    private val skyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val northGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val midCyanPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val southGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ribbonPaint1 = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ribbonPaint2 = Paint(Paint.ANTI_ALIAS_FLAG)
    private val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E6FFFA")
    }

    private var northShader: RadialGradient? = null
    private var cyanShader: RadialGradient? = null
    private var southShader: RadialGradient? = null

    private val northMatrix = Matrix()
    private val cyanMatrix = Matrix()
    private val southMatrix = Matrix()
    private val ribbonPath1 = Path()
    private val ribbonPath2 = Path()

    private var animator: ValueAnimator? = null
    private var phase = 0f
    private var animationEnabled = true
    private var lastFrameMs = 0L

    fun setAnimationEnabled(enabled: Boolean) {
        if (animationEnabled == enabled) return
        animationEnabled = enabled
        if (enabled && isAttachedToWindow && visibility == VISIBLE && windowVisibility == VISIBLE) {
            startAmbientLoop()
        } else {
            stopAmbientLoop()
            invalidate()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return

        val heightF = h.toFloat()

        skyPaint.shader = LinearGradient(
            0f,
            0f,
            0f,
            heightF,
            intArrayOf(
                Color.parseColor("#050B14"),
                Color.parseColor("#071A22"),
                Color.parseColor("#040B13")
            ),
            floatArrayOf(0f, 0.56f, 1f),
            Shader.TileMode.CLAMP
        )

        northShader = RadialGradient(
            0f,
            0f,
            1f,
            intArrayOf(
                Color.parseColor("#5C10B981"),
                Color.parseColor("#2A2DD4BF"),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.52f, 1f),
            Shader.TileMode.CLAMP
        )
        northGlowPaint.shader = northShader

        cyanShader = RadialGradient(
            0f,
            0f,
            1f,
            intArrayOf(
                Color.parseColor("#4A22D3EE"),
                Color.parseColor("#1A0EA5E9"),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        midCyanPaint.shader = cyanShader

        southShader = RadialGradient(
            0f,
            0f,
            1f,
            intArrayOf(
                Color.parseColor("#386EE7B7"),
                Color.parseColor("#1410B981"),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.56f, 1f),
            Shader.TileMode.CLAMP
        )
        southGlowPaint.shader = southShader

        ribbonPaint1.shader = LinearGradient(
            0f,
            0f,
            0f,
            heightF * 0.52f,
            intArrayOf(
                Color.TRANSPARENT,
                Color.parseColor("#2910B981"),
                Color.parseColor("#3D6EE7B7"),
                Color.parseColor("#1822D3EE"),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.24f, 0.50f, 0.78f, 1f),
            Shader.TileMode.CLAMP
        )

        ribbonPaint2.shader = LinearGradient(
            0f,
            heightF * 0.30f,
            0f,
            heightF * 0.90f,
            intArrayOf(
                Color.TRANSPARENT,
                Color.parseColor("#1D22D3EE"),
                Color.parseColor("#282DD4BF"),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.44f, 0.70f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val angle = (phase * 2.0 * PI)
        val driftX = sin(angle).toFloat()
        val driftY = cos(angle).toFloat()

        // Deep midnight navy sky
        canvas.drawRect(0f, 0f, w, h, skyPaint)

        // North Pole emerald-mint glow
        northShader?.let { shader ->
            northMatrix.reset()
            northMatrix.setScale(w * 0.78f, h * 0.34f)
            northMatrix.postRotate(-12f + driftX * 5f)
            northMatrix.postTranslate(w * (0.28f + 0.14f * driftX), h * (0.17f + 0.03f * driftY))
            shader.setLocalMatrix(northMatrix)
            canvas.drawRect(0f, 0f, w, h, northGlowPaint)
        }

        // Mid sky cyan polar shimmer
        cyanShader?.let { shader ->
            cyanMatrix.reset()
            cyanMatrix.setScale(w * 0.68f, h * 0.28f)
            cyanMatrix.postRotate(10f - driftY * 4f)
            cyanMatrix.postTranslate(w * (0.76f - 0.14f * driftX), h * (0.31f + 0.04f * driftX))
            shader.setLocalMatrix(cyanMatrix)
            canvas.drawRect(0f, 0f, w, h, midCyanPaint)
        }

        // Flowing aurora ribbons
        updateRibbonPath(
            path = ribbonPath1,
            w = w,
            baseY = h * 0.21f,
            thickness = h * 0.16f,
            waveAmp = h * 0.045f,
            angle = angle
        )
        canvas.drawPath(ribbonPath1, ribbonPaint1)

        updateRibbonPath(
            path = ribbonPath2,
            w = w,
            baseY = h * 0.62f,
            thickness = h * 0.14f,
            waveAmp = h * 0.038f,
            angle = -angle + 1.4
        )
        canvas.drawPath(ribbonPath2, ribbonPaint2)

        // South Pole soft mint horizon glow
        southShader?.let { shader ->
            southMatrix.reset()
            southMatrix.setScale(w * 0.85f, h * 0.26f)
            southMatrix.postRotate(6f * driftY)
            southMatrix.postTranslate(w * (0.52f + 0.10f * driftY), h * (0.89f - 0.02f * driftX))
            shader.setLocalMatrix(southMatrix)
            canvas.drawRect(0f, 0f, w, h, southGlowPaint)
        }

        // Twinkling stars
        for (star in stars) {
            val twinkle = 0.55f + 0.45f * sin(angle * 2.0 + star.phase).toFloat()
            starPaint.alpha = (star.baseAlpha * twinkle).toInt().coerceIn(25, 220)
            canvas.drawCircle(star.xRatio * w, star.yRatio * h, star.radiusPx, starPaint)
        }
    }

    private fun updateRibbonPath(
        path: Path,
        w: Float,
        baseY: Float,
        thickness: Float,
        waveAmp: Float,
        angle: Double
    ) {
        val s1 = sin(angle).toFloat() * waveAmp
        val c1 = cos(angle * 1.3).toFloat() * waveAmp
        val s2 = sin(angle + 1.8).toFloat() * waveAmp

        val topLeft = baseY - thickness * 0.5f + s1 * 0.6f
        val topRight = baseY - thickness * 0.5f - s2 * 0.6f
        val botLeft = baseY + thickness * 0.5f + s1 * 0.8f
        val botRight = baseY + thickness * 0.5f - s2 * 0.8f

        path.reset()
        path.moveTo(-w * 0.05f, topLeft)
        path.cubicTo(
            w * 0.28f,
            baseY - thickness * 0.62f - c1,
            w * 0.68f,
            baseY - thickness * 0.38f + s2,
            w * 1.05f,
            topRight
        )
        path.lineTo(w * 1.05f, botRight)
        path.cubicTo(
            w * 0.68f,
            baseY + thickness * 0.44f + s2,
            w * 0.28f,
            baseY + thickness * 0.65f - c1,
            -w * 0.05f,
            botLeft
        )
        path.close()
    }

    private fun generateStars(): List<Star> {
        val rng = Random(2026L)
        return List(STAR_COUNT) {
            val radiusDp = 0.6f + rng.nextFloat() * 1.1f
            Star(
                xRatio = rng.nextFloat(),
                yRatio = 0.03f + rng.nextFloat() * 0.78f,
                radiusPx = radiusDp * density,
                phase = rng.nextFloat() * (2.0 * PI).toFloat(),
                baseAlpha = 85 + rng.nextInt(115)
            )
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (animationEnabled && visibility == VISIBLE && windowVisibility == VISIBLE) {
            startAmbientLoop()
        }
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE && animationEnabled && isAttachedToWindow && this.visibility == VISIBLE) {
            startAmbientLoop()
        } else {
            stopAmbientLoop()
        }
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (this.visibility == VISIBLE && animationEnabled && isAttachedToWindow && windowVisibility == VISIBLE) {
            startAmbientLoop()
        } else {
            stopAmbientLoop()
        }
    }

    override fun onDetachedFromWindow() {
        stopAmbientLoop()
        super.onDetachedFromWindow()
    }

    private fun startAmbientLoop() {
        if (animator?.isRunning == true) return
        animator = ValueAnimator.ofFloat(phase, phase + 1f).apply {
            duration = CYCLE_DURATION_MS
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { anim ->
                val now = SystemClock.uptimeMillis()
                if (now - lastFrameMs < FRAME_INTERVAL_MS) return@addUpdateListener
                lastFrameMs = now
                phase = (anim.animatedValue as Float) % 1f
                invalidate()
            }
            start()
        }
    }

    private fun stopAmbientLoop() {
        animator?.cancel()
        animator = null
    }

    companion object {
        private const val STAR_COUNT = 46
        private const val CYCLE_DURATION_MS = 24_000L
        private const val FRAME_INTERVAL_MS = 50L
    }
}
