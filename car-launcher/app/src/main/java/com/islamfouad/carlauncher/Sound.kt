package com.islamfouad.carlauncher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.media.audiofx.Visualizer
import android.view.View
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.log10
import kotlin.math.sqrt

private const val STEP_MS = 50

/** From silence, 0, to loud speech, 1. */
fun loudness(db: Float) = ((db + 45f) / 38f).coerceIn(0f, 1f)

/** Measures what the app's own player decodes. That runs ahead of the speaker, so levels are kept by their time. */
@OptIn(UnstableApi::class)
class LevelTap : TeeAudioProcessor.AudioBufferSink {
    private val levels = FloatArray(1200)
    @Volatile private var count = 0
    private var window = 0
    private var sum = 0.0
    private var seen = 0

    override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
        window = if (encoding == C.ENCODING_PCM_16BIT) sampleRateHz * channelCount * STEP_MS / 1000 else 0
        count = 0; seen = 0; sum = 0.0
    }

    override fun handleBuffer(buffer: ByteBuffer) {
        if (window == 0) return
        val samples = buffer.order(ByteOrder.nativeOrder()).asShortBuffer()
        while (samples.hasRemaining()) {
            val s = samples.get() / 32768.0
            sum += s * s
            if (++seen < window) continue
            levels[count % levels.size] = loudness((20 * log10(sqrt(sum / window) + 1e-6)).toFloat())
            count++
            seen = 0; sum = 0.0
        }
    }

    /** The level [ms] after the start of playing. */
    fun at(ms: Long): Float {
        val i = (ms / STEP_MS).toInt()
        return if (i in maxOf(0, count - levels.size) until count) levels[i % levels.size] else 0f
    }
}

/** Measures how loud the unit's output is. Android files this under recording, though no sound is kept or sent. */
class OutputLevel {
    private var meter: Visualizer? = null
    private val now = Visualizer.MeasurementPeakRms()
    var broken = false
        private set

    fun read(): Float = try {
        val m = meter ?: Visualizer(0).also {
            meter = it
            it.measurementMode = Visualizer.MEASUREMENT_MODE_PEAK_RMS
            it.enabled = true
        }
        if (m.getMeasurementPeakRms(now) == Visualizer.SUCCESS) loudness(now.mRms / 100f) else 0f
    } catch (e: RuntimeException) { // not every unit has it
        broken = true
        0f
    }

    fun release() {
        meter?.release()
        meter = null
    }
}

/** A wave of the last few seconds of sound. [read] gives the level now, or null while nothing plays. */
class Wave(c: Context, private val k: Float, private val color: Int, private val read: () -> Float?, private val heard: (Float) -> Unit) : View(c) {
    private val levels = FloatArray(60)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val beat = object : Runnable {
        override fun run() {
            val level = read() ?: return
            push(level)
            postDelayed(this, 80)
        }
    }

    fun push(level: Float) {
        levels.copyInto(levels, 0, 1)
        levels[levels.size - 1] = level
        heard(level)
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

    override fun onDraw(c: Canvas) {
        val step = width / levels.size.toFloat()
        val mid = height / 2f
        levels.forEachIndexed { i, v ->
            val h = maxOf(2 * k, v * mid * .92f)
            paint.color = color
            paint.alpha = if (v == 0f) 90 else 130 + 125 * i / levels.size
            c.drawRoundRect(i * step + step * .22f, mid - h, (i + 1) * step - step * .22f, mid + h, 3 * k, 3 * k, paint)
        }
    }
}

/** The red light. It is lit while a station plays and glows with the sound. */
class Lamp(c: Context, private val lit: Boolean) : View(c) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    var level = 0f
        set(v) { field = v; invalidate() }

    override fun onDraw(c: Canvas) {
        val x = width / 2f; val y = height / 2f; val r = minOf(x, y)
        if (lit) for (ring in 3 downTo 1) {
            paint.color = 0xffff2a1f.toInt()
            paint.alpha = (22 + 60 * level).toInt()
            c.drawCircle(x, y, r * (.5f + (.06f + .11f * level) * ring), paint)
        }
        paint.color = if (lit) 0xffff2a1f.toInt() else 0xff4a1712.toInt()
        c.drawCircle(x, y, r * .5f, paint)
        paint.color = 0xffffffff.toInt()
        paint.alpha = if (lit) 150 else 30
        c.drawCircle(x - r * .15f, y - r * .17f, r * .1f, paint)
    }
}

/** The scale of an old radio, with the needle on station [at] of [count]. */
class Scale(c: Context, private val k: Float, private val count: Int, private val at: Int) : View(c) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(c: Canvas) {
        val cell = width / count.toFloat()
        for (i in 0 until count * 10) {
            val big = i % 10 == 5
            paint.color = if (big) 0xfff6c52f.toInt() else 0x66f6c52f
            paint.strokeWidth = (if (big) 3 else 2) * k
            val x = i * cell / 10
            c.drawLine(x, height * (if (big) .58f else .76f), x, height * .96f, paint)
        }
        val x = (at + .5f) * cell
        paint.color = 0xffff2a1f.toInt()
        paint.strokeWidth = 5 * k
        c.drawLine(x, height * .5f, x, height.toFloat(), paint)
    }
}
