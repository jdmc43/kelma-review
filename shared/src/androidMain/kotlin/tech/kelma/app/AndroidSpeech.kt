package tech.kelma.app

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * The phone's text-to-speech engine for `{{tts}}` on cards. The app installs it once with its context;
 * a request made before the engine is ready is spoken when it becomes ready.
 */
object KelmaAndroidSpeech {
    private var engine: TextToSpeech? = null
    private var ready = false
    private var pending: SpeechRequest? = null

    /** Starts the engine; call from the activity (later calls are ignored). */
    fun install(context: Context) {
        if (engine != null) return
        engine = TextToSpeech(context.applicationContext) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (ready) pending?.let(::speak)
            pending = null
        }
    }

    internal fun speak(request: SpeechRequest) {
        val tts = engine ?: return
        if (!ready) {
            pending = request
            return
        }
        tts.language = Locale.forLanguageTag(request.languageTag)
        tts.setSpeechRate(request.speed.toFloat())
        tts.speak(request.text, TextToSpeech.QUEUE_FLUSH, null, "kelma-card-speech")
    }

    internal fun stop() {
        pending = null
        engine?.stop()
    }
}
