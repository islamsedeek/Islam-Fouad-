package com.islamfouad.carlauncher

import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.content.pm.PackageManager
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29, 35], qualifiers = "w891dp-h411dp-land-420dpi")
class RadioTest {
    private fun settle() = repeat(8) { Thread.sleep(50); shadowOf(Looper.getMainLooper()).idle() }
    private fun views(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { views(v.getChildAt(it)) } else emptyList()
    private fun MainActivity.find(s: String): View = views(window.decorView)
        .first { (it as? TextView)?.text?.toString() == s || it.contentDescription == s }
    private fun MainActivity.tap(s: String) {
        var v = find(s)
        while (!v.isClickable) v = v.parent as View
        v.performClick(); settle()
    }
    private fun MainActivity.shot(name: String) {
        val v = findViewById<View>(android.R.id.content)
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        File("build/shots").apply { mkdirs() }.resolve("$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun onlyTheRadioAcrossTheScreen() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); settle()
        val texts = views(a.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }
        for (tab in listOf("الرئيسية", "الصلاة", "التطبيقات", "المظهر")) assertEquals(false, tab in texts)
        a.shot("radio_only")
        val w = a.window.decorView.width; val h = a.window.decorView.height
        for (v in views(a.window.decorView)) if (v.isClickable && v.width in 1 until w && v.contentDescription != "ساعة الحائط") { // the clock reaches above the screen
            val at = IntArray(2).also(v::getLocationInWindow)
            assertEquals("${v.contentDescription ?: (v as? TextView)?.text}", true, at[0] >= 0 && at[1] >= 0 && at[0] + v.width <= w && at[1] + v.height <= h)
        }
        a.tap("صوت العرب")
        assertEquals("صوت العرب", Stations.station?.name)
        a.tap("مقبض المحطات")
        assertEquals("راديو التعليمية", Stations.station?.name)
        a.tap("مقبض المحطات")
        assertEquals("دراما FM والبرنامج الثقافي", Stations.station?.name)
        a.shot("radio_only_on")
        for (v in views(a.window.decorView)) if (v is TextView && v.width > 0 && v.lineCount > 0)
            assertEquals("cut: ${v.text}", 0, v.layout.getEllipsisCount(v.lineCount - 1))
        a.onBackPressed() // goes on playing behind other apps
        assertEquals(false, a.isFinishing)
        assertEquals("دراما FM والبرنامج الثقافي", Stations.station?.name)
        a.tap("وقّف")
        assertEquals(null, Stations.station)
    }

    @Test fun theNeedleCanBePulledToAStation() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); settle()
        val w = a.window.decorView
        fun at(name: String) = a.find(name).let { v -> IntArray(2).also(v::getLocationInWindow).let { it[0] + v.width / 2f to it[1] + v.height * .7f } }
        val (x0, y) = at("القرآن الكريم"); val (x1, _) = at("صوت العرب")
        fun touch(action: Int, x: Float) = android.view.MotionEvent.obtain(0, 10, action, x, y, 0).let { w.dispatchTouchEvent(it); it.recycle() }
        touch(0, x0)
        for (i in 1..10) touch(2, x0 + (x1 + 12 - x0) * i / 10)
        assertEquals(null, Stations.station) // not before the finger leaves
        a.shot("needle_pulled")
        touch(1, x1 + 12); settle()
        assertEquals("صوت العرب", Stations.station?.name)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(600))
        val dial = views(w).filterIsInstance<Dial>().single()
        assertEquals(x1, IntArray(2).also(dial::getLocationInWindow)[0] + dial.needle * dial.width, 3f)
        touch(0, x0); touch(1, x0); settle() // a tap still works
        assertEquals(true, RadioService.on || shadowOf(RuntimeEnvironment.getApplication()).nextStartedService != null)
        Stations.stop()
    }

    @Test fun theKnobsTurn() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); settle()
        val audio = a.getSystemService(android.media.AudioManager::class.java)
        fun turn(name: String, degrees: Int, check: () -> Unit = {}) {
            val knob = a.find(name); val c = IntArray(2).also(knob::getLocationInWindow)
            val x = c[0] + knob.width / 2.0; val y = c[1] + knob.height / 2.0; val r = knob.width * .35
            fun touch(action: Int, at: Int) { val w = Math.toRadians(at - 90.0)
                android.view.MotionEvent.obtain(0, 10, action, (x + r * Math.cos(w)).toFloat(), (y + r * Math.sin(w)).toFloat(), 0).let { a.window.decorView.dispatchTouchEvent(it); it.recycle() } }
            touch(0, 0)
            val step = if (degrees > 0) 10 else -10
            for (d in 1..Math.abs(degrees) / 10) touch(2, d * step)
            check()
            touch(1, degrees); settle()
        }
        val stream = android.media.AudioManager.STREAM_MUSIC
        audio.setStreamVolume(stream, audio.getStreamMaxVolume(stream) / 2, 0)
        a.tap("مقبض المحطات"); settle() // drawn again, with the volume of now
        val before = audio.getStreamVolume(stream)
        turn("مقبض الصوت", 90)
        val up = audio.getStreamVolume(stream)
        assertEquals("$before $up", true, up > before)
        turn("مقبض الصوت", -900)
        assertEquals(0, audio.getStreamVolume(stream))
        turn("مقبض الصوت", 900)
        assertEquals(audio.getStreamMaxVolume(stream), audio.getStreamVolume(stream))

        val first = Stations.station
        turn("مقبض المحطات", 400) { assertEquals(first, Stations.station) } // not before the finger leaves
        val dial = views(a.window.decorView).filterIsInstance<Dial>().single()
        assertEquals(true, Stations.station != null && Stations.station != first)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(600))
        assertEquals(true, dial.needle > .5f)
        a.shot("knobs_turned")
        Stations.stop()
    }

    @Test fun newsStationsPlayTheirOwnSound() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); settle()
        a.tap("الجزيرة")
        assertEquals("الجزيرة", RadioService.name)
        assertEquals(null, Stations.station) // no page behind the radio
        val service = Robolectric.buildService(RadioService::class.java).create().startCommand(0, 1); settle()
        assertEquals("الجزيرة", a.find("جاري الاتصال…").let { RadioService.name })
        a.shot("news")
        a.tap("BBC عربي"); service.startCommand(0, 2); settle()
        assertEquals("BBC عربي", RadioService.name)
        assertEquals(true, RadioService.on)
        a.tap("البرنامج العام") // and back to one with a page
        assertEquals("البرنامج العام", Stations.station?.name)
        service.destroy(); settle()
        assertEquals(RadioState.OFF, RadioService.state)
        for (v in views(a.window.decorView)) if (v is TextView && v.width > 0 && v.lineCount > 0)
            assertEquals("cut: ${v.text}", 0, v.layout.getEllipsisCount(v.lineCount - 1))
        Stations.stop()
    }

    @Test fun theCameraGoesToTheClockAndBack() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); settle()
        a.shot("clock_from_radio")
        fun onScreen(name: String) = a.find(name).let { v ->
            val r = android.graphics.Rect(); v.getGlobalVisibleRect(r)
            val m = android.graphics.RectF(0f, 0f, v.width.toFloat(), v.height.toFloat()); var p: View? = v
            while (p != null && p != a.window.decorView) { p.matrix.mapRect(m); m.offset(p.left.toFloat(), p.top.toFloat()); p = p.parent as? View }
            m
        }
        fun wait() { repeat(40) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(50)) } }
        val h = a.window.decorView.height
        onScreen("ساعة الحائط").let { assertEquals("$it", true, it.top < 0 && it.bottom > h * .12f) } // only its foot shows
        a.tap("ساعة الحائط"); wait()
        onScreen("ساعة الحائط").let { assertEquals("$it", true, it.top >= 0 && it.bottom <= h && it.height() > h * .8f) }
        a.shot("clock_near")
        a.tap("ارجع للراديو"); wait()
        assertEquals(true, onScreen("ساعة الحائط").top < 0)
        a.tap("ساعة الحائط"); wait()
        a.onBackPressed(); wait() // the key does the same
        assertEquals(true, onScreen("ساعة الحائط").top < 0)
        a.tap("مقبض المحطات") // and the radio works as before
        assertEquals(true, Stations.station != null)
        Stations.stop()
    }

    @Test fun theWallIsWholeWithTheLampsOut() {
        RuntimeEnvironment.getApplication().getSharedPreferences("launcher", 0).edit().putInt("light", 0).commit()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); settle()
        val room = views(a.window.decorView).filterIsInstance<Room>().single()
        shadowOf(room).clearWasInvalidated()
        a.tap("ساعة الحائط")
        assertEquals(true, shadowOf(room).wasInvalidated()) // nothing else moves it in the dark
        repeat(30) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(50)) }
        a.shot("clock_dark")
        val p = android.graphics.BitmapFactory.decodeFile("build/shots/clock_dark.png")
        for (x in listOf(.05f, .2f, .8f, .95f)) { // plaster has a texture everywhere
            val seen = (0 until 60).map { p.getPixel((p.width * x).toInt() + it, p.height / 4) }.toSet()
            assertEquals("$x", true, seen.size > 3)
        }
    }

    @Test fun handsShowTheTime() {
        val t = java.util.Calendar.getInstance().apply { set(2027, 0, 1, 15, 30, 0) }
        assertEquals(105f to 180f, handAngles(t)) // half past three
    }

    @Test fun asksForNoMoreThanItNeeds() {
        val c = RuntimeEnvironment.getApplication()
        val info = c.packageManager.getPackageInfo(c.packageName, PackageManager.GET_PERMISSIONS or PackageManager.GET_ACTIVITIES)
        assertEquals(false, info.requestedPermissions!!.any { "LOCATION" in it })
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, info.activities!!.first { it.name.endsWith("MainActivity") }.screenOrientation)
    }
}
