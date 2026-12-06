package com.nextgentool.nudgy.ai

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Sprint 3-4 — implements [VoiceInput]: the chat's mic is a brain-dump
 * session (continuous listening), and the restart loop must be testable
 * without a real SpeechRecognizer. The recognizer error is reported as
 * a [VoiceInputError] KIND (not a message string): the session
 * restarts on silence (NO_MATCH) and ends on anything else.
 */
class VoiceAssistantManager(private val context: Context) : TextToSpeech.OnInitListener, ReplySoundPlayer, VoiceInput {
    private var tts: TextToSpeech? = null
    private var isTtsInitialized = false
    private var speechRecognizer: SpeechRecognizer? = null

    private val _isListening = MutableStateFlow(false)
    override val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _recognizedText = MutableStateFlow<String?>(null)
    val recognizedText: StateFlow<String?> = _recognizedText.asStateFlow()

    init {
        try {
            tts = TextToSpeech(context.applicationContext, this)
        } catch (e: Exception) {
            Log.w(TAG, "TTS initialization failed: ${e.message}")
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            isTtsInitialized = true
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    _isSpeaking.value = true
                }

                override fun onDone(utteranceId: String?) {
                    _isSpeaking.value = false
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    _isSpeaking.value = false
                }
            })
        }
    }

    /**
     * Start Speech Recognition (English-only by default; the caller
     * passes the language — "bn-BD" from the S3-7 toggle).
     *
     * One utterance per start: the recognizer stops after the result
     * (or the error). The caller restarts it for continuous listening
     * (the brain-dump session in ChatViewModel). Exactly one of
     * [onResult] / [onError] fires per start.
     */
    override fun startListening(
        languageCode: String,
        onResult: (String) -> Unit,
        onError: (VoiceInputError) -> Unit
    ) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post {
                startListening(languageCode, onResult, onError)
            }
            return
        }

        stopSpeaking()
        try {
            tts?.stop()
        } catch (e: Exception) {
            Log.d(TAG, "TTS stop: ${e.message}")
        }

        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onError(VoiceInputError.OTHER)
            return
        }

        speechRecognizer?.destroy()
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    _isListening.value = true
                }

                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {
                    _isListening.value = false
                }

                override fun onError(error: Int) {
                    _isListening.value = false
                    // Sprint 3-4 — the kind, not the message: the
                    // brain-dump loop restarts on silence and ends on
                    // anything else. The user-facing wording lives in
                    // the caller (ChatViewModel), in the dump's
                    // language — never an English string matched here.
                    val kind = when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> VoiceInputError.NO_MATCH
                        SpeechRecognizer.ERROR_NETWORK,
                        SpeechRecognizer.ERROR_SERVER -> VoiceInputError.NETWORK
                        else -> VoiceInputError.OTHER
                    }
                    Log.d(TAG, "Speech recognition error code: $error")
                    onError(kind)
                }

                override fun onResults(results: Bundle?) {
                    _isListening.value = false
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val text = matches?.firstOrNull()
                    if (!text.isNullOrBlank()) {
                        _recognizedText.value = text
                        onResult(text)
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageCode)
            // A10 — the recognizer prompt follows the listening
            // language: a bn-BD session shows a Bengali prompt in the
            // system recognizer UI instead of the English one.
            putExtra(
                RecognizerIntent.EXTRA_PROMPT,
                if (languageCode.substringBefore('-') == "bn") "Nudgy-কে বলো…" else "Speak to Nudgy..."
            )
        }

        try {
            speechRecognizer?.startListening(intent)
        } catch (e: Exception) {
            _isListening.value = false
            onError(VoiceInputError.OTHER)
        }
    }

    override fun stopListening() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post {
                stopListening()
            }
            return
        }

        try {
            speechRecognizer?.stopListening()
        } catch (e: Exception) {
            Log.d(TAG, "Stop listening error: ${e.message}")
        } finally {
            _isListening.value = false
        }
    }

    /**
     * A10 — whether this phone's recognizer supports [languageCode].
     * Asks the platform ([RecognizerIntent.ACTION_GET_LANGUAGE_DETAILS],
     * an ordered broadcast returning EXTRA_SUPPORTED_LANGUAGES). The
     * answer is tri-state: true / false / null when the broadcast
     * never answers — a [LANGUAGE_CHECK_TIMEOUT_MS] guard answers
     * null so the caller fails OPEN and listens anyway; the mic never
     * waits on this check. [onResult] fires exactly once, on the main
     * thread (the broadcast result and the timeout both post there).
     * The A5 gate ([SpeechRecognizer.isRecognitionAvailable]) is a
     * separate, earlier step and is untouched by this check.
     */
    override fun checkLanguageSupported(languageCode: String, onResult: (Boolean?) -> Unit) {
        val handler = Handler(Looper.getMainLooper())
        val answered = AtomicBoolean(false)
        val timeout = Runnable {
            if (answered.compareAndSet(false, true)) onResult(null)
        }
        handler.postDelayed(timeout, LANGUAGE_CHECK_TIMEOUT_MS)
        try {
            context.applicationContext.sendOrderedBroadcast(
                Intent(RecognizerIntent.ACTION_GET_LANGUAGE_DETAILS),
                null,
                object : BroadcastReceiver() {
                    override fun onReceive(context: Context?, intent: Intent?) {
                        handler.removeCallbacks(timeout)
                        if (!answered.compareAndSet(false, true)) return
                        val supported = getResultExtras(true)
                            ?.getStringArrayList(RecognizerIntent.EXTRA_SUPPORTED_LANGUAGES)
                        // No extras at all means the recognizer said
                        // nothing usable — unknown, not "unsupported".
                        onResult(supported?.let { isLanguageSupported(it, languageCode) })
                    }
                },
                null,
                Activity.RESULT_OK,
                null,
                null
            )
        } catch (e: Exception) {
            Log.d(TAG, "Language-details check failed: ${e.message}")
            handler.removeCallbacks(timeout)
            if (answered.compareAndSet(false, true)) onResult(null)
        }
    }

    /**
     * Speak a response in [languageCode] (BCP 47, "en-US" default).
     * A10 — the locale is no longer hardcoded US English: a future
     * caller speaking Bengali gets a Bengali voice instead of a US
     * English voice mispronouncing it. Still dormant: nothing on the
     * chat path calls this (S3-0), so the chat never reads replies
     * aloud; the fallback rule below is unchanged.
     */
    fun speak(text: String, languageCode: String = "en-US") {
        if (!isTtsInitialized || tts == null) return

        val available = tts?.setLanguage(localeForVoiceLanguage(languageCode))
        if (available == TextToSpeech.LANG_MISSING_DATA || available == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts?.language = Locale.US
        }

        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "nudgy_speech_${System.currentTimeMillis()}")
    }

    /**
     * Short reply sound for chat text replies (PR #35): the system default
     * notification sound, played once. It runs on the notification stream,
     * so silent / Do Not Disturb are respected, and a ~1-second ting can
     * never linger in the background the way TTS did. Never throws.
     */
    override fun playReplySound() {
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            RingtoneManager.getRingtone(context.applicationContext, uri)?.play()
        } catch (e: Exception) {
            Log.w(TAG, "Could not play chat reply sound", e)
        }
    }

    fun stopSpeaking() {
        if (tts?.isSpeaking == true) {
            tts?.stop()
        }
        _isSpeaking.value = false
    }

    fun destroy() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post { destroy() }
            return
        }
        try {
            speechRecognizer?.destroy()
        } catch (e: Exception) {
            Log.d(TAG, "SpeechRecognizer destroy error: ${e.message}")
        }
        speechRecognizer = null
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (e: Exception) {
            Log.d(TAG, "TTS shutdown error: ${e.message}")
        }
        tts = null
    }

    companion object {
        private const val TAG = "VoiceAssistant"

        /**
         * A10 — how long the language-details broadcast may take before
         * the check answers "unknown" (fail open). The recognizer
         * answers in milliseconds on a healthy phone; two seconds is
         * ample, and the mic must never visibly wait on this check.
         */
        private const val LANGUAGE_CHECK_TIMEOUT_MS = 2_000L

        /**
         * A10 — the TTS locale for a voice [languageCode] (BCP 47).
         * [Locale.forLanguageTag] parses "bn-BD" correctly; the
         * `Locale(code)` constructor does not. Pure, unit-tested.
         */
        internal fun localeForVoiceLanguage(languageCode: String): Locale =
            Locale.forLanguageTag(languageCode)

        /**
         * A10 — is [languageCode] in the recognizer's [supported]
         * list? An exact tag match wins; otherwise the base language
         * covers it ("bn" covers "bn-BD", "en" covers "en-US") —
         * recognizers vary in how specific their tags are. Pure,
         * unit-tested.
         */
        internal fun isLanguageSupported(supported: List<String>, languageCode: String): Boolean {
            if (languageCode in supported) return true
            val base = languageCode.substringBefore('-')
            return supported.any { it.substringBefore('-') == base }
        }
    }
}
