package com.kenznguyen.btcchart.notification

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import com.kenznguyen.btcchart.R

/**
 * Plays the short soft chime in-app. The alert channel carries no sound: the system notification
 * player on some devices never started playback for the channel sound, even though the popup and
 * vibration worked, so the chime is owned by the app itself.
 */
internal object AlertSound {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null

    fun play(context: Context) {
        val appContext = context.applicationContext
        mainHandler.post {
            player?.release()
            val next = MediaPlayer.create(appContext, R.raw.alert_beep) ?: return@post
            next.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            next.setOnCompletionListener {
                it.release()
                if (player === it) player = null
            }
            player = next
            next.start()
        }
    }
}
