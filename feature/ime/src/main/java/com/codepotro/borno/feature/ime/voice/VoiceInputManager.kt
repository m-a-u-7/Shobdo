package com.codepotro.borno.feature.ime.voice

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.core.content.ContextCompat
import com.codepotro.borno.data.prefs.KiebordPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * State of the voice typing recognition lifecycle.
 */
sealed class VoiceInputState {
    data object Idle : VoiceInputState()
    data class Listening(val statusText: String = "Speak now", val rmsDb: Float = 0f) : VoiceInputState()
    data class Error(val message: String) : VoiceInputState()
}

/**
 * Manages voice typing lifecycle for both Google/Device Speech Recognizer and Gemini Live,
 * handling permissions, continuous listening, custom ROM recognizer fallback, locale mapping,
 * and automatic failover from Gemini Live to device SpeechRecognizer when needed.
 */
class VoiceInputManager(private val context: Context) {

    private sealed interface RecognizerCandidate {
        data object SystemDefault : RecognizerCandidate
        data class Component(val component: ComponentName) : RecognizerCandidate
        data object OnDevice : RecognizerCandidate
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val bridgeScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var speechRecognizer: SpeechRecognizer? = null
    private val geminiEngine = GeminiLiveVoiceEngine(context)

    private val _state = MutableStateFlow<VoiceInputState>(VoiceInputState.Idle)
    val state: StateFlow<VoiceInputState> = _state.asStateFlow()

    var onPartialResult: ((String) -> Unit)? = null
        set(value) {
            field = value
            geminiEngine.onPartialResult = value
        }
    var onFinalResult: ((String) -> Unit)? = null
        set(value) {
            field = value
            geminiEngine.onFinalResult = value
        }
    var onSpeechDismissed: (() -> Unit)? = null
        set(value) {
            field = value
            geminiEngine.onSpeechDismissed = value
        }

    private var isListeningActive = false
    private var activeProvider = KiebordPreferences.VOICE_PROVIDER_GOOGLE
    private var currentLanguage = "en"
    private var currentIntent: Intent? = null
    private var activeSessionId: Long = 0L
    private var lastEmittedPartial: String = ""
    private var pendingRestartRunnable: Runnable? = null
    private var pendingErrorResetRunnable: Runnable? = null

    private var recognizerCandidates: List<RecognizerCandidate> = emptyList()
    private var candidateIndex: Int = 0
    private var localeCandidates: List<String> = emptyList()
    private var localeIndex: Int = 0
    private var consecutiveFatalErrors: Int = 0

    init {
        activeManagerInstance = this
        geminiEngine.onFallbackToSystemSpeech = { reason ->
            fallbackFromGeminiToSystemSpeech(reason)
        }
        bridgeScope.launch {
            geminiEngine.state.collect { geminiState ->
                if (activeProvider == KiebordPreferences.VOICE_PROVIDER_GEMINI) {
                    _state.value = geminiState
                }
            }
        }
    }

    val isListening: Boolean
        get() = isListeningActive || geminiEngine.isListening

    private fun getLocaleCandidatesForLanguage(language: String): List<String> {
        val list = ArrayList<String>(4)
        when (language.lowercase(Locale.ROOT)) {
            "bn" -> {
                list.add("bn-BD")
                list.add("bn-IN")
                list.add("bn")
            }
            "en" -> {
                list.add("en-US")
                list.add("en-GB")
            }
            "hi" -> {
                list.add("hi-IN")
                list.add("hi")
            }
            "ar" -> {
                list.add("ar-SA")
                list.add("ar")
            }
            "es" -> {
                list.add("es-ES")
                list.add("es")
            }
            "fr" -> {
                list.add("fr-FR")
                list.add("fr")
            }
            else -> {
                try {
                    val tag = Locale.forLanguageTag(language).toLanguageTag()
                    if (tag.isNotBlank()) list.add(tag)
                } catch (_: Exception) {}
            }
        }
        val deviceTag = Locale.getDefault().toLanguageTag()
        if (deviceTag.isNotBlank() && deviceTag !in list) {
            list.add(deviceTag)
        }
        return list.ifEmpty { listOf("en-US") }
    }

