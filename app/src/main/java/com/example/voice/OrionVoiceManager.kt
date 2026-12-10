package com.example.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

enum class VoiceEngineMode {
    IDLE,
    LISTENING,
    SPEAKING,
    ERROR
}

data class VoiceUiState(
    val mode: VoiceEngineMode = VoiceEngineMode.IDLE,
    val partialTranscript: String = "",
    val isTtsReady: Boolean = false,
    val statusMessage: String = "Voice Engine Standby"
)

/**
 * Modular Android-native Voice System (Section 10):
 * - Speech recognition via Android SpeechRecognizer
 * - Interruptible Text-to-Speech via Android TextToSpeech
 * - Reactive Listening / Speaking state telemetry
 */
class OrionVoiceManager(
    private val context: Context,
    private val onFinalTranscript: (String) -> Unit
) {
    private val _state = MutableStateFlow(VoiceUiState())
    val state: StateFlow<VoiceUiState> = _state.asStateFlow()

    private var speechRecognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null
    private var speechRate: Float = 1.0f
    private var pitch: Float = 1.0f

    init {
        initTextToSpeech()
    }

    private fun initTextToSpeech() {
        try {
            textToSpeech = TextToSpeech(context.applicationContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    textToSpeech?.language = Locale.US
                    textToSpeech?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            _state.value = _state.value.copy(
                                mode = VoiceEngineMode.SPEAKING,
                                statusMessage = "Speaking response (tap orb or mic to interrupt)…"
                            )
                        }

                        override fun onDone(utteranceId: String?) {
                            _state.value = _state.value.copy(
                                mode = VoiceEngineMode.IDLE,
                                statusMessage = "Voice synthesis complete"
                            )
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            _state.value = _state.value.copy(
                                mode = VoiceEngineMode.IDLE,
                                statusMessage = "TTS playback error"
                            )
                        }
                    })
                    _state.value = _state.value.copy(isTtsReady = true)
                }
            }
        } catch (_: Exception) {
            _state.value = _state.value.copy(isTtsReady = false)
        }
    }

    fun updateVoiceParameters(rate: Float, pitchValue: Float) {
        speechRate = rate.coerceIn(0.5f, 2.0f)
        pitch = pitchValue.coerceIn(0.5f, 2.0f)
        textToSpeech?.setSpeechRate(speechRate)
        textToSpeech?.setPitch(pitch)
    }

    fun startListening() {
        // Interrupt TTS if currently speaking
        stopSpeaking()

        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            _state.value = _state.value.copy(
                mode = VoiceEngineMode.ERROR,
                statusMessage = "SpeechRecognizer service is not installed on this device/container."
            )
            return
        }

        try {
            if (speechRecognizer == null) {
                speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
                    setRecognitionListener(object : RecognitionListener {
                        override fun onReadyForSpeech(params: Bundle?) {
                            _state.value = _state.value.copy(
                                mode = VoiceEngineMode.LISTENING,
                                partialTranscript = "",
                                statusMessage = "Listening for voice command…"
                            )
                        }

                        override fun onBeginningOfSpeech() {}
                        override fun onRmsChanged(rmsdB: Float) {}
                        override fun onBufferReceived(buffer: ByteArray?) {}

                        override fun onEndOfSpeech() {
                            _state.value = _state.value.copy(
                                statusMessage = "Processing speech transcript…"
                            )
                        }

                        override fun onError(error: Int) {
                            _state.value = _state.value.copy(
                                mode = VoiceEngineMode.IDLE,
                                statusMessage = "Voice capture ended (code $error)."
                            )
                        }

                        override fun onResults(results: Bundle?) {
                            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            val transcript = matches?.firstOrNull().orEmpty().trim()
                            _state.value = _state.value.copy(
                                mode = VoiceEngineMode.IDLE,
                                partialTranscript = transcript,
                                statusMessage = if (transcript.isNotEmpty()) "Captured: \"$transcript\"" else "No speech detected"
                            )
                            if (transcript.isNotEmpty()) {
                                onFinalTranscript(transcript)
                            }
                        }

                        override fun onPartialResults(partialResults: Bundle?) {
                            val partial = partialResults
                                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                                ?.firstOrNull()
                                .orEmpty()
                            if (partial.isNotBlank()) {
                                _state.value = _state.value.copy(partialTranscript = partial)
                            }
                        }

                        override fun onEvent(eventType: Int, params: Bundle?) {}
                    })
                }
            }

            val recognizerIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            }
            speechRecognizer?.startListening(recognizerIntent)
        } catch (e: Exception) {
            _state.value = _state.value.copy(
                mode = VoiceEngineMode.ERROR,
                statusMessage = "Voice start failed: ${e.localizedMessage}"
            )
        }
    }

    fun stopListening() {
        try {
            speechRecognizer?.stopListening()
        } catch (_: Exception) {
        }
        _state.value = _state.value.copy(
            mode = VoiceEngineMode.IDLE,
            statusMessage = "Voice capture stopped"
        )
    }

    fun speakResponse(text: String) {
        val cleanText = text
            .replace("`", "")
            .replace("[SAMPLE RESPONSE", "Sample response")
            .take(600)
        if (cleanText.isBlank()) return
        try {
            textToSpeech?.setSpeechRate(speechRate)
            textToSpeech?.setPitch(pitch)
            textToSpeech?.speak(
                cleanText,
                TextToSpeech.QUEUE_FLUSH,
                null,
                UUID.randomUUID().toString()
            )
        } catch (_: Exception) {
        }
    }

    fun stopSpeaking() {
        try {
            if (textToSpeech?.isSpeaking == true) {
                textToSpeech?.stop()
            }
        } catch (_: Exception) {
        }
        if (_state.value.mode == VoiceEngineMode.SPEAKING) {
            _state.value = _state.value.copy(
                mode = VoiceEngineMode.IDLE,
                statusMessage = "Voice output interrupted"
            )
        }
    }

    fun shutdown() {
        try {
            speechRecognizer?.destroy()
            speechRecognizer = null
            textToSpeech?.stop()
            textToSpeech?.shutdown()
            textToSpeech = null
        } catch (_: Exception) {
        }
    }
}
