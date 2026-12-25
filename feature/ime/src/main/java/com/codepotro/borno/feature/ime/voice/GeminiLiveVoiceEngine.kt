package com.codepotro.borno.feature.ime.voice

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.codepotro.borno.feature.ime.ai.ImeAppCheckHelper
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AudioTranscriptionConfig
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.InlineData
import com.google.firebase.ai.type.LiveServerContent
import com.google.firebase.ai.type.LiveServerGoAway
import com.google.firebase.ai.type.LiveServerSetupComplete
import com.google.firebase.ai.type.LiveSession
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.liveGenerationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.util.Locale
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Real-time voice typing engine backed by the Gemini Live API via Firebase AI Logic.
 *
 * Captures 16 kHz mono 16-bit PCM microphone audio, streams it over a LiveSession WebSocket,
 * and emits incremental input audio transcriptions directly to the keyboard editor. Includes
 * automatic model failover (PRIMARY -> FALLBACK) on both connect() and setup/first-frame
 * server channel closures, and hands off cleanly to system speech recognition if Live cannot run.
 */
@OptIn(PublicPreviewAPI::class)
class GeminiLiveVoiceEngine(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow<VoiceInputState>(VoiceInputState.Idle)
    val state: StateFlow<VoiceInputState> = _state.asStateFlow()

    var onPartialResult: ((String) -> Unit)? = null
    var onFinalResult: ((String) -> Unit)? = null
    var onSpeechDismissed: (() -> Unit)? = null

    /**
     * Invoked on the Main thread if Gemini Live fails before emitting any transcript.
     * Return true if the caller took over with a fallback voice recognizer (e.g., SpeechRecognizer).
     */
    var onFallbackToSystemSpeech: ((String) -> Boolean)? = null

    @Volatile
    private var isActiveSession = false

    @Volatile
    private var activeSession: LiveSession? = null

    @Volatile
    private var audioRecord: AudioRecord? = null

    private var sessionJob: Job? = null
    private var errorResetRunnable: Runnable? = null

    private val transcriptLock = Any()
    private val currentTurnTranscript = StringBuilder()

    val isListening: Boolean
        get() = isActiveSession

    fun start(layoutLanguage: String) {
        stopInternal(emitDismiss = false, resetToIdle = false)
        cancelErrorReset()

        isActiveSession = true
        _state.value = VoiceInputState.Listening("Connecting...")

        sessionJob = scope.launch {
            var reconnectAttempts = 0
            var triedFallbackModel = false
            var hasReceivedTranscript = false
            var currentModelName = PRIMARY_MODEL
            var includeSystemInstruction = true
            var handedOffToFallback = false

            while (isActive && isActiveSession) {
                var goAwayReceived = false
                try {
                    ensureFirebaseInitialized()
                    val session = connectModel(
                        modelName = currentModelName,
                        layoutLanguage = layoutLanguage,
                        includeSystemInstruction = includeSystemInstruction
                    )
                    activeSession = session

                    if (!isActive || !isActiveSession) {
                        safeClose(session)
                        break
                    }

                    reconnectAttempts = 0
                    _state.value = VoiceInputState.Listening("Speak now")

                    val audioJob = launch(Dispatchers.IO) {
                        streamMicrophoneAudio(session)
                    }

                    try {
                        session.receive().collect { message ->
                            if (!isActiveSession) return@collect
                            when (message) {
                                is LiveServerSetupComplete -> {
                                    _state.value = VoiceInputState.Listening("Speak now")
                                }
                                is LiveServerContent -> {
                                    val chunk = message.inputTranscription?.text
                                    if (!chunk.isNullOrEmpty()) {
                                        hasReceivedTranscript = true
                                        val partialText = appendTranscriptChunk(chunk)
                                        if (partialText.isNotEmpty()) {
                                            postOnMain {
                                                if (isActiveSession) {
                                                    onPartialResult?.invoke(partialText)
                                                }
                                            }
                                        }
                                    }
                                    if (message.turnComplete || message.generationComplete || message.interrupted) {
                                        finalizeCurrentTurn()
                                    }
                                }
                                is LiveServerGoAway -> {
                                    Log.w(TAG, "Gemini Live server requested reconnect (GoAway)")
                                    goAwayReceived = true
                                }
                                else -> {
                                    // Ignore model audio/tool frames for pure dictation.
                                }
                            }
                            if (goAwayReceived) {
                                throw GoAwayReconnectException()
                            }
                        }
                    } finally {
                        audioJob.cancel()
                        stopAudioRecord()
                        safeClose(session)
                        activeSession = null
                    }

                    if (!isActiveSession) break
                    finalizeCurrentTurn()
                    break
                } catch (_: GoAwayReconnectException) {
                    finalizeCurrentTurn()
                    if (!isActiveSession) break
                    reconnectAttempts++
                    if (reconnectAttempts > MAX_RECONNECT_ATTEMPTS) {
                        showErrorAndStop("Gemini Live session ended. Tap mic to continue.")
                        break
                    }
                    _state.value = VoiceInputState.Listening("Reconnecting...")
                } catch (e: TimeoutCancellationException) {
                    currentCoroutineContext().ensureActive()
                    if (!isActiveSession) break
                    if (!triedFallbackModel) {
                        Log.w(TAG, "Live model $currentModelName timed out; retrying with $FALLBACK_MODEL", e)
                        triedFallbackModel = true
                        currentModelName = FALLBACK_MODEL
                        _state.value = VoiceInputState.Listening("Retrying...")
                        continue
                    }
                    Log.e(TAG, "Gemini Live connection timed out", e)
                    if (!hasReceivedTranscript && trySystemSpeechFallback("Gemini Live timed out. Using device voice.")) {
                        handedOffToFallback = true
                        break
                    }
                    showErrorAndStop("Gemini Live timed out. Check your connection.")
                    break
                } catch (e: CancellationException) {
                    throw e
                } catch (e: SecurityException) {
                    Log.e(TAG, "Microphone permission denied", e)
                    showErrorAndStop("Microphone permission required")
                    break
                } catch (e: Exception) {
                    if (!isActiveSession) break

                    // If the server closed the WebSocket right after connect/setup before any transcript,
                    // fail over to the fallback Live model first (and without extra setup instructions if needed).
                    if (!hasReceivedTranscript && !triedFallbackModel && isFailoverEligible(e)) {
                        Log.w(TAG, "Live model $currentModelName failed (${e.message}); trying $FALLBACK_MODEL", e)
                        triedFallbackModel = true
                        currentModelName = FALLBACK_MODEL
                        includeSystemInstruction = !isChannelClosedError(e)
                        _state.value = VoiceInputState.Listening("Switching model...")
                        continue
                    }

                    Log.e(TAG, "Gemini Live voice typing failed", e)
                    val friendly = friendlyErrorMessage(e)
                    if (!hasReceivedTranscript && trySystemSpeechFallback(friendly)) {
                        handedOffToFallback = true
                        break
                    }
                    showErrorAndStop(friendly)
                    break
                }
            }

            if (isActiveSession && !handedOffToFallback) {
                finalizeCurrentTurn()
                isActiveSession = false
                if (_state.value !is VoiceInputState.Error) {
                    _state.value = VoiceInputState.Idle
                    postOnMain { onSpeechDismissed?.invoke() }
                }
            }
        }
    }

    fun stop() {
        stopInternal(emitDismiss = true, resetToIdle = true)
    }

    fun destroy() {
        stopInternal(emitDismiss = false, resetToIdle = true)
    }

    private fun trySystemSpeechFallback(reason: String): Boolean {
        val callback = onFallbackToSystemSpeech ?: return false
        isActiveSession = false
        stopAudioRecord()
        activeSession = null
        takePendingTranscript()
        mainHandler.post {
            val handled = callback.invoke(reason)
            if (!handled && _state.value !is VoiceInputState.Error) {
                showErrorAndStop(reason)
            }
        }
        return true
    }

    private fun stopInternal(emitDismiss: Boolean, resetToIdle: Boolean) {
        val wasActive = isActiveSession || sessionJob != null || activeSession != null || audioRecord != null
        isActiveSession = false
        cancelErrorReset()

        val pendingText = takePendingTranscript()
        val jobToCancel = sessionJob
        sessionJob = null
        val sessionToClose = activeSession
        activeSession = null

        stopAudioRecord()
        jobToCancel?.cancel()

        if (sessionToClose != null) {
            scope.launch {
                safeClose(sessionToClose)
            }
        }

        if (pendingText.isNotEmpty()) {
            postOnMain { onFinalResult?.invoke(pendingText) }
        } else if (emitDismiss && wasActive) {
            postOnMain { onSpeechDismissed?.invoke() }
        }

        if (resetToIdle && (_state.value !is VoiceInputState.Idle || wasActive)) {
            _state.value = VoiceInputState.Idle
        }
    }

    private fun ensureFirebaseInitialized() {
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }
        ImeAppCheckHelper.ensureConfiguredFromIme(context)
    }

    private suspend fun connectModel(
        modelName: String,
        layoutLanguage: String,
        includeSystemInstruction: Boolean
    ): LiveSession {
        val timeoutMs = if (modelName == PRIMARY_MODEL) {
            PRIMARY_CONNECT_TIMEOUT_MS
        } else {
            FALLBACK_CONNECT_TIMEOUT_MS
        }
        return withTimeout(timeoutMs) {
            createLiveModel(modelName, layoutLanguage, includeSystemInstruction).connect()
        }
    }

    private fun createLiveModel(
        modelName: String,
        layoutLanguage: String,
        includeSystemInstruction: Boolean
    ) = if (includeSystemInstruction) {
        Firebase.ai(backend = GenerativeBackend.googleAI()).liveModel(
            modelName = modelName,
            generationConfig = liveGenerationConfig {
                responseModality = ResponseModality.AUDIO
                inputAudioTranscription = AudioTranscriptionConfig()
            },
            systemInstruction = content {
                val languageName = languageDisplayName(layoutLanguage)
                text(
                    "You are a silent speech-to-text dictation listener. " +
                        "Do not speak, answer questions, translate, or greet. " +
                        "Only listen to the user's microphone input for verbatim transcription. " +
                        "Preferred layout language: $languageName."
                )
            }
        )
    } else {
        Firebase.ai(backend = GenerativeBackend.googleAI()).liveModel(
            modelName = modelName,
            generationConfig = liveGenerationConfig {
                responseModality = ResponseModality.AUDIO
                inputAudioTranscription = AudioTranscriptionConfig()
            }
        )
    }

    private fun isChannelClosedError(e: Exception): Boolean {
        val message = e.message.orEmpty().lowercase(Locale.ROOT)
        return "channel" in message || "closed" in message || "websocket" in message
    }

    private fun isFailoverEligible(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        val message = e.message.orEmpty().lowercase(Locale.ROOT)
        if ("app check" in message || NON_TRANSIENT_HTTP_REGEX.containsMatchIn(message)) {
            return false
        }
        if (e is ServerException) {
            return true
        }
        return isChannelClosedError(e) ||
            TRANSIENT_HTTP_REGEX.containsMatchIn(message) ||
            TRANSIENT_PHRASES.any { it in message }
    }

    @SuppressLint("MissingPermission")
    private suspend fun streamMicrophoneAudio(session: LiveSession) {
        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuffer <= 0) {
            throw IllegalStateException("Audio recording unavailable on this device")
        }

        val bufferSize = maxOf(minBuffer * 2, CHUNK_SIZE_BYTES * 2)
        val recorder = createAudioRecord(bufferSize)
            ?: throw IllegalStateException("Could not initialize microphone")

        audioRecord = recorder
        val chunkBuffer = ByteArray(CHUNK_SIZE_BYTES)
        var lastUiUpdateMs = 0L

        try {
            recorder.startRecording()
            if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                throw IllegalStateException("Microphone failed to start recording")
            }

            while (currentCoroutineContext().isActive && isActiveSession && !session.isClosed()) {
                val readBytes = recorder.read(chunkBuffer, 0, chunkBuffer.size)
                if (readBytes > 0) {
                    val payload = if (readBytes == chunkBuffer.size) {
                        chunkBuffer.copyOf()
                    } else {
                        chunkBuffer.copyOf(readBytes)
                    }
                    session.sendAudioRealtime(InlineData(payload, PCM_MIME_TYPE))

                    val now = System.currentTimeMillis()
                    if (now - lastUiUpdateMs >= RMS_UPDATE_INTERVAL_MS) {
                        lastUiUpdateMs = now
                        val rmsDb = computeRmsDb(payload, readBytes)
                        val status = if (rmsDb > SPEECH_DB_THRESHOLD) "Listening..." else "Speak now"
                        val current = _state.value
                        if (current is VoiceInputState.Listening) {
                            _state.value = VoiceInputState.Listening(status, rmsDb)
                        }
                    }
                } else if (readBytes < 0) {
                    throw IllegalStateException("Audio read error ($readBytes)")
                }
            }
        } finally {
            stopAudioRecord()
        }
    }

    @SuppressLint("MissingPermission")
    private fun createAudioRecord(bufferSize: Int): AudioRecord? {
        val sources = intArrayOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC
        )
        for (source in sources) {
            try {
                val candidate = AudioRecord(
                    source,
                    SAMPLE_RATE_HZ,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize
                )
                if (candidate.state == AudioRecord.STATE_INITIALIZED) {
                    return candidate
                }
                candidate.release()
            } catch (e: SecurityException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "AudioRecord source $source failed", e)
            }
        }
        return null
    }

    private fun stopAudioRecord() {
        val recorder = audioRecord ?: return
        audioRecord = null
        try {
            if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                recorder.stop()
            }
        } catch (_: Exception) {}
        try {
            recorder.release()
        } catch (_: Exception) {}
    }

    private suspend fun safeClose(session: LiveSession) {
        try {
            session.close()
        } catch (_: Exception) {}
    }

    private fun appendTranscriptChunk(chunk: String): String {
        synchronized(transcriptLock) {
            currentTurnTranscript.append(chunk)
            return currentTurnTranscript.toString().trim()
        }
    }

    private fun takePendingTranscript(): String {
        synchronized(transcriptLock) {
            val text = currentTurnTranscript.toString().trim()
            currentTurnTranscript.setLength(0)
            return text
        }
    }

    private fun finalizeCurrentTurn() {
        val finalText = takePendingTranscript()
        if (finalText.isNotEmpty()) {
            postOnMain { onFinalResult?.invoke(finalText) }
        }
    }

    private fun showErrorAndStop(message: String) {
        isActiveSession = false
        stopAudioRecord()
        activeSession = null
        takePendingTranscript()
        _state.value = VoiceInputState.Error(message)
        postOnMain { onSpeechDismissed?.invoke() }

        cancelErrorReset()
        val resetRunnable = Runnable {
            errorResetRunnable = null
            if (_state.value is VoiceInputState.Error) {
                _state.value = VoiceInputState.Idle
            }
        }
        errorResetRunnable = resetRunnable
        mainHandler.postDelayed(resetRunnable, ERROR_DISPLAY_MS)
    }

    private fun cancelErrorReset() {
        errorResetRunnable?.let { mainHandler.removeCallbacks(it) }
        errorResetRunnable = null
    }

    private fun postOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    private fun computeRmsDb(pcmBytes: ByteArray, length: Int): Float {
        val sampleCount = length / 2
        if (sampleCount == 0) return -2f
        var sumSquares = 0.0
        var i = 0
        while (i + 1 < length) {
            val sample = (pcmBytes[i].toInt() and 0xFF) or (pcmBytes[i + 1].toInt() shl 8)
            val signed = sample.toShort().toDouble() / 32768.0
            sumSquares += signed * signed
            i += 2
        }
        val rms = sqrt(sumSquares / sampleCount).coerceAtLeast(1e-5)
        val dbfs = (20.0 * log10(rms)).toFloat()
        return ((dbfs + 50f) / 4f).coerceIn(0f, 10f)
    }

    private fun languageDisplayName(language: String): String {
        return when (language.lowercase(Locale.ROOT)) {
            "bn" -> "Bengali (Bangla)"
            "en" -> "English"
            "hi" -> "Hindi"
            "ar" -> "Arabic"
            "es" -> "Spanish"
            "fr" -> "French"
            else -> Locale.forLanguageTag(language).displayLanguage.ifBlank { language }
        }
    }

    private fun friendlyErrorMessage(e: Exception): String {
        val raw = e.message.orEmpty()
        val lower = raw.lowercase(Locale.ROOT)
        return when {
            "app check" in lower || "403" in lower ->
                "Gemini Live blocked (App Check). Check internet/build."
            "channel" in lower || "closed" in lower || "websocket" in lower ->
                "Gemini Live disconnected. Check VPN/network or use Google Voice."
            "quota" in lower || "429" in lower || "resource_exhausted" in lower ->
                "Gemini Live quota limit reached. Try again shortly."
            "unable to resolve host" in lower || "network" in lower || "socket" in lower ->
                "No internet connection for Gemini Live."
            else -> raw.ifBlank { "Gemini Live connection failed." }.take(64)
        }
    }

    private class GoAwayReconnectException : Exception()

    companion object {
        private const val TAG = "GeminiLiveVoice"
        private const val PRIMARY_MODEL = "gemini-4-live"
        private const val FALLBACK_MODEL = "gemini-3.8-live"

        private const val SAMPLE_RATE_HZ = 16000
        private const val CHUNK_SIZE_BYTES = 3200 // 100 ms of 16 kHz mono 16-bit PCM
        private const val PCM_MIME_TYPE = "audio/pcm;rate=16000"

        private const val PRIMARY_CONNECT_TIMEOUT_MS = 15_000L
        private const val FALLBACK_CONNECT_TIMEOUT_MS = 15_000L
        private const val RMS_UPDATE_INTERVAL_MS = 80L
        private const val SPEECH_DB_THRESHOLD = 2.5f
        private const val ERROR_DISPLAY_MS = 3500L
        private const val MAX_RECONNECT_ATTEMPTS = 2

        private val TRANSIENT_HTTP_REGEX = Regex("\\b(?:429|503|504)\\b")
        private val NON_TRANSIENT_HTTP_REGEX = Regex("\\b(?:400|401|403)\\b")
        private val TRANSIENT_PHRASES = listOf(
            "unavailable",
            "overloaded",
            "high demand",
            "resource exhausted",
            "resource_exhausted",
            "quota",
            "rate limit",
            "too many requests",
            "deadline exceeded",
            "not found",
            "channel",
            "closed",
            "websocket",
            "reset"
        )
    }
}
