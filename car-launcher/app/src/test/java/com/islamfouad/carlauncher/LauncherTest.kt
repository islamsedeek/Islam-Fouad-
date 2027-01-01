package com.islamfouad.carlauncher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-xhdpi")
class LauncherTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val prefs get() = context.getSharedPreferences("launcher", Context.MODE_PRIVATE)
    private lateinit var controller: ActivityController<MainActivity>

    @Before
    fun installApps() {
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Asia/Riyadh"))
        walls(NO_PHOTO)
        install("com.google.android.apps.maps", "خرائط Google")
        install("com.unit.bt", "بلوتوث")
        install("com.unit.radio", "Radio")
        install("com.google.android.youtube", "YouTube")
        install("com.home.telfaz", "التلفاز")
        install("com.waze", "Waze")
        for (i in 1..20) install("com.example.app$i", "تطبيق $i")
    }

    private fun walls(id: String) = Look(prefs).run { TAB_WALLS.indices.forEach { setWall(it, id) } }

    private fun install(pkg: String, name: String) {
        val pm = shadowOf(context.packageManager)
        val c = ComponentName(pkg, "$pkg.Main")
        pm.addOrUpdateActivity(ActivityInfo().apply {
            packageName = pkg
            this.name = c.className
            nonLocalizedLabel = name
            exported = true
            applicationInfo = ApplicationInfo().apply { packageName = pkg; nonLocalizedLabel = name }
        })
        pm.addIntentFilterForActivity(c, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
    }

    private fun start(): MainActivity {
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        settle()
        return controller.get()
    }

    private fun settle() = repeat(10) { Thread.sleep(60); shadowOf(Looper.getMainLooper()).idle() }

    private fun MainActivity.content(): ViewGroup = findViewById(android.R.id.content)
    private fun views(v: View): Sequence<View> = sequence {
        yield(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) yieldAll(views(v.getChildAt(i)))
    }
    private fun MainActivity.label(s: String) = views(content()).filterIsInstance<TextView>().firstOrNull { it.text.toString() == s }
    private fun MainActivity.clickable(s: String): View {
        var v: View = label(s) ?: views(content()).firstOrNull { it.contentDescription == s } ?: error("not on screen: $s")
        while (!v.isClickable) v = v.parent as View
        return v
    }
    private fun MainActivity.tap(s: String) { clickable(s).performClick(); settle() }
    private fun MainActivity.shot(name: String) {
        val v = content()
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        File("build/shots").apply { mkdirs() }.resolve("$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun shortcutOpensTheMatchingApp() {
        val a = start()
        a.shot("home")
        for ((label, pkg) in listOf("التلفاز" to "com.home.telfaz", "الهاتف" to "com.unit.bt", "الراديو" to "com.unit.radio")) {
            a.tap(label)
            assertEquals(pkg, shadowOf(a).nextStartedActivity.component!!.packageName)
        }
    }

    @Test fun choosingAnAppForAButtonIsRemembered() {
        val a = start()
        a.clickable("الخرائط").performLongClick(); settle()
        assertNotNull(a.label("اختار تطبيق لزر الخرائط"))
        a.shot("picker")
        a.tap("Waze")
        a.tap("الخرائط")
        assertEquals("com.waze", shadowOf(a).nextStartedActivity.component!!.packageName)
        controller.pause().stop().destroy()
        val b = start()
        b.tap("الخرائط")
        assertEquals("com.waze", shadowOf(b).nextStartedActivity.component!!.packageName)
    }

    @Test fun emptyButtonAsksForAnApp() {
        val a = start()
        a.tap("إضافة")
        a.tap("Waze")
        assertNotNull(a.label("Waze")) // the free button now shows it
        a.shot("home_free")
    }

    @Test fun removedAppFallsBackInsteadOfCrashing() {
        prefs.edit().putString("slot_maps", "gone.app/gone.app.Main").commit()
        val a = start()
        a.tap("الخرائط")
        assertEquals("com.google.android.apps.maps", shadowOf(a).nextStartedActivity.component!!.packageName)
    }

    @Test fun backReturnsHomeAndStaysThere() {
        val a = start()
        a.tap("التطبيقات")
        assertNull(a.label("الخرائط"))
        a.shot("apps")
        a.onBackPressed(); settle()
        assertNotNull(a.label("الخرائط"))
        a.onBackPressed()
        assertEquals(false, a.isFinishing)
    }

    @Test fun appearanceIsSaved() {
        val a = start()
        a.tap("المظهر")
        a.shot("look")
        a.tap("أزرق وتركواز"); a.tap("مدوّر")
        a.shot("look_turquoise")
        assertEquals(4, prefs.getInt("theme", -1))
        assertEquals(1, prefs.getInt("shape", -1))
        a.tap("الرئيسية"); a.shot("home_turquoise")
    }

    @Test fun otherLooksDraw() {
        for ((t, s, m) in listOf(Triple(0, 0, 1), Triple(2, 0, 0), Triple(3, 2, 0))) {
            prefs.edit().putInt("theme", t).putInt("shape", s).putInt("mode", m).commit()
            start().shot("home_t${t}_s${s}_m$m")
            controller.pause().stop().destroy()
        }
    }

    @Test fun wallpaperDraws() {
        val b = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
        Canvas(b).drawPaint(android.graphics.Paint().apply {
            shader = android.graphics.LinearGradient(0f, 0f, 1280f, 720f, 0xff2266cc.toInt(), 0xffdd6622.toInt(), android.graphics.Shader.TileMode.CLAMP)
        })
        File(context.filesDir, "wallpaper.jpg").outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        walls(OWN_PHOTO)
        start().shot("home_wallpaper")
    }

    private fun chosen() = Look(prefs).run { TAB_WALLS.indices.map(::wall) }

    @Test fun eachTabHasItsOwnPicture() {
        Look(prefs).resetWalls()
        val a = start()
        a.shot("each_home")
        for ((tab, name) in listOf("الصلاة" to "prayer", "الإذاعة" to "radio", "التطبيقات" to "apps", "المظهر" to "look")) {
            a.tap(tab); a.shot("each_$name")
        }
        a.tap("صور التبويبات")
        a.shot("each_walls")
        // The page has two "الصلاة": the tab at the top and the choice below it.
        var v: View = views(a.content()).filterIsInstance<TextView>().last { it.text.toString() == "الصلاة" }
        while (!v.isClickable) v = v.parent as View
        v.performClick(); settle()
        a.tap("مسجد محمد علي")
        a.shot("each_walls_prayer")
        assertEquals(TAB_WALLS.toMutableList().also { it[1] = "cairo_ali" }, chosen())
        a.tap("كل التبويبات"); a.tap("القبة الخضراء")
        assertEquals(List(5) { "madinah_dome" }, chosen())
        a.tap("من غير صورة")
        assertEquals(List(5) { NO_PHOTO }, chosen())
        a.tap("التوزيع الأصلي")
        assertEquals(TAB_WALLS, chosen())
        a.onBackPressed(); settle()
        assertNotNull(a.label("الألوان"))
    }

    @Test fun updateKeepsOwnPhotoOrNoPhoto() {
        fun after(old: String?, photo: Boolean): List<String> {
            Look(prefs).resetWalls()
            prefs.edit().putString("wall", old).commit()
            Look(prefs).moveOldWall(photo)
            return chosen()
        }
        assertEquals(List(5) { OWN_PHOTO }, after(null, true)) // 1.0 had no setting, only the file
        assertEquals(List(5) { OWN_PHOTO }, after(OWN_PHOTO, true))
        assertEquals(List(5) { NO_PHOTO }, after(NO_PHOTO, false))
        assertEquals(TAB_WALLS, after("makkah_night", false))
        assertEquals(TAB_WALLS, after(null, false))
    }

    @Test fun builtInWallpapersDraw() {
        for ((id, mode) in listOf("makkah_night" to 0, "madinah_dome" to 0, "cairo_hassan" to 0, "madinah_court" to 1, "makkah_clock" to 0)) {
            walls(id); prefs.edit().putInt("mode", mode).commit()
            val a = start()
            a.shot("wall_$id")
            if (mode == 0) for ((tab, name) in listOf("الصلاة" to "prayer", "الإذاعة" to "radio", "التطبيقات" to "apps")) {
                a.tap(tab); a.shot("wall_${id}_$name")
            }
            controller.pause().stop().destroy()
        }
    }

    @Config(qualifiers = "w853dp-h440dp-land-hdpi")
    @Test fun fitsAnotherDensityAndTallerSystemBars() = start().shot("home_hdpi")

    @Test fun autoModeFollowsTheClock() {
        val look = Look(prefs).apply { mode = AUTO }
        assertEquals(listOf(false, true, true, false), listOf(5, 6, 17, 18).map(look::isDay))
    }

    @Test fun prayerPageAndRadioPageDraw() {
        val a = start()
        a.tap("الصلاة"); a.shot("prayer")
        a.tap("الإذاعة"); a.shot("radio")
        a.tap("شغّل")
        assertEquals(RadioService::class.java.name, shadowOf(a).nextStartedService.component!!.className)
    }

    /** A tiny server on this machine that sends one reply per path and notes what was asked. */
    private fun serve(asked: MutableList<String>, reply: (String) -> String): java.net.ServerSocket {
        val server = java.net.ServerSocket(0)
        kotlin.concurrent.thread(isDaemon = true) {
            while (!server.isClosed) try {
                server.accept().use { s ->
                    val path = s.getInputStream().bufferedReader().readLine()?.split(' ')?.getOrNull(1) ?: return@use
                    synchronized(asked) { asked += path }
                    s.getOutputStream().write(reply(path).toByteArray())
                }
            } catch (e: java.io.IOException) { }
        }
        return server
    }

    @Test fun radioFollowsRedirectsAndExplainsAFailure() {
        val asked = mutableListOf<String>()
        val server = serve(asked) { path ->
            if (path == "/live") "HTTP/1.1 302 Found\r\nLocation: /node\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
            else "HTTP/1.1 503 Busy\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
        }
        prefs.edit().putString("station", "http://127.0.0.1:${server.localPort}/live").commit()
        val service = Robolectric.buildService(RadioService::class.java).create().startCommand(0, 1)
        try {
            // The player tries a busy server a few times itself, a second or more apart.
            for (i in 1..200) {
                if (RadioService.problem != null) break
                Thread.sleep(30)
                shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100))
            }
            assertEquals(listOf("/live", "/node"), synchronized(asked) { asked.take(2) })
            assertEquals("السيرفر رد بخطأ 503", RadioService.problem)
            assertEquals(RadioState.CONNECTING, RadioService.state) // it keeps trying
            val a = start()
            assertNotNull(a.label("جاري الاتصال: إذاعة القرآن الكريم"))
            a.shot("home_radio")
            a.tap("الإذاعة"); a.shot("radio_problem")
        } finally {
            service.destroy()
            server.close()
        }
        assertEquals(RadioState.OFF, RadioService.state)
    }

    private fun boot(n: Int) = android.provider.Settings.Global.putInt(
        context.contentResolver, android.provider.Settings.Global.BOOT_COUNT, n)
    private fun callbacks() = shadowOf(context.getSystemService(android.net.ConnectivityManager::class.java)).networkCallbacks
    private fun radioStarted() = generateSequence { shadowOf(context).nextStartedService }
        .any { it.component!!.className == RadioService::class.java.name }
    private fun goOnline() {
        callbacks().toList().forEach { it.onAvailable(org.robolectric.shadows.ShadowNetwork.newInstance(1)) }
        settle()
    }

    @Test fun radioStartsOncePerTripWhenOnline() {
        boot(1)
        val a = start()
        a.tap("الإذاعة")
        a.tap("تشغيل تلقائي مع العربية")
        a.shot("radio_auto")
        assertEquals(0, callbacks().size) // not in the middle of this trip
        controller.pause().stop().destroy()

        boot(2)
        start()
        assertEquals(1, callbacks().size)
        assertEquals(false, radioStarted()) // still offline
        goOnline()
        assertEquals(true, radioStarted())
        controller.pause().stop().destroy()

        start() // the unit closed the launcher during the same trip
        assertEquals(0, callbacks().size)
    }

    @Test fun radioStaysOffUnlessAskedFor() {
        boot(5)
        start()
        assertEquals(0, callbacks().size)
    }

    @Test fun newTrip() {
        val min = 60_000L
        assertEquals(true, isNewTrip(1, 2, 0, 0, 0))
        assertEquals(true, isNewTrip(1, 1, 0, 10 * min, 0)) // slept while parked
        assertEquals(true, isNewTrip(1, 1, 0, 0, 10 * min)) // screen off, no deep sleep
        assertEquals(false, isNewTrip(1, 1, 5 * min, 5 * min, 5_000)) // screen turned off for a moment
    }

    private fun at(s: String, zone: String = "Asia/Riyadh"): java.util.Calendar {
        val tz = java.util.TimeZone.getTimeZone(zone)
        return java.util.Calendar.getInstance(tz).apply {
            time = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm").apply { timeZone = tz }.parse(s)!!
        }
    }
    private fun Prayer.on(day: String, zone: String = "Asia/Riyadh") =
        times(at("$day 12:00", zone)).joinToString(" ") { "%02d:%02d".format(it / 60, it % 60) }

    @Test fun prayerTimesByPlace() {
        val pr = Prayer(prefs)
        assertEquals("الأحساء", pr.place.name)
        for (d in listOf("2026-12-27", "2027-02-20", "2026-07-15")) println("PRAYER ahsa $d " + pr.on(d))
        val cairo = CITIES.indexOfFirst { it.name == "القاهرة" }
        pr.choose(cairo)
        println("PRAYER cairo 2026-12-27 " + pr.on("2026-12-27", "Africa/Cairo"))
        // Ramadan 1448 has begun by 20 Feb 2027: Isha is 120 minutes after Maghrib, 90 otherwise.
        pr.choose(0)
        assertEquals(120, pr.times(at("2027-02-20 12:00")).let { it[5] - it[4] })
        assertEquals(90, pr.times(at("2026-12-27 12:00")).let { it[5] - it[4] })
    }

    @Test fun gpsPicksTheMethodAroundIt() {
        val pr = Prayer(prefs)
        pr.useGps()
        assertEquals("الأحساء", pr.place.name) // no signal yet
        pr.moved(24.70, 46.70)
        assertEquals("الرياض", pr.place.name)
        pr.moved(30.05, 31.24)
        assertEquals("القاهرة", pr.place.name)
        assertEquals(com.batoulapps.adhan.CalculationMethod.EGYPTIAN, pr.place.method)
        pr.choose(0)
        assertEquals("الأحساء", pr.place.name)
    }

    @Test fun nextPrayerAndCorrections() {
        val pr = Prayer(prefs)
        assertEquals(2, pr.next(at("2026-12-27 05:30")).index) // sunrise is not a prayer
        val late = pr.next(at("2026-12-27 23:00"))
        assertEquals(0, late.index)
        assertEquals(late.minutes * 60 + 3600, late.left)
        val before = pr.times(at("2026-12-27 12:00"))
        pr.shift(3, -2)
        assertEquals(before[3] - 2, pr.times(at("2026-12-27 12:00"))[3])
    }

    @Test fun wordsTheOwnerDoesNotWantNeverShow() {
        val a = start()
        for (tab in listOf("الرئيسية", "الصلاة", "الإذاعة", "التطبيقات", "المظهر")) {
            a.tap(tab)
            val seen = views(a.content()).map { "${(it as? TextView)?.text} ${it.contentDescription}" }.joinToString(" ")
            for (word in listOf("موسيق", "أغني", "اغني", "أغان")) assertEquals("$tab: $word", false, word in seen)
        }
    }

    @Test fun mushafOpensTheStoreUntilInstalled() {
        val a = start()
        a.tap("المصحف")
        assertEquals("market://details?id=sa.QuranComplex.QuranHafs", shadowOf(a).nextStartedActivity.dataString)
        val icon = android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888)
        val app = App("Quran Madina", android.content.ComponentName("sa.QuranComplex.QuranHafs", "x.Main"), icon)
        assertEquals(app, Shortcuts(prefs).find(SLOTS.first { it.id == "mushaf" }, listOf(app)))
    }

    @Test fun otherStationsPlayBehindTheLauncher() {
        prefs.edit().putBoolean("asked_measure", true).commit() // Android's question is another screen
        val a = start()
        fun page() = views(a.window.decorView).filterIsInstance<android.webkit.WebView>().singleOrNull()
        a.tap("الإذاعة")
        a.tap("الشرق الأوسط")
        assertEquals("https://www.maspero.eg/stream/16", shadowOf(page()).lastLoadedUrl)
        assertEquals(null, shadowOf(a).nextStartedActivity) // the launcher stays in front
        assertEquals(StationService::class.java.name, shadowOf(context).nextStartedService.component!!.className)
        val player = MainActivity::class.java.getDeclaredField("stations").apply { isAccessible = true }.get(a) as Stations
        player.heard("playing"); settle()
        assertNotNull(a.label("ON"))
        assertEquals(true, calmColumns(2f).maxOrNull()!! > .2f) // they move by themselves, allowed to measure or not
        views(a.content()).filterIsInstance<Equalizer>().single().let { e ->
            val voice = FloatArray(BANDS) { i -> (.5 + .3 * Math.sin(i * .3) - .006 * i + .1 * Math.sin(i * 2.3)).toFloat() }
            repeat(30) { e.move(voice) }
        }
        a.shot("radio_stations")
        controller.pause().stop() // the map is open
        assertEquals(RadioState.PLAYING, Stations.state)
        controller.restart().start().resume(); settle()
        a.tap("الرئيسية")
        assertNotNull(a.label("شغّال دلوقتي: الشرق الأوسط"))
        a.shot("home_station")
        a.tap("الإذاعة")

        val before = page()
        a.tap("صوت العرب") // the same player moves on, without loading a page
        assertEquals(before, page())
        assertEquals("https://www.maspero.eg/stream/16", shadowOf(before).lastLoadedUrl)
        assertEquals(true, "x8n6dqq" in shadowOf(before).lastEvaluatedJavascript)
        assertEquals(RadioState.CONNECTING, Stations.state)
        repeat(10) { player.heard("wait") } // and falls back to the page if that fails
        assertEquals("https://www.maspero.eg/stream/9", shadowOf(before).lastLoadedUrl)
        player.heard("playing"); settle()
        a.window.decorView.dispatchKeyEvent(android.view.KeyEvent(0, android.view.KeyEvent.KEYCODE_MEDIA_NEXT)); settle() // the wheel
        assertEquals("راديو التعليمية", Stations.station?.name)
        a.tap("المحطة السابقة")
        assertEquals("صوت العرب", Stations.station?.name)
        a.tap("وقّف")
        assertEquals(RadioState.OFF, Stations.state)
        assertEquals(null, page())

        a.tap("البرنامج العام")
        repeat(15) { player.heard("error") }
        repeat(50) { if (Stations.station != null) player.heard("wait") } // no answer
        settle()
        assertEquals(RadioState.FAILED, Stations.state)
        assertEquals(null, page())
        assertEquals(false, isOfficial(android.net.Uri.parse("https://maspero.eg.example.com/")))
    }

    @Test fun columnsNeverStandStillWhileAStationPlays() {
        val guard = NeverStill()
        val nothing = FloatArray(BANDS); val calm = FloatArray(BANDS) { .4f }; val real = FloatArray(BANDS) { .7f }
        val seen = (1..60).map { guard.pass(nothing) { calm }[0] }
        assertEquals(0f, seen[20]) // a short pause in speech stays a pause
        assertEquals(.4f, seen[50])
        assertEquals(.7f, guard.pass(real) { calm }[0]) // and real sound wins again at once
    }

    @Test fun theFlameTremblesSoftly() {
        val f = (0..2400).map { flame(it / 20f) } // two minutes
        assertEquals(true, f.minOrNull()!! >= .6f && f.maxOrNull()!! - f.minOrNull()!! > .15f)
        assertEquals(true, f.zipWithNext { a, b -> Math.abs(a - b) }.maxOrNull()!! < .12f) // never a flash
    }

    @Test fun columnsFollowTheSound() {
        val tap = LevelTap()
        tap.flush(44100, 2, androidx.media3.common.C.ENCODING_PCM_16BIT)
        val frames = 2205 // one step
        val sound = java.nio.ByteBuffer.allocateDirect(frames * 3 * 4).order(java.nio.ByteOrder.nativeOrder())
        for (step in 0..2) for (i in 0 until frames) {
            val hz = listOf(0, 200, 3000)[step]
            val v = (8000 * Math.sin(2 * Math.PI * hz * i / 44100)).toInt().toShort()
            sound.putShort(v).putShort(v)
        }
        sound.flip()
        tap.handleBuffer(sound)
        fun highest(ms: Long) = tap.at(ms).run { indices.maxByOrNull { this[it] }!! }
        assertEquals(0f, tap.at(10).maxOrNull())
        assertEquals(true, tap.at(60).maxOrNull()!! > .7f)
        assertEquals(true, highest(60) in 7..9) // 200 Hz; one step of measuring is wider than a column here
        assertEquals(true, highest(110) in 37..38) // 3 kHz
        assertEquals(true, tap.at(50_000).maxOrNull()!! >= 0f) // a clock gone astray still finds something
    }

    @Test fun theLampsTurnTheLightUpAndDown() {
        val a = start()
        a.tap("الإذاعة")
        fun light() = prefs.getInt("light", 3)
        fun lamps() = views(a.content()).filterIsInstance<Room>().single().step
        repeat(3) { a.tap("زوّد النور") }
        assertEquals(BRIGHTEST, light()); assertEquals(BRIGHTEST, lamps())
        a.shot("light_5")
        repeat(4) { a.tap("قلّل النور") }
        assertEquals(1, lamps())
        a.shot("light_1")
        repeat(3) { a.tap("قلّل النور") }
        assertEquals(0, light())
        a.shot("light_0")
        a.tap("زوّد النور")
        assertEquals(1, lamps())
    }

    @Test fun digits() = assertEquals("٣:١٥", arabicDigits("3:15"))
}
