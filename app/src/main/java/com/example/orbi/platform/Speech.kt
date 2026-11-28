package com.example.orbi.platform

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.example.orbi.core.Lang
import com.example.orbi.core.VoiceText
import java.util.Locale

/**
 * Hardened Android SpeechRecognizer wrapper:
 * - Captures up to 5 recognition candidates for Tap-a-Word corrections.
 * - Guards against premature stopListening() before onReadyForSpeech() fires (which causes Error 11).
 * - Automatically retries once after a brief 280ms reconnect delay when Android's Speech service
 *   disconnects on cold bind (ERROR_SERVER_DISCONNECTED = 11, ERROR_RECOGNIZER_BUSY = 8, ERROR_CLIENT = 5).
 */
class VoiceListener(private val ctx: Context, private val cb: Callback) {
    interface Callback {
        fun onReady() {}
        fun onPartial(text: String)
        fun onFinal(text: String) {}
        fun onFinalCandidates(candidates: List<String>) {
            onFinal(candidates.firstOrNull().orEmpty())
        }
        fun onError(message: String)
        fun onLevel(rms: Float) {}
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var readyForSpeech: Boolean = false
    private var startedAtMs: Long = 0L
    private var retryCount: Int = 0
    private var lastLang: Lang = Lang.EN
    private var lastFastSilence: Boolean = false
    private var isActive: Boolean = false
    private var pendingRetryRunnable: Runnable? = null

    val available: Boolean get() = SpeechRecognizer.isRecognitionAvailable(ctx)

    fun start(lang: Lang, fastSilence: Boolean = false) {
        cancelPendingRetry()
        lastLang = lang
        lastFastSilence = fastSilence
        retryCount = 0
        isActive = true
        startInternal(lang, fastSilence)
    }

    private fun startInternal(lang: Lang, fastSilence: Boolean) {
        destroyRecognizer()
        readyForSpeech = false
        startedAtMs = SystemClock.elapsedRealtime()

        val r = SpeechRecognizer.createSpeechRecognizer(ctx)
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                if (!isActive) return
                readyForSpeech = true
                cb.onReady()
            }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {
                if (isActive) cb.onLevel(rmsdB)
            }
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
            override fun onPartialResults(partialResults: Bundle?) {
                if (!isActive) return
                allCandidates(partialResults).firstOrNull()?.let(cb::onPartial)
            }
            override fun onResults(results: Bundle?) {
                if (!isActive) return
                isActive = false
                readyForSpeech = false
                cb.onFinalCandidates(allCandidates(results))
            }
            override fun onError(error: Int) {
                if (!isActive) return
                // Auto-recover silently from transient Android 12+ service disconnect / busy races (Error 11, 8, 5)
                val transient = error == ERROR_SERVER_DISCONNECTED_CODE ||
                    error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                    error == SpeechRecognizer.ERROR_CLIENT
                if (transient && retryCount < 1) {
                    retryCount++
                    destroyRecognizer()
                    val retry = Runnable {
                        if (isActive) startInternal(lastLang, lastFastSilence)
                    }
                    pendingRetryRunnable = retry
                    mainHandler.postDelayed(retry, 280L)
                    return
                }

                isActive = false
                readyForSpeech = false
                cb.onError(
                    when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                            lang.t("Didn't catch that. Try again.", "En saanut selvää. Yritä uudelleen.")
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                            lang.t("Orbi needs microphone permission.", "Orbi tarvitsee mikrofonin luvan.")
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                            lang.t("Speech recognition needs a network connection.", "Puheentunnistus tarvitsee verkkoyhteyden.")
                        ERROR_SERVER_DISCONNECTED_CODE ->
                            lang.t("Speech service disconnected (11). Tap mic to try again.", "Puhepalvelu katkesi (11). Napauta mikrofonia uudelleen.")
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
                            lang.t("Speech recognizer is busy. Wait a moment and try again.", "Puheentunnistus on varattu. Yritä hetken päästä.")
                        else -> lang.t("Speech error ($error).", "Puheentunnistuksen virhe ($error).")
                    }
                )
            }
        })

        val silenceMs = if (fastSilence) 1600L else 4000L
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang.speechTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, silenceMs)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, silenceMs)
        }
        runCatching { r.startListening(intent) }.onFailure {
            isActive = false
            cb.onError(lang.t("Could not start microphone.", "Mikrofonia ei voitu käynnistää."))
        }
    }

    /**
     * Gracefully stops listening so final results are returned.
     * Ignores premature stop requests fired before onReadyForSpeech() to prevent Android Error 11.
     */
    fun stop() {
        if (!isActive) return
        val elapsed = SystemClock.elapsedRealtime() - startedAtMs
        if (!readyForSpeech && elapsed < 650L) {
            // Recognizer is still binding; let it finish binding & auto-stop on silence instead of crashing with Error 11
            return
        }
        runCatching { recognizer?.stopListening() }
    }

    fun cancel() {
        isActive = false
        readyForSpeech = false
        cancelPendingRetry()
        destroyRecognizer()
    }

    private fun cancelPendingRetry() {
        pendingRetryRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingRetryRunnable = null
    }

    private fun destroyRecognizer() {
        runCatching {
            recognizer?.cancel()
            recognizer?.destroy()
        }
        recognizer = null
    }

    private fun allCandidates(bundle: Bundle?): List<String> =
        bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.distinct()
            .orEmpty()

    private companion object {
        const val ERROR_SERVER_DISCONNECTED_CODE = 11
    }
}

class VoiceSpeaker(ctx: Context, private val onSpeaking: (Boolean) -> Unit) {
    private var ready = false
    private var pending: Pair<String, Lang>? = null
    private var rate = 1.0f

    private val tts: TextToSpeech = TextToSpeech(ctx.applicationContext) { status ->
        ready = status == TextToSpeech.SUCCESS
        if (ready) {
            pending?.let { (text, lang) -> speak(text, lang, rate) }
        }
        pending = null
    }

    init {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = onSpeaking(true)
            override fun onDone(utteranceId: String?) {
                if (utteranceId == LAST) onSpeaking(false)
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) = onSpeaking(false)
        })
    }

    fun speak(text: String, lang: Lang, rate: Float) {
        this.rate = rate
        if (!ready) {
            pending = text to lang
            return
        }
        tts.language = if (lang == Lang.FI) Locale("fi", "FI") else Locale.UK
        tts.setSpeechRate(rate)
        val sentences = VoiceText.sentences(text)
        if (sentences.isEmpty()) {
            onSpeaking(false)
            return
        }
        sentences.forEachIndexed { i, sentence ->
            val mode = if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val utteranceId = if (i == sentences.lastIndex) LAST else "orbi_$i"
            tts.speak(sentence, mode, null, utteranceId)
        }
    }

    fun stop() {
        runCatching { tts.stop() }
        onSpeaking(false)
    }

    fun shutdown() {
        runCatching { tts.shutdown() }
    }

    private companion object {
        const val LAST = "orbi_last"
    }
}
