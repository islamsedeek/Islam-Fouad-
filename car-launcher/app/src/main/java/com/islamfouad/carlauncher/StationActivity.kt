package com.islamfouad.carlauncher

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.TextView

class Station(val name: String, page: Int) {
    val url = "https://www.maspero.eg/stream/$page"
}

/** These have no open audio link: the broadcaster plays them only on its own pages. */
val STATIONS = listOf(Station("البرنامج العام", 10), Station("الشباب والرياضة", 11), Station("الشرق الأوسط", 16))

/** Shows a station's official page. It has its own task, so the Home key does not close it. */
class StationActivity : Activity() {
    companion object {
        private var current: StationActivity? = null
        val playing: Station? get() = current?.station

        fun open(c: Context, s: Station) {
            if (RadioService.on) RadioService.toggle(c)
            c.startActivity(Intent(c, StationActivity::class.java).putExtra("station", STATIONS.indexOf(s))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }

        fun close() {
            current?.finishAndRemoveTask()
            current = null
        }
    }

    private var station: Station? = null
    private var web: WebView? = null
    private lateinit var title: TextView

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        current = this
        val k = resources.displayMetrics.widthPixels / 1280f
        fun px(v: Int) = (v * k).toInt()
        fun label(s: String) = TextView(this).apply {
            text = s
            typeface = resources.getFont(R.font.cairo_bold)
            includeFontPadding = false
            setTextSize(0, 25 * k)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        val gold = 0xfff6c52f.toInt()
        fun button(s: String, action: () -> Unit) = label(s).apply {
            background = Card(0xff04281d.toInt(), gold, 999f)
            setTextColor(states(Color.WHITE, 0xff0b3527.toInt()))
            setPadding(px(30), 0, px(30), 0)
            isFocusable = true
            setOnClickListener { action() }
        }
        title = label("")
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setBackgroundColor(0xff0b4533.toInt())
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(px(20), px(8), px(20), px(8))
                addView(title, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(button("اسمع وارجع للانشر") { moveTaskToBack(true) }, LinearLayout.LayoutParams(WRAP_CONTENT, px(60)))
                addView(button("وقّف") { close() }, LinearLayout.LayoutParams(WRAP_CONTENT, px(60)).apply { marginStart = px(14) })
            })
        }
        setContentView(page)
        try {
            web = webView().also { page.addView(it, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f)) }
        } catch (e: Exception) { // some units ship without a working web component
            page.addView(label("مكوّن الويب مش شغّال. حدّث Android System WebView من Play Store"),
                LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        }
        show(intent)
    }

    @SuppressLint("SetJavaScriptEnabled") // the official player needs it; other sites are refused below
    private fun webView() = WebView(this).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) =
                r.isForMainFrame && !isOfficial(r.url)

            override fun onPageFinished(v: WebView, url: String) = v.evaluateJavascript(
                "var f=document.querySelector('iframe[src*=\"dailymotion.com\"]');if(f)f.scrollIntoView({block:'center'});", null)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        show(intent)
    }

    private fun show(i: Intent) {
        val next = STATIONS.getOrNull(i.getIntExtra("station", 0)) ?: return
        if (next == station) return // already playing
        station = next
        title.text = next.name
        web?.loadUrl(next.url)
    }

    override fun onDestroy() {
        if (current == this) current = null
        web?.destroy()
        super.onDestroy()
    }
}

fun isOfficial(u: Uri) = u.scheme == "https" && (u.host == "maspero.eg" || u.host == "www.maspero.eg")
