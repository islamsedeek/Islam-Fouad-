package com.islamfouad.carlauncher

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout

/** [video] is how the broadcaster's player knows the station, as written on its page, [short] is its name on the
 * dial, and [audio] is a sound stream of its own, which [RadioService] plays. */
class Station(val name: String, page: Int, val video: String, val short: String = name, val audio: String? = null) {
    val url = "https://www.maspero.eg/stream/$page"
}

/** The Egyptian ones have no open audio link: the broadcaster plays them only on its own pages. */
val STATIONS = listOf(
    Station("البرنامج العام", 10, "x8n6dt3"), Station("الشباب والرياضة", 11, "x8n6dzo", "الشباب"),
    Station("الشرق الأوسط", 16, "x8n6drt"), Station("راديو مصر", 8, "x8n6dpk"),
    Station("صوت العرب", 9, "x8n6dqq"), Station("راديو التعليمية", 24, "xakfzv2", "التعليمية"),
    Station("دراما FM والبرنامج الثقافي", 12, "x8n6eci", "دراما FM"),
    Station("الجزيرة", 0, "", audio = "https://live-hls-audio-web-aja.getaj.net/VOICE-AJA/index.m3u8"),
    // BBC Arabic radio closed in 2023. Its address now carries the sound of the BBC's Arabic television.
    Station("BBC عربي", 0, "", "BBC", "https://stream.live.vc.bbcmedia.co.uk/bbc_arabic_radio"),
)

fun isOfficial(u: Uri) = u.scheme == "https" && (u.host == "maspero.eg" || u.host == "www.maspero.eg")

/** Asks the page's own player to start with sound, and answers what it is doing now. */
const val PLAYER_SCRIPT = """(function(){
  var d = window.dailymotion, c = window.carRadio = window.carRadio || {state: 'wait'};
  if (!d || !d.getPlayer) return c.state;
  if (!c.found) { c.found = 1; d.getPlayer().then(function(p){ c.player = p; }, function(){ c.found = 0; }); }
  if (c.player && !c.shown) { // out of view it shrinks into a corner, where a tap only brings it back
    var f = document.querySelector('iframe[src*="dailymotion.com"]');
    if (f) { c.shown = 1; (f.closest('[itemscope]') || f).scrollIntoView({block: 'center'}); }
  }
  if (c.player) c.player.getState().then(function(s){
    c.state = c.want && c.want != s.videoId ? 'wait' : s.playerIsPlaying ? 'playing' : s.playerError ? 'error' : s.playerIsPlaybackAllowed === false ? 'blocked' : 'paused';
    if (s.playerIsMuted) c.player.setMute(false);
  });
  return c.state;
})()"""
const val PLAY_SCRIPT = "window.carRadio && carRadio.player && carRadio.player.play()"

/** Moves the player to another station without loading its page again. */
fun switchScript(video: String) = """(function(){
  var c = window.carRadio;
  if (!c || !c.player) return;
  c.want = '$video'; c.state = 'wait';
  Promise.resolve(c.player.loadContent({video: c.want})).then(function(){ c.player.play(); });
})()"""

/** Where the middle of the player is, as parts of the page's width and height: "0.5,0.4". */
const val PLACE_SCRIPT = """(function(){
  var f = document.querySelector('iframe[src*="dailymotion.com"]');
  if (!f) return '';
  var r = f.getBoundingClientRect();
  return (r.left + r.width / 2) / innerWidth + ',' + (r.top + r.height / 2) / innerHeight;
})()"""

/** Players pause when their page is hidden. A radio has to go on behind the map, so the page never hears of it. */
class BackgroundWebView(c: Context) : WebView(c) {
    override fun onWindowVisibilityChanged(visibility: Int) = super.onWindowVisibilityChanged(View.VISIBLE)
}

/** Plays a station from its official page, which stays behind the launcher in [holder]. */
class Stations(private val context: Context, private val holder: FrameLayout) {
    companion object {
        private var live: Stations? = null
        val station: Station? get() = live?.now
        var state = RadioState.OFF
            private set
        var onChange: (() -> Unit)? = null

        fun stop() {
            live?.end(RadioState.OFF)
        }
    }

    private val audio = context.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var now: Station? = null
    private var web: WebView? = null
    private var waited = 0
    private var quiet = 0
    private var switching = false

