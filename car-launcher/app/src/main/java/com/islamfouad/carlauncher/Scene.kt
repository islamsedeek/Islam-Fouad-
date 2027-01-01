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
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import java.util.Random
import kotlin.math.sin

// The room around the old radio: a plaster wall, a wooden shelf and two oil lamps.

/** Where things are, in pixels. The shelf is right under the radio. */
class Scene(w: Int, h: Int, k: Float, tall: Boolean) {
    val radio: RectF
    val lamps: List<RectF>

    init {
        val top = 92 * k // under the tabs
        val bottom = h - 56 * k
        if (tall) { // no room beside the radio, so the lamps hang above it
            radio = RectF(20 * k, maxOf(top + 170 * k, bottom - 930 * k), w - 20 * k, bottom)
            val size = minOf(radio.top - 12 * k - top, 330 * k)
            lamps = listOf(.22f, .78f).map { lamp(w * it, radio.top - 12 * k - size, size) }
        } else {
            val side = 124 * k
            radio = RectF(side, top, w - side, bottom)
            val size = minOf(bottom - top - 30 * k, 400 * k)
            lamps = listOf(side / 2, w - side / 2).map { lamp(it, top + (bottom - top - size) * .35f, size) }
        }
    }

    private fun lamp(x: Float, y: Float, size: Float) = RectF(x - size * .155f, y, x + size * .155f, y + size)
}

private fun flameAt(lamp: RectF) = lamp.top + lamp.height() * .635f

/** How bright a flame behind glass is at [s] seconds, about 0.45 to 1: a slow breath, a quick tremble and now and then a dip. */
fun flame(s: Float): Float {
    val breath = .07f * sin(1.3f * s) + .06f * sin(2.9f * s + 1)
    val tremble = .05f * sin(8.3f * s + 2) + .035f * sin(13.1f * s + .5f)
    val draught = maxOf(0f, sin(.53f * s) * sin(.91f * s + 2) - .55f) * .5f // moving air
    return (.8f + breath + tremble - draught).coerceIn(.45f, 1f)
}

/** The wall with the shelf, and the lamps' shadows when they are out. */
class Wall(c: Context, private val k: Float, private val scene: Scene) : View(c) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var plaster: Shader? = null

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        if (w < 3 || h < 3) return
        val b = Bitmap.createBitmap(w / 3, h / 3, Bitmap.Config.RGB_565) // enough for rough plaster
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        c.drawColor(0xff5d4c38.toInt())
        val r = Random(3)
        repeat(b.width * b.height / 45) { // short strokes of a trowel
            val x = r.nextFloat() * b.width; val y = r.nextFloat() * b.height
            p.color = if (it % 2 == 0) 0x16ffe2b0 else 0x1c160c04
            p.strokeWidth = .8f + r.nextFloat() * 1.6f
            c.drawLine(x, y, x + r.nextFloat() * 5 - 2.5f, y + 3 + r.nextFloat() * 9, p)
        }
        plaster = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply { setScale(w / b.width.toFloat(), h / b.height.toFloat()) })
        }
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        paint.color = Color.BLACK
        paint.shader = plaster
        c.drawRect(0f, 0f, w, h, paint)
        paint.shader = LinearGradient(0f, 0f, 0f, h, intArrayOf(0x70000000, 0x10000000, 0x50000000), null, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, paint)
        paint.shader = null

        // Soft shadows of the radio and of the shelf.
        val r = scene.radio
        for (i in 5 downTo 1) {
            paint.color = 0x16000000
            c.drawRoundRect(r.left - 5 * k * i, r.top + 4 * k - 2 * k * i, r.right + 5 * k * i, r.bottom, 50 * k, 50 * k, paint)
            c.drawRect(0f, r.bottom + 40 * k, w, r.bottom + 40 * k + 5 * k * i, paint)
        }

        // The shelf: its top, its front edge and the grain of the wood.
        val top = r.bottom - 8 * k; val edge = r.bottom + 8 * k; val end = r.bottom + 42 * k
        paint.color = Color.BLACK
        paint.shader = LinearGradient(0f, top, 0f, edge, 0xff6b4322.toInt(), 0xffa87443.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, top, w, edge, paint)
        paint.shader = LinearGradient(0f, edge, 0f, end, intArrayOf(0xffc08a54.toInt(), 0xff8a5830.toInt(), 0xff56331a.toInt()), null, Shader.TileMode.CLAMP)
        c.drawRect(0f, edge, w, end, paint)
        paint.shader = null
        val rand = Random(11)
        paint.strokeWidth = 1.5f * k
        repeat(90) {
            val x = rand.nextFloat() * w; val y = edge + 3 * k + rand.nextFloat() * (end - edge - 6 * k)
            paint.color = if (it % 3 == 0) 0x30ffd9a0 else 0x40301605
            c.drawLine(x, y, x + (40 + rand.nextFloat() * 190) * k, y + (rand.nextFloat() - .5f) * 3 * k, paint)
        }
        paint.color = 0x60ffe0b0
        c.drawRect(0f, edge, w, edge + 2 * k, paint)
        // The radio's feet.
        paint.color = 0xff1a120d.toInt()
        for (x in listOf(r.left + 70 * k, r.right - 130 * k)) c.drawRoundRect(x, r.bottom - 6 * k, x + 60 * k, r.bottom + 5 * k, 4 * k, 4 * k, paint)
    }
}

