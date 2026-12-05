package uz.xakerovchisi

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Dasturga kirish animatsiyasi: ekran mayda nurli zarrachalardan iborat bo'lib, ular
 * kapyushon kiygan odam siluetini hosil qilguncha yig'iladi, bir lahza shu holatda turib,
 * "I will find you" matnini ko'rsatadi, so'ng yana zarrachalarga aylanib tarqalib ketadi.
 *
 * Bu — umumiy (generik) siluet, hech qaysi haqiqiy odam yoki tanilgan belgi/brendga
 * taqlid qilinmaydi — oddiy geometrik shakllardan (doira + trapetsiya) hosil qilinadi.
 */
class ParticleFigureView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    /** 10 soniyalik animatsiya tugaganda chaqiriladi. */
    var onFinished: (() -> Unit)? = null

    private class Particle(
        val startX: Float,
        val startY: Float,
        val targetX: Float,
        val targetY: Float,
        val scatterX: Float,
        val scatterY: Float,
        val delay: Float,
        val dur: Float
    )

    private val particles = ArrayList<Particle>()

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#5AD1FF")
        strokeWidth = 12f
        strokeCap = Paint.Cap.ROUND
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D8F3FF")
        strokeWidth = 5f
        strokeCap = Paint.Cap.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        textSize = 60f
        isFakeBoldText = true
    }

    private var startTime = 0L
    private var ready = false

    private val phase1End = 6500L
    private val phase2End = 8300L
    private val phase3End = 10000L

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
        val targets = silhouettePoints(w, h)
        val rnd = Random(System.nanoTime())
        val maxDim = max(w, h).toFloat()
        for (t in targets) {
            val angle = rnd.nextFloat() * (2f * Math.PI.toFloat())
            val radius = maxDim * (0.8f + rnd.nextFloat() * 0.7f)
            val sx = w / 2f + cos(angle) * radius
            val sy = h / 2f + sin(angle) * radius
            val angle2 = rnd.nextFloat() * (2f * Math.PI.toFloat())
            val radius2 = maxDim * (0.9f + rnd.nextFloat() * 0.8f)
            particles.add(
                Particle(
                    startX = sx,
                    startY = sy,
                    targetX = t.first,
                    targetY = t.second,
                    scatterX = w / 2f + cos(angle2) * radius2,
                    scatterY = h / 2f + sin(angle2) * radius2,
                    delay = rnd.nextFloat() * 0.25f,
                    dur = 0.55f + rnd.nextFloat() * 0.35f
                )
            )
        }
    }

    private fun silhouettePoints(w: Int, h: Int): List<Pair<Float, Float>> {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = Color.WHITE
        p.style = Paint.Style.FILL

        val cx = w / 2f
        val headCy = h * 0.34f
        val headR = w * 0.16f

        val hood = Path()
        hood.addCircle(cx, headCy, headR * 1.3f, Path.Direction.CW)
        c.drawPath(hood, p)

        val bodyTop = headCy + headR * 0.85f
        val bodyBottom = h * 0.92f
        val topW = w * 0.30f
        val bottomW = w * 0.62f
        val body = Path()
        body.moveTo(cx - topW / 2f, bodyTop)
        body.lineTo(cx + topW / 2f, bodyTop)
        body.lineTo(cx + bottomW / 2f, bodyBottom)
        body.lineTo(cx - bottomW / 2f, bodyBottom)
        body.close()
        c.drawPath(body, p)

        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)
        val pts = ArrayList<Pair<Float, Float>>()
        val step = max(1, (sqrt((w * h).toDouble()) / 46).toInt())
        for (yy in 0 until h step step) {
            for (xx in 0 until w step step) {
                val a = (pixels[yy * w + xx] ushr 24) and 0xFF
                if (a > 40) pts.add(Pair(xx.toFloat(), yy.toFloat()))
            }
        }
        bmp.recycle()
        return pts
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.BLACK)
        if (!ready) return

        val elapsed = System.currentTimeMillis() - startTime
        val phase: Int
        val progress: Float
        when {
            elapsed < phase1End -> {
                phase = 1
                progress = elapsed / phase1End.toFloat()
            }
            elapsed < phase2End -> {
                phase = 2
                progress = 1f
            }
            elapsed < phase3End -> {
                phase = 3
                progress = (elapsed - phase2End) / (phase3End - phase2End).toFloat()
            }
            else -> {
                phase = 4
                progress = 1f
            }
        }

        val n = particles.size
        val pts = FloatArray(n * 2)
        var i = 0
        for (pt in particles) {
            val x: Float
            val y: Float
            when (phase) {
                1 -> {
                    val local = ((progress - pt.delay) / pt.dur).coerceIn(0f, 1f)
                    val e = easeOutCubic(local)
                    x = lerp(pt.startX, pt.targetX, e)
                    y = lerp(pt.startY, pt.targetY, e)
                }
                2 -> {
                    x = pt.targetX
                    y = pt.targetY
                }
                3 -> {
                    val e = easeInCubic(progress)
                    x = lerp(pt.targetX, pt.scatterX, e)
                    y = lerp(pt.targetY, pt.scatterY, e)
                }
                else -> {
                    x = pt.scatterX
                    y = pt.scatterY
                }
            }
            pts[i] = x
            pts[i + 1] = y
            i += 2
        }

        val fade = if (phase == 3) (1f - progress) else 1f
        glowPaint.alpha = (90 * fade).toInt().coerceIn(0, 255)
        dotPaint.alpha = (235 * fade).toInt().coerceIn(0, 255)
        canvas.drawPoints(pts, glowPaint)
        canvas.drawPoints(pts, dotPaint)

        if (phase >= 2) {
            val textAlpha = when (phase) {
                2 -> ((elapsed - phase1End) / 500f).coerceIn(0f, 1f)
                3 -> (1f - progress).coerceIn(0f, 1f)
                else -> 0f
            }
            if (textAlpha > 0f) {
                textPaint.alpha = (255 * textAlpha).toInt().coerceIn(0, 255)
                canvas.drawText("I will find you 😏", width / 2f, height * 0.74f, textPaint)
            }
        }

        if (elapsed >= phase3End) {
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
    private fun easeInCubic(t: Float): Float = t * t * t
}
