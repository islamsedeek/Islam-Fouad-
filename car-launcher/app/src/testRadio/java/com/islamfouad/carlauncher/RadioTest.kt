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
@Config(sdk = [29, 34], qualifiers = "w891dp-h411dp-land-420dpi")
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
        for (v in views(a.window.decorView)) if (v.isClickable && v.width in 1 until w) {
            val at = IntArray(2).also(v::getLocationInWindow)
            assertEquals("${v.contentDescription ?: (v as? TextView)?.text}", true, at[0] >= 0 && at[1] >= 0 && at[0] + v.width <= w && at[1] + v.height <= h)
        }
        a.tap("صوت العرب")
        assertEquals("صوت العرب", Stations.station?.name)
        a.tap("المحطة التالية")
        assertEquals("راديو التعليمية", Stations.station?.name)
        a.shot("radio_only_on")
        a.onBackPressed() // goes on playing behind other apps
        assertEquals(false, a.isFinishing)
        assertEquals("راديو التعليمية", Stations.station?.name)
        a.tap("وقّف")
        assertEquals(null, Stations.station)
    }

    @Test fun asksForNoMoreThanItNeeds() {
        val c = RuntimeEnvironment.getApplication()
        val info = c.packageManager.getPackageInfo(c.packageName, PackageManager.GET_PERMISSIONS or PackageManager.GET_ACTIVITIES)
        assertEquals(false, info.requestedPermissions!!.any { "LOCATION" in it })
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, info.activities!!.first { it.name.endsWith("MainActivity") }.screenOrientation)
    }
}