/** An oil lamp hung on the wall: tin reflector, glass chimney, brass burner and a dark glass base. Its light is in [LampLight]. */
class OilLamp(c: Context) : View(c) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glass = Path()

    private fun across(w: Float, vararg colors: Int) = LinearGradient(0f, 0f, w, 0f, colors, null, Shader.TileMode.CLAMP)

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val x = w / 2f; val u = h / 100f
        glass.reset() // a tall neck that widens around the flame
        glass.moveTo(x - 5.2f * u, 1 * u)
        glass.cubicTo(x - 5.2f * u, 30 * u, x - 6 * u, 36 * u, x - 9.5f * u, 45 * u)
        glass.cubicTo(x - 14 * u, 54 * u, x - 12.5f * u, 62 * u, x - 7.5f * u, 69 * u)
        glass.lineTo(x + 7.5f * u, 69 * u)
        glass.cubicTo(x + 12.5f * u, 62 * u, x + 14 * u, 54 * u, x + 9.5f * u, 45 * u)
        glass.cubicTo(x + 6 * u, 36 * u, x + 5.2f * u, 30 * u, x + 5.2f * u, 1 * u)
        glass.close()
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val x = w / 2; val u = height / 100f
        fun box(l: Float, t: Float, r: Float, b: Float, round: Float) = c.drawRoundRect(x + l * u, t * u, x + r * u, b * u, round * u, round * u, paint)
        // The reflector and its hook.
        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = 0xff2a1c10.toInt()
        c.drawCircle(x, 47 * u, 1.2f * u, paint)
        paint.color = Color.BLACK
        paint.shader = RadialGradient(x - 3 * u, 59 * u, 16 * u, intArrayOf(0xff8a6a3c.toInt(), 0xff5f3f1e.toInt(), 0xff33200f.toInt()), null, Shader.TileMode.CLAMP)
        c.drawCircle(x, 62 * u, 14.4f * u, paint)
        // The burner with the wheel that raises the wick.
        paint.shader = across(w, 0xff2a1606.toInt(), 0xff94652c.toInt(), 0xffb98a48.toInt(), 0xff623c16.toInt(), 0xff201004.toInt())
        box(-8.5f, 68.5f, 8.5f, 73f, 1f)
        box(-5.5f, 72.5f, 5.5f, 80f, .6f)
        box(5f, 75.5f, 11f, 76.6f, .4f)
        box(10.5f, 73.8f, 12.2f, 78.3f, .6f)
        // The base: dark red glass with a tin band, full of oil.
        paint.shader = across(w, 0xff1c0702.toInt(), 0xff6e2409.toInt(), 0xffa8481a.toInt(), 0xff5a1b06.toInt(), 0xff160501.toInt())
        box(-14f, 79f, 14f, 88f, 4.2f)
        box(-15f, 91f, 15f, 99.5f, 3.6f)
        paint.shader = across(w, 0xff2b2722.toInt(), 0xff8e857a.toInt(), 0xffcfc6b9.toInt(), 0xff6a6258.toInt(), 0xff24201c.toInt())
        box(-13.6f, 86.5f, 13.6f, 92.5f, .5f)
        paint.shader = null
        paint.color = 0x50ffe2c0
        box(-9f, 80.6f, -3f, 82f, .7f)
        box(-10f, 93f, -3f, 94.2f, .6f)
        // The glass.
        paint.color = 0x38ffc27a
        c.drawPath(glass, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = .55f * u
        paint.color = 0x90ffe7c4.toInt()
        c.drawPath(glass, paint)
        paint.color = 0x70ffffff
        c.drawLine(x - 3.4f * u, 5 * u, x - 3.4f * u, 31 * u, paint)
    }
}

