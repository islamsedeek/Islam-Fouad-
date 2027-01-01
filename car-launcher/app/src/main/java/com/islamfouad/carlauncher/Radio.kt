package com.islamfouad.carlauncher

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import java.net.UnknownHostException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException

const val STATION = "إذاعة القرآن الكريم"
const val STATION_URL = "https://stream.radiojar.com/8s5u5tpdtwzuv"

/** Newer versions of Android refuse this to an app that is out of sight, which must not close it. */
fun Context.startInFront(i: Intent) {
    try {
        startForegroundService(i)
    } catch (e: IllegalStateException) {
        android.util.Log.w("Radio", "not allowed to start from behind", e)
    }
}

enum class RadioState { OFF, CONNECTING, PLAYING, FAILED }

/** Plays the station, and keeps playing while another app such as Maps is open. */
@OptIn(UnstableApi::class)
class RadioService : Service() {
    companion object {
        var state = RadioState.OFF
            private set
        /** Why the last attempt failed, in words for the page. */
        var problem: String? = null
            private set
        var onChange: (() -> Unit)? = null
        /** The next (1) or previous (-1) station, asked for with the steering wheel. */
        var onStep: ((Int) -> Unit)? = null
        private var playing: RadioService? = null

        /** The equalizer's columns at this moment. */
        fun columns() = playing?.run { if (player == null) null else tap.at(heard + if (since == 0L) 0 else SystemClock.elapsedRealtime() - since) } ?: FloatArray(BANDS)
        /** What it plays or played last. Null is the Quran radio. */
        var station: Station? = null
            private set
        val name get() = station?.name ?: STATION
        val on get() = state == RadioState.CONNECTING || state == RadioState.PLAYING

        fun url(c: Context): String =
            c.getSharedPreferences("launcher", Context.MODE_PRIVATE).getString("station", null) ?: STATION_URL

        /** [s] null is the Quran radio. Also changes the station while it plays. */
        fun play(c: Context, s: Station?) {
            Stations.stop()
            station = s
            c.startInFront(Intent(c, RadioService::class.java))
        }

        fun toggle(c: Context) {
            if (on) c.stopService(Intent(c, RadioService::class.java)) else play(c, null)
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private val audio by lazy { getSystemService(AudioManager::class.java) }
    private val sound = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build()
    private val focus by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(sound.audioAttributesV21.audioAttributes)
            .setOnAudioFocusChangeListener { change ->
                when (change) {
                    AudioManager.AUDIOFOCUS_LOSS -> stopSelf() // another player took over
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> { away = true; release() } // a call
                    AudioManager.AUDIOFOCUS_GAIN -> if (away) { away = false; tries = 0; connect() }
                }
            }.build()
    }
    private lateinit var session: MediaSession
    private var player: ExoPlayer? = null
    private var tries = 0
    private var away = false
    private var tap = LevelTap()
    private var heard = 0L // milliseconds played before the last break
    private var since = 0L // and when it went on
    private var loaded: Station? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        playing = this
        session = MediaSession(this, "radio").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPause() = stopSelf()
                override fun onStop() = stopSelf()
                override fun onSkipToNext() { onStep?.invoke(1) }
                override fun onSkipToPrevious() { onStep?.invoke(-1) }
            })
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, id: Int): Int {
        startForeground(1, notification())
        if (player != null && loaded == station) return START_NOT_STICKY
        loaded = station
        session.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, name).build())
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            problem = "تطبيق تاني ماسك الصوت"
            change(RadioState.FAILED)
            stopSelf()
        } else {
            problem = null
            session.isActive = true
            tries = 0
            connect()
        }
        return START_NOT_STICKY
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("radio", "الإذاعة", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, "radio").setSmallIcon(R.drawable.ic_radio)
            .setContentTitle(name).setContentIntent(open).build()
    }

    /** The saved address, and its plain http form for units with a wrong date or old certificates. */
    private fun addresses(): List<String> = (station?.audio ?: url(this)).let { u ->
        if (u.startsWith("https://")) listOf(u, "http://" + u.removePrefix("https://")) else listOf(u)
    }

    private fun connect() {
        release()
        change(RadioState.CONNECTING)
        val address = addresses().let { it[tries % it.size] }
        val http = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
            .setUserAgent("Mozilla/5.0 (Linux; Android 10) CarLauncher")
        val levels = LevelTap().also { tap = it }
        heard = 0; since = 0
        val renderers = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
                DefaultAudioSink.Builder(context).setAudioProcessors(arrayOf(TeeAudioProcessor(levels))).build()
        }
        player = ExoPlayer.Builder(this, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(this, http)))
            .build().apply {
                setAudioAttributes(sound, false) // focus is handled above
                setWakeMode(C.WAKE_MODE_NETWORK)
                addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(now: Int) {
                        if (now == Player.STATE_READY) {
                            handler.removeCallbacksAndMessages(null)
                            tries = 0
                            problem = null
                            change(RadioState.PLAYING)
                        } else if (now == Player.STATE_ENDED) retry() // a live stream only ends when the connection drops
                    }
                    override fun onIsPlayingChanged(now: Boolean) { // the place in a live stream does not tell the time played
                        if (now) since = SystemClock.elapsedRealtime()
                        else if (since > 0) { heard += SystemClock.elapsedRealtime() - since; since = 0 }
                    }
                    override fun onPlayerError(e: PlaybackException) {
                        problem = explain(e)
                        retry()
                    }
                })
                setMediaItem(MediaItem.fromUri(address))
                playWhenReady = true
                prepare()
            }
        handler.postDelayed({
            if (state == RadioState.CONNECTING) {
                problem = "السيرفر مش بيرد"
                retry()
            }
        }, 25_000)
    }

    private fun explain(e: PlaybackException): String {
        val causes = generateSequence<Throwable>(e) { it.cause }.take(8).toList()
        val code = causes.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode
        return when {
            code != null -> "السيرفر رد بخطأ $code"
            causes.any { it is UnknownHostException } -> "الجهاز مش واصل للنت"
            causes.any { it is SSLException || it is CertificateException } -> "اتأكد من تاريخ وساعة الجهاز"
            else -> "كود المشكلة: ${e.errorCodeName.removePrefix("ERROR_CODE_")}"
        }
    }

    /** Mobile coverage comes and goes on the road, so keep trying for about two minutes. */
    private fun retry() {
        release()
        if (++tries > 10) {
            change(RadioState.FAILED)
            stopSelf()
        } else {
            change(RadioState.CONNECTING)
            handler.postDelayed({ connect() }, if (tries == 1) 300L else minOf(tries * 2000L, 15_000L))
        }
    }

    private fun release() {
        handler.removeCallbacksAndMessages(null)
        player?.release()
        player = null
    }

    private fun change(to: RadioState) {
        state = to
        session.setPlaybackState(PlaybackState.Builder()
            .setActions(PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_STOP or PlaybackState.ACTION_PLAY_PAUSE or
                PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS)
            .setState(when (to) {
                RadioState.PLAYING -> PlaybackState.STATE_PLAYING
                RadioState.CONNECTING -> PlaybackState.STATE_BUFFERING
                else -> PlaybackState.STATE_STOPPED
            }, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f).build())
        onChange?.invoke()
    }

    override fun onDestroy() {
        release()
        if (playing == this) playing = null
        audio.abandonAudioFocusRequest(focus)
        if (state != RadioState.FAILED) change(RadioState.OFF)
        session.release()
        super.onDestroy()
    }
}
