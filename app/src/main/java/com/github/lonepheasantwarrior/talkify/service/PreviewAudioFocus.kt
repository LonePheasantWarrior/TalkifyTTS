package com.github.lonepheasantwarrior.talkify.service

import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import com.github.lonepheasantwarrior.talkify.TalkifyAppHolder

/** 两种应用内试听使用同一焦点策略；过期的失焦回调不能停止下一场试听。 */
internal class PreviewAudioFocus(private val onLoss: () -> Unit) {
    private var abandon: (() -> Unit)? = null
    private var owner: AudioManager.OnAudioFocusChangeListener? = null

    @Synchronized
    @Suppress("DEPRECATION")
    fun acquire(): Boolean {
        release()
        val manager = TalkifyAppHolder.getContext()?.getSystemService(AudioManager::class.java)
            ?: return true
        val listener = object : AudioManager.OnAudioFocusChangeListener {
            override fun onAudioFocusChange(change: Int) {
                if (change == AudioManager.AUDIOFOCUS_LOSS && synchronized(this@PreviewAudioFocus) { owner === this }) {
                    onLoss()
                }
            }
        }
        val gain = AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val request = AudioFocusRequest.Builder(gain)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setOnAudioFocusChangeListener(listener)
                .build()
            if (manager.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false
            abandon = { manager.abandonAudioFocusRequest(request) }
        } else {
            val result = manager.requestAudioFocus(listener, AudioManager.STREAM_MUSIC, gain)
            if (result != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false
            abandon = { manager.abandonAudioFocus(listener) }
        }
        owner = listener
        return true
    }

    @Synchronized
    fun release() {
        owner = null
        val previous = abandon
        abandon = null
        previous?.invoke()
    }
}
