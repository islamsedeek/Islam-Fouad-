package com.islamfouad.carlauncher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LightingColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.view.View
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.sin

// What moves on the wall clock. The clock itself is part of the picture of the room, modelled in art/clock.py.

private fun gray(part: Float) = (255 * part).toInt().coerceIn(0, 255).let { 0xff000000.toInt() or (it shl 16) or (it shl 8) or it }

/** The angles of the hour and the minute hand, clockwise from the top. */
fun handAngles(t: Calendar): Pair<Float, Float> {
    val minutes = t.get(Calendar.MINUTE) + t.get(Calendar.SECOND) / 60f
    return (t.get(Calendar.HOUR) * 60 + minutes) / 2 to minutes * 6
}

/** The print on the face, as on the owner's clock, and the hands. The face fills this view. */
class ClockHands(c: Context, private val numbers: Typeface) : View(c) {
    /** How bright the room is, 0 to 1. */
    var bright = 1f
        set(v) { field = v; invalidate() }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val bold = Typeface.create("sans-serif", Typeface.BOLD)
    private val narrow = Typeface.create("sans-serif-condensed", Typeface.NORMAL)
    private val path = Path()
    private val box = android.graphics.Rect()
    private val beat = object : Runnable {
        override fun run() {
            invalidate()
            postDelayed(this, 1000)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        post(beat)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(beat)
        super.onDetachedFromWindow()
    }

    private fun hand(c: Canvas, angle: Float, long: Float, half: Float, tail: Float) {
        val x = width / 2f; val y = height / 2f
        fun side(s: Float, color: Int) {
            path.reset()
            path.moveTo(x, y - long); path.lineTo(x + s * half, y); path.lineTo(x, y + tail); path.close()
            paint.color = color
            c.drawPath(path, paint)
        }
        val r = width / 2f
        c.save()
        c.translate(r * .022f, r * .035f) // its shadow on the face
        c.rotate(angle, x, y)
        side(-1f, 0x48000000); side(1f, 0x48000000)
        c.restore()
        c.save()
        c.rotate(angle, x, y)
        side(-1f, 0xff2b2621.toInt()); side(1f, 0xff0b0908.toInt()) // two slopes, one in the light
        c.restore()
    }

    /** Black and raised: a soft shadow below, a thin light along the upper left edge. */
    private fun marks(c: Canvas, x: Float, y: Float, r: Float) {
        val px = r * .0075f
        val edge = gray(.16f + .34f * bright)
        fun raised(draw: () -> Unit) {
            for ((dx, dy, color) in listOf(Triple(2.6f, 3.4f, 0x22000000), Triple(1.5f, 2.1f, 0x3c000000), Triple(-.75f, -.75f, edge), Triple(0f, 0f, 0xff0b0907.toInt()))) {
                c.save()
                c.translate(dx * px, dy * px)
                paint.color = color
                draw()
                c.restore()
            }
        }
        for (i in 0 until 60) {
            c.save()
            c.rotate(i * 6f, x, y)
            paint.color = 0xff15110d.toInt()
            if (i % 5 > 0) c.drawRect(x - r * .0045f, y - r * .905f, x + r * .0045f, y - r * .855f, paint)
            else c.drawRect(x - r * .012f, y - r * .910f, x + r * .012f, y - r * .886f, paint)
            c.restore()
        }
        raised {
            for (i in 0 until 12) if (i % 3 > 0) {
                c.save()
                c.rotate(i * 30f, x, y)
                c.drawRect(x - r * .027f, y - r * .84f, x + r * .027f, y - r * .655f, paint)
                c.restore()
            }
            paint.typeface = numbers
            paint.letterSpacing = -.02f
            paint.textSize = r * .30f
            for ((s, dx, dy) in listOf(Triple("12", 0f, -.735f), Triple("3", .745f, 0f), Triple("6", 0f, .735f), Triple("9", -.745f, 0f))) {
                paint.getTextBounds(s, 0, s.length, box)
                c.drawText(s, x + r * dx, y + r * dy + box.height() / 2f, paint)
            }
        }
    }

    private fun print(c: Canvas, x: Float, y: Float, r: Float) {
        val red = 0xffb3201f.toInt()
        fun line(s: String, at: Float, size: Float, face: Typeface, spread: Float) {
            paint.typeface = face
            paint.textSize = r * size
            paint.letterSpacing = spread
            c.drawText(s, x, y + r * at, paint)
        }
        // Three red discs, each with a five.
        val disc = r * .058f
        val fives = listOf(0f to -.455f, -.047f to -.373f, .047f to -.373f)
        paint.color = red
        for ((dx, dy) in fives) c.drawCircle(x + r * dx, y + r * dy, disc, paint)
        paint.typeface = bold
        paint.textSize = r * .098f
        paint.letterSpacing = 0f
        paint.color = gray(.45f + .5f * bright)
        for ((dx, dy) in fives) c.drawText("5", x + r * dx, y + r * (dy + .035f), paint)
        paint.color = red
        line("15天", -.235f, .07f, narrow, .12f) // it runs for fifteen days
        line("中国上海", .345f, .078f, narrow, .28f)
        line("SHANGHAI, CHINA", .45f, .088f, narrow, .02f)
    }

    override fun onDraw(c: Canvas) {
        val r = width / 2f; val x = r; val y = height / 2f
        marks(c, x, y, r)
        print(c, x, y, r)
        val (hour, minute) = handAngles(Calendar.getInstance())
        hand(c, hour, r * .60f, r * .062f, r * .12f)
        hand(c, minute, r * .86f, r * .05f, r * .14f)
        paint.color = gray(.75f * bright)
        c.drawCircle(x, y, r * .032f, paint)
        paint.color = gray(.3f * bright)
        c.drawCircle(x, y, r * .012f, paint)
    }
}

/** The lower window: the swinging pendulum, and before it the glass with its white lines and arrows. */
class Pendulum(c: Context, private val k: Float, private val bob: Bitmap) : View(c) {
    var bright = 1f
        set(v) { field = v; metal.colorFilter = LightingColorFilter(gray(v), 0); invalidate() }
    private val metal = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val place = RectF()
    private var glass: Shader? = null
    private val beat = object : Runnable {
        override fun run() {
            invalidate()
            postDelayed(this, 33)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        post(beat)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(beat)
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        glass = LinearGradient(0f, 0f, w * .8f, h.toFloat(), intArrayOf(0x24ffffff, 0x06ffffff, 0x16ffffff, 0x04ffffff), floatArrayOf(0f, .35f, .5f, 1f), Shader.TileMode.CLAMP)
        // One arrow above a diamond, and the same upside down below, on each line but the middle ones.
        path.reset()
        for (side in listOf(-1, 1)) for (i in 1 until LINES.size) {
            val x = w / 2f * (1 + side * LINES[i])
            val a = w / 2f * (LINES[i] - LINES[i - 1]) * (if (i == 1) .25f else .44f)
            for (flip in listOf(1, -1)) {
                fun y(part: Float) = h * (.575f - flip * (.575f - part))
                path.moveTo(x - a, y(.315f)); path.lineTo(x, y(.335f)); path.lineTo(x + a, y(.315f)); path.lineTo(x, y(.325f)); path.close()
                path.moveTo(x, y(.335f)); path.lineTo(x + a, y(.40f)); path.lineTo(x + a, y(.45f)); path.lineTo(x + a * .3f, y(.42f))
                path.lineTo(x, y(.47f)); path.lineTo(x - a * .3f, y(.42f)); path.lineTo(x - a, y(.45f)); path.lineTo(x - a, y(.40f)); path.close()
                path.moveTo(x, y(.475f)); path.lineTo(x + a * .6f, y(.51f)); path.lineTo(x, y(.565f)); path.lineTo(x - a * .6f, y(.51f)); path.close()
            }
        }
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        c.save()
        c.clipRect(0f, 0f, w, h)
        val x = w / 2
        val pivot = h - (1004 - 614) * k
        val angle = 8.5f * sin(SystemClock.uptimeMillis() % 1_200_000 / 1000f * 2 * Math.PI.toFloat() / 1.2f)
        c.save()
        c.rotate(angle, x, pivot)
        paint.shader = null
        paint.color = 0x50000000 // its shadow on the wood behind
        c.drawCircle(x + 9 * k, h - (678 - 614 - 9) * k, 41 * k, paint)
        place.set(x - 48 * k, h - (1010 - 614) * k, x + 48 * k, h - (620 - 614) * k)
        c.drawBitmap(bob, null, place, metal)
        c.restore()
        val white = (190 * (.35f + .65f * bright)).toInt()
        paint.color = gray(.45f + .5f * bright)
        paint.alpha = white
        for (side in listOf(-1, 1)) for (l in LINES) (x * (1 + side * l)).let { c.drawRect(it - .55f * k, 0f, it + .55f * k, h, paint) }
        c.drawPath(path, paint)
        paint.color = 0xff000000.toInt()
        paint.shader = glass
        c.drawRect(0f, 0f, w, h, paint)
        c.restore()
    }

    private companion object {
        /** The lines on each half of the glass, from its middle out. They crowd towards the edge. */
        val LINES = floatArrayOf(.12f, .33f, .45f, .56f, .655f, .74f, .815f, .88f, .935f, .98f)
    }
}
