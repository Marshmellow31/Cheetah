package org.opensense.app.vehicle

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener

/** Says short warnings with the phone's own voice, like a maps app does: the music goes down for a moment. Nothing is recorded or sent. */
class Voice(private val app: Context) {
    private val sound = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(sound).build()
    private val audio = app.getSystemService(AudioManager::class.java)
    private var speech: TextToSpeech? = null; private var ready = false; private val waiting = ArrayDeque<String>(); private var number = 0
    /** What was asked for last, for the tests. */
    var last: String? = null; private set

    fun say(text: String) {
        last = text
        // Not while somebody is on the phone.
        if (audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION) return
        if (ready) speak(text) else { while (waiting.size > 2) waiting.removeFirst(); waiting += text }
        if (speech == null) speech = runCatching { TextToSpeech(app) { status -> if (status == TextToSpeech.SUCCESS) begin() else close() } }.getOrNull()
    }
    private fun begin() { val voice = speech ?: return
        voice.setAudioAttributes(sound)
        voice.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) { if (!voice.isSpeaking) audio.abandonAudioFocusRequest(focus) }
            @Deprecated("Android still asks for it") override fun onError(id: String?) { audio.abandonAudioFocusRequest(focus) }
        })
        ready = true; while (waiting.isNotEmpty()) speak(waiting.removeFirst())
    }
    private fun speak(text: String) { audio.requestAudioFocus(focus); speech?.speak(text, TextToSpeech.QUEUE_ADD, null, "${number++}") }
    /** Lets go of the voice at the end of a drive. */
    fun close() { ready = false; waiting.clear(); speech?.shutdown(); speech = null; audio.abandonAudioFocusRequest(focus) }
}
