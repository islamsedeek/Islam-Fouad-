package com.islamfouad.carlauncher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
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
import kotlin.math.sin

// The room around the old radio: a wall, a wooden shelf and two oil lamps. art/room.py models it in 3D and renders it
// with each lamp alone, so mixing the pictures moves the real light and shadows.

/** Where things are in the picture. The numbers are those of art/room.py, from the bottom middle, [k] pixels each. */
class Scene(private val w: Int, private val h: Int, private val k: Float, val tall: Boolean, val withClock: Boolean = false) {
    private fun box(l: Int, b: Int, r: Int, t: Int) = RectF(w / 2f + l * k, h - t * k, w / 2f + r * k, h - b * k)

    val picture = if (tall) box(-320, 0, 320, 1420) else box(-800, 0, 800, 860)
    /** With the clock there are three pictures from one camera: the whole wall, and sharper ones of the radio and the clock. */
    val wall = box(-900, 0, 900, 1320)
    val front = box(-740, 0, 740, 670)
    val clockPicture = box(-230, 540, 230, 1240)
    val clock = box(-192, 552, 192, 1216)
    val clockFace = box(-136, 868, 136, 1140)
    val clockWindow = box(-139, 614, 139, 788)
    val dial = if (tall) box(-264, 652, 264, 888) else box(-482, 256, 482, 501)
    val speaker = if (tall) box(-264, 256, 264, 366) else box(-310, 162, 310, 242)
    val knobs = (if (tall) listOf(-189 to 167, 189 to 167) else listOf(-406 to 164, 406 to 164)).map { (x, y) -> box(x - 76, y - 76, x + 76, y + 76) }
    /** The caps stand out towards the eye, so in the picture they are a little further out than the knobs' feet. */
    val caps = knobs.map { b ->
        val eye = if (tall) 1120 else 700
        val x = w / 2f + (b.centerX() - w / 2f) * 1.0228f
        val y = h - (eye + ((h - b.centerY()) / k - eye) * 1.0228f) * k
        RectF(x - 76 * k, y - 76 * k, x + 76 * k, y + 76 * k)
    }
    /** The row with the power key, and on a phone the keys of the stations. */
    val keys = if (tall) box(-98, 125, 98, 209) else box(-310, 92, 310, 152)
    val names = box(-264, 380, 264, 640)
    private val lampSize = if (tall) 228 else 385
    private val lampFeet = if (tall) listOf(-190 to 962, 190 to 962) else listOf(-580 to 158, 580 to 158)
    val lamps = lampFeet.map { (x, y) -> box(x - lampSize * 15 / 100, y, x + lampSize * 15 / 100, y + lampSize) }
}

/** How bright a flame behind glass is at [s] seconds, about 0.6 to 1: a slow breath, a faint tremble and now and then a small dip. */
fun flame(s: Float): Float {
    val breath = .065f * sin(1.3f * s) + .055f * sin(2.9f * s + 1)
    val tremble = .056f * sin(8.3f * s + 2) + .028f * sin(13.1f * s + .5f)
    val draught = maxOf(0f, sin(.53f * s) * sin(.91f * s + 2) - .55f) * .28f // moving air
    return (.82f + breath + tremble - draught).coerceIn(.6f, 1f)
}

/** The steps of the lamps' light. At 0 they are out. */
const val BRIGHTEST = 5
/** The room is dim by itself, and each step adds more light than the one before. */
private val STRENGTH = floatArrayOf(0f, .14f, .29f, .48f, .72f, 1f)
/** How much of a part of the radio the dark hides at each step. */
val SHADE = floatArrayOf(.42f, .38f, .32f, .23f, .11f, 0f)

/** A picture, and what each lamp adds to it. */
class Layer(val place: RectF, val base: Bitmap, val lights: List<Bitmap>)

/** The room, as [layers] from back to front. While [lit], the flames burn. */
class Room(c: Context, private val scene: Scene, private val layers: List<Layer>, private val lit: Boolean) : View(c) {
    /** While the camera rests on the radio, the sharp picture hides the whole wall behind it. */
    var resting = true
        set(v) { if (v != field) { field = v; invalidate() } } // with the lamps out nothing else would draw it again
    private val picture = Paint(Paint.FILTER_BITMAP_FLAG)
    private val add = Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD) }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val place = Matrix()
    private val shape = Path()
    private val halo = RadialGradient(0f, 0f, 1f, intArrayOf(0x90ff8a38.toInt(), 0x40ff6a1c, 0x00ff5a10), floatArrayOf(0f, .45f, 1f), Shader.TileMode.CLAMP)
    private val body = LinearGradient(0f, 0f, 0f, 1f, intArrayOf(0xa0ff9a30.toInt(), 0xffffdf90.toInt(), 0xfffffbee.toInt(), 0xffffe9a8.toInt(), 0xd0f08a30.toInt()),
        floatArrayOf(0f, .3f, .65f, .88f, 1f), Shader.TileMode.CLAMP)
    /** From 1 to [BRIGHTEST]. */
    var step = BRIGHTEST
    private val beat = object : Runnable {
        override fun run() {
            invalidate()
            postDelayed(this, 60)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (lit) post(beat)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(beat)
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(0xff3a2c1f.toInt()) // only seen on screens longer than the picture
        val now = SystemClock.uptimeMillis() % 1_000_000 / 1000f * .62f // calmer than a real flame, as the driver asked
        val times = scene.lamps.indices.map { now + it * 37.3f } // the two never move together
        layers.forEachIndexed { n, layer ->
            if (n == 0 && layers.size > 1 && resting) return@forEachIndexed
            c.drawBitmap(layer.base, null, layer.place, picture)
            layer.lights.forEachIndexed { i, light ->
                add.alpha = ((flame(times[i]) - .2f) / .8f * STRENGTH[step] * 255).toInt()
                c.drawBitmap(light, null, layer.place, add)
            }
        }
        if (!lit) return
        scene.lamps.forEachIndexed { i, l -> flameIn(c, l, times[i]) }
    }

    private fun flameIn(c: Canvas, l: RectF, t: Float) {
        val f = flame(t) * (.45f + .55f * step / BRIGHTEST) // a wick turned down gives a small flame
        val u = l.height() / 100
        val x = l.centerX(); val foot = l.bottom - 31.5f * u
        val sway = (sin(2.7f * t) + .6f * sin(6.1f * t + 1)) * 1.2f * u
        val wide = u * (12 + 7 * f)
        place.setScale(wide, wide * 1.25f)
        place.postTranslate(x + sway * .5f, foot - 7 * u)
        halo.setLocalMatrix(place)
        paint.shader = halo
        paint.alpha = (255 * f).toInt()
        c.drawCircle(x + sway * .5f, foot - 7 * u, wide * 1.25f, paint)
        // The flame of a flat wick: broad at the foot, with a tip that moves.
        val high = u * (8 + 10 * f); val half = u * (4 + .8f * f)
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
