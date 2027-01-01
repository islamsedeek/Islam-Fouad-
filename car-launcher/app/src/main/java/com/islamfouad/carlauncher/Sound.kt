package com.islamfouad.carlauncher

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.media.audiofx.Visualizer
import android.view.View
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.sin

private const val STEP_MS = 50
private const val FFT = 1024

/** Columns of the equalizer, from deep tones to thin ones. */
const val BANDS = 48
private val SILENCE = FloatArray(BANDS)
private fun tone(band: Int) = 100f * 70f.pow(band / (BANDS - 1f)) // 100 Hz to 7 kHz, in equal steps to the ear

/** The height of each column, 0 to 1, from the strength of each frequency. Thin tones are weaker in any voice, so they get a lift. */
fun columns(strength: FloatArray, hzPerBin: Float) = FloatArray(BANDS) { b ->
    val edge = 70f.pow(.5f / (BANDS - 1)) // half the way to the next column
    val low = tone(b) / edge / hzPerBin
    val high = tone(b) * edge / hzPerBin
    var top = 0f
    for (at in listOf(low, (low + high) / 2, high)) {
        val i = at.toInt()
        if (i + 1 < strength.size) top = maxOf(top, strength[i] + (strength[i + 1] - strength[i]) * (at - i))
    }
    for (i in low.toInt() + 1..minOf(high.toInt(), strength.size - 1)) top = maxOf(top, strength[i])
    val db = 20 * log10(top + 1e-6f) + 3 * log2(tone(b) / 250f)
    ((db + 58f) / 46f).coerceIn(0f, 1f)
}

/** The strength of each frequency in [FFT] samples. */
fun spectrum(samples: FloatArray): FloatArray {
    val n = samples.size
    val re = FloatArray(n); val im = FloatArray(n)
    var j = 0
    for (i in 0 until n) { // the usual in-place transform: reorder, then combine pairs, fours, eights...
        re[j] = samples[i] * (.5f - .5f * cos(2 * PI.toFloat() * i / n))
        var bit = n shr 1
        while (bit in 1..j) { j = j xor bit; bit = bit shr 1 }
        j = j or bit
    }
    var len = 2
    while (len <= n) {
        for (k in 0 until len / 2) {
            val c = cos(-2 * PI.toFloat() * k / len); val w = sin(-2 * PI.toFloat() * k / len)
            for (i in k until n step len) {
                val o = i + len / 2
                val x = re[o] * c - im[o] * w; val y = re[o] * w + im[o] * c
                re[o] = re[i] - x; im[o] = im[i] - y
                re[i] += x; im[i] += y
            }
        }
        len *= 2
    }
    return FloatArray(n / 2) { hypot(re[it], im[it]) * 4 / n }
}

/** Measures what the app's own player decodes. That runs ahead of the speaker, so results are kept by their time. */
@OptIn(UnstableApi::class)
class LevelTap : TeeAudioProcessor.AudioBufferSink {
    private val kept = arrayOfNulls<FloatArray>(1200)
    @Volatile private var count = 0
    private val part = FloatArray(FFT)
    private var rate = 0
    private var channels = 1
    private var window = 0
    private var seen = 0
    private var side = 0
    private var mix = 0f

    override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
        rate = sampleRateHz
        channels = maxOf(1, channelCount)
        window = if (encoding == C.ENCODING_PCM_16BIT) sampleRateHz * STEP_MS / 1000 else 0
        count = 0; seen = 0; side = 0; mix = 0f
    }

    override fun handleBuffer(buffer: ByteBuffer) {
        if (window == 0) return
        val samples = buffer.order(ByteOrder.nativeOrder()).asShortBuffer()
        while (samples.hasRemaining()) {
            mix += samples.get() / 32768f / channels
            if (++side < channels) continue
            if (seen < FFT) part[seen] = mix
            side = 0; mix = 0f
            if (++seen < window) continue
            if (seen < FFT) part.fill(0f, seen)
            kept[count % kept.size] = columns(spectrum(part), rate / FFT.toFloat())
            count++
            seen = 0
        }
    }

    /** The columns [ms] after the start of playing. */
    fun at(ms: Long): FloatArray {
        val i = (ms / STEP_MS).toInt()
        val made = count
        if (made == 0) return SILENCE
        // After a break in the stream the two clocks differ. Then show what was decoded a moment ago.
        val at = if (i in maxOf(0, made - kept.size) until made) i else maxOf(0, made - 9)
        return kept[at % kept.size] ?: SILENCE
    }
}

