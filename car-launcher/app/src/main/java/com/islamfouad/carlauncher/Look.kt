package com.islamfouad.carlauncher

import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable

/** The eight colours of the التلفاز app. */
class Palette(val name: String, vararg hex: String) {
    private val c = hex.map(Color::parseColor)
    val bg = c[0]; val panel = c[1]; val line = c[2]; val text = c[3]
    val muted = c[4]; val accent = c[5]; val on = c[6]; val red = c[7]
}

val THEMES = listOf(
    Palette("كحلي وأصفر", "#10151c", "#1a222d", "#2b3746", "#eef2f6", "#93a1b1", "#f5cb5c", "#1b1b1a", "#e5484d"),
    Palette("أسود وأصفر قوي", "#000000", "#191919", "#383838", "#ffffff", "#a8a8a8", "#ffd21f", "#141414", "#ff5a5f"),
    Palette("أصفر فاتح", "#ffd21f", "#fff6d1", "#c79f00", "#161616", "#574600", "#161616", "#ffd21f", "#a80d12"),
    Palette("أسود وأحمر", "#0c0b0c", "#1e1a1c", "#3b3034", "#f6f1f2", "#ab9ea2", "#f04446", "#ffffff", "#ff7a7c"),
    Palette("أزرق وتركواز", "#0a222e", "#113747", "#1f5468", "#eaf7f8", "#8fb4c0", "#3fd6c6", "#06222b", "#ff7a7c"),
)
const val LIGHT_THEME = 2

val SHAPES = listOf("كروت", "مدوّر", "قايمة بسيطة")
const val PLAIN = 2

val MODES = listOf("ليلي", "نهاري", "تلقائي حسب الوقت")
const val DAY = 1
const val AUTO = 2

private fun hex(c: Int) = String.format("#%08x", c)

/** The theme's accent on a light page, readable in sunlight. */
private fun dayOf(p: Palette) =
    Palette(p.name, "#e6eaef", "#ffffff", "#c3ccd6", "#141a21", "#4f5b68", hex(p.accent), hex(p.on), "#b3151b")

/** The same colours with stronger secondary text, for use over a photo. */
fun onPhoto(p: Palette): Palette {
    val muted = Color.rgb((Color.red(p.muted) + 2 * Color.red(p.text)) / 3,
        (Color.green(p.muted) + 2 * Color.green(p.text)) / 3, (Color.blue(p.muted) + 2 * Color.blue(p.text)) / 3)
    return Palette(p.name, hex(p.bg), hex(p.panel), hex(p.line), hex(p.text), hex(muted), hex(p.accent), hex(p.on), hex(p.red))
}

class Look(private val prefs: SharedPreferences) {
    var theme: Int
        get() = prefs.getInt("theme", 0).coerceIn(THEMES.indices)
        set(v) = prefs.edit().putInt("theme", v).apply()
    var shape: Int
        get() = prefs.getInt("shape", 0).coerceIn(SHAPES.indices)
        set(v) = prefs.edit().putInt("shape", v).apply()
    var mode: Int
        get() = prefs.getInt("mode", 0).coerceIn(MODES.indices)
        set(v) = prefs.edit().putInt("mode", v).apply()

    /** The picture of one tab: a built-in id, [OWN_PHOTO] or [NO_PHOTO]. */
    fun wall(tab: Int): String = prefs.getString("wall_$tab", null) ?: TAB_WALLS[tab]
    fun setWall(tab: Int, id: String) = prefs.edit().putString("wall_$tab", id).apply()
    fun resetWalls() = prefs.edit().apply { TAB_WALLS.indices.forEach { remove("wall_$it") } }.apply()

    /** Before 1.3 there was one picture for every tab; keep it if it was the user's own, or none. */
    fun moveOldWall(hasOwnPhoto: Boolean) {
        val old = prefs.getString("wall", null) ?: if (hasOwnPhoto) OWN_PHOTO else return
        if (old == OWN_PHOTO || old == NO_PHOTO) TAB_WALLS.indices.forEach { if (!prefs.contains("wall_$it")) setWall(it, old) }
        prefs.edit().remove("wall").apply()
    }

    fun isDay(hour: Int) = mode == DAY || (mode == AUTO && hour in 6..17)
    fun isLight(hour: Int) = theme == LIGHT_THEME || isDay(hour)
    fun palette(hour: Int): Palette =
        THEMES[theme].let { if (isDay(hour) && theme != LIGHT_THEME) dayOf(it) else it }
}

private val ACTIVE = arrayOf(
    intArrayOf(android.R.attr.state_pressed), intArrayOf(android.R.attr.state_focused), intArrayOf())

/** Normal colour, swapped to [active] while the item is pressed or focused. */
fun states(normal: Int, active: Int) = ColorStateList(ACTIVE, intArrayOf(active, active, normal))

/** Flat card: a solid colour swap when pressed or focused, with no glow or animation. */
class Card(
    private val fill: Int, private val active: Int, private val radius: Float,
    private val divider: Int? = null,
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var hot = false
    override fun isStateful() = true
    override fun onStateChange(state: IntArray): Boolean {
        val now = state.any { it == android.R.attr.state_pressed || it == android.R.attr.state_focused }
        if (now == hot) return false
        hot = now
        invalidateSelf()
        return true
    }
    override fun draw(canvas: Canvas) {
        val b = bounds
        if (!hot && divider != null) {
            paint.color = divider
            canvas.drawRect(b.left.toFloat(), b.bottom - 2f, b.right.toFloat(), b.bottom.toFloat(), paint)
            return
        }
        paint.color = if (hot) active else fill
        val r = minOf(radius, b.height() / 2f)
        canvas.drawRoundRect(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(), r, r, paint)
    }
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(filter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

const val OWN_PHOTO = "own"
const val NO_PHOTO = "none"

/** A photo that comes with the app; sources are in WALLPAPERS.md. */
class Wallpaper(val id: String, val name: String, val image: Int)

val WALLPAPERS = listOf(
    Wallpaper("makkah_night", "الكعبة المشرفة ليلًا", R.drawable.wall_makkah_night),
    Wallpaper("makkah_clock", "الحرم المكي وبرج الساعة", R.drawable.wall_makkah_clock),
    Wallpaper("makkah_day", "الحرم المكي نهارًا", R.drawable.wall_makkah_day),
    Wallpaper("madinah_dome", "القبة الخضراء", R.drawable.wall_madinah_dome),
    Wallpaper("madinah_minarets", "مآذن المسجد النبوي", R.drawable.wall_madinah_minarets),
    Wallpaper("madinah_court", "ساحة المسجد النبوي", R.drawable.wall_madinah_court),
    Wallpaper("cairo_hassan", "السلطان حسن والرفاعي", R.drawable.wall_cairo_hassan),
    Wallpaper("cairo_ali", "مسجد محمد علي", R.drawable.wall_cairo_ali),
    Wallpaper("cairo_sunset", "مآذن القاهرة وقت الغروب", R.drawable.wall_cairo_sunset),
)

/** The starting picture of each tab: home, prayer, radio, apps, appearance. */
val TAB_WALLS = listOf("madinah_dome", "makkah_night", "cairo_hassan", "madinah_minarets", "makkah_clock")
