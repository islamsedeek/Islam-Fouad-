package com.islamfouad.carlauncher

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.service.notification.NotificationListenerService
import android.view.KeyEvent

/** Empty on purpose: Android shares the current song only with an app that has this permission. */
class MediaAccess : NotificationListenerService()

class Media(private val context: Context, private val changed: () -> Unit) {
    private val sessions = context.getSystemService(MediaSessionManager::class.java)
    private val audio = context.getSystemService(AudioManager::class.java)
    private var controller: MediaController? = null
    private val listener = MediaSessionManager.OnActiveSessionsChangedListener { pick(it.orEmpty()) }
    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = changed()
        override fun onPlaybackStateChanged(state: PlaybackState?) = changed()
        override fun onSessionDestroyed() { follow(null); changed() }
    }

    var allowed = false
        private set
    val title: String? get() = text(MediaMetadata.METADATA_KEY_TITLE)
    val artist: String? get() = text(MediaMetadata.METADATA_KEY_ARTIST)
    val art: Bitmap?
        get() = controller?.metadata?.run {
            getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: getBitmap(MediaMetadata.METADATA_KEY_ART)
        }
    val playing: Boolean
        get() = if (controller != null) controller?.playbackState?.state == PlaybackState.STATE_PLAYING
        else audio.isMusicActive

    private fun text(key: String) = controller?.metadata?.getString(key)?.takeIf { it.isNotBlank() }

    fun start() {
        val me = ComponentName(context, MediaAccess::class.java)
        allowed = try {
            sessions.addOnActiveSessionsChangedListener(listener, me)
            pick(sessions.getActiveSessions(me))
            true
        } catch (e: SecurityException) {
            false
        }
        changed()
    }

    fun stop() {
        sessions.removeOnActiveSessionsChangedListener(listener)
        follow(null)
    }

    private fun pick(list: List<MediaController>) {
        follow(list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list.firstOrNull())
        changed()
    }

    private fun follow(next: MediaController?) {
        controller?.unregisterCallback(callback)
        controller = next
        next?.registerCallback(callback)
    }

    /** Media keys work with every player, with or without the permission. */
    fun press(key: Int) {
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
    }
}
