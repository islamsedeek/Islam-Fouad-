package com.islamfouad.carlauncher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.view.View
import java.util.Random
import kotlin.math.cos
import kotlin.math.sin

// An old radio, drawn here so that its needle, light and names are real.

const val INK = 0xff2c180d.toInt()
const val NEEDLE = 0xffd93a10.toInt()
private const val IVORY = 0xfff4ead6.toInt()
private const val COPPER = 0xffb8693c.toInt()

private fun down(h: Float, vararg colors: Int) = LinearGradient(0f, 0f, 0f, h, colors, null, Shader.TileMode.CLAMP)

/** Worn metal with a dark front plate in a chrome frame. */
class RadioBody(c: Context, private val k: Float) : View(c) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private var metal: Shader? = null

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        if (w < 3 || h < 3) return
        // A third of the size is enough for soft spots, and light on memory.
        val b = Bitmap.createBitmap(w / 3, h / 3, Bitmap.Config.RGB_565)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = down(b.height.toFloat(), 0xffa39181.toInt(), 0xff7c675a.toInt(), 0xff58453b.toInt(), 0xff3c2d26.toInt())
        c.drawPaint(p)
        val r = Random(7) // the same wear every time
        repeat(70) { i ->
            val edge = i % 4
            val x = when (edge) { 0 -> r.nextFloat() * 14; 1 -> b.width - r.nextFloat() * 14; else -> r.nextFloat() * b.width }
            val y = when (edge) { 2 -> r.nextFloat() * 9; 3 -> b.height - r.nextFloat() * 9; else -> r.nextFloat() * b.height }
            val size = 6 + r.nextFloat() * 24
            p.shader = RadialGradient(x, y, size, 0x99a84f22.toInt(), 0x00a84f22, Shader.TileMode.CLAMP)
            c.drawCircle(x, y, size, p)
        }
        p.shader = null
        repeat(500) {
            p.color = if (it % 3 == 0) 0x40d98a55 else 0x40261510
            c.drawCircle(r.nextFloat() * b.width, r.nextFloat() * b.height, .4f + r.nextFloat(), p)
        }
        metal = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply { setScale(w / b.width.toFloat(), h / b.height.toFloat()) })
        }
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        fill.shader = metal
        c.drawRoundRect(0f, 0f, w, h, 44 * k, 44 * k, fill)
        line.shader = down(h, 0x90ffffff.toInt(), 0x10ffffff, 0x80000000.toInt())
        line.strokeWidth = 4 * k
        c.drawRoundRect(2 * k, 2 * k, w - 2 * k, h - 2 * k, 42 * k, 42 * k, line)
        val e = 18 * k
        fill.shader = down(h, 0xff3a332d.toInt(), 0xff4b4239.toInt(), 0xff2a241f.toInt())
        c.drawRoundRect(e, e, w - e, h - e, 30 * k, 30 * k, fill)
        line.shader = down(h, 0xfff1ebe2.toInt(), 0xff8d8378.toInt(), 0xffd6cdc1.toInt(), 0xff6c6258.toInt())
        line.strokeWidth = 5 * k
        c.drawRoundRect(e, e, w - e, h - e, 30 * k, 30 * k, line)
    }
}

/** The glass with its scale. It lights up while the radio is on, and the needle stands at station [at] of [count]. */
class Dial(c: Context, private val k: Float, private val count: Int, private val at: Int, private val lit: Boolean, face: Typeface) : View(c) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG)
    private val digits = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = face; textAlign = Paint.Align.CENTER }
    private val round = Path()

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        round.reset()
        round.addRoundRect(0f, 0f, w.toFloat(), h.toFloat(), 26 * k, 26 * k, Path.Direction.CW)
        val colors = if (lit) intArrayOf(0xffffecc2.toInt(), 0xfff2c27a.toInt(), 0xffc07a3c.toInt(), 0xff6d3a1b.toInt())
        else intArrayOf(0xffcdb791.toInt(), 0xffb0915f.toInt(), 0xff82592f.toInt(), 0xff4a2b17.toInt())
        fill.shader = RadialGradient(0f, 0f, 1f, colors, floatArrayOf(0f, .45f, .8f, 1f), Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply { setScale(w * .62f, h * .95f); postTranslate(w / 2f, h * .5f) })
        }
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        c.drawPath(round, fill)
        val cell = w / count
        val top = h - 134 * k // the names are above this line
        line.style = Paint.Style.FILL
        fun rail(from: Float, tall: Float) {
            for (i in 1 until count * 10) {
                val x = i * cell / 10
                val big = i % 10 == 5
                line.color = if (big) INK else 0xa02c180d.toInt()
                val half = (if (big) 1.6f else .8f) * k
                c.drawRect(x - half, from + (if (big) 0f else tall * .4f), x + half, from + tall, line)
            }
        }
        rail(top + 14 * k, 26 * k)
        line.color = 0xc0b3441a.toInt()
        c.drawRect(cell * .3f, top + 43 * k, w - cell * .3f, top + 46 * k, line)
        digits.color = 0xc02c180d.toInt()
        digits.textSize = 20 * k
        for (i in 0 until count * 2) // old medium-wave numbers, only for the look
            c.drawText("${530 + i * 80}", (i + .5f) * cell / 2, top + 71 * k, digits)
        rail(top + 80 * k, 16 * k)

        // The needle: an orange grip, a long thin pointer and a metal slide at the bottom.
        val x = (at + .5f) * cell
        line.color = 0x45000000
        c.drawRect(x + 2 * k, top + 8 * k, x + 7 * k, h - 24 * k, line)
        line.color = NEEDLE
        c.drawRect(x - 2.5f * k, top + 8 * k, x + 2.5f * k, h - 24 * k, line)
        line.color = Color.BLACK
        line.shader = LinearGradient(x - 9 * k, 0f, x + 9 * k, 0f, 0xfff4733a.toInt(), 0xffb92c08.toInt(), Shader.TileMode.CLAMP)
        c.drawRoundRect(x - 9 * k, top + 4 * k, x + 9 * k, top + 42 * k, 6 * k, 6 * k, line)
        line.shader = LinearGradient(0f, h - 30 * k, 0f, h - 10 * k, 0xffd9b79a.toInt(), 0xff6b4026.toInt(), Shader.TileMode.CLAMP)
        c.drawRoundRect(x - 46 * k, h - 30 * k, x + 46 * k, h - 10 * k, 6 * k, 6 * k, line)
        c.drawRoundRect(x - 11 * k, h - 44 * k, x + 11 * k, h - 12 * k, 4 * k, 4 * k, line)
        line.shader = null

        // Light on the glass, then its chrome frame.
        c.save()
        c.clipPath(round)
        line.color = 0x14ffffff
        c.drawOval(-w * .1f, -h * .9f, w * 1.1f, h * .42f, line)
        c.restore()
        line.style = Paint.Style.STROKE
        line.strokeWidth = 7 * k
        line.color = Color.BLACK // a see-through colour would dim the frame too
        line.shader = down(h, 0xff8d8378.toInt(), 0xfff6f1e9.toInt(), 0xff7a7066.toInt(), 0xffe2dacf.toInt())
        c.drawPath(round, line)
        line.shader = null
    }
}

