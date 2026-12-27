package com.islamfouad.carlauncher

import android.content.SharedPreferences
import android.location.Location
import com.batoulapps.adhan.CalculationMethod
import com.batoulapps.adhan.Coordinates
import com.batoulapps.adhan.PrayerTimes
import com.batoulapps.adhan.data.DateComponents
import android.icu.util.IslamicCalendar
import android.icu.util.ULocale
import java.util.Calendar
import java.util.Date

class City(val name: String, val lat: Double, val lon: Double, val method: CalculationMethod)

private fun sa(name: String, lat: Double, lon: Double) = City(name, lat, lon, CalculationMethod.UMM_AL_QURA)
private fun eg(name: String, lat: Double, lon: Double) = City(name, lat, lon, CalculationMethod.EGYPTIAN)

/** The first city is the default. */
val CITIES = listOf(
    sa("الأحساء", 25.3830, 49.5866), sa("الرياض", 24.7136, 46.6753),
    sa("مكة المكرمة", 21.4225, 39.8262), sa("المدينة المنورة", 24.4686, 39.6142),
    sa("جدة", 21.4858, 39.1925), sa("الدمام", 26.4207, 50.0888),
    sa("الخبر", 26.2172, 50.1971), sa("الجبيل", 27.0046, 49.6460),
    sa("القطيف", 26.5652, 49.9964), sa("حفر الباطن", 28.4328, 45.9708),
    sa("الخفجي", 28.4391, 48.4913), sa("الطائف", 21.2703, 40.4158),
    sa("بريدة", 26.3260, 43.9750), sa("عنيزة", 26.0840, 43.9940),
    sa("حائل", 27.5114, 41.7208), sa("تبوك", 28.3838, 36.5550),
    sa("ينبع", 24.0895, 38.0618), sa("أبها", 18.2164, 42.5053),
    sa("خميس مشيط", 18.3000, 42.7333), sa("الباحة", 20.0129, 41.4677),
    sa("جازان", 16.8892, 42.5511), sa("نجران", 17.4933, 44.1277),
    sa("سكاكا", 29.9697, 40.2064), sa("عرعر", 30.9753, 41.0381),
    sa("الخرج", 24.1556, 47.3120),
    eg("القاهرة", 30.0444, 31.2357), eg("الإسكندرية", 31.2001, 29.9187),
    eg("طنطا", 30.7865, 31.0004), eg("المنصورة", 31.0409, 31.3785),
    eg("الزقازيق", 30.5877, 31.5020), eg("بورسعيد", 31.2653, 32.3019),
    eg("الإسماعيلية", 30.5965, 32.2715), eg("السويس", 29.9668, 32.5498),
    eg("الفيوم", 29.3084, 30.8428), eg("المنيا", 28.1099, 30.7503),
    eg("أسيوط", 27.1809, 31.1837), eg("سوهاج", 26.5591, 31.6957),
    eg("الأقصر", 25.6872, 32.6396), eg("أسوان", 24.0889, 32.8998),
    eg("الغردقة", 27.2579, 33.8116), eg("شرم الشيخ", 27.9158, 34.3300),
)

val PRAYERS = listOf("الفجر", "الشروق", "الظهر", "العصر", "المغرب", "العشاء")
const val SUNRISE = 1
private const val ISHA = 5

fun hijriCalendar(at: Date) = IslamicCalendar(ULocale("ar@calendar=islamic-umalqura")).apply { time = at }

/** [index] is the prayer, [minutes] its clock time after midnight, [left] the seconds until it. */
class Next(val index: Int, val minutes: Int, val left: Int)

/** Works offline: Umm al-Qura in Saudi Arabia, the Survey Authority method in Egypt. */
class Prayer(private val prefs: SharedPreferences) {
    val city get() = prefs.getInt("city", 0).coerceIn(CITIES.indices)
    val gps get() = prefs.getBoolean("gps", false)

    fun choose(city: Int) = prefs.edit().putInt("city", city).putBoolean("gps", false).apply()
    fun useGps() = prefs.edit().putBoolean("gps", true).apply()

    /** Returns whether the place moved enough to change the times. */
    fun moved(lat: Double, lon: Double): Boolean {
        val old = fix
        if (old != null && metres(lat, lon, old.first, old.second) < 3000) return false
        prefs.edit().putString("fix", "$lat,$lon").apply()
        return true
    }

    private val fix: Pair<Double, Double>?
        get() = prefs.getString("fix", null)?.split(',')?.let { it[0].toDouble() to it[1].toDouble() }

    private fun metres(a: Double, b: Double, c: Double, d: Double) =
        FloatArray(1).also { Location.distanceBetween(a, b, c, d, it) }[0]

    /** The chosen city, or the GPS position using the method of the country around it. */
    val place: City
        get() {
            val (lat, lon) = fix.takeIf { gps } ?: return CITIES[city]
            val near = CITIES.minByOrNull { metres(lat, lon, it.lat, it.lon) }!!
            val far = metres(lat, lon, near.lat, near.lon)
            return City(if (far < 40_000) near.name else "موقعي", lat, lon,
                if (far < 400_000) near.method else CalculationMethod.MUSLIM_WORLD_LEAGUE)
        }

    /** The user's own correction in minutes, to match the local mosque or calendar. */
    fun shift(i: Int) = prefs.getInt("shift_$i", 0)
    fun shift(i: Int, minutes: Int) = prefs.edit().putInt("shift_$i", minutes.coerceIn(-90, 90)).apply()

    /** The six times of [day], in minutes after midnight on the unit's own clock. */
    fun times(day: Calendar): List<Int> {
        val c = place
        val t = PrayerTimes(Coordinates(c.lat, c.lon),
            DateComponents(day.get(Calendar.YEAR), day.get(Calendar.MONTH) + 1, day.get(Calendar.DAY_OF_MONTH)),
            c.method.parameters)
        val list = listOf(t.fajr, t.sunrise, t.dhuhr, t.asr, t.maghrib, t.isha)
            .mapIndexed { i, at -> minutes(at, day) + shift(i) }.toMutableList()
        // Umm al-Qura puts Isha 120 minutes after Maghrib in Ramadan; the library always uses 90.
        if (c.method == CalculationMethod.UMM_AL_QURA &&
            hijriCalendar(day.time).get(android.icu.util.Calendar.MONTH) == IslamicCalendar.RAMADAN) list[ISHA] += 30
        return list
    }

    private fun minutes(at: Date, day: Calendar): Int {
        val c = (day.clone() as Calendar).apply { time = at }
        return c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
    }

    /** The next prayer, skipping sunrise; after Isha it is tomorrow's Fajr. */
    fun next(now: Calendar): Next {
        val second = now.get(Calendar.HOUR_OF_DAY) * 3600 + now.get(Calendar.MINUTE) * 60 + now.get(Calendar.SECOND)
        times(now).forEachIndexed { i, m -> if (i != SUNRISE && m * 60 > second) return Next(i, m, m * 60 - second) }
        val fajr = times((now.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, 1) })[0]
        return Next(0, fajr, fajr * 60 + 86400 - second)
    }
}