    private fun buildSpeechIntent(localeTag: String): Intent {
        return Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, localeTag)
            putExtra("android.speech.extra.DICTATION_MODE", true)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        }
    }

    private fun resolveRecognizerCandidates(): List<RecognizerCandidate> {
        val result = ArrayList<RecognizerCandidate>()
        val seenComponents = HashSet<String>()

        if (SpeechRecognizer.isRecognitionAvailable(context)) {
            result.add(RecognizerCandidate.SystemDefault)
        }

        val queriedComponents = try {
            val intent = Intent("android.speech.RecognitionService")
            context.packageManager.queryIntentServices(intent, 0)
                .mapNotNull { info ->
                    info.serviceInfo?.let { ComponentName(it.packageName, it.name) }
                }
        } catch (_: Exception) {
            emptyList()
        }

        for (preferredPkg in PREFERRED_SPEECH_PACKAGES) {
            queriedComponents
                .filter { it.packageName == preferredPkg }
                .forEach { comp ->
                    if (seenComponents.add(comp.flattenToShortString())) {
                        result.add(RecognizerCandidate.Component(comp))
                    }
                }
        }

        queriedComponents.forEach { comp ->
            if (seenComponents.add(comp.flattenToShortString())) {
                result.add(RecognizerCandidate.Component(comp))
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                if (SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
                    result.add(RecognizerCandidate.OnDevice)
                }
            } catch (_: Exception) {}
        }

        return result
    }

    private fun createSpeechRecognizer(candidate: RecognizerCandidate): SpeechRecognizer {
        return when (candidate) {
            RecognizerCandidate.SystemDefault -> SpeechRecognizer.createSpeechRecognizer(context)
            is RecognizerCandidate.Component -> SpeechRecognizer.createSpeechRecognizer(context, candidate.component)
            RecognizerCandidate.OnDevice -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                } else {
                    SpeechRecognizer.createSpeechRecognizer(context)
                }
            }
        }
    }

    private fun cancelPendingCallbacks() {
        pendingRestartRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingRestartRunnable = null
        pendingErrorResetRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingErrorResetRunnable = null
    }

    private fun showTransientError(message: String) {
        cancelPendingCallbacks()
        _state.value = VoiceInputState.Error(message)
        val resetRunnable = Runnable {
            pendingErrorResetRunnable = null
            if (_state.value is VoiceInputState.Error) {
                _state.value = VoiceInputState.Idle
            }
        }
        pendingErrorResetRunnable = resetRunnable
        mainHandler.postDelayed(resetRunnable, 3500L)
    }

    private fun fallbackFromGeminiToSystemSpeech(reason: String): Boolean {
        if (activeProvider != KiebordPreferences.VOICE_PROVIDER_GEMINI) return false
        val candidates = resolveRecognizerCandidates()
        if (candidates.isEmpty()) {
            return false
        }
        Log.w(TAG, "Gemini Live unavailable ($reason); falling back to device SpeechRecognizer")
        activeProvider = KiebordPreferences.VOICE_PROVIDER_GOOGLE
        startGoogleSpeechInternal(currentLanguage, candidates, statusText = "Using device voice...")
        return true
    }

    fun start(
        layoutLanguage: String,
        provider: String = KiebordPreferences.VOICE_PROVIDER_GOOGLE
    ) {
        currentLanguage = layoutLanguage
        activeProvider = provider
        cancelPendingCallbacks()
        lastEmittedPartial = ""

        val hasPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasPermission) {
            isPendingStart = true
            pendingLanguage = layoutLanguage
            pendingProvider = provider
            val intent = Intent(context, VoicePermissionActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            }
            context.startActivity(intent)
            return
        }

        if (provider == KiebordPreferences.VOICE_PROVIDER_GEMINI) {
            stopGoogleRecognizerOnly()
            geminiEngine.onPartialResult = onPartialResult
            geminiEngine.onFinalResult = onFinalResult
            geminiEngine.onSpeechDismissed = onSpeechDismissed
            geminiEngine.start(layoutLanguage)
            return
        }

        geminiEngine.stop()
        val candidates = resolveRecognizerCandidates()
        if (candidates.isEmpty()) {
            showTransientError("No voice recognition app installed on device.")
            return
        }
        startGoogleSpeechInternal(layoutLanguage, candidates, statusText = "Speak now")
    }

    private fun startGoogleSpeechInternal(
        layoutLanguage: String,
        candidates: List<RecognizerCandidate>,
        statusText: String
    ) {
        recognizerCandidates = candidates
        candidateIndex = 0
        localeCandidates = getLocaleCandidatesForLanguage(layoutLanguage)
        localeIndex = 0
        consecutiveFatalErrors = 0

        isListeningActive = true
        _state.value = VoiceInputState.Listening(statusText)

        val intent = buildSpeechIntent(localeCandidates[localeIndex])
        currentIntent = intent
        initAndStart(intent)
    }

    private fun initAndStart(intent: Intent) {
        cancelPendingCallbacks()
        lastEmittedPartial = ""
        val sessionId = ++activeSessionId

        while (candidateIndex < recognizerCandidates.size) {
            val candidate = recognizerCandidates[candidateIndex]
            try {
                speechRecognizer?.destroy()
                speechRecognizer = createSpeechRecognizer(candidate).apply {
                    setRecognitionListener(createListener(sessionId))
                    startListening(intent)
                }
                return
            } catch (e: Exception) {
                Log.w(TAG, "SpeechRecognizer candidate $candidate failed to start", e)
                candidateIndex++
            }
        }

        isListeningActive = false
        speechRecognizer = null
        showTransientError("Voice typing service unavailable on this device.")
        onSpeechDismissed?.invoke()
    }

    private fun restartListening(recreate: Boolean = false, delayMs: Long = 0L) {
        pendingRestartRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingRestartRunnable = null
        if (!isListeningActive) return
        val intent = currentIntent ?: return
        val restartRunnable = Runnable {
            pendingRestartRunnable = null
            if (!isListeningActive) return@Runnable
            lastEmittedPartial = ""
            try {
                if (recreate || speechRecognizer == null) {
                    initAndStart(intent)
                } else {
                    val sessionId = ++activeSessionId
                    speechRecognizer?.cancel()
                    speechRecognizer?.setRecognitionListener(createListener(sessionId))
                    speechRecognizer?.startListening(intent)
                }
                if (isListeningActive) {
                    _state.value = VoiceInputState.Listening("Speak now")
                }
            } catch (_: Exception) {
                initAndStart(intent)
            }
        }
        pendingRestartRunnable = restartRunnable
        if (delayMs > 0L) {
            mainHandler.postDelayed(restartRunnable, delayMs)
        } else {
            mainHandler.post(restartRunnable)
        }
    }

    private fun tryAdvanceRecognizerOrFail(errorMessage: String, tryNextLocale: Boolean = false) {
        if (!isListeningActive) return
        if (tryNextLocale && localeIndex + 1 < localeCandidates.size) {
            localeIndex++
            currentIntent = buildSpeechIntent(localeCandidates[localeIndex])
            restartListening(recreate = true, delayMs = 100L)
            return
        }
        if (candidateIndex + 1 < recognizerCandidates.size) {
            candidateIndex++
            localeIndex = 0
            currentIntent = buildSpeechIntent(localeCandidates[localeIndex])
            restartListening(recreate = true, delayMs = 150L)
            return
        }
        consecutiveFatalErrors++
        if (consecutiveFatalErrors >= MAX_FATAL_RETRIES) {
            stopGoogleRecognizerOnly()
            onSpeechDismissed?.invoke()
            showTransientError(errorMessage)
        } else {
            restartListening(recreate = true, delayMs = 450L)
        }
    }

    private fun createListener(sessionId: Long): RecognitionListener {
        return object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                if (sessionId != activeSessionId || !isListeningActive) return
                consecutiveFatalErrors = 0
                _state.value = VoiceInputState.Listening("Speak now")
            }

            override fun onBeginningOfSpeech() {
                if (sessionId != activeSessionId || !isListeningActive) return
                consecutiveFatalErrors = 0
                _state.value = VoiceInputState.Listening("Listening...")
            }

            override fun onRmsChanged(rmsdB: Float) {
                if (sessionId != activeSessionId || !isListeningActive) return
                val current = _state.value
                if (current is VoiceInputState.Listening) {
                    _state.value = VoiceInputState.Listening(current.statusText, rmsdB)
                }
            }

            override fun onBufferReceived(buffer: ByteArray?) {}

            override fun onEndOfSpeech() {
                if (sessionId != activeSessionId || !isListeningActive) return
                _state.value = VoiceInputState.Listening("Transcribing...")
            }

            override fun onError(error: Int) {
                if (sessionId != activeSessionId) return
                activeSessionId++
                lastEmittedPartial = ""
                when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH,
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                        onSpeechDismissed?.invoke()
                        if (isListeningActive) {
                            restartListening()
                        }
                    }
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                        stopGoogleRecognizerOnly()
                        onSpeechDismissed?.invoke()
                        showTransientError("Microphone permission required")
                    }
                    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
                    SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> {
                        onSpeechDismissed?.invoke()
                        tryAdvanceRecognizerOrFail(
                            "Bangla/selected voice language unavailable offline.",
                            tryNextLocale = true
                        )
                    }
                    SpeechRecognizer.ERROR_NETWORK,
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> {
                        onSpeechDismissed?.invoke()
                        tryAdvanceRecognizerOrFail("Voice network error. Check internet/VPN.")
                    }
                    SpeechRecognizer.ERROR_SERVER,
                    11 /* ERROR_SERVER_DISCONNECTED */,
                    SpeechRecognizer.ERROR_CLIENT,
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                    SpeechRecognizer.ERROR_AUDIO -> {
                        onSpeechDismissed?.invoke()
                        val msg = if (error == SpeechRecognizer.ERROR_AUDIO) {
                            "Microphone busy or audio unavailable."
                        } else {
                            "Voice recognizer failed. Install/enable Google Speech."
                        }
                        tryAdvanceRecognizerOrFail(msg)
                    }
                    else -> {
                        onSpeechDismissed?.invoke()
                        tryAdvanceRecognizerOrFail("Voice recognition unavailable ($error).")
                    }
                }
            }

            override fun onResults(results: Bundle?) {
                if (sessionId != activeSessionId) return
                activeSessionId++
                consecutiveFatalErrors = 0
                lastEmittedPartial = ""
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val text = matches?.firstOrNull()?.trim().orEmpty()
                if (text.isNotBlank()) {
                    onFinalResult?.invoke(text)
                } else {
                    onSpeechDismissed?.invoke()
                }
                if (isListeningActive) {
                    restartListening()
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                if (sessionId != activeSessionId || !isListeningActive) return
                consecutiveFatalErrors = 0
                val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val primary = matches?.firstOrNull()?.trim().orEmpty()
                val text = if (primary.isNotEmpty()) {
                    primary
                } else {
                    partialResults?.getStringArrayList(EXTRA_UNSTABLE_TEXT)?.firstOrNull()?.trim().orEmpty()
                }
                if (text.isNotEmpty() && text != lastEmittedPartial) {
                    lastEmittedPartial = text
                    _state.value = VoiceInputState.Listening("Listening...")
                    onPartialResult?.invoke(text)
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        }
    }

    private fun stopGoogleRecognizerOnly() {
        isListeningActive = false
        activeSessionId++
        lastEmittedPartial = ""
        cancelPendingCallbacks()
        val cleanup: () -> Unit = {
            try {
                speechRecognizer?.stopListening()
                speechRecognizer?.cancel()
                speechRecognizer?.destroy()
                speechRecognizer = null
            } catch (_: Exception) {}
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            cleanup()
        } else {
            mainHandler.post(cleanup)
        }
    }

    fun stop() {
        val wasGeminiActive = geminiEngine.isListening || activeProvider == KiebordPreferences.VOICE_PROVIDER_GEMINI
        if (!isListeningActive && !wasGeminiActive && _state.value is VoiceInputState.Idle && speechRecognizer == null) {
            return
        }
        geminiEngine.stop()
        isListeningActive = false
        activeSessionId++
        lastEmittedPartial = ""
        cancelPendingCallbacks()
        val cleanup: () -> Unit = {
            try {
                speechRecognizer?.stopListening()
                speechRecognizer?.cancel()
                speechRecognizer?.destroy()
                speechRecognizer = null
            } catch (_: Exception) {}
            _state.value = VoiceInputState.Idle
            onSpeechDismissed?.invoke()
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            cleanup()
        } else {
            mainHandler.post(cleanup)
        }
    }

    fun destroy() {
        geminiEngine.destroy()
        stop()
        if (activeManagerInstance === this) {
            activeManagerInstance = null
        }
    }

    companion object {
        private const val TAG = "VoiceInputManager"
        private const val EXTRA_UNSTABLE_TEXT = "android.speech.extra.UNSTABLE_TEXT"
        private const val MAX_FATAL_RETRIES = 2

        private val PREFERRED_SPEECH_PACKAGES = listOf(
            "com.google.android.tts",
            "com.google.android.googlequicksearchbox",
            "com.google.android.as"
        )

        @Volatile
        private var activeManagerInstance: VoiceInputManager? = null

        private var isPendingStart = false
        private var pendingLanguage = "en"
        private var pendingProvider = KiebordPreferences.VOICE_PROVIDER_GOOGLE

        fun onPermissionResult(granted: Boolean) {
            if (granted && isPendingStart) {
                isPendingStart = false
                activeManagerInstance?.start(pendingLanguage, pendingProvider)
            } else {
                isPendingStart = false
            }
        }
    }
}