/** A ridged copper knob with an ivory cap. [turn] is the side its arrow shows: -1 left, 1 right. */
class Knob(c: Context, private val k: Float, private val turn: Int) : View(c) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arrow = Path()

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val x = width / 2f; val y = height / 2f; val r = minOf(x, y) - 4 * k
        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = 0x60000000
        c.drawCircle(x + 3 * k, y + 5 * k, r, paint)
        paint.color = Color.BLACK // a see-through colour would dim the metal too
        paint.shader = LinearGradient(x - r, y - r, x + r, y + r, 0xffe09a68.toInt(), 0xff5c2f18.toInt(), Shader.TileMode.CLAMP)
        c.drawCircle(x, y, r, paint)
        paint.shader = null
        paint.color = 0x80301408.toInt()
        paint.strokeWidth = 2.5f * k
        for (i in 0 until 48) {
            val a = i * Math.PI.toFloat() / 24
            c.drawLine(x + cos(a) * r * .84f, y + sin(a) * r * .84f, x + cos(a) * r * .98f, y + sin(a) * r * .98f, paint)
        }
        val active = isPressed || isFocused
        paint.color = Color.BLACK
        paint.shader = RadialGradient(x - r * .25f, y - r * .3f, r * 1.15f,
            intArrayOf(if (active) 0xffffe08a.toInt() else Color.WHITE, if (active) 0xfff6c52f.toInt() else IVORY, if (active) 0xffb9851a.toInt() else 0xffa59a88.toInt()),
            floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(x, y, r * .78f, paint)
        paint.shader = null
        paint.color = INK
        val s = r * .3f * turn
        arrow.reset()
        arrow.moveTo(x - s * .7f, y - r * .34f); arrow.lineTo(x + s, y); arrow.lineTo(x - s * .7f, y + r * .34f); arrow.close()
        c.drawPath(arrow, paint)
    }
}

/** Copper slats in front of the equalizer's light. */
class Grille(c: Context, private val k: Float) : View(c) {
    private val paint = Paint()

    override fun onDraw(c: Canvas) {
        var y = 15 * k
        while (y < height - 6 * k) {
            paint.color = COPPER
            c.drawRect(0f, y, width.toFloat(), y + 3 * k, paint)
            paint.color = 0x70000000
            c.drawRect(0f, y + 3 * k, width.toFloat(), y + 5 * k, paint)
            y += 17 * k
        }
    }
}

/** An ivory key, as in the row under old radios; [down] when it is pushed in. */
fun key(k: Float, down: Boolean) = StateListDrawable().apply {
    fun face(top: Int, bottom: Int) = LayerDrawable(arrayOf(
        GradientDrawable().apply { setColor(0xff1a120d.toInt()); cornerRadius = 12 * k },
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, bottom)).apply { cornerRadius = 11 * k },
    )).apply { setLayerInset(1, 0, if (down) (5 * k).toInt() else 0, 0, if (down) 0 else (6 * k).toInt()) }
    val active = face(0xffffe08a.toInt(), 0xfff6c52f.toInt())
    addState(intArrayOf(android.R.attr.state_pressed), active)
    addState(intArrayOf(android.R.attr.state_focused), active)
    addState(intArrayOf(), if (down) face(0xffd9a55c.toInt(), 0xfff0cd8e.toInt()) else face(0xfffaf2e2.toInt(), 0xffcbb592.toInt()))
}
