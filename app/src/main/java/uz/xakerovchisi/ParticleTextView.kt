package uz.xakerovchisi

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Dasturga kirish animatsiyasi: ekran mayda nurli zarrachalardan iborat bo'lib, ular
 * "XAKER OVCHISI" / "I will find you..." yozuvini hosil qilguncha yig'iladi, bir lahza
 * shu holatda turib, so'ng xuddi yulduz portlagandek har tomonga sochilib ketadi.
 */
class ParticleTextView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    /** Animatsiya tugaganda chaqiriladi. */
    var onFinished: (() -> Unit)? = null

    private class Particle(
        val startX: Float,
        val startY: Float,
        val targetX: Float,
        val targetY: Float,
        val edx: Float,
        val edy: Float,
        val blastDist: Float,
        val delay: Float,
        val dur: Float,
        val edelay: Float,
        val size: Float
    )

    private val particles = ArrayList<Particle>()

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#5AD1FF")
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E1F7FF")
    }
    private val bgGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val blackPaint = Paint().apply { color = Color.BLACK }

    private var startTime = 0L
    private var ready = false
    private var centerX = 0f
    private var centerY = 0f

    private val phase1End = 4200L
    private val phase2End = 5600L
    private val phase3End = 7600L
    private val phase4End = 8600L

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0 && !ready) {
            buildParticles(w, h)
            ready = true
            startTime = System.currentTimeMillis()
            postInvalidateOnAnimation()
        }
    }

    private fun buildParticles(w: Int, h: Int) {
        val targets = textPoints(w, h)
        if (targets.isEmpty()) return
        var sumX = 0f
        var sumY = 0f
        for ((tx, ty) in targets) { sumX += tx; sumY += ty }
        centerX = sumX / targets.size
        centerY = sumY / targets.size

        val rnd = Random(42)
        val maxDim = max(w, h).toFloat()
        for ((tx, ty) in targets) {
            val angle = rnd.nextFloat() * (2f * Math.PI.toFloat())
            val radius = maxDim * (0.75f + rnd.nextFloat() * 0.75f)
            val sx = w / 2f + cos(angle) * radius
            val sy = h / 2f + sin(angle) * radius

            var dx = tx - centerX
            var dy = ty - centerY
            val len = sqrt(dx * dx + dy * dy).let { if (it < 0.001f) 1f else it }
            dx /= len
            dy /= len
            val jitter = (rnd.nextFloat() - 0.5f) * 0.9f
            val jc = cos(jitter)
            val js = sin(jitter)
            val edx = dx * jc - dy * js
            val edy = dx * js + dy * jc

            particles.add(
                Particle(
                    startX = sx,
                    startY = sy,
                    targetX = tx,
                    targetY = ty,
                    edx = edx,
                    edy = edy,
                    blastDist = maxDim * (0.9f + rnd.nextFloat() * 0.9f),
                    delay = rnd.nextFloat() * 0.35f,
                    dur = 0.6f + rnd.nextFloat() * 0.4f,
                    edelay = rnd.nextFloat() * 0.12f,
                    size = 2.6f + rnd.nextFloat() * 2.6f
                )
            )
        }
    }

    private fun textPoints(w: Int, h: Int): List<Pair<Float, Float>> {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = Color.WHITE
        p.textAlign = Paint.Align.CENTER

        val cx = w / 2f
        val cy1 = h * 0.46f
        val cy2 = h * 0.535f + h * 0.03f

        p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        p.textSize = w * 0.043f
        p.letterSpacing = 0.22f
        c.drawText("XAKER OVCHISI", cx, cy1, p)

        p.typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD_ITALIC)
        p.textSize = w * 0.072f
        p.letterSpacing = 0f
        c.drawText("“I will find you...”", cx, cy2 + h * 0.03f, p)

        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)
        val pts = ArrayList<Pair<Float, Float>>()
        val step = max(2, (sqrt((w * h).toDouble()) / 160).toInt())
        val rnd = Random(7)
        for (yy in 0 until h step step) {
            for (xx in 0 until w step step) {
                val a = (pixels[yy * w + xx] ushr 24) and 0xFF
                if (a > 100) {
                    pts.add(
                        Pair(
                            xx + (rnd.nextFloat() - 0.5f) * 2f,
                            yy + (rnd.nextFloat() - 0.5f) * 2f
                        )
                    )
                }
            }
        }
        bmp.recycle()
        return pts
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.parseColor("#05070A"))
        if (!ready) return

        val elapsed = System.currentTimeMillis() - startTime
        val phase: Int
        val progress: Float
        when {
            elapsed < phase1End -> { phase = 1; progress = elapsed / phase1End.toFloat() }
            elapsed < phase2End -> { phase = 2; progress = 1f }
            elapsed < phase3End -> { phase = 3; progress = (elapsed - phase2End) / (phase3End - phase2End).toFloat() }
            elapsed < phase4End -> { phase = 4; progress = (elapsed - phase3End) / (phase4End - phase3End).toFloat() }
            else -> { phase = 5; progress = 1f }
        }

        if (phase <= 2) {
            val glowAlpha = if (phase == 1) progress * 0.4f else 0.4f
            bgGlowPaint.shader = RadialGradient(
                centerX, centerY, height * 0.42f,
                Color.argb((glowAlpha * 255).toInt().coerceIn(0, 255), 80, 190, 255),
                Color.TRANSPARENT,
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgGlowPaint)
        }

        if (phase <= 4) {
            for (pt in particles) {
                var x: Float
                var y: Float
                var alpha = 1f
                var sizeMul = 1f
                when (phase) {
                    1 -> {
                        val local = (((progress - pt.delay) / pt.dur)).coerceIn(0f, 1f)
                        val e = easeOutCubic(local)
                        x = lerp(pt.startX, pt.targetX, e)
                        y = lerp(pt.startY, pt.targetY, e)
                        alpha = max(0.15f, local)
                    }
                    2 -> {
                        x = pt.targetX
                        y = pt.targetY
                    }
                    3 -> {
                        val local = (((progress - pt.edelay) / (1f - pt.edelay))).coerceIn(0f, 1f)
                        val e = easeInExpo(local)
                        x = pt.targetX + pt.edx * pt.blastDist * e
                        y = pt.targetY + pt.edy * pt.blastDist * e
                        alpha = max(0f, 1f - local * local)
                        sizeMul = 1f + e * 1.8f
                    }
                    else -> continue
                }

                glowPaint.alpha = (255 * 0.35f * alpha).toInt().coerceIn(0, 255)
                canvas.drawCircle(x, y, pt.size * 2.6f * sizeMul, glowPaint)
                dotPaint.alpha = (255 * 0.95f * alpha).toInt().coerceIn(0, 255)
                canvas.drawCircle(x, y, pt.size * 0.85f * sizeMul, dotPaint)
            }
        }

        if (phase == 4) {
            blackPaint.alpha = (255 * progress).toInt().coerceIn(0, 255)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), blackPaint)
        } else if (phase == 5) {
            blackPaint.alpha = 255
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), blackPaint)
            val cb = onFinished
            onFinished = null
            cb?.invoke()
            return
        }

        postInvalidateOnAnimation()
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
    private fun easeOutCubic(t: Float): Float {
        val f = t - 1f
        return f * f * f + 1f
    }
    private fun easeInExpo(t: Float): Float = if (t <= 0f) 0f else 2f.pow(10f * (t - 1f))
}