/** What moves: the two flames, and their light on everything behind this view. */
class LampLight(c: Context, private val k: Float, private val lamps: List<RectF>) : View(c) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val add = PorterDuffXfermode(PorterDuff.Mode.ADD) // light adds up, and the plaster stays visible in it
    private val place = Matrix()
    private val shape = Path()
    private fun round(vararg stops: Pair<Float, Int>) =
        RadialGradient(0f, 0f, 1f, stops.map { it.second }.toIntArray(), stops.map { it.first }.toFloatArray(), Shader.TileMode.CLAMP)
    private val pool = round(0f to 0xb0ff7420.toInt(), .2f to 0x90f0661a.toInt(), .5f to 0x50d85212, .78f to 0x1ac0440c, 1f to 0x00c0440c)
    private val halo = round(0f to 0xa0ff7428.toInt(), .45f to 0x58ff5a14, 1f to 0x00ff4a08)
    private val body = LinearGradient(0f, 0f, 0f, 1f, intArrayOf(0xa0ff9a30.toInt(), 0xffffdf90.toInt(), 0xfffffbee.toInt(), 0xffffe9a8.toInt(), 0xd0f08a30.toInt()),
        floatArrayOf(0f, .3f, .65f, .88f, 1f), Shader.TileMode.CLAMP)
    private val beat = object : Runnable {
        override fun run() {
            invalidate()
            postDelayed(this, 55)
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

    private fun light(c: Canvas, s: Shader, x: Float, y: Float, rx: Float, ry: Float, strength: Float) {
        place.setScale(rx, ry)
        place.postTranslate(x, y)
        s.setLocalMatrix(place)
        paint.shader = s
        paint.alpha = (255 * strength).toInt()
        c.drawRect(x - rx, y - ry, x + rx, y + ry, paint)
    }

    override fun onDraw(c: Canvas) {
        val s = SystemClock.uptimeMillis() % 1_000_000 / 1000f
        lamps.forEachIndexed { i, l ->
            val t = s + i * 37.3f // the two never move together
            val f = flame(t)
            val u = l.height() / 100
            val x = l.centerX(); val y = flameAt(l)
            val sway = (sin(2.7f * t) + .6f * sin(6.1f * t + 1)) * 1.1f * u
            paint.xfermode = add
            // On the wall a small move of the flame becomes a large one.
            light(c, pool, x + sway * 5, y - 6 * u, u * (62 + 58 * f), u * (64 + 54 * f), f)
            light(c, halo, x + sway * .5f, y, u * (13 + 5 * f), u * (17 + 6 * f), f)
            paint.xfermode = null
            // The flame of a flat wick: broad at the foot, with a tip that moves.
            val high = u * (9 + 9 * f); val foot = y + 5.3f * u; val half = u * (4.3f + .7f * f)
            shape.reset()
            shape.moveTo(x - half, foot)
            shape.cubicTo(x - half * 1.25f, foot - high * .45f, x - half * .35f + sway * .5f, foot - high * .6f, x + sway, foot - high)
            shape.cubicTo(x + half * .35f + sway * .5f, foot - high * .6f, x + half * 1.25f, foot - high * .45f, x + half, foot)
            shape.quadTo(x, foot + u * 1.2f, x - half, foot)
            place.setScale(1f, high + u)
            place.postTranslate(0f, foot - high)
            body.setLocalMatrix(place)
            paint.shader = body
            paint.alpha = 255
            c.drawPath(shape, paint)
        }
    }
}
