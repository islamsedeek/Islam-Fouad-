package com.islamfouad.carlauncher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import java.text.Collator
import java.util.Locale

class App(val label: String, val component: ComponentName, val icon: Bitmap)

/** A home button. [packages] and [words] find its app the first time; free buttons have neither. */
class Slot(
    val id: String, val label: String?, val icon: Int,
    val packages: List<String> = emptyList(), val words: List<String> = emptyList(),
    /** Offered in Play Store while no app fits. */
    val store: String? = null,
)

val SLOTS = listOf(
    Slot("maps", "الخرائط", R.drawable.ic_map, listOf("com.google.android.apps.maps", "com.waze"), listOf("خرائط", "maps")),
    Slot("phone", "الهاتف", R.drawable.ic_phone, words = listOf("هاتف", "بلوتوث", "phone", "bluetooth", "bt")),
    Slot("radio", "الراديو", R.drawable.ic_radio, words = listOf("راديو", "المذياع", "radio", "fm")),
    Slot("music", "الصوتيات", R.drawable.ic_audio, listOf("com.spotify.music"), listOf("موسيقى", "الموسيقى", "music")),
    Slot("youtube", "يوتيوب", R.drawable.ic_video, listOf("com.google.android.youtube"), listOf("يوتيوب", "youtube")),
    Slot("tv", "التلفاز", R.drawable.ic_tv, words = listOf("التلفاز", "telfaz")),
    // The official app of the King Fahd Complex, then its older one.
    Slot("mushaf", "المصحف", R.drawable.ic_mushaf, listOf("sa.QuranComplex.QuranHafs", "com.kfgqpc.mmn"),
        listOf("مصحف", "المصحف"), store = "sa.QuranComplex.QuranHafs"),
    Slot("free1", null, R.drawable.ic_add),
    Slot("free2", null, R.drawable.ic_add),
)

fun loadApps(context: Context, iconPx: Int): List<App> {
    val pm = context.packageManager
    val order = Collator.getInstance(Locale("ar"))
    return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        .filter { it.activityInfo.packageName != context.packageName }
        .map {
            // Small copies, so a long app list stays cheap on a unit with little memory.
            val icon = Bitmap.createBitmap(iconPx, iconPx, Bitmap.Config.ARGB_8888)
            it.loadIcon(pm).apply { setBounds(0, 0, iconPx, iconPx) }.draw(Canvas(icon))
            App(it.loadLabel(pm).toString(), ComponentName(it.activityInfo.packageName, it.activityInfo.name), icon)
        }
        .sortedWith { a, b -> order.compare(a.label, b.label) }
}

class Shortcuts(private val prefs: SharedPreferences) {
    fun assign(slot: Slot, app: App) =
        prefs.edit().putString("slot_${slot.id}", app.component.flattenToString()).apply()

    /** The user's choice if it is still installed, otherwise the best guess. */
    fun find(slot: Slot, apps: List<App>): App? {
        val saved = prefs.getString("slot_${slot.id}", null)?.let(ComponentName::unflattenFromString)
        return apps.firstOrNull { it.component == saved }
            ?: slot.packages.firstNotNullOfOrNull { p -> apps.firstOrNull { it.component.packageName == p } }
            ?: slot.words.firstNotNullOfOrNull { w ->
                apps.firstOrNull { a -> a.label.lowercase().split(' ', '-', '_', '.').any { it == w } }
            }
    }
}
