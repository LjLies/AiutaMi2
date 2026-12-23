// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.medical

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

/**
 * Tells the staff, aloud and in a few words, that the patient's medical information is on the phone.
 * It plays as an alarm at full volume, so it's heard even if the phone is on silent, and then puts
 * the volume back.
 */
object Announcer {
    // For the staff, so in Italian whatever the app's language; in English only if there's no Italian voice
    private val WORDS = listOf(
        Locale.ITALIAN to "Dati medici di emergenza sul telefono.",
        Locale.ENGLISH to "Emergency medical information on this phone.",
    )
    private const val STREAM = AudioManager.STREAM_ALARM
    private const val START_MS = 8_000L
    private const val SPEECH_MS = 15_000L
    private const val TONE_MS = 1_200

    suspend fun say(context: Context) {
        val audio = context.getSystemService(AudioManager::class.java)
        val sound = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        // Not into a call: it may be the one to 112
        if (audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION) return
        // Music and the navigation app's voice make way
        val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(sound).build()
        val before = audio.getStreamVolume(STREAM)
        audio.requestAudioFocus(focus)
        try {
            setVolume(audio, audio.getStreamMaxVolume(STREAM))
            if (!speak(context, sound)) beep()
        } finally {
            setVolume(audio, before)
            audio.abandonAudioFocusRequest(focus)
        }
    }

    private fun setVolume(audio: AudioManager, volume: Int) = try {
        audio.setStreamVolume(STREAM, volume, 0)
    } catch (e: SecurityException) {
        // Do Not Disturb doesn't let apps change it: it's as loud as it is
    }

    /** Whether it could be said. */
    private suspend fun speak(context: Context, sound: AudioAttributes): Boolean {
        val ready = CompletableDeferred<Boolean>()
        val said = CompletableDeferred<Boolean>()
        val tts = TextToSpeech(context.applicationContext) { ready.complete(it == TextToSpeech.SUCCESS) }
        try {
            if (withTimeoutOrNull(START_MS) { ready.await() } != true) return false
            val words = WORDS.firstOrNull { (language, _) -> tts.setLanguage(language) >= TextToSpeech.LANG_AVAILABLE }?.second ?: return false
            tts.setAudioAttributes(sound)
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) { said.complete(true) }
                @Deprecated("Still abstract")
                override fun onError(id: String?) { said.complete(false) }
                override fun onStop(id: String?, interrupted: Boolean) { said.complete(true) }
            })
            if (tts.speak(words, TextToSpeech.QUEUE_FLUSH, Bundle(), "arrival") != TextToSpeech.SUCCESS) return false
            return withTimeoutOrNull(SPEECH_MS) { said.await() } ?: false
        } finally {
            tts.shutdown()
        }
    }

    /** Without a voice, at least something to look at the phone for. */
    private suspend fun beep() {
        val tone = try {
            ToneGenerator(STREAM, ToneGenerator.MAX_VOLUME)
        } catch (e: RuntimeException) {
            return
        }
        try {
            tone.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, TONE_MS)
            delay(TONE_MS.toLong())
        } finally {
            tone.release()
        }
    }
}
