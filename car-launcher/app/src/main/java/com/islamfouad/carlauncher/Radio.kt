package com.islamfouad.carlauncher

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.MediaPlayer
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager

const val STATION = "إذاعة القرآن الكريم"
const val STATION_URL = "https://stream.radiojar.com/8s5u5tpdtwzuv"

enum class RadioState { OFF, CONNECTING, PLAYING, FAILED }

/** Plays the station, and keeps playing while another app such as Maps is open. */
class RadioService : Service() {
    companion object {
        var state = RadioState.OFF
            private set
        var onChange: (() -> Unit)? = null
        val on get() = state == RadioState.CONNECTING || state == RadioState.PLAYING

        fun url(c: Context): String =
            c.getSharedPreferences("launcher", Context.MODE_PRIVATE).getString("station", null) ?: STATION_URL

        fun toggle(c: Context) {
            val i = Intent(c, RadioService::class.java)
            if (on) c.stopService(i) else c.startForegroundService(i)
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private val audio by lazy { getSystemService(AudioManager::class.java) }
    private val sound = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val focus by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(sound)
            .setOnAudioFocusChangeListener { change ->
                when (change) {
                    AudioManager.AUDIOFOCUS_LOSS -> stopSelf() // another player took over
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> { away = true; release() } // a call
                    AudioManager.AUDIOFOCUS_GAIN -> if (away) { away = false; tries = 0; connect() }
                }
            }.build()
    }
    private lateinit var session: MediaSession
    private var player: MediaPlayer? = null
    private var tries = 0
    private var away = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        session = MediaSession(this, "radio").apply {
            setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, STATION)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "من القاهرة").build())
            setCallback(object : MediaSession.Callback() {
                override fun onPause() = stopSelf()
                override fun onStop() = stopSelf()
            })
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, id: Int): Int {
        startForeground(1, notification())
        if (player != null) return START_NOT_STICKY
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            change(RadioState.FAILED)
            stopSelf()
        } else {
            session.isActive = true
            tries = 0
            connect()
        }
        return START_NOT_STICKY
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("radio", STATION, NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, "radio").setSmallIcon(R.drawable.ic_radio)
            .setContentTitle(STATION).setContentText("من القاهرة").setContentIntent(open).build()
    }

    private fun connect() {
        release()
        change(RadioState.CONNECTING)
        try {
            player = MediaPlayer().apply {
                setAudioAttributes(sound)
                setWakeMode(this@RadioService, PowerManager.PARTIAL_WAKE_LOCK)
                setOnPreparedListener { it.start(); tries = 0; change(RadioState.PLAYING) }
                setOnErrorListener { _, _, _ -> retry(); true }
                setOnCompletionListener { retry() } // a live stream only ends when the connection drops
                setDataSource(url(this@RadioService))
                prepareAsync()
            }
        } catch (e: Exception) {
            retry()
        }
        // MediaPlayer can wait for ever on a weak connection.
        handler.postDelayed({ if (state == RadioState.CONNECTING) retry() }, 25_000)
    }

    /** Mobile coverage comes and goes on the road, so keep trying for about two minutes. */
    private fun retry() {
        release()
        if (++tries > 10) {
            change(RadioState.FAILED)
            stopSelf()
        } else {
            change(RadioState.CONNECTING)
            handler.postDelayed({ connect() }, minOf(tries * 2000L, 15_000L))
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
            .setActions(PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_STOP or PlaybackState.ACTION_PLAY_PAUSE)
            .setState(when (to) {
                RadioState.PLAYING -> PlaybackState.STATE_PLAYING
                RadioState.CONNECTING -> PlaybackState.STATE_BUFFERING
                else -> PlaybackState.STATE_STOPPED
            }, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f).build())
        onChange?.invoke()
    }

    override fun onDestroy() {
        release()
        audio.abandonAudioFocusRequest(focus)
        if (state != RadioState.FAILED) change(RadioState.OFF)
        session.release()
        super.onDestroy()
    }
}
