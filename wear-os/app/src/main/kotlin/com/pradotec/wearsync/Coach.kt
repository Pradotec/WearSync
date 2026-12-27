package com.pradotec.wearsync

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import com.pradotec.wearsync.bluetooth.LinkLog
import com.pradotec.wearsync.health.Split
import java.util.Locale

/** Speaks during a workout, with the voice installed on the watch, if it has one. */
class Coach(private val context: Context) {
    private var engine: TextToSpeech? = null
    private var ready = false
    private var waiting: String? = null

    fun say(split: Split) {
        val seconds = split.activeMs / 1_000
        say(context.getString(R.string.spoken_split, split.number * split.metres / 1_000, seconds / 60, seconds % 60))
    }

    fun say(text: String) {
        if (ready) return speak(text)
        waiting = text
        if (engine == null) engine = TextToSpeech(context, ::onReady)
    }

    fun stop() {
        engine?.shutdown()
        engine = null
        ready = false
    }

    private fun onReady(status: Int) {
        // Without any voice, this comes before the constructor has even returned.
        val voice = engine
        if (status != TextToSpeech.SUCCESS || voice == null || voice.setLanguage(Locale.getDefault()) < TextToSpeech.LANG_AVAILABLE) {
            LinkLog.add("no voice on this watch")
            return
        }
        // Over the music, which gets quieter meanwhile.
        voice.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        ready = true
        waiting?.let(::speak)
        waiting = null
    }

    private fun speak(text: String) {
        LinkLog.add("workout: spoken")
        engine?.speak(text, TextToSpeech.QUEUE_ADD, null, "coach")
    }

    companion object {
        fun hasVoice(context: Context) = context.packageManager.queryIntentServices(Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE), 0).isNotEmpty()
    }
}
