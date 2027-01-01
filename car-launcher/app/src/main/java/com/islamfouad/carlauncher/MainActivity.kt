package com.islamfouad.carlauncher

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.icu.util.ULocale
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.text.format.DateFormat
import android.util.LruCache
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

private const val PICK_WALLPAPER = 1
private const val ASK_LOCATION = 2
private const val ASK_MEASURE = 3
private const val SWEEP = 140f // how far the volume knob turns to each side
private const val HOME = 0
private const val PRAY = 1
private const val RADIO = 2
private const val APPS = 3
private const val LOOK = 4
private const val WALLS = 5
private val TABS = listOf("الرئيسية", "الصلاة", "الإذاعة", "التطبيقات", "المظهر")
private const val ALL_TABS = -1

fun arabicDigits(s: String) = s.map { if (it in '0'..'9') '٠' + (it - '0') else it }.joinToString("")

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("launcher", Context.MODE_PRIVATE) }
    private val look by lazy { Look(prefs) }
    private val shortcuts by lazy { Shortcuts(prefs) }
    private val prayer by lazy { Prayer(prefs) }
    private val locations by lazy { getSystemService(LocationManager::class.java) }
    private val onLocation = object : LocationListener {
        override fun onLocationChanged(l: Location) { if (prayer.moved(l.latitude, l.longitude)) root.post { build() } }
        @Deprecated("Android 10 still calls it")
        override fun onStatusChanged(source: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(source: String) {}
        override fun onProviderDisabled(source: String) {}
    }
    private val autoRadio by lazy { AutoRadio(applicationContext, prefs) }
    private val media by lazy { Media(this) { showMedia() } }
    private val wallpaperFile by lazy { File(filesDir, "wallpaper.jpg") }

    private lateinit var root: FrameLayout
    private lateinit var stations: Stations
    private var tall = false // a phone held upright
    private val radioOnly by lazy { resources.getBoolean(R.bool.radio_only) }
    private val phone by lazy { resources.getBoolean(R.bool.phone) }
    private lateinit var p: Palette
    private var k = 1f // screen pixels per design pixel; the design is 1280 wide
    private var apps: List<App> = emptyList()
    private var page = HOME
    private var picking: Slot? = null
    private var wallpaper: Bitmap? = null
    private var wallTab = ALL_TABS // the tab whose picture is being chosen
    private var wallScroll = 0

    private var clock: TextView? = null
    private var half: TextView? = null
    private var date: TextView? = null
    private var hijri: TextView? = null
    private var countdown: TextView? = null
    private var nextShown = -1
    private val second = object : Runnable {
        override fun run() {
            showLeft()
            showVolume()
            root.postDelayed(this, 1000)
        }
    }
    private var song: TextView? = null
    private var artist: TextView? = null
    private var cover: ImageView? = null
    private var playButton: ImageView? = null

    private val timeReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (look.palette(hour()).bg != p.bg) build() else showTime()
        }
    }
    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = reloadApps()
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        p = look.palette(hour())
        if (radioOnly) {
            page = RADIO
            if (android.os.Build.VERSION.SDK_INT >= 28) window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        look.moveOldWall(wallpaperFile.exists())
        root = FrameLayout(this).apply { layoutDirection = View.LAYOUT_DIRECTION_RTL }
        val behind = FrameLayout(this)
        stations = Stations(this, behind)
        setContentView(FrameLayout(this).apply {
            keepClearOfBars(this)
            addView(behind, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(root, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        })
        root.isClickable = true // touches never reach the page behind
        // The unit's own bars change the free space, so measure it instead of trusting the resolution.
        root.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if (r - l != or - ol || b - t != ob - ot) root.post { build() }
        }
        registerReceiver(packageReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        })
        RadioService.onStep = ::step
        autoRadio.start()
        reloadApps()
    }

    /** From Android 15 on, apps are drawn under the clock and the navigation bar, so make room for them. */
    private fun keepClearOfBars(v: View) {
        if (!phone || radioOnly || android.os.Build.VERSION.SDK_INT < 35) return
        v.setOnApplyWindowInsetsListener { _, all ->
            val bars = all.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            android.view.WindowInsets.CONSUMED
        }
    }

    override fun onWindowFocusChanged(has: Boolean) {
        super.onWindowFocusChanged(has)
        if (has && radioOnly && android.os.Build.VERSION.SDK_INT >= 30) window.insetsController?.run {
            systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(android.view.WindowInsets.Type.systemBars())
        }
    }

    override fun onStart() {
        super.onStart()
        registerReceiver(timeReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        })
        if (look.palette(hour()).bg != p.bg) build()
        showTime()
        media.start()
        RadioService.onChange = { build() }
        Stations.onChange = { build() }
        build() // the radio may have changed while another app was open
        root.post(second)
        followGps()
        autoRadio.check()
    }

    override fun onStop() {
        unregisterReceiver(timeReceiver)
        media.stop()
        RadioService.onChange = null
        Stations.onChange = null
        root.removeCallbacks(second)
        output.release()
        locations.removeUpdates(onLocation)
        super.onStop()
    }

    override fun onDestroy() {
        unregisterReceiver(packageReceiver)
        autoRadio.stop()
        RadioService.onStep = null
        Stations.stop()
        super.onDestroy()
    }

    /** The Home key, pressed while the launcher is already open. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasCategory(Intent.CATEGORY_HOME)) open(HOME)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (page == WALLS) open(LOOK)
        else if (atClock) look(false)
        else if (page != HOME && !radioOnly) open(HOME)
        else if (phone) moveTaskToBack(true) // closing would stop the radio. A home screen has nowhere further back to go.
    }

    private fun reloadApps() {
        val app = applicationContext
        thread {
            val list = loadApps(app, 96)
            runOnUiThread { if (!isDestroyed) { apps = list; build() } }
        }
    }

    private fun open(to: Int, slot: Slot? = null) {
        page = to
        picking = slot
        build()
    }

    private fun hour() = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)

    // ---- Building blocks ----

    private fun px(v: Number) = (v.toFloat() * k).toInt()
    private fun radius() = if (look.shape == 1) 30 * k else 12 * k
    /** Over a photo the cards let some of it through. */
    private fun glass(c: Int) = if (wallpaper == null) c else c and 0xffffff or (0xc4 shl 24)
    private fun card(plain: Boolean = look.shape == PLAIN) =
        Card(glass(p.panel), p.accent, if (look.shape == PLAIN) 0f else radius(), if (plain) p.line else null)

    private fun text(s: String, size: Int, weight: Int = R.font.cairo_regular, color: Int = p.text) =
        TextView(this).apply {
            text = s
            typeface = resources.getFont(weight)
            includeFontPadding = false
            setTextSize(0, size * k)
            setTextColor(states(color, p.on))
            isDuplicateParentStateEnabled = true
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        }

    private fun icon(res: Int, color: Int = p.accentOnPanel()) = ImageView(this).apply {
        setImageResource(res)
        imageTintList = states(color, p.on)
        isDuplicateParentStateEnabled = true
    }

    /** Yellow lines vanish on a white day card, so icons there use the text colour. */
    private fun Palette.accentOnPanel() = if (look.isLight(hour())) text else accent

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun row() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
    private fun size(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)
    private fun wrap() = size(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    private fun LinearLayout.space(v: Int) = addView(View(context), size(px(v), px(v)))
    private fun <T : View> T.tap(action: () -> Unit) = apply {
        isClickable = true
        isFocusable = true
        setOnClickListener { action() }
    }

    private fun say(message: String) {
        root.findViewWithTag<View>("say")?.let(root::removeView)
        val v = text(message, 24, R.font.cairo_bold, p.on).apply {
            tag = "say"
            setPadding(px(30), px(12), px(30), px(12))
            background = Card(p.accent, p.accent, 999f)
        }
        root.addView(v, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
            .apply { bottomMargin = px(30) })
        root.postDelayed({ root.removeView(v) }, 3000)
    }

    private fun go(intent: Intent) = try {
        startActivity(intent)
    } catch (e: Exception) { // missing screens are common on head units
        say("الشاشة دي مش متاحة على الجهاز")
    }

    private fun store(id: String) = try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$id")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        say("Play Store مش موجود على الجهاز")
    }

    private fun launch(app: App) = go(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        .setComponent(app.component)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED))

    // ---- Page ----

    private fun build() {
        if (root.width == 0 || root.height == 0 || pulling) return
        tall = root.height > root.width
        k = if (tall) root.width / 640f else minOf(root.width / 1280f, root.height / (if (radioOnly) 665f else 640f))
        wallpaper = if (page == RADIO) null else picture(look.wall(if (page != WALLS) page else if (wallTab == ALL_TABS) LOOK else wallTab))
        p = look.palette(hour()).let { if (wallpaper == null) it else onPhoto(it) }
        window.statusBarColor = p.bg
        window.navigationBarColor = p.bg
        root.systemUiVisibility = if (look.isLight(hour()))
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR else 0
        // The room fills the whole screen. A swipe from the edge brings Android's bars back for a moment.
        if (radioOnly) root.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        volume = null
        clock = null; half = null; date = null; hijri = null; countdown = null
        song = null; artist = null; cover = null; playButton = null

        root.removeAllViews()
        root.background = ColorDrawable(p.bg)
        (root.parent as? View)?.setBackgroundColor(p.bg)
        wallpaper?.let {
            root.addView(ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageBitmap(it)
                foreground = ColorDrawable(p.bg and 0xffffff or ((if (look.shape == PLAIN) 0xa0 else 0x48) shl 24)) // keeps text readable
            }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
        val scene = if (page == RADIO) Scene(root.width, root.height, k, tall, radioOnly && !tall) else null
        stage = FrameLayout(this).apply { clipChildren = false }
        root.clipChildren = false // the camera shows what lies above the stage
        if (scene != null) root.addView(stage, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        scene?.let(::addRoom)
        val page = column().apply { setPadding(px(24), px(if (radioOnly) 2 else 16), px(24), px(20)) }
        page.addView(tabs(), size(MATCH_PARENT, px(60)))
        page.space(16)
        if (tall && picking != null) {
            page.addView(text(pickNote()!!, 26, R.font.cairo_bold), size(MATCH_PARENT, -2))
            page.space(12)
        }
        page.addView(when (this.page) { PRAY -> prayerPage(); RADIO -> View(this); APPS -> appsPage(); LOOK -> lookPage(); WALLS -> wallsPage(); else -> if (tall) tallHome() else homePage() },
            size(MATCH_PARENT, 0, 1f))
        root.addView(page, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        scene?.let { radio(it) } ?: roomPictures.clear()
        over = page
        if (scene?.withClock == true) hangClock(scene)
        showTime()
        showLeft()
        showMedia()
    }

    private fun at(r: android.graphics.RectF) = FrameLayout.LayoutParams(r.width().toInt(), r.height().toInt(), Gravity.TOP or Gravity.LEFT)
        .apply { leftMargin = r.left.toInt(); topMargin = r.top.toInt() }

    /** Kept while the radio is open, as each change redraws the page. */
    private val roomPictures = mutableMapOf<Int, Bitmap>()

    /** The wall, the shelf and the radio. The left lamp turns the light up, and the right one down until both are out. */
    private fun addRoom(scene: Scene) {
        val step = prefs.getInt("light", 3)
        val lit = step > 0
        fun load(id: Int) = roomPictures.getOrPut(id) { BitmapFactory.decodeResource(resources, id) }
        fun layer(place: android.graphics.RectF, dark: Int, low: Int, left: Int, right: Int) =
            Layer(place, load(if (lit) low else dark), if (lit) listOf(load(left), load(right)) else emptyList())
        val room = Room(this, scene, when {
            scene.withClock -> listOf(
                layer(scene.wall, R.drawable.room_wall_dark, R.drawable.room_wall_low, R.drawable.room_wall_left, R.drawable.room_wall_right),
                layer(scene.front, R.drawable.room_front_dark, R.drawable.room_front_low, R.drawable.room_front_left, R.drawable.room_front_right),
                layer(scene.clockPicture, R.drawable.room_clock_dark, R.drawable.room_clock_low, R.drawable.room_clock_left, R.drawable.room_clock_right))
            scene.tall -> listOf(layer(scene.picture, R.drawable.room_tall_dark, R.drawable.room_tall_low, R.drawable.room_tall_left, R.drawable.room_tall_right))
            else -> listOf(layer(scene.picture, R.drawable.room_car_dark, R.drawable.room_car_low, R.drawable.room_car_left, R.drawable.room_car_right))
        }, lit)
        this.room = room
        room.step = step
        stage.addView(room, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        scene.lamps.zip(listOf(1 to "زوّد النور", -1 to "قلّل النور")).forEach { (place, turn) ->
            stage.addView(View(this).apply {
                contentDescription = turn.second
                tap {
                    val now = prefs.getInt("light", 3)
                    val next = (now + turn.first).coerceIn(0, BRIGHTEST)
                    prefs.edit().putInt("light", next).apply()
                    if (now == 0 || next == 0) build() else {
                        room.step = next
                        shade(next)
                    }
                }
            }, at(place))
        }
    }

    // ---- The wall clock: a tap on it lifts the camera, and another brings it back to the radio ----

    private lateinit var stage: FrameLayout // what the camera sees: the room and the radio's parts
    private var room: Room? = null
    private var over: View? = null // the line above the picture, which stays behind
    private var atClock = false
    private val dimmed = mutableListOf<(Float) -> Unit>() // what the lamps light on the clock

    private fun hangClock(scene: Scene) {
        val hands = ClockHands(this, resources.getFont(R.font.cairo_extrabold))
        val pendulum = Pendulum(this, k, roomPictures.getOrPut(R.drawable.pendulum) { BitmapFactory.decodeResource(resources, R.drawable.pendulum) })
        stage.addView(pendulum, at(scene.clockWindow))
        stage.addView(hands, at(scene.clockFace))
        dimmed.clear()
        dimmed += { hands.bright = it }
        dimmed += { pendulum.bright = it }
        shade(prefs.getInt("light", 3))
        stage.addView(View(this).apply {
            contentDescription = "ساعة الحائط"
            tap { look(true) }
        }, at(scene.clock))
        if (atClock) look(true, false)
    }

    /** Moves the camera to the clock, or back to the radio. */
    private fun look(up: Boolean, slowly: Boolean = true) {
        atClock = up
        root.findViewWithTag<View>("back")?.let(root::removeView)
        if (up) root.addView(View(this).apply {
            tag = "back"
            contentDescription = "ارجع للراديو"
            tap { look(false) }
        }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        val w = root.width.toFloat(); val h = root.height.toFloat()
        val zoom = if (up) h / (740 * k) else 1f
        val x = if (up) w / 2 * (1 - zoom) else 0f
        val y = if (up) h / 2 - zoom * (h - 884 * k) else 0f
        stage.pivotX = 0f; stage.pivotY = 0f
        room?.resting = false
        if (slowly) {
            stage.animate().scaleX(zoom).scaleY(zoom).translationX(x).translationY(y).setDuration(1100)
                .setInterpolator(android.view.animation.AccelerateDecelerateInterpolator())
                .withEndAction { room?.resting = !atClock }.start()
            over?.animate()?.alpha(if (up) 0f else 1f)?.setDuration(400)?.start()
        } else {
            stage.scaleX = zoom; stage.scaleY = zoom; stage.translationX = x; stage.translationY = y
            over?.alpha = if (up) 0f else 1f
        }
    }

    /** The dial, the columns and the keys stand in the same light as the room. A lit dial needs less of it. */
    private val shaded = mutableListOf<Pair<View, Float>>()

    private fun shade(step: Int) {
        shaded.forEach { (v, share) ->
            v.foreground = GradientDrawable().apply {
                setColor(((SHADE[step] * share * 255).toInt() shl 24) or 0x120a05)
                cornerRadius = 12 * k
            }
        }
        dimmed.forEach { it(1 - 1.4f * SHADE[step]) }
    }

    private fun pickNote() = picking?.let { "اختار تطبيق لزر ${it.label ?: "الاختصار"}" }

    private fun tabs() = row().apply {
        if (!radioOnly) TABS.forEachIndexed { i, name ->
            val on = (if (page == WALLS) LOOK else page) == i && picking == null
            addView(text(name, if (tall) 21 else 25, R.font.cairo_bold, if (on) p.on else p.text).apply {
                isDuplicateParentStateEnabled = false
                gravity = Gravity.CENTER
                textAlignment = View.TEXT_ALIGNMENT_GRAVITY
                if (!tall) setPadding(px(34), 0, px(34), 0)
                background = Card(if (on) p.accent else p.panel, p.accent, 999f)
                tap { open(i) }
            }, if (tall) size(0, MATCH_PARENT, 1f) else size(-2, MATCH_PARENT))
            if (!tall || i < TABS.size - 1) space(if (tall) 6 else 10)
        }
        if (tall) return@apply // a phone shows the time by itself
        val note = pickNote()
        if (note != null) addView(text(note, 26, R.font.cairo_bold), size(0, -2, 1f).apply { marginStart = px(14) })
        else addView(View(context), size(0, 1, 1f))
        if (page != HOME && page != PRAY) { // the clock stays visible on every page
            val onWall = page == RADIO // always dim, whatever the theme
            clock = text("", if (radioOnly) 28 else 34, R.font.cairo_extrabold, if (onWall) 0xfff4e6c8.toInt() else p.text)
            half = text("", if (radioOnly) 20 else 24, R.font.cairo_bold, if (onWall) 0xffc9b48e.toInt() else p.muted)
            addView(clock, wrap()); space(8); addView(half, wrap())
        }
    }

    // ---- Home ----

    private fun homeTiles() = SLOTS.map(::slotTile).toMutableList().apply { add(6, stationTile()) }

    private fun tallHome() = ScrollView(this).apply {
        isVerticalScrollBarEnabled = false
        isFillViewport = true
        addView(column().apply {
            addView(clockCard().apply { minimumHeight = px(220) }, size(MATCH_PARENT, 0, 1f))
            space(12)
            addView(musicCard().apply { minimumHeight = px(210) }, size(MATCH_PARENT, 0, 1f))
            space(12)
            addView(prayerStrip(), size(MATCH_PARENT, px(158)))
            homeTiles().chunked(2).forEach { two ->
                space(10)
                addView(row().apply {
                    addView(two[0], size(0, MATCH_PARENT, 1f))
                    space(10)
                    addView(two[1], size(0, MATCH_PARENT, 1f))
                }, size(MATCH_PARENT, px(80)))
            }
        })
    }

    private fun homePage() = column().apply {
        addView(row().apply {
            addView(clockCard(), size(0, MATCH_PARENT, 5f))
            space(16)
            addView(musicCard(), size(0, MATCH_PARENT, 7f))
        }, size(MATCH_PARENT, 0, 1f))
        space(14)
        addView(prayerStrip(), size(MATCH_PARENT, px(74)))
        homeTiles().chunked(5).forEach { line ->
            space(14)
            addView(row().apply {
                line.forEachIndexed { i, tile ->
                    if (i > 0) space(12)
                    addView(tile, size(0, MATCH_PARENT, 1f))
                }
            }, size(MATCH_PARENT, px(92)))
        }
    }

    private fun clockCard() = column().apply {
        background = card()
        gravity = Gravity.CENTER
        clock = text("", 80, R.font.cairo_extrabold)
        half = text("", 32, R.font.cairo_bold, p.muted)
        date = text("", 26, R.font.cairo_bold)
        hijri = text("", 22, color = p.muted)
        addView(LinearLayout(context).apply {
            addView(clock, wrap()); space(12); addView(half, wrap())
        }, wrap())
        addView(date, wrap())
        space(4)
        addView(hijri, wrap())
    }

    private fun musicCard() = row().apply {
        background = card()
        setPadding(px(20), px(16), px(20), px(16))
        cover = ImageView(context).apply {
            background = Card(p.bg, p.bg, 10 * k)
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, o: android.graphics.Outline) = o.setRoundRect(0, 0, v.width, v.height, 10 * k)
            }
            clipToOutline = true
        }
        addView(cover, size(px(150), px(150)))
        space(20)
        addView(column().apply {
            gravity = Gravity.CENTER_VERTICAL
            song = text("", 28, R.font.cairo_extrabold).apply { if (tall) maxLines = 2 }
            artist = text("", 21, color = p.muted).apply { maxLines = 2 }
            addView(song, size(MATCH_PARENT, -2))
            space(4)
            addView(artist, size(MATCH_PARENT, -2))
            space(12)
            addView(row().apply {
                layoutDirection = View.LAYOUT_DIRECTION_LTR // players read left to right everywhere
                gravity = Gravity.CENTER
                fun button(res: Int, d: Int, main: Boolean, key: Int) = icon(res, if (main) p.on else p.text).apply {
                    isDuplicateParentStateEnabled = false
                    setPadding(px(d * .27f), px(d * .27f), px(d * .27f), px(d * .27f))
                    background = Card(if (main) p.accent else p.bg, if (main) p.muted else p.accent, 999f)
                    tap {
                        when {
                            main && radioOn -> power()
                            radioOn -> step(if (key == KeyEvent.KEYCODE_MEDIA_NEXT) 1 else -1)
                            else -> media.press(key)
                        }
                        postDelayed({ showMedia() }, 400)
                    }
                    layoutParams = size(px(d), px(d))
                }
                addView(button(R.drawable.ic_prev, 68, false, KeyEvent.KEYCODE_MEDIA_PREVIOUS).apply { contentDescription = "السابق" })
                space(26)
                playButton = button(R.drawable.ic_play, 82, true, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                addView(playButton)
                space(26)
                addView(button(R.drawable.ic_next, 68, false, KeyEvent.KEYCODE_MEDIA_NEXT).apply { contentDescription = "التالي" })
            }, size(MATCH_PARENT, -2))
        }, size(0, MATCH_PARENT, 1f))
    }

    private fun slotTile(slot: Slot) = row().apply {
        val app = shortcuts.find(slot, apps)
        background = card()
        setPadding(px(18), 0, px(8), 0)
        val picture = if (slot.label == null && app != null) ImageView(context).apply { setImageBitmap(app.icon) }
        else icon(slot.icon, if (app == null) p.muted else p.accentOnPanel())
        addView(picture, size(px(42), px(42)))
        space(12)
        val name = slot.label ?: app?.label ?: "إضافة"
        addView(text(name, 23, R.font.cairo_bold, if (app == null) p.muted else p.text), size(0, -2, 1f))
        contentDescription = name
        tap {
            when {
                app != null -> launch(app)
                slot.store != null -> store(slot.store)
                else -> open(APPS, slot)
            }
        }
        setOnLongClickListener { open(APPS, slot); true }
    }

    private fun stationTile() = row().apply {
        val playing = RadioService.on && RadioService.station == null
        val color = if (playing) p.on else p.text
        background = if (playing) Card(p.accent, p.accent, radius()) else card()
        setPadding(px(18), 0, px(8), 0)
        addView(icon(if (playing) R.drawable.ic_pause else R.drawable.ic_quran, if (playing) p.on else p.accentOnPanel()), size(px(42), px(42)))
        space(12)
        addView(text(if (playing && RadioService.state == RadioState.CONNECTING) "جاري الاتصال…" else "إذاعة القرآن", 23, R.font.cairo_bold, color), size(0, -2, 1f))
        contentDescription = STATION
        tap { if (playing) toggleRadio() else tune(0) }
        setOnLongClickListener { open(RADIO); true }
    }

    /** One line in the car, two on an upright phone. */
    private fun inLines(cells: List<View>, gap: Int) = column().apply {
        cells.chunked(if (tall) 3 else cells.size).forEachIndexed { n, line ->
            if (n > 0) space(gap)
            addView(row().apply {
                line.forEachIndexed { i, cell ->
                    if (i > 0) space(gap)
                    addView(cell, size(0, MATCH_PARENT, 1f))
                }
            }, size(MATCH_PARENT, 0, 1f))
        }
    }

    private fun prayerStrip(): View {
        val next = prayer.next(Calendar.getInstance())
        nextShown = next.index
        return inLines(prayer.times(Calendar.getInstance()).mapIndexed { i, m ->
            val on = i == next.index
            row().apply {
                gravity = Gravity.CENTER
                background = Card(if (on) p.accent else glass(p.panel), p.accent, if (look.shape == PLAIN) 0f else radius())
                addView(text(PRAYERS[i], 21, R.font.cairo_bold, if (on) p.on else p.muted), wrap())
                space(10)
                addView(text(clockText(if (on) next.minutes else m), 25, R.font.cairo_extrabold, if (on) p.on else p.text), wrap())
                tap { open(PRAY) }
            }
        }, 10)
    }

    private fun toggleRadio() {
        RadioService.toggle(this)
    }

    // ---- Prayer times and radio: these two pages keep their own colours in every theme ----

    private fun clockText(minutes: Int): String {
        val h = minutes / 60 % 24
        val shown = if (DateFormat.is24HourFormat(this)) h else (h + 11) % 12 + 1
        return arabicDigits("%d:%02d".format(Locale.US, shown, minutes % 60))
    }

    private fun prayerPage() = column().apply {
        val muted = if (wallpaper == null) 0xff9aa89f.toInt() else 0xffd2dbd4.toInt(); val light = 0xffe8eddf.toInt(); val gold = 0xfff5cb5c.toInt()
        val dark = 0xff242423.toInt(); val panel = if (wallpaper == null) 0xff18211d.toInt() else 0xb810160f.toInt()
        val back = if (wallpaper == null) 0xff0f1513.toInt() else 0x660f1513
        background = Card(back, back, 16 * k)
        setPadding(px(24), px(18), px(24), px(20))
        val now = Calendar.getInstance()
        val next = prayer.next(now)
        nextShown = next.index
        addView(row().apply {
            hijri = text("", 23, R.font.cairo_bold, light)
            addView(hijri, size(0, -2, 1f))
            date = text("", 23, R.font.cairo_bold, light).apply { textAlignment = View.TEXT_ALIGNMENT_VIEW_END }
            addView(date, size(0, -2, 1f))
        }, size(MATCH_PARENT, -2))
        addView(row().apply {
            gravity = Gravity.CENTER
            clock = text("", 104, R.font.cairo_extrabold, light)
            half = text("", 40, R.font.cairo_bold, muted)
            addView(clock, wrap()); space(14); addView(half, wrap())
        }, size(MATCH_PARENT, 0, 1f))
        addView(row().apply {
            gravity = Gravity.CENTER
            background = Card(panel, panel, 999f)
            setPadding(px(34), 0, px(34), 0)
            addView(text("باقي على ${PRAYERS[next.index]}", 26, R.font.cairo_bold, light), wrap())
            space(16)
            countdown = text("", 30, R.font.cairo_extrabold, gold).apply { textDirection = View.TEXT_DIRECTION_LTR }
            addView(countdown, wrap())
        }, size(-2, px(60)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        space(18)
        val second = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
        addView(inLines(prayer.times(now).mapIndexed { i, m ->
                val on = i == next.index
                column().apply {
                    gravity = Gravity.CENTER
                    background = Card(if (on) gold else panel, if (on) gold else panel, 15 * k)
                    if (!on && m <= second) alpha = if (wallpaper == null) .5f else .75f
                    addView(text(PRAYERS[i], 25, R.font.cairo_bold, if (on) dark else if (i == SUNRISE) muted else light), wrap())
                    addView(text(clockText(if (on) next.minutes else m), 38, R.font.cairo_extrabold, if (on) dark else if (i == SUNRISE) muted else light), wrap())
                }
        }, 12), size(MATCH_PARENT, px(if (tall) 276 else 132)))
        space(16)
        addView(row().apply {
            fun button(s: String, action: () -> Unit) = addView(text(s, 21, R.font.cairo_bold, light).apply {
                isDuplicateParentStateEnabled = false
                gravity = Gravity.CENTER
                textAlignment = View.TEXT_ALIGNMENT_GRAVITY
                background = Card(panel, gold, 12 * k)
                setPadding(px(if (tall) 8 else 26), 0, px(if (tall) 8 else 26), 0)
                tap(action)
            }, if (tall) size(0, px(64), 1f) else size(-2, px(56)))
            button("المدينة: ${prayer.place.name}" + if (prayer.gps) " (GPS)" else "") { askCity() }
            space(12)
            button("تعديل المواقيت") { askShifts() }
        }, size(MATCH_PARENT, -2))
    }

    private fun askCity() {
        val names = listOf("تحديد تلقائي بالـ GPS") + CITIES.map { it.name }
        AlertDialog.Builder(this).setTitle("المدينة")
            .setSingleChoiceItems(names.toTypedArray(), if (prayer.gps) 0 else prayer.city + 1) { d, i ->
                d.dismiss()
                if (i > 0) { prayer.choose(i - 1); followGps(); build() }
                else if (hasLocation()) startGps()
                else requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION), ASK_LOCATION)
            }.show()
    }

    private fun hasLocation() =
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    override fun onRequestPermissionsResult(request: Int, permissions: Array<out String>, results: IntArray) {
        if (request == ASK_MEASURE) return build()
        if (request != ASK_LOCATION) return
        if (hasLocation()) startGps() else say("من غير إذن الموقع، اختار المدينة من القايمة")
    }

    private fun startGps() {
        prayer.useGps()
        followGps()
        build()
        say("لحد ما الـ GPS يلقط، المواقيت على ${prayer.place.name}")
    }

    /** Listens only while the launcher is on screen and the automatic option is on. */
    private fun followGps() {
        locations.removeUpdates(onLocation)
        if (!prayer.gps || !hasLocation()) return
        for (source in locations.allProviders.filter { it != LocationManager.PASSIVE_PROVIDER }) try {
            locations.getLastKnownLocation(source)?.let(onLocation::onLocationChanged)
            locations.requestLocationUpdates(source, 60_000L, 1000f, onLocation)
        } catch (e: Exception) { // a source the unit lists but does not have
        }
    }

    private fun askShifts() {
        val list = column().apply {
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(px(24), px(8), px(24), 0)
        }
        PRAYERS.forEachIndexed { i, name ->
            list.addView(row().apply {
                val value = text("", 24, R.font.cairo_bold, Color.WHITE).apply { textAlignment = View.TEXT_ALIGNMENT_CENTER }
                fun show() { value.text = prayer.shift(i).let { if (it == 0) "٠" else arabicDigits("${kotlin.math.abs(it)}") + if (it > 0) " بعد" else " قبل" } }
                fun step(sign: String, by: Int) = text(sign, 32, R.font.cairo_bold, Color.WHITE).apply {
                    isDuplicateParentStateEnabled = false
                    textAlignment = View.TEXT_ALIGNMENT_CENTER
                    gravity = Gravity.CENTER
                    background = Card(0xff303a36.toInt(), p.accent, 12 * k)
                    tap { prayer.shift(i, prayer.shift(i) + by); show() }
                }
                show()
                addView(text(name, 24, R.font.cairo_bold, Color.WHITE), size(0, -2, 1f))
                addView(step("−", -1), size(px(76), px(52)))
                addView(value, size(px(130), -2))
                addView(step("+", 1), size(px(76), px(52)))
            }, size(MATCH_PARENT, px(62)))
        }
        AlertDialog.Builder(this).setTitle("تعديل المواقيت بالدقايق")
            .setView(ScrollView(this).apply { addView(list) })
            .setPositiveButton("تمام", null)
            .setOnDismissListener { build() }.show()
    }

    // ---- The radio: the Quran station first, then the others ----

    private val channels = listOf("القرآن الكريم") + STATIONS.map { it.name }
    private val dialNames = listOf("القرآن الكريم") + STATIONS.map { it.short }
    private val radioOn get() = RadioService.on || Stations.station != null
    private val tuned get() = when {
        Stations.station != null -> 1 + STATIONS.indexOf(Stations.station)
        RadioService.on -> 1 + STATIONS.indexOf(RadioService.station) // the Quran radio is not in that list, so 0
        else -> prefs.getInt("tuned", 0).coerceIn(channels.indices)
    }

    private fun tune(i: Int) {
        prefs.edit().putInt("tuned", i).apply()
        val s = STATIONS.getOrNull(i - 1)
        if (s == null || s.audio != null) RadioService.play(this, s) else stations.play(s)
        askMeasure()
        build()
    }

    private val sound by lazy { getSystemService(android.media.AudioManager::class.java) }
    private var volume: TurningKnob? = null
    private val loudest get() = sound.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
    private fun volumePercent() = sound.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) * 100 / loudest

    private fun setVolume(part: Float) = try {
        sound.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, Math.round(part * loudest), 0)
    } catch (e: SecurityException) { // some phones refuse it while "do not disturb" is on
    }

    /** The phone's own volume keys turn the knob too. */
    private fun showVolume() {
        volume?.run { if (!turning) angle = volumePercent() / 100f * 2 * SWEEP - SWEEP }
    }

    private var needle = -1f
    private var pulling = false // a page drawn again would drop the needle from under the finger

    private fun step(by: Int) = tune((tuned + by).mod(channels.size))

    private fun power() {
        if (!radioOn) return tune(tuned)
        if (RadioService.on) toggleRadio()
        Stations.stop()
        build()
    }

    /** The wheel's keys come here while the launcher is in front. */
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val by = when (e.keyCode) { KeyEvent.KEYCODE_MEDIA_NEXT -> 1; KeyEvent.KEYCODE_MEDIA_PREVIOUS -> -1; else -> 0 }
        if (by == 0 || !radioOn) return super.dispatchKeyEvent(e)
        if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) step(by)
        return true
    }

    private val output = OutputLevel()
    private fun mayMeasure() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private val neverStill = NeverStill()
    private fun calm() = calmColumns(android.os.SystemClock.uptimeMillis() % 1_000_000 / 1000f)

    private fun soundNow(): FloatArray? = when {
        Stations.state == RadioState.PLAYING -> if (mayMeasure() && !output.broken) neverStill.pass(output.read(), ::calm) else calm()
        RadioService.state == RadioState.PLAYING -> neverStill.pass(RadioService.columns(), ::calm)
        else -> null
    }

    /** Android's own question, once. Without a yes the columns still move, but not with the sound. */
    private fun askMeasure() {
        val ask = mutableListOf<String>()
        if (tuned > 0 && !mayMeasure() && !prefs.getBoolean("asked_measure", false)) {
            prefs.edit().putBoolean("asked_measure", true).apply()
            ask += Manifest.permission.RECORD_AUDIO
        }
        // What is playing, in the phone's own list of notifications.
        if (phone && android.os.Build.VERSION.SDK_INT >= 33 && !prefs.getBoolean("asked_notes", false)) {
            prefs.edit().putBoolean("asked_notes", true).apply()
            ask += Manifest.permission.POST_NOTIFICATIONS
        }
        if (ask.isNotEmpty()) requestPermissions(ask.toTypedArray(), ASK_MEASURE)
    }

    /** Lays what changes on the picture of the radio. */
    private fun radio(scene: Scene) {
        val playing = RadioState.PLAYING in listOf(RadioService.state, Stations.state)
        val now = tuned
        val direct = now == 0 || STATIONS[now - 1].audio != null
        val lamp = Lamp(this, playing)
        // Long names get more of the scale. On a phone they are on keys, so the marks are even.
        val widths = if (tall) channels.map { 1f } else text("", 18, R.font.cairo_extrabold).paint.let { pen -> dialNames.map { pen.measureText(it) + 10 * k } }
        val marks = widths.indices.map { i -> (widths.take(i).sum() + widths[i] / 2) / widths.sum() }
        fun full() = FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)
        fun put(v: View, place: android.graphics.RectF, share: Float) { shaded += v to share; stage.addView(v, at(place)) }
        shaded.clear()
        val title = text(if (now == 0) STATION else channels[now], if (tall) 29 else 35, R.font.cairo_extrabold, INK)
        val status = text(when {
            Stations.state == RadioState.CONNECTING -> "جاري التشغيل…"
            RadioService.state == RadioState.CONNECTING && RadioService.problem != null -> "بحاول تاني: ${RadioService.problem}"
            RadioService.state == RadioState.CONNECTING -> "جاري الاتصال…"
            playing -> "شغّالة دلوقتي"
            !direct && Stations.state == RadioState.FAILED -> "الإذاعة ماشتغلتش. اتأكد من النت وجرّب تاني"
            direct && RadioService.state == RadioState.FAILED -> "الإذاعة مش شغّالة: ${RadioService.problem}"
            now == 0 && autoRadio.enabled && !phone -> "هتشتغل لوحدها من المشوار الجاي أول ما النت يوصل"
            else -> "محتاجة إنترنت"
        }, if (tall) 17 else 19, R.font.cairo_bold, INK)

        if (needle < 0) needle = marks[now]
        var tuner: TurningKnob? = null
        val dial = Dial(this, k, marks, needle, radioOn, resources.getFont(R.font.cairo_bold)) {
            needle = it
            tuner?.angle = (it - .5f) * 360 // one turn for the whole scale
        }
        fun pull(place: Float, left: Boolean) {
            val near = marks.indices.minByOrNull { kotlin.math.abs(marks[it] - place) }!!
            pulling = !left
            dial.needle = place
            title.text = if (near == 0) STATION else channels[near]
            status.text = ""
            if (left) if (near == now && radioOn) build() else tune(near)
        }
        put(TuningGlass(this, ::pull).apply {
            addView(dial, full())
            addView(column().apply {
                addView(row().apply {
                    setPadding(px(30), 0, px(20), 0)
                    if (tall) addView(column().apply {
                        addView(title, size(MATCH_PARENT, -2))
                        addView(status, size(MATCH_PARENT, -2))
                    }, size(0, -2, 1f))
                    else {
                        addView(title, wrap())
                        space(22)
                        addView(status, size(0, -2, 1f))
                    }
                    addView(text(if (playing) "ON" else "OFF", 27, R.font.cairo_extrabold, if (playing) 0xffb01c08.toInt() else 0xa02c180d.toInt()), wrap())
                    addView(lamp, size(px(72), px(72)))
                }, size(MATCH_PARENT, 0, 1f))
                if (tall) addView(View(context), size(1, px(138))) // the names are on keys below
                else addView(row().apply {
                    layoutDirection = View.LAYOUT_DIRECTION_LTR // like the scale of a real radio
                    dialNames.forEachIndexed { i, name ->
                        addView(text(name, 18, R.font.cairo_extrabold, INK).apply {
                            contentDescription = channels[i]
                            isDuplicateParentStateEnabled = false
                            setTextColor(states(if (i == now) 0xffa81f06.toInt() else INK, INK))
                            gravity = Gravity.CENTER_HORIZONTAL
                            textAlignment = View.TEXT_ALIGNMENT_GRAVITY
                            setPadding(0, px(3), 0, 0)
                            background = Card(Color.TRANSPARENT, 0x80fff3c4.toInt(), 14 * k)
                            tap { tune(i) }
                        }, size(0, MATCH_PARENT, widths[i]))
                    }
                }, size(MATCH_PARENT, px(168)))
            }, full())
        }, scene.dial, if (radioOn) .45f else 1f)

        put(FrameLayout(this).apply {
            // Ivory like the knobs: softer than white at night, and darker while the radio is off.
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                if (radioOn) intArrayOf(0xffe9dcc2.toInt(), 0xfffdf3de.toInt(), 0xffe3d0ac.toInt()) else intArrayOf(0xff85795f.toInt(), 0xffa5967a.toInt(), 0xff887a60.toInt()))
                .apply { cornerRadius = 11 * k }
            addView(Equalizer(context, k, 0xffa83208.toInt(), ::soundNow) { lamp.level = it }, full().apply { setMargins(px(14), px(8), px(14), px(5)) })
        }, scene.speaker, if (radioOn) .7f else 1f)

        fun LinearLayout.push(s: String, weight: Float, down: Boolean = false, size: Int = 19, action: () -> Unit) =
            addView(text(s, size, R.font.cairo_extrabold, INK).apply {
                isDuplicateParentStateEnabled = false
                setTextColor(INK)
                gravity = Gravity.CENTER
                textAlignment = View.TEXT_ALIGNMENT_GRAVITY
                background = key(k, down)
                setPadding(px(6), 0, px(6), px(4))
                tap(action)
                shaded += this to .9f
            }, size(0, MATCH_PARENT, weight))

        stage.addView(row().apply {
            if (now == 0 && !tall && !phone) {
                push(if (autoRadio.enabled) "تلقائي مع العربية ✓" else "تشغيل تلقائي مع العربية", 1.3f, autoRadio.enabled) {
                    autoRadio.enabled = !autoRadio.enabled
                    build()
                }
                space(8)
            } else if (!tall && now > 0) addView(View(context), size(0, 1, .7f))
            push(if (radioOn) "وقّف" else "شغّل", 1f, radioOn, if (tall) 32 else 27) { power() }
            if (now == 0 && !tall) {
                space(8)
                push("تغيير رابط البث", 1f) { askStation() }
            } else if (!tall) addView(View(context), size(0, 1, .7f))
        }, at(scene.keys))

        if (tall) stage.addView(column().apply {
            channels.indices.chunked(2).forEachIndexed { n, line ->
                if (n > 0) space(7)
                addView(row().apply {
                    line.forEachIndexed { m, i ->
                        if (m > 0) space(10)
                        push(dialNames[i], 1f, i == now, 20) { tune(i) }
                    }
                }, size(MATCH_PARENT, 0, 1f))
            }
        }, at(scene.names))

        // On a phone the knobs turn: the left one tunes and the right one is the volume. In the car a tap is safer.
        if (phone) {
            tuner = TurningKnob(this, k) { by, left -> pull((dial.needle + by / 360).coerceIn(.02f, .98f), left) }.apply {
                contentDescription = "مقبض المحطات"
                angle = (needle - .5f) * 360
                setOnClickListener { step(1) }
            }
            val usual = status.text
            volume = TurningKnob(this, k) { by, left ->
                val knob = volume!!
                knob.angle = (knob.angle + by).coerceIn(-SWEEP, SWEEP)
                setVolume((knob.angle + SWEEP) / (2 * SWEEP))
                status.text = arabicDigits("الصوت ${volumePercent()}٪")
                if (left) status.postDelayed({ if (volume?.turning == false) status.text = usual }, 1500)
            }.apply { contentDescription = "مقبض الصوت" }
            showVolume()
            stage.addView(tuner, at(scene.caps[0]))
            stage.addView(volume, at(scene.caps[1]))
        } else scene.knobs.zip(listOf(-1 to "المحطة السابقة", 1 to "المحطة التالية")).forEach { (place, knob) ->
            stage.addView(View(this).apply {
                contentDescription = knob.second
                background = Card(Color.TRANSPARENT, 0x70ffd76a, 999f)
                tap { step(knob.first) }
            }, at(place))
        }
        shade(prefs.getInt("light", 3))
        dial.slideTo(marks[now]) // last, so that the knob turns with it
    }

    private fun askStation() {
        val input = EditText(this).apply {
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            textDirection = View.TEXT_DIRECTION_LTR
            setText(RadioService.url(this@MainActivity))
        }
        AlertDialog.Builder(this).setTitle("رابط بث الإذاعة").setView(input)
            .setPositiveButton("حفظ") { _, _ ->
                val url = input.text.toString().trim()
                if (url.startsWith("http://") || url.startsWith("https://")) {
                    if (RadioService.on) RadioService.toggle(this)
                    prefs.edit().putString("station", url).apply()
                } else say("الرابط لازم يبدأ بـ http")
            }
            .setNeutralButton("الرابط الأصلي") { _, _ -> prefs.edit().remove("station").apply() }
            .setNegativeButton("إلغاء", null).show()
    }

    // ---- Apps ----

    private fun appsPage() = GridView(this).apply {
        numColumns = if (tall) 4 else 6
        horizontalSpacing = px(12)
        verticalSpacing = px(12)
        selector = ColorDrawable(Color.TRANSPARENT)
        isVerticalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        adapter = object : BaseAdapter() {
            override fun getCount() = apps.size
            override fun getItem(i: Int) = apps[i]
            override fun getItemId(i: Int) = i.toLong()
            override fun getView(i: Int, old: View?, parent: ViewGroup): View {
                val cell = old as? LinearLayout ?: column().apply {
                    background = card()
                    gravity = Gravity.CENTER
                    layoutParams = android.widget.AbsListView.LayoutParams(MATCH_PARENT, px(150))
                    addView(ImageView(context), size(px(64), px(64)))
                    space(10)
                    addView(text("", 20, R.font.cairo_bold).apply {
                        textAlignment = View.TEXT_ALIGNMENT_CENTER
                        setPadding(px(8), 0, px(8), 0)
                    }, size(MATCH_PARENT, -2))
                }
                val app = apps[i]
                (cell.getChildAt(0) as ImageView).setImageBitmap(app.icon)
                (cell.getChildAt(2) as TextView).text = app.label
                cell.tap { choose(app) }
                cell.setOnLongClickListener {
                    go(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${app.component.packageName}")))
                    true
                }
                return cell
            }
        }
    }

    private fun choose(app: App) {
        val slot = picking ?: return launch(app)
        shortcuts.assign(slot, app)
        open(HOME)
    }

    // ---- Appearance ----

    private fun lookPage() = row().apply {
        gravity = Gravity.TOP
        val all = column()
        if (tall) addView(ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            addView(all)
        }, size(MATCH_PARENT, MATCH_PARENT))
        fun part(weight: Float, fill: LinearLayout.() -> Unit) = if (tall) all.fill() else addView(ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            addView(column().apply(fill))
        }, size(0, MATCH_PARENT, weight))

        part(1.15f) {
            head("الألوان")
            THEMES.forEachIndexed { i, t ->
                option(t.name, look.theme == i, listOf(t.bg, t.panel, t.accent)) { look.theme = i; build() }
            }
        }
        space(16)
        part(1f) {
            head("الشكل")
            SHAPES.forEachIndexed { i, n -> option(n, look.shape == i) { look.shape = i; build() } }
            head("الوضع")
            MODES.forEachIndexed { i, n -> option(n, look.mode == i) { look.mode = i; build() } }
        }
        space(16)
        part(1f) {
            head("الخلفية")
            option("صور التبويبات", false) { wallTab = ALL_TABS; wallScroll = 0; open(WALLS) }
            head("الجهاز")
            if (!phone) option("الشاشة الرئيسية الافتراضية", false) { go(Intent(Settings.ACTION_HOME_SETTINGS)) }
            option("إظهار اسم المقطع", media.allowed) { askMediaAccess() }
            option("إعدادات أندرويد", false) { go(Intent(Settings.ACTION_SETTINGS)) }
        }
    }

    /** The last few pictures, so moving between tabs does not decode them each time. */
    private val pictures = LruCache<String, Bitmap>(3)

    private fun picture(id: String): Bitmap? = pictures.get(id) ?: when (id) {
        NO_PHOTO -> null
        OWN_PHOTO -> BitmapFactory.decodeFile(wallpaperFile.path)
        else -> WALLPAPERS.firstOrNull { it.id == id }?.let { BitmapFactory.decodeResource(resources, it.image) }
    }?.also { pictures.put(id, it) }

    private fun setWall(id: String) {
        if (wallTab == ALL_TABS) TABS.indices.forEach { look.setWall(it, id) } else look.setWall(wallTab, id)
        build()
    }

    private fun wallsPage() = column().apply {
        addView(inLines((listOf(ALL_TABS to "كل التبويبات") + TABS.mapIndexed { i, n -> i to n }.filter { it.first != RADIO }).map { (tab, name) ->
                val on = tab == wallTab
                text(name, 21, R.font.cairo_bold, if (on) p.on else p.text).apply {
                    isDuplicateParentStateEnabled = false
                    gravity = Gravity.CENTER
                    textAlignment = View.TEXT_ALIGNMENT_GRAVITY
                    background = Card(if (on) p.accent else glass(p.panel), p.accent, 12 * k)
                    tap { wallTab = tab; build() }
                }
        }, 8), size(MATCH_PARENT, px(if (tall) 116 else 54)))
        space(12)
        val tiles = WALLPAPERS.map { w -> wallTile(w.name, w.id, w.image) { setWall(w.id) } } + listOf(
            wallTile("صورة من عندي", OWN_PHOTO, null) { pickWallpaper() },
            wallTile("من غير صورة", NO_PHOTO, null) { setWall(NO_PHOTO) },
            wallTile("التوزيع الأصلي", null, null) { look.resetWalls(); build() })
        addView(ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            addView(column().apply {
                tiles.chunked(if (tall) 2 else 3).forEach { three ->
                    addView(row().apply {
                        three.forEachIndexed { i, tile ->
                            if (i > 0) space(14)
                            addView(tile, size(0, MATCH_PARENT, 1f))
                        }
                        if (tall && three.size == 1) addView(View(context), size(0, 1, 1f))
                    }, size(MATCH_PARENT, px(if (three[0].childCount > 1) 236 else 80)).apply { bottomMargin = px(14) })
                }
            })
            scrollTo(0, wallScroll)
            post { scrollTo(0, wallScroll) } // stay in place after a choice
            setOnScrollChangeListener { _, _, y, _, _ -> wallScroll = y }
        }, size(MATCH_PARENT, 0, 1f))
    }

    private fun wallTile(name: String, id: String?, image: Int?, action: () -> Unit) = column().apply {
        val on = id != null && if (wallTab == ALL_TABS) TABS.indices.all { look.wall(it) == id } else look.wall(wallTab) == id
        background = if (on) Card(p.accent, p.accent, 12 * k) else Card(glass(p.panel), p.accent, 12 * k)
        gravity = Gravity.CENTER
        if (image != null) {
            setPadding(px(6), px(6), px(6), 0)
            // A quarter-size copy is enough for a thumbnail.
            val small = BitmapFactory.decodeResource(resources, image, BitmapFactory.Options().apply { inSampleSize = 4 })
            addView(ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageBitmap(small)
            }, size(MATCH_PARENT, 0, 1f))
        }
        addView(text(name, 21, R.font.cairo_bold, if (on) p.on else p.text).apply {
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
        }, size(MATCH_PARENT, px(46)))
        contentDescription = name
        tap(action)
    }

    private fun LinearLayout.head(s: String) =
        addView(text(s, 24, R.font.cairo_extrabold), size(MATCH_PARENT, px(44)))

    private fun LinearLayout.option(name: String, on: Boolean, dots: List<Int> = emptyList(), action: () -> Unit) {
        addView(row().apply {
            background = card()
            setPadding(px(18), 0, px(18), 0)
            addView(text(name, 22, if (on) R.font.cairo_bold else R.font.cairo_regular), size(0, -2, 1f))
            dots.forEach { c ->
                addView(View(context).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(c)
                        setStroke(px(2), 0xff888888.toInt())
                    }
                }, size(px(26), px(26)).apply { marginStart = px(8) })
            }
            addView(text(if (on) "✓" else "", 24, R.font.cairo_extrabold, p.accentOnPanel()).apply {
                textAlignment = View.TEXT_ALIGNMENT_CENTER
            }, size(px(36), -2).apply { marginStart = px(8) })
            tap(action)
        }, size(MATCH_PARENT, px(62)).apply { bottomMargin = px(8) })
    }

    private fun askMediaAccess() = go(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))

    private fun pickWallpaper() = try {
        startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*")
            .addCategory(Intent.CATEGORY_OPENABLE), PICK_WALLPAPER)
    } catch (e: Exception) {
        say("مفيش تطبيق لاختيار الصور على الجهاز")
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        super.onActivityResult(request, result, data)
        val uri = data?.data
        if (request == PICK_WALLPAPER && result == RESULT_OK && uri != null) thread {
            val picture = try { readWallpaper(uri) } catch (e: Exception) { null }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (picture == null) say("الصورة دي مش بتفتح") else { pictures.remove(OWN_PHOTO); setWall(OWN_PHOTO) }
            }
        }
    }

    /** Shrinks the picture to about screen size before keeping it. */
    private fun readWallpaper(uri: Uri): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
        o.inSampleSize = 1
        while (o.outWidth / (o.inSampleSize * 2) >= root.width && o.outHeight / (o.inSampleSize * 2) >= root.height)
            o.inSampleSize *= 2
        o.inJustDecodeBounds = false
        val picture = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) } ?: return null
        wallpaperFile.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        return picture
    }

    // ---- Live parts ----

    private fun showLeft() {
        if (page != HOME && page != PRAY) return
        val next = prayer.next(Calendar.getInstance())
        if (nextShown != -1 && next.index != nextShown) return build() // the prayer has just begun
        countdown?.text = arabicDigits("%d:%02d:%02d".format(Locale.US, next.left / 3600, next.left / 60 % 60, next.left % 60))
    }

    private fun showTime() {
        val now = Date()
        val ar = Locale("ar", "EG")
        val full = DateFormat.is24HourFormat(this)
        clock?.text = arabicDigits(SimpleDateFormat(if (full) "HH:mm" else "h:mm", Locale.US).format(now))
        half?.text = if (full) "" else if (hour() < 12) "ص" else "م"
        date?.text = arabicDigits(SimpleDateFormat("EEEE d MMMM yyyy", ar).format(now))
        hijri?.text = arabicDigits(android.icu.text.SimpleDateFormat("d MMMM y", ULocale("ar@calendar=islamic-umalqura"))
            .apply { calendar = hijriCalendar(now) }.format(now)) + " هـ"
    }

    private fun showMedia() {
        val title = song ?: return
        // Known without any permission, unlike other players.
        val name = Stations.station?.name ?: RadioService.name.takeIf { RadioService.on }
        val radio = name != null
        title.text = when {
            radio && RadioState.CONNECTING in listOf(RadioService.state, Stations.state) -> "جاري الاتصال: $name"
            radio -> "شغّال دلوقتي: $name"
            else -> media.title ?: if (media.playing) "شغّال دلوقتي" else "مفيش حاجة شغّالة"
        }
        artist?.text = if (radio) "من القاهرة"
            else media.artist ?: if (media.allowed) "" else "لإظهار اسم المقطع: المظهر ← إظهار اسم المقطع"
        val art = if (radio) null else media.art
        cover?.apply {
            if (art != null) {
                scaleType = ImageView.ScaleType.CENTER_CROP
                imageTintList = null
                setPadding(0, 0, 0, 0)
                setImageDrawable(BitmapDrawable(resources, art))
            } else {
                scaleType = ImageView.ScaleType.FIT_CENTER
                setImageResource(if (Stations.station != null) R.drawable.ic_radio else R.drawable.ic_quran)
                val tint = p.accentOnPanel()
                imageTintList = states(tint, tint)
                setPadding(px(42), px(42), px(42), px(42))
            }
        }
        playButton?.apply {
            setImageResource(if (radio || media.playing) R.drawable.ic_pause else R.drawable.ic_play)
            contentDescription = if (radio || media.playing) "إيقاف مؤقت" else "تشغيل"
        }
    }
}
