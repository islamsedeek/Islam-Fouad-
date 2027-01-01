package com.islamfouad.carlauncher

import android.content.Context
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

// The parts of the old radio that change: its dial with the needle, and its keys. The rest is in the picture of the room.

const val INK = 0xff2c180d.toInt()
const val NEEDLE = 0xffd93a10.toInt()

/** The glass with its scale. It lights up while the radio is on, and the needle stands at [at] of the [marks], which are parts of the width. */
class Dial(c: Context, private val k: Float, private val marks: List<Float>, private val at: Int, private val lit: Boolean, face: Typeface) : View(c) {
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
        val side = 18 * k
        val top = h - 134 * k // the names are above this line
        line.style = Paint.Style.FILL
        fun rail(from: Float, tall: Float) {
            line.color = 0xa02c180d.toInt()
            for (i in 0..70) (side + i * (w - 2 * side) / 70).let { c.drawRect(it - .8f * k, from + tall * .4f, it + .8f * k, from + tall, line) }
            line.color = INK
            for (m in marks) c.drawRect(m * w - 1.8f * k, from, m * w + 1.8f * k, from + tall, line)
        }
        rail(top + 14 * k, 26 * k)
        line.color = 0xc0b3441a.toInt()
        c.drawRect(side, top + 43 * k, w - side, top + 46 * k, line)
        digits.color = 0xc02c180d.toInt()
        digits.textSize = 20 * k
        val numbers = if (w < 800 * k) 7 else 14
        for (i in 0 until numbers) // old medium-wave numbers, only for the look
            c.drawText("${530 + i * 1120 / numbers}", (i + .5f) * w / numbers, top + 71 * k, digits)
        rail(top + 80 * k, 16 * k)

        // The needle: an orange grip, a long thin pointer and a metal slide at the bottom.
        val x = marks[at] * w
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
        // The shadow of its frame, which is part of the picture.
        line.style = Paint.Style.STROKE
        for (i in 1..5) {
            line.color = 0x26000000
            line.strokeWidth = i * 4 * k
            c.drawPath(round, line)
        }
        c.restore()
        line.style = Paint.Style.FILL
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