/** Measures the unit's output. Android files this under recording, though no sound is kept or sent. */
class OutputLevel {
    private var meter: Visualizer? = null
    private val loud = Visualizer.MeasurementPeakRms()
    private var bytes = ByteArray(0)
    var broken = false
        private set

    fun read(): FloatArray = try {
        val m = meter ?: Visualizer(0).also {
            meter = it
            it.captureSize = FFT.coerceIn(Visualizer.getCaptureSizeRange()[0], Visualizer.getCaptureSizeRange()[1])
            it.measurementMode = Visualizer.MEASUREMENT_MODE_PEAK_RMS
            it.enabled = true
            bytes = ByteArray(it.captureSize)
        }
        if (m.getMeasurementPeakRms(loud) != Visualizer.SUCCESS || loud.mRms < -6000 || m.getFft(bytes) != Visualizer.SUCCESS) SILENCE
        else columns(FloatArray(bytes.size / 2) { if (it == 0) 0f else hypot(bytes[2 * it].toFloat(), bytes[2 * it + 1].toFloat()) / 128f },
            m.samplingRate / 1000f / bytes.size)
    } catch (e: RuntimeException) { // not every unit has it
        broken = true
        SILENCE
    }

    fun release() {
        meter?.release()
        meter = null
    }
}

/** Some units answer "silence" whatever they play. After a second and a half of that, [instead] moves the columns. */
class NeverStill {
    private var still = 0

    fun pass(columns: FloatArray, instead: () -> FloatArray): FloatArray {
        still = if (columns.any { it > .02f }) 0 else still + 1
        return if (still > 37) instead() else columns
    }
}

/** A calm made-up movement at [s] seconds, for stations whose sound may not be measured. */
fun calmColumns(s: Float) = FloatArray(BANDS) { i ->
    val word = .55f + .45f * sin(3.1f * s) * sin(1.7f * s + 1) // louder and softer, as in speech
    ((.42f + .22f * sin(2.2f * s + i * .55f) + .16f * sin(5.3f * s + i * 1.3f) - .004f * i) * word).coerceIn(.03f, 1f)
}

/** Columns that rise and sink softly, each in its place. [read] gives their heights now, or null while nothing plays. */
class Equalizer(c: Context, private val k: Float, private val color: Int, private val read: () -> FloatArray?, private val heard: (Float) -> Unit) : View(c) {
    private val shown = FloatArray(BANDS)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val beat = object : Runnable {
        override fun run() {
            val now = read()
            if (now != null) move(now)
            postDelayed(this, if (now != null) 40 else 300)
        }
    }

    /** One small move towards [heights]: up quickly enough to follow speech, down slowly. */
    fun move(heights: FloatArray) {
        for (i in shown.indices) shown[i] += (heights[i] - shown[i]) * (if (heights[i] > shown[i]) .3f else .1f)
        heard((shown.average() * 1.7).toFloat().coerceAtMost(1f))
        invalidate()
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
        paint.shader = LinearGradient(0f, h * .32f, 0f, h * 1.15f, color, color and 0xffffff or (0xb0 shl 24), Shader.TileMode.CLAMP)
    }

    override fun onDraw(c: Canvas) {
        val step = width / BANDS.toFloat()
        val half = step * .34f
        shown.forEachIndexed { i, v ->
            val x = (i + .5f) * step
            c.drawRoundRect(x - half, height - maxOf(2 * half, v * height * .68f), x + half, height.toFloat(), 5 * k, 5 * k, paint)
        }
    }
}

/** The red light. It is lit while a station plays, and glows with the sound. */
class Lamp(c: Context, private val lit: Boolean) : View(c) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    var level = 0f
        set(v) { field = v; invalidate() }

    override fun onDraw(c: Canvas) {
        val x = width / 2f; val y = height / 2f; val r = minOf(x, y)
        if (lit) for (ring in 3 downTo 1) {
            paint.color = 0xffff4a1a.toInt()
            paint.alpha = (30 + 55 * level).toInt()
            c.drawCircle(x, y, r * (.5f + (.07f + .09f * level) * ring), paint)
        }
        paint.color = if (lit) 0xffff2a1f.toInt() else 0xff4a1712.toInt()
        c.drawCircle(x, y, r * .5f, paint)
        paint.color = 0xffffffff.toInt()
        paint.alpha = if (lit) 150 else 30
        c.drawCircle(x - r * .15f, y - r * .17f, r * .1f, paint)
    }
}