    fun play(s: Station) {
        if (RadioService.on) RadioService.toggle(context)
        web?.let { return turnTo(s, it) }
        stop()
        val page = try {
            webView()
        } catch (e: Exception) { // some units ship without a working web component
            return change(RadioState.FAILED)
        }
        live = this
        now = s
        web = page
        waited = 0
        quiet = 0
        switching = false
        // Small, so the player picks a light stream, but really on screen, so it is allowed to start.
        holder.addView(page, FrameLayout.LayoutParams(480, 480))
        page.loadUrl(s.url)
        context.startInFront(Intent(context, StationService::class.java))
        change(RadioState.CONNECTING)
        handler.postDelayed(look, 1000)
    }

    /** From one station to the next: a player that works already needs about a second instead of a whole page. */
    private fun turnTo(s: Station, page: WebView) {
        switching = state == RadioState.PLAYING
        now = s
        waited = 0
        quiet = 0
        if (switching) page.evaluateJavascript(switchScript(s.video), null) else page.loadUrl(s.url)
        context.startInFront(Intent(context, StationService::class.java)) // the new name
        state = RadioState.CONNECTING
        onChange?.invoke()
    }

    @SuppressLint("SetJavaScriptEnabled") // the official player needs it; other sites are refused below
    private fun webView() = BackgroundWebView(context).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        isFocusable = false
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = r.isForMainFrame && !isOfficial(r.url)
            override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) {
                if (r.isForMainFrame && v == web) end(RadioState.FAILED)
            }
        }
    }

    private val look = object : Runnable {
        override fun run() {
            val page = web ?: return
            handler.postDelayed(this, 1000)
            page.evaluateJavascript(PLAYER_SCRIPT) { if (page == web) heard(it.orEmpty().trim('"')) }
        }
    }

    /** Once a second, with what the page's player says. */
    fun heard(says: String) {
        if (says == "playing") {
            quiet = 0
            switching = false
            return change(RadioState.PLAYING)
        }
        if (state == RadioState.CONNECTING) {
            if (++waited > 60) return end(RadioState.FAILED)
            when {
                switching && waited == 10 -> { // the short way failed, so load the station's own page
                    switching = false
                    now?.let { web?.loadUrl(it.url) }
                }
                says == "error" && waited % 15 == 0 -> now?.let { web?.loadUrl(it.url) } // mobile coverage comes and goes
                says == "blocked" && waited % 6 == 0 -> press() // the player waits for a tap
                says in listOf("paused", "blocked") && waited % 3 == 0 -> web?.evaluateJavascript(PLAY_SCRIPT, null)
            }
            return
        }
        // It was playing and went quiet: a call, another app, or a break in the network.
        if (audio.mode != AudioManager.MODE_NORMAL) return
        if (++quiet < 4) return
        if (audio.isMusicActive) return end(RadioState.OFF) // another app took over
        waited = 0
        change(RadioState.CONNECTING)
    }

    /** Passes the driver's tap on the station's name to the player. */
    private fun press() {
        val page = web ?: return
        page.evaluateJavascript(PLACE_SCRIPT) { at ->
            val (x, y) = at.orEmpty().trim('"').split(',').mapNotNull(String::toFloatOrNull)
                .takeIf { p -> p.size == 2 && p.all { it in 0f..1f } } ?: return@evaluateJavascript
            val t = SystemClock.uptimeMillis()
            for ((action, late) in listOf(MotionEvent.ACTION_DOWN to 0L, MotionEvent.ACTION_UP to 60L)) {
                val e = MotionEvent.obtain(t, t + late, action, x * page.width, y * page.height, 0)
                page.dispatchTouchEvent(e)
                e.recycle()
            }
        }
    }

    private fun change(to: RadioState) {
        if (state == to) return
        state = to
        onChange?.invoke()
    }

    private fun end(to: RadioState) {
        handler.removeCallbacksAndMessages(null)
        web?.let { (it.parent as? ViewGroup)?.removeView(it); it.destroy() }
        web = null
        now = null
        live = null
        StationService.finish()
        change(to)
    }
}

/** Keeps Android from closing the launcher to free memory while another app is open. */
class StationService : Service() {
    companion object {
        private var running: StationService? = null

        /** A service stopped before it has shown its notification crashes the app. One still starting ends itself. */
        fun finish() {
            running?.stopSelf()
        }
    }

    override fun onDestroy() {
        running = null
        super.onDestroy()
    }

    override fun onBind(i: Intent?) = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("station", "الإذاعات", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        startForeground(2, Notification.Builder(this, "station").setSmallIcon(R.drawable.ic_radio)
            .setContentTitle(Stations.station?.name ?: "الإذاعة").setContentIntent(open).build())
        running = this
        if (Stations.station == null) stopSelf()
        return START_NOT_STICKY
    }
}
