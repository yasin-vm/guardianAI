package com.guardianai.app.sync

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Plays a looping alarm sound on AudioAttributes.USAGE_ALARM so SOS alerts
 * remain audible even when the parent device is set to Silent or Vibrate.
 */
object SosAlarmPlayer {
    private const val TAG = "GuardianSosAlarm"
    private val lock = Any()
    private var mediaPlayer: MediaPlayer? = null
    private val _alarmActive = MutableStateFlow(false)
    val alarmActive: StateFlow<Boolean> = _alarmActive.asStateFlow()

    fun start(context: Context) {
        synchronized(lock) {
            if (mediaPlayer?.isPlaying == true) {
                _alarmActive.value = true
                return
            }
            stopLocked()
            val alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ?: return
            try {
                val player = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build(),
                    )
                    setDataSource(context.applicationContext, alarmUri)
                    isLooping = true
                    prepare()
                    start()
                }
                mediaPlayer = player
                _alarmActive.value = true
            } catch (error: Exception) {
                Log.w(TAG, "Unable to start SOS alarm playback: ${error.message}")
                stopLocked()
            }
        }
    }

    fun stop() {
        synchronized(lock) {
            stopLocked()
        }
    }

    private fun stopLocked() {
        try {
            mediaPlayer?.let { player ->
                if (player.isPlaying) player.stop()
                player.reset()
                player.release()
            }
        } catch (_: IllegalStateException) {
            // Best-effort cleanup if the player was already released.
        } finally {
            mediaPlayer = null
            _alarmActive.value = false
        }
    }
}
