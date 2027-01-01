package com.islamfouad.carlauncher

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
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
@Config(sdk = [29, 35], qualifiers = "w411dp-h820dp-port-420dpi")
class PhoneTest {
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

    @Test fun everyPageFitsAnUprightPhone() {
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Asia/Riyadh"))
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); settle()
        for ((tab, name) in listOf("الرئيسية" to "home", "الصلاة" to "prayer", "الإذاعة" to "radio", "التطبيقات" to "apps", "المظهر" to "look")) {
            a.tap(tab)
            a.shot("phone_$name")
            val right = a.window.decorView.width
            for (v in views(a.window.decorView)) if (v is TextView && v.width > 0) {
                val at = IntArray(2).also(v::getLocationInWindow)
                assertEquals("$tab: ${v.text}", true, at[0] >= 0 && at[0] + v.width <= right)
                if (v.lineCount > 0 && tab != "التطبيقات") assertEquals("$tab is cut: ${v.text}", 0, v.layout.getEllipsisCount(v.lineCount - 1))
            }
        }
        a.tap("صور التبويبات"); a.shot("phone_walls")
        a.tap("الإذاعة")
        a.tap("صوت العرب")
        assertEquals("صوت العرب", Stations.station?.name)
        a.tap("المحطة التالية")
        assertEquals("راديو التعليمية", Stations.station?.name)
        a.shot("phone_radio_on")
        a.tap("وقّف")
        assertEquals(null, Stations.station)
    }

    @Test fun isNotAHomeScreen() {
        val c = RuntimeEnvironment.getApplication() as Context
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(c.packageName)
        assertEquals(0, c.packageManager.queryIntentActivities(home, 0).size)
    }
}
