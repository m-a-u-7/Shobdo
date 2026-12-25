package com.codepotro.borno.feature.ime

import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import kotlin.math.roundToInt
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.provider.Settings
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.codepotro.borno.common.model.KeyDef
import com.codepotro.borno.common.model.KeyType
import com.codepotro.borno.common.model.KeyboardLayoutDef
import com.codepotro.borno.common.model.ShiftState
import com.codepotro.borno.data.dictionary.BornoSuggestionChoiceRepository
import com.codepotro.borno.data.dictionary.PersonalDictionaryRepository
import com.codepotro.borno.data.dictionary.UserDictionaryRepository
import com.codepotro.borno.data.langpack.LanguagePackRepository
import com.codepotro.borno.data.layout.LayoutRepository
import com.codepotro.borno.data.layout.PredefinedLayouts
import com.codepotro.borno.feature.ime.clipboard.SandboxedClipboardManager
import com.codepotro.borno.feature.ime.suggestion.AiSuggestionOutput
import com.codepotro.borno.feature.ime.suggestion.AiSuggestionResult
import com.codepotro.borno.feature.ime.suggestion.GeminiSuggestionEngine
import com.codepotro.borno.feature.ime.gesture.CrossLanguageGestureDecoder
import com.codepotro.borno.feature.ime.gesture.KeyCentroid
import com.codepotro.borno.feature.ime.hardware.HardwareImeHost
import com.codepotro.borno.feature.ime.hardware.HardwareKeyEventProcessor
import com.codepotro.borno.feature.ime.hardware.HardwareKeyboardDetector
import com.codepotro.borno.feature.ime.ui.hardware.HardwareKeyboardBar
import com.codepotro.borno.feature.ime.lifecycle.KeyboardViewLifecycleOwner
import com.codepotro.borno.feature.ime.translit.BengaliBstiEngine
import com.codepotro.borno.feature.ime.translit.BornoTransliterationManager
import com.codepotro.borno.feature.ime.translit.GenericTransliterationManager
import com.codepotro.borno.feature.ime.translit.TransliterationManager
import com.codepotro.borno.feature.ime.ui.emoji.EmojiFontManager
import com.codepotro.borno.feature.ime.ui.emoji.EmojiSearchCatalog
import androidx.compose.ui.unit.dp
import com.codepotro.borno.data.prefs.KiebordPreferences
import com.codepotro.borno.data.prefs.KiebordPreferencesRepository
import com.codepotro.borno.feature.ime.translit.TransliterationManagerFactory
import com.codepotro.borno.feature.ime.action.ActionKeyResolver
import com.codepotro.borno.feature.ime.action.AutoSpaceUtils
import com.codepotro.borno.feature.ime.action.ActionKeyVisual
import com.codepotro.borno.feature.ime.action.CapsModeUtils
import com.codepotro.borno.feature.ime.action.ComposingWordUtils
import com.codepotro.borno.feature.ime.action.DirectDeleteHelper
import com.codepotro.borno.feature.ime.action.InputModeResolver
import com.codepotro.borno.feature.ime.action.SymbolModeAutoReturnState
import com.codepotro.borno.feature.ime.ui.KeyboardRootView
import com.codepotro.borno.feature.ime.ui.suggestion.SuggestionCandidate
import com.codepotro.borno.feature.ime.ui.textedit.TextAction
import com.codepotro.borno.feature.ime.ui.toolbar.ToolbarAction
import com.codepotro.borno.feature.ime.voice.VoiceInputManager
import com.codepotro.borno.feature.ime.voice.VoiceSessionTracker
import com.codepotro.borno.feature.ime.voice.VoiceTextEdit
import com.codepotro.borno.theme.GradientType
import com.codepotro.borno.theme.KeyboardColorScheme
import com.codepotro.borno.theme.KiebordTheme
import com.codepotro.borno.theme.ThemeColorUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class KiebordService : InputMethodService() {

    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private lateinit var preferencesRepo: KiebordPreferencesRepository
    private var userUnlockedReceiver: BroadcastReceiver? = null
    private var preferencesState by mutableStateOf(KiebordPreferences())
    private var currentEditorInfoState by mutableStateOf<EditorInfo?>(null)
    private lateinit var voiceInputManager: VoiceInputManager
    private val voiceSessionTracker = VoiceSessionTracker()
    private var isApplyingVoiceEdit: Boolean = false

    private val lifecycleOwner = KeyboardViewLifecycleOwner()
    private var transliterationManager: TransliterationManager =
        TransliterationManagerFactory.create("bn_borno", preferencesState.phoneticAutoCorrect) { currentInputConnection }
    private val composingBuffer = StringBuilder()
    private var composingCursorOffset: Int = 0
    private var composingStartOffset: Int = -1
    private var pendingComposingStart: Int = -1
    private var pendingComposingEnd: Int = -1
    private var pendingComposingSel: Int = -1
    private var lastKnownSelStart: Int = -1
    private var lastKnownSelEnd: Int = -1
    private var isSpacebarTrackpadActive: Boolean = false
    private var isDeleteLongPressActive: Boolean = false
    private var suppressRecomposeUntilMs: Long = 0L
    private var cursorMoveRecomposeJob: kotlinx.coroutines.Job? = null
    private var deleteRecomposeJob: kotlinx.coroutines.Job? = null
    private var lastDeleteTapTimeMs: Long = 0L
    private val gestureDecoder = CrossLanguageGestureDecoder()
    private var lastGestureCommittedWord: String = ""
    private var isGestureAlternativeActive: Boolean = false
    private var lastSpaceTapTime: Long = 0L
    private var lastAutoSpacePunctuationTime: Long = 0L
    private var rawNextWordPredictions: List<String> = emptyList()
    private var nextWordManualShiftActive: Boolean = false

    private fun isM17nLayout(): Boolean {
        return activeLayout.processor == "m17n" ||
                !activeLayout.rules.isNullOrBlank() ||
                NativeEngine.isM17nLayoutReady(activeLayout.id)
    }

    private fun isTransliterationLayout(): Boolean {
        if (PredefinedLayouts.isNumberLayout(activeLayout.id)) return false
        if (isM17nLayout()) return true
        return TransliterationManagerFactory.isTransliterationLayout(activeLayout.id)
    }

    private fun isPhoneticLayout(layout: KeyboardLayoutDef = activeLayout): Boolean {
        return layout.id == KiebordPreferences.LAYOUT_BN_BORNO ||
                layout.id == KiebordPreferences.LAYOUT_BN_AVRO
    }

    private fun shouldAutoCapitalize(): Boolean {
        if (!preferencesState.autoCapitalization) return false
        val layoutToCheck = if (activeLayout.isSymbolsLayout() || PredefinedLayouts.isNumberLayout(activeLayout.id)) {
            primaryAlphaLayout
        } else {
            activeLayout
        }
        if (layoutToCheck.noAutoCapitalization) return false
        if (isBanglaLayout(layoutToCheck)) return false
        if (isPhoneticLayout(layoutToCheck)) return false
        if (!layoutToCheck.hasShiftKey()) return false
        val info = currentEditorInfoState ?: currentInputEditorInfo
        if (!InputModeResolver.isGeneralTextInput(info)) return false
        if (InputModeResolver.isSearchOrWebAddressField(info)) return false
        return true
    }

    private fun canLearnFromCurrentEditor(): Boolean {
        val info = currentEditorInfoState ?: currentInputEditorInfo ?: return false
        if (!preferencesState.learnedWordsEnabled) return false
        if (activeLayout.noLearnedWords || primaryAlphaLayout.noLearnedWords) return false
        if (InputModeResolver.isIncognitoMode(info)) return false
        if (InputModeResolver.isPasswordField(info)) return false
        if (InputModeResolver.isDirectCommit(info)) return false
        return true
    }

    private fun isDedicatedNumberKey(key: KeyDef): Boolean {
        if (key.type != KeyType.CHARACTER) return false
        val label = key.label
        if (label.length == 1 && (label[0].isDigit())) {
            return true
        }
        return activeLayout.numberRow?.keys?.any { it.label == label } == true ||
                PredefinedLayouts.createNumberRow(activeLayout.language).keys.any { it.label == label }
    }

    private fun updateAutoCapitalizationState(
        ic: InputConnection? = currentInputConnection,
        info: EditorInfo? = currentEditorInfoState ?: currentInputEditorInfo
    ) {
        if (!shouldAutoCapitalize()) {
            shiftState = ShiftState.UNSHIFTED
            return
        }
        if (shiftState == ShiftState.CAPS_LOCK) return

        val inputType = info?.inputType ?: InputType.TYPE_CLASS_TEXT
        var reqModes = 0
        if ((inputType and InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS) != 0) {
            reqModes = reqModes or android.text.TextUtils.CAP_MODE_CHARACTERS
        }
        if ((inputType and InputType.TYPE_TEXT_FLAG_CAP_WORDS) != 0) {
            reqModes = reqModes or android.text.TextUtils.CAP_MODE_WORDS
        }
        if ((inputType and InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) != 0) {
            reqModes = reqModes or android.text.TextUtils.CAP_MODE_SENTENCES
        }

        // For general natural language fields (such as multiline AI chat prompts) where explicit
        // cap flags might not be declared in XML, default to sentence capitalization.
        if (reqModes == 0) {
            reqModes = android.text.TextUtils.CAP_MODE_SENTENCES
        }

        var capsMode = 0
        try {
            capsMode = ic?.getCursorCapsMode(reqModes) ?: 0
        } catch (_: Exception) {}

        if (capsMode == 0 && ic != null) {
            try {
                val textBefore = ic.getTextBeforeCursor(128, 0)?.toString() ?: ""
                capsMode = CapsModeUtils.getCapsMode(textBefore, reqModes)
            } catch (_: Exception) {}
        }

        shiftState = if (capsMode != 0) ShiftState.ONE_SHOT else ShiftState.UNSHIFTED
    }

    private fun isExtraCompositionChar(text: String): Boolean {
        if (text.isEmpty()) return false
        return activeLayout.isExtraCompositionChar(text) || primaryAlphaLayout.isExtraCompositionChar(text)
    }

    private fun ensureLayoutProcessorInitialized(layout: KeyboardLayoutDef) {
        if (layout.processor == "m17n" && !layout.rules.isNullOrBlank()) {
            NativeEngine.ensureM17nInitialized(this@KiebordService, layout.id, layout.rules!!)
        }
    }

    private fun ensureLanguagePackActive(layout: KeyboardLayoutDef) {
        if (!NativeEngine.isAvailable()) return
        val pack = languagePackRepo.getPackForLayout(layout.id)
        if (pack != null) {
            val dictFile = languagePackRepo.getDictionaryFile(pack.id)
            if (dictFile != null && dictFile.exists()) {
                NativeEngine.ensureInitializedFromPath(pack.language, dictFile.absolutePath)
            }
            val foldingJson = languagePackRepo.getCharFoldingJson(pack.id)
            if (!foldingJson.isNullOrBlank()) {
                NativeEngine.registerCharFolding(pack.language, foldingJson)
            }
        }
        val rows = layout.rows.map { row ->
            row.keys.mapNotNull { it.label }.filter { it.length == 1 }.joinToString("")
        }.filter { it.isNotEmpty() }
        if (rows.isNotEmpty()) {
            NativeEngine.registerLayoutProximityRows(layout.id, rows.toTypedArray())
        }
    }

    private fun getTransliterationManager(): TransliterationManager {
        if (isM17nLayout() && !NativeEngine.isM17nLayoutReady(activeLayout.id)) {
            ensureLayoutProcessorInitialized(activeLayout)
        }
        if (transliterationManager.layoutId != activeLayout.id) {
            transliterationManager = TransliterationManagerFactory.create(
                activeLayout.id,
                preferencesState.phoneticAutoCorrect
            ) { currentInputConnection }
        } else {
            (transliterationManager as? GenericTransliterationManager)?.isAutoCorrectEnabled = preferencesState.phoneticAutoCorrect
        }
        (transliterationManager as? GenericTransliterationManager)?.let { mgr ->
            mgr.suggestionChoiceProvider = { raw ->
                if (::bornoSuggestionChoiceRepo.isInitialized &&
                    preferencesState.bornoRememberSuggestionChoice &&
                    activeLayout.id == KiebordPreferences.LAYOUT_BN_BORNO
                ) {
                    bornoSuggestionChoiceRepo.getChoice(raw)
                } else null
            }
        }
        return transliterationManager
    }

    // Configurable state
    private var primaryAlphaLayout by mutableStateOf(PredefinedLayouts.EnglishQwerty)
    private var activeLayout by mutableStateOf(PredefinedLayouts.EnglishQwerty)
    private var shiftState by mutableStateOf(ShiftState.UNSHIFTED)
    private var lastShiftTapTime: Long = 0L
    private var isSymbolsMode by mutableStateOf(false)
    private var returnNumberLayout: KeyboardLayoutDef? = null
    private val symbolModeAutoReturn = SymbolModeAutoReturnState()
    private var colorScheme by mutableStateOf(KeyboardColorScheme.DefaultDark)
    private var navBarInsetBottomPx by mutableIntStateOf(0)
    private var inputComposeView: ComposeView? = null
    private var isImeWindowVisible: Boolean = false
    private var lastNavBarInsetOrientation: Int = Configuration.ORIENTATION_UNDEFINED
    private var lastAppliedNavWindowHash: Int = 0
    private var lastAppliedNavBarColorArgb: Int? = null
    private var lastAppliedLightNavBars: Boolean? = null
    private var activeSuggestions by mutableStateOf<List<SuggestionCandidate>>(emptyList())
    private val geminiSuggestionEngine = GeminiSuggestionEngine()
    private var aiSuggestionJob: kotlinx.coroutines.Job? = null
    private var aiSuggestionRequestId: Long = 0L
    private data class AutoCorrectUndoState(
        val committedWithSpace: String,
        val originalRaw: String,
        val isBanglishTranslit: Boolean,
        val timestampMs: Long
    )
    private var lastAutoCorrectUndo: AutoCorrectUndoState? = null
    private lateinit var clipboardManager: SandboxedClipboardManager
    private val clipboardListener = ClipboardManager.OnPrimaryClipChangedListener {
        clipboardManager.syncFromSystemClipboard(this, forceNotify = true)
    }
    private lateinit var userDictionaryRepo: UserDictionaryRepository
    private lateinit var bornoSuggestionChoiceRepo: BornoSuggestionChoiceRepository
    private lateinit var personalDictionaryRepo: PersonalDictionaryRepository
    private lateinit var languagePackRepo: LanguagePackRepository
    private lateinit var layoutRepo: LayoutRepository
    private var selectionAnchor: Int? = null
    private var selectionCursor: Int? = null
    private var inputSessionId by mutableIntStateOf(0)
    private var resetPanelsOnNextShow = false
    private var lastDeletedBatchState by mutableStateOf<String?>(null)
    private var isBornoEasyKarMode by mutableStateOf(false)
    private var bornoEasyTypedCluster by mutableStateOf("")

    private lateinit var hardwareKeyboardDetector: HardwareKeyboardDetector
    private var isHardwareKeyboardConnected by mutableStateOf(false)
    private var hardwareForceExpandSoftKeyboard by mutableStateOf(false)
    private var lastSessionPackageName: String? = null
    private var lastSessionFieldId: Int = 0
    private var lastSessionInputClass: Int = -1
    private var lastSessionIsPassword: Boolean = false
    private var lastSessionInitWasSameEditorRestart: Boolean = false
    private var sessionInitializedInOnStartInput: Boolean = false
    private var hardwareKeyProcessorInstance: HardwareKeyEventProcessor? = null

    private fun getOrCreateHardwareKeyProcessor(): HardwareKeyEventProcessor {
        return hardwareKeyProcessorInstance ?: HardwareKeyEventProcessor(createHardwareImeHost()).also {
            hardwareKeyProcessorInstance = it
        }
    }

    private fun isSystemShowSoftWithHardKeyboard(): Boolean {
        return try {
            Settings.Secure.getInt(contentResolver, "show_ime_with_hard_keyboard", 0) != 0
        } catch (_: Exception) {
            false
        }
    }

    private fun isCompactHardwareBarMode(): Boolean {
        return isHardwareKeyboardConnected &&
            !hardwareForceExpandSoftKeyboard &&
            !isSystemShowSoftWithHardKeyboard()
    }

    private fun createHardwareImeHost(): HardwareImeHost = object : HardwareImeHost {
        override val activeLayout: KeyboardLayoutDef
            get() = this@KiebordService.activeLayout
        override val isComposing: Boolean
            get() = getTransliterationManager().isComposing || composingBuffer.isNotEmpty()
        override val isTransliterationLayout: Boolean
            get() = this@KiebordService.isTransliterationLayout()
        override val isM17nLayout: Boolean
            get() = this@KiebordService.isM17nLayout()

        override fun isPasswordOrNullInput(): Boolean {
            val info = currentEditorInfoState ?: currentInputEditorInfo
            return info == null || info.inputType == InputType.TYPE_NULL || InputModeResolver.isPasswordField(info)
        }

        override fun isDirectCommitEditor(): Boolean {
            val info = currentEditorInfoState ?: currentInputEditorInfo
            return InputModeResolver.isDirectCommit(info) || isUrlOrCodeField()
        }

        override fun isPrecededByDigit(): Boolean {
            val prev = currentInputConnection?.getTextBeforeCursor(1, 0)?.lastOrNull()
            return prev != null && isDigitChar(prev)
        }

        override fun handleHardwareCharacter(text: String) {
            handleKeyTap(
                KeyDef(
                    label = text,
                    shiftedLabel = text,
                    commitText = text,
                    shiftedCommitText = text,
                    type = KeyType.CHARACTER
                )
            )
        }

        override fun handleHardwareSpace() {
            lastSpaceTapTime = 0L
            handleKeyTap(KeyDef(" ", type = KeyType.SPACE))
        }

        override fun handleHardwareBackspace(): Boolean {
            handleKeyTap(KeyDef(type = KeyType.DELETE))
            return true
        }

        override fun finishComposing() {
            this@KiebordService.finishComposing()
        }

        override fun switchLayoutNext() {
            switchLayoutRelative(forward = true)
        }
    }

    data class TrailingClusterInfo(
        val cluster: String,
        val endsWithConsonant: Boolean,
        val endsWithHasanta: Boolean
    )

    private fun isBengaliConsonantChar(c: Char): Boolean {
        return (c in '\u0995'..'\u09B9') || (c in '\u09DC'..'\u09DF') || c == '\u09CE'
    }

    private fun extractTrailingBengaliCluster(text: String): TrailingClusterInfo {
        if (text.isEmpty()) return TrailingClusterInfo("", endsWithConsonant = false, endsWithHasanta = false)

        val lastChar = text.last()
        if (isBengaliConsonantChar(lastChar)) {
            var i = text.length - 1
            while (i >= 2) {
                val prevHasantaIdx = if (i >= 2 && text[i - 1] == '\u09BC') i - 2 else i - 1
                if (prevHasantaIdx >= 1 && text[prevHasantaIdx] == '\u09CD') {
                    val prevConsonantIdx = if (prevHasantaIdx >= 2 && text[prevHasantaIdx - 1] == '\u09BC') prevHasantaIdx - 2 else prevHasantaIdx - 1
                    if (isBengaliConsonantChar(text[prevConsonantIdx])) {
                        i = prevConsonantIdx
                    } else {
                        break
                    }
                } else {
                    break
                }
            }
            val cluster = text.substring(i)
            return TrailingClusterInfo(cluster, endsWithConsonant = true, endsWithHasanta = false)
        }

        if (lastChar == '\u09CD') {
            return TrailingClusterInfo("", endsWithConsonant = false, endsWithHasanta = true)
        }

        return TrailingClusterInfo("", endsWithConsonant = false, endsWithHasanta = false)
    }

    private fun updateBornoEasyStateFromText(text: String) {
        if (!PredefinedLayouts.isBornoEasy(activeLayout.id)) return
        val info = extractTrailingBengaliCluster(text)
        if (info.endsWithConsonant) {
            isBornoEasyKarMode = true
            bornoEasyTypedCluster = info.cluster
        } else {
            isBornoEasyKarMode = false
            bornoEasyTypedCluster = ""
        }
    }

    override fun onCreate() {
        super.onCreate()
        preferencesRepo = KiebordPreferencesRepository.getInstance(this)
        layoutRepo = LayoutRepository.getInstance(this)
        layoutRepo.onLayoutsChanged = { com.codepotro.borno.theme.PerKeyReferenceLayouts.notifyChanged() }
        com.codepotro.borno.theme.PerKeyReferenceLayouts.registerProvider { layoutRepo.getAllLoadedLayouts() }
        languagePackRepo = LanguagePackRepository.getInstance(this)
        clipboardManager = SandboxedClipboardManager.getInstance(this)
        try {
            (getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)
                ?.addPrimaryClipChangedListener(clipboardListener)
        } catch (_: Exception) {}
        clipboardManager.syncFromSystemClipboard(this)
        userDictionaryRepo = UserDictionaryRepository.getInstance(this)
        bornoSuggestionChoiceRepo = BornoSuggestionChoiceRepository.getInstance(this)
        personalDictionaryRepo = PersonalDictionaryRepository.getInstance(this)
        voiceInputManager = VoiceInputManager(this).apply {
            onPartialResult = { text ->
                val edit = voiceSessionTracker.onPartialResult(text, ::readTextBeforeCursorForVoice)
                applyVoiceEdit(edit)
            }
            onFinalResult = { text ->
                val edit = voiceSessionTracker.onFinalResult(text, ::readTextBeforeCursorForVoice)
                applyVoiceEdit(edit)
                updateSuggestions()
            }
            onSpeechDismissed = {
                voiceSessionTracker.reset()
                currentInputConnection?.finishComposingText()
            }
        }
        lifecycleOwner.onCreate()
        com.codepotro.borno.feature.ime.ai.ImeAppCheckHelper.ensureConfiguredFromIme(this)
        EmojiFontManager.initEmojiCompat(this)
        hardwareKeyboardDetector = HardwareKeyboardDetector(this) { connected ->
            isHardwareKeyboardConnected = connected
            if (!connected) {
                hardwareForceExpandSoftKeyboard = false
                hardwareKeyProcessorInstance?.reset()
            }
            try {
                updateInputViewShown()
                window?.window?.decorView?.requestLayout()
            } catch (_: Exception) {}
        }
        isHardwareKeyboardConnected = hardwareKeyboardDetector.isConnected
        hardwareKeyboardDetector.start()

        val cachedLayoutId = try {
            preferencesRepo.getRuntimePreferences()
                .getString("last_active_layout_id", null)
        } catch (_: Exception) { null }
        if (cachedLayoutId != null) {
            primaryAlphaLayout = layoutRepo.getLayout(cachedLayoutId)
            activeLayout = primaryAlphaLayout
        }

        ensureLayoutProcessorInitialized(primaryAlphaLayout)

        val initialLang = if (isBanglaLayout(activeLayout)) "bn" else "en"
        val secondaryLang = if (initialLang == "bn") "en" else "bn"
        serviceScope.launch(Dispatchers.IO) {
            NativeEngine.ensureInitialized(this@KiebordService, initialLang)
            ensureLayoutProcessorInitialized(primaryAlphaLayout)
            ensureLanguagePackActive(primaryAlphaLayout)
            kotlinx.coroutines.withContext(Dispatchers.Main) {
                updateSuggestions()
            }
            NativeEngine.ensureInitialized(this@KiebordService, secondaryLang)
        }

        serviceScope.launch {
            preferencesRepo.preferencesFlow.collect { prefs ->
                applyPreferences(prefs)
            }
        }

        if (!KiebordPreferencesRepository.isUserUnlocked(this)) {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    if (intent?.action != Intent.ACTION_USER_UNLOCKED) return
                    try {
                        unregisterReceiver(this)
                    } catch (_: Exception) {}
                    userUnlockedReceiver = null
                    clipboardManager.reloadAfterUnlock()
                    preferencesRepo.onUserUnlocked()
                    layoutRepo.invalidateCache()
                    com.codepotro.borno.theme.ThemeRepository.getInstance(this@KiebordService).reloadCustomThemes()
                    applyPreferences(preferencesState)
                }
            }
            userUnlockedReceiver = receiver
            val filter = IntentFilter(Intent.ACTION_USER_UNLOCKED)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
                } else {
                    @Suppress("UnspecifiedRegisterReceiverFlag")
                    registerReceiver(receiver, filter)
                }
            } catch (_: Exception) {
                userUnlockedReceiver = null
            }
        }
    }

    private fun applyPreferences(prefs: KiebordPreferences) {
        preferencesState = prefs
        userDictionaryRepo.updateLearnThreshold(prefs.learnedWordsMinOccurrences)
        clipboardManager.updateAutoDeletePolicy(
            enabled = prefs.autoDeleteRecentClips,
            durationHours = prefs.autoDeleteRecentClipsDurationHours
        )
        (transliterationManager as? GenericTransliterationManager)?.isAutoCorrectEnabled = prefs.phoneticAutoCorrect
        val isDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        colorScheme = com.codepotro.borno.theme.ThemeRepository.getInstance(this@KiebordService).getColorScheme(prefs.theme, this@KiebordService, isDark = isDark)
        syncNavigationBarAppearance()
        val availableMeta = layoutRepo.getAvailableLayouts().map { it.id }.toSet()
        val enabledIds = prefs.enabledLayoutIds.toList().filter { id ->
            id in availableMeta || id == KiebordPreferences.LAYOUT_AR_ARABIC
        }.ifEmpty { listOf(KiebordPreferences.LAYOUT_EN_QWERTY) }

        val targetPrimaryId = if (enabledIds.contains(prefs.primaryLayoutId)) {
            prefs.primaryLayoutId
        } else {
            enabledIds.first()
        }

        val targetPrimary = layoutRepo.getLayout(targetPrimaryId)
        if (primaryAlphaLayout.id != targetPrimary.id || !enabledIds.contains(primaryAlphaLayout.id)) {
            shiftState = ShiftState.UNSHIFTED
            lastShiftTapTime = 0L
            primaryAlphaLayout = targetPrimary
            ensureLayoutProcessorInitialized(targetPrimary)
            if (!isSymbolsMode && !PredefinedLayouts.isNumberLayout(activeLayout.id)) {
                activeLayout = targetPrimary
            }
            updateAutoCapitalizationState()
        }
        try {
            preferencesRepo.getRuntimePreferences()
                .edit()
                .putString("last_active_layout_id", primaryAlphaLayout.id)
                .apply()
        } catch (_: Exception) {}
        updateSuggestions()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::hardwareKeyboardDetector.isInitialized) {
            hardwareKeyboardDetector.onConfigurationChanged(newConfig)
            isHardwareKeyboardConnected = hardwareKeyboardDetector.isConnected
        }
        if (KiebordPreferences.isAdaptiveTheme(preferencesState.theme)) {
            val isDark = (newConfig.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            colorScheme = com.codepotro.borno.theme.ThemeRepository.getInstance(this).getColorScheme(preferencesState.theme, this, isDark = isDark)
        }
        if (newConfig.orientation != lastNavBarInsetOrientation) {
            lastNavBarInsetOrientation = newConfig.orientation
            navBarInsetBottomPx = 0
            requestInputWindowInsets(postFollowUp = true)
        }
        syncNavigationBarAppearance()
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onEvaluateInputViewShown(): Boolean {
        return super.onEvaluateInputViewShown() || isHardwareKeyboardConnected
    }

    private var floatingTouchableRegionInWindow by mutableStateOf<android.graphics.Region?>(null)

    private fun resolveNavigationBarColor(): Color {
        val fallback = colorScheme.containerBackground.copy(alpha = 1f)
        val gradient = colorScheme.themeSpec?.background?.gradient
        if (gradient != null && gradient.colors.isNotEmpty()) {
            val hex = if (gradient.type == GradientType.LINEAR && kotlin.math.sin(Math.toRadians(gradient.angle.toDouble())) < 0.0) {
                gradient.colors.first()
            } else {
                gradient.colors.last()
            }
            return ThemeColorUtils.parseHexColor(hex, fallback).copy(alpha = 1f)
        }
        return fallback
    }

    private fun resolveNavBarBottomInsetPx(insets: WindowInsetsCompat): Int {
        val visibleBottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
        val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val stableBottom = insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars()).bottom
            maxOf(visibleBottom, stableBottom)
        } else {
            visibleBottom
        }
        return resolved.coerceAtLeast(0)
    }

    private fun requestInputWindowInsets(postFollowUp: Boolean = false) {
        val composeView = inputComposeView
        val decorView = window?.window?.decorView
        when {
            composeView != null && composeView.isAttachedToWindow -> ViewCompat.requestApplyInsets(composeView)
            decorView != null && decorView.isAttachedToWindow -> ViewCompat.requestApplyInsets(decorView)
        }
        if (postFollowUp) {
            val postTarget: View = composeView ?: decorView ?: return
            postTarget.post {
                if (!isImeWindowVisible) return@post
                val currentView = inputComposeView ?: window?.window?.decorView ?: return@post
                if (currentView.isAttachedToWindow) {
                    ViewCompat.requestApplyInsets(currentView)
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun syncNavigationBarAppearance(win: Window? = window?.window, force: Boolean = false) {
        val targetWindow = win ?: return
        try {
            val targetColorArgb: Int
            val targetLightNavBars: Boolean
            if (preferencesState.isFloatingMode && !isCompactHardwareBarMode()) {
                targetColorArgb = android.graphics.Color.TRANSPARENT
                val isSystemDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
                targetLightNavBars = !isSystemDark
            } else {
                val navBgColor = resolveNavigationBarColor()
                targetColorArgb = navBgColor.toArgb()
                targetLightNavBars = !ThemeColorUtils.isColorDark(navBgColor)
            }

            val winHash = System.identityHashCode(targetWindow)
            if (!force &&
                winHash == lastAppliedNavWindowHash &&
                lastAppliedNavBarColorArgb == targetColorArgb &&
                lastAppliedLightNavBars == targetLightNavBars
            ) {
                return
            }

            targetWindow.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION)
            targetWindow.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            targetWindow.navigationBarColor = targetColorArgb
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                targetWindow.navigationBarDividerColor = android.graphics.Color.TRANSPARENT
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                targetWindow.isNavigationBarContrastEnforced = false
            }
            WindowInsetsControllerCompat(targetWindow, targetWindow.decorView).isAppearanceLightNavigationBars = targetLightNavBars

            lastAppliedNavWindowHash = winHash
            lastAppliedNavBarColorArgb = targetColorArgb
            lastAppliedLightNavBars = targetLightNavBars
        } catch (_: Exception) {}
    }

    private fun updateWindowLayoutForFloating(isFloating: Boolean) {
        try {
            val win = window?.window ?: return
            val layoutParams = win.attributes
            val effectiveFloating = isFloating && !isCompactHardwareBarMode()
            if (effectiveFloating) {
                win.setLayout(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT
                )
                layoutParams.gravity = android.view.Gravity.FILL
            } else {
                win.setLayout(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT
                )
                layoutParams.gravity = android.view.Gravity.BOTTOM
            }
            win.attributes = layoutParams
        } catch (_: Exception) {}
    }

    override fun onConfigureWindow(win: Window, isFullscreen: Boolean, isCandidatesOnly: Boolean) {
        super.onConfigureWindow(win, false, isCandidatesOnly)
        lifecycleOwner.attachToView(win.decorView)
        updateWindowLayoutForFloating(preferencesState.isFloatingMode)
        syncNavigationBarAppearance(win, force = true)
    }

    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        val decorView = window?.window?.decorView ?: return
        val decorHeight = decorView.height
        if (decorHeight <= 0) return

        if (isCompactHardwareBarMode()) {
            outInsets.contentTopInsets = 0
            outInsets.visibleTopInsets = 0
            outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_CONTENT
            return
        }

        if (preferencesState.isFloatingMode) {
            outInsets.contentTopInsets = decorHeight
            outInsets.visibleTopInsets = decorHeight
            outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION
            val region = floatingTouchableRegionInWindow
            if (region != null && !region.isEmpty) {
                outInsets.touchableRegion.set(region)
            } else {
                outInsets.touchableRegion.setEmpty()
            }
        } else {
            val isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
            val headroomDp = if (isLandscape) 28f else 56f
            val headroomPx = (headroomDp * resources.displayMetrics.density).roundToInt()
            val keyboardTopInWindow = headroomPx.coerceIn(0, decorHeight)
            outInsets.contentTopInsets = keyboardTopInWindow
            outInsets.visibleTopInsets = keyboardTopInWindow
            outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_CONTENT
        }
    }

    override fun onCreateInputView(): View {
        window?.window?.decorView?.let { decorView ->
            lifecycleOwner.attachToView(decorView)
        }

        val composeView = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnLifecycleDestroyed(lifecycleOwner))
            lifecycleOwner.attachToView(this)
        }
        inputComposeView = composeView
        lastNavBarInsetOrientation = resources.configuration.orientation

        ViewCompat.setOnApplyWindowInsetsListener(composeView) { view, insets ->
            val bottomPx = resolveNavBarBottomInsetPx(insets)
            val orientation = resources.configuration.orientation
            if (bottomPx > 0 || isImeWindowVisible || view.isShown || orientation != lastNavBarInsetOrientation) {
                navBarInsetBottomPx = bottomPx
                lastNavBarInsetOrientation = orientation
            }
            insets
        }
        composeView.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                ViewCompat.requestApplyInsets(v)
            }

            override fun onViewDetachedFromWindow(v: View) = Unit
        })

        composeView.setContent {
            val compactHardwareMode = isCompactHardwareBarMode()
            androidx.compose.runtime.LaunchedEffect(preferencesState.isFloatingMode, compactHardwareMode) {
                updateWindowLayoutForFloating(preferencesState.isFloatingMode)
                syncNavigationBarAppearance()
                window?.window?.decorView?.requestLayout()
                requestInputWindowInsets(postFollowUp = true)
            }
            androidx.compose.runtime.LaunchedEffect(colorScheme) {
                syncNavigationBarAppearance()
            }

            val density = LocalDensity.current
            val navBarBottomDp = with(density) { navBarInsetBottomPx.toDp() }

            val defaultPinnedActions = listOf(ToolbarAction.EMOJI, ToolbarAction.TEXT_EDIT, ToolbarAction.NUMBER_PAD, ToolbarAction.CLIPBOARD, ToolbarAction.SETTINGS)
            val pinnedToolbarActions = preferencesState.pinnedTools.mapNotNull { name ->
                try { ToolbarAction.valueOf(name) } catch (_: Exception) { null }
            }.filter { it != ToolbarAction.SHARE_BORNO }.distinct()
            val pinnedSet = pinnedToolbarActions.toSet()
            val drawerToolbarActions = (preferencesState.drawerTools.mapNotNull { name ->
                try { ToolbarAction.valueOf(name) } catch (_: Exception) { null }
            }.filter { it != ToolbarAction.SHARE_BORNO && it !in pinnedSet } + ToolbarAction.values().filter { it != ToolbarAction.SHARE_BORNO && it !in pinnedSet }).distinct()

            val voiceInputState by voiceInputManager.state.collectAsState()

            val currentActionVisual = remember(currentEditorInfoState, shiftState) {
                ActionKeyResolver.resolve(currentEditorInfoState, shiftState)
            }
            val isEmailField = remember(currentEditorInfoState) {
                InputModeResolver.isEmailField(currentEditorInfoState)
            }
            val isIncognitoMode = remember(currentEditorInfoState) {
                InputModeResolver.isIncognitoMode(currentEditorInfoState)
            }
            val availableLayoutIds = remember(preferencesState.enabledLayoutIds) {
                layoutRepo.getAvailableLayouts().map { it.id }.toSet()
            }

            androidx.compose.runtime.CompositionLocalProvider(
                com.codepotro.borno.feature.ime.ui.LocalResetOneShotShift provides ::resetOneShotShiftIfNeeded
            ) {
            KiebordTheme(colorScheme = colorScheme) {
                if (compactHardwareMode) {
                    HardwareKeyboardBar(
                        activeLayout = activeLayout,
                        suggestions = activeSuggestions,
                        navBarBottomInset = navBarBottomDp,
                        onCandidateSelect = ::handleCandidateSelect,
                        onCycleLayout = { switchLayoutRelative(forward = true) },
                        onOpenLayoutSettings = ::openLanguagesSettings,
                        onExpandSoftKeyboard = {
                            hardwareForceExpandSoftKeyboard = true
                            window?.window?.decorView?.requestLayout()
                        }
                    )
                } else {
                KeyboardRootView(
                    layout = activeLayout,
                    primaryAlphaLayout = primaryAlphaLayout,
                    isEmailField = isEmailField,
                    isIncognitoMode = isIncognitoMode,
                    isNumberPadActive = activeLayout.id == PredefinedLayouts.NumberPadExtended.id,
                    onToggleNumberPad = {
                        finishComposing()
                        isSymbolsMode = false
                        symbolModeAutoReturn.reset()
                        if (activeLayout.id == PredefinedLayouts.NumberPadExtended.id) {
                            activeLayout = primaryAlphaLayout
                        } else {
                            activeLayout = PredefinedLayouts.NumberPadExtended
                        }
                    },
                    actionKeyVisual = currentActionVisual,
                    shiftState = shiftState,
                    isBornoEasyKarMode = isBornoEasyKarMode,
                    bornoEasyTypedCluster = bornoEasyTypedCluster,
                    inputSessionId = inputSessionId,
                    navBarBottomInset = navBarBottomDp,
                    vibrationEnabled = preferencesState.vibrateOnKeypress,
                    voiceInputState = voiceInputState,
                    onStartVoiceTyping = {
                        finishComposing()
                        lastGestureCommittedWord = ""
                        isGestureAlternativeActive = false
                        voiceSessionTracker.reset()
                        voiceInputManager.start(
                            layoutLanguage = activeLayout.language,
                            provider = preferencesState.voiceTypingProvider
                        )
                    },
                    onDismissVoiceTyping = { voiceInputManager.stop() },
                    voiceTypingEnabled = preferencesState.voiceTypingEnabled,
                    onKeyPress = { keyDef ->
                        if (keyDef.type == KeyType.DELETE) {
                            deleteRecomposeJob?.cancel()
                            deleteRecomposeJob = null
                            cursorMoveRecomposeJob?.cancel()
                            cursorMoveRecomposeJob = null
                        }
                        performKeyFeedback(keyDef)
                    },
                    onKeyTap = ::handleKeyTap,
                    onKeyLongPress = ::handleKeyLongPress,
                    onTextAction = ::handleTextAction,
                    onSpacebarTrackpadStart = ::handleSpacebarTrackpadStart,
                    onSpacebarTrackpadMove = ::handleSpacebarTrackpadMove,
                    onSpacebarTrackpadEnd = ::handleSpacebarTrackpadEnd,
                    suggestions = activeSuggestions,
                    suggestionBarMode = preferencesState.suggestionBarMode,
                    onCandidateSelect = ::handleCandidateSelect,
                    hasPersonalMapping = { word ->
                        personalDictionaryRepo.findByWord(word, resolvePersonalDictLanguage()) != null
                    },
                    onSetMapping = ::openPersonalDictionaryForMapping,
                    onUnlearnWord = { word ->
                        userDictionaryRepo.unlearnWord(word)
                        val removedChoice = bornoSuggestionChoiceRepo.unlearnWord(word)
                        if (removedChoice) {
                            val translitMgr = getTransliterationManager()
                            (translitMgr as? GenericTransliterationManager)?.refreshComposing()
                        }
                        updateSuggestions()
                    },
                    clipboardManager = clipboardManager,
                    onPasteClip = { clipText ->
                        val ic = currentInputConnection
                        finishComposing()
                        lastGestureCommittedWord = ""
                        isGestureAlternativeActive = false
                        ic?.commitText(clipText, 1)
                        updateSuggestions()
                    },
                    onOpenClipboardSettings = ::openClipboardSettings,
                    lastDeletedBatch = lastDeletedBatchState,
                    onGestureCommit = ::handleGestureCommit,
                    onGestureLivePredict = ::predictLiveGestureCandidate,
                    gestureTypingEnabled = preferencesState.gestureTypingEnabled && activeLayout.isQwertyBased(),
                    showGestureTrail = preferencesState.showGestureTrail,
                    longPressDelayMs = preferencesState.longPressDelayMs.toLong(),
                    longPressPrimaryShortcutsEnabled = preferencesState.longPressPrimaryShortcutsEnabled,
                    longPressPrimaryShortcutsSecondary = preferencesState.longPressPrimaryShortcutsSecondary,
                    cursorTrackpadEnabled = preferencesState.cursorTrackpadEnabled,
                    heightScalePortrait = preferencesState.keyboardHeightScale,
                    heightScaleLandscape = preferencesState.keyboardHeightScaleLandscape,
                    chinPaddingPortraitDp = preferencesState.chinPaddingPortraitDp,
                    chinPaddingLandscapeDp = preferencesState.chinPaddingLandscapeDp,
                    horizontalMarginPortraitDp = preferencesState.horizontalMarginPortraitDp,
                    horizontalMarginLandscapeDp = preferencesState.horizontalMarginLandscapeDp,
                    onResizerValuesChange = { isLandscape, scale, chinDp, marginDp ->
                        serviceScope.launch {
                            preferencesRepo.updateKeyboardResizerValues(isLandscape, scale, chinDp, marginDp)
                        }
                    },
                    defaultShowNumberRow = preferencesState.showNumberRow,
                    extraRowOverrides = preferencesState.extraRowOverrides,
                    onNumberRowToggle = { enabled ->
                        serviceScope.launch { preferencesRepo.updateShowNumberRow(enabled) }
                    },
                    showKeyBorders = preferencesState.showKeyBorders,
                    showKeyShadows = preferencesState.showKeyShadows,
                    defaultShowSecondaryKeys = preferencesState.showSecondaryKeys,
                    onSecondaryKeysToggle = { enabled ->
                        serviceScope.launch { preferencesRepo.updateShowSecondaryKeys(enabled) }
                    },
                    defaultShowKeyPopups = preferencesState.showKeyPopups,
                    onKeyPopupsToggle = { enabled ->
                        serviceScope.launch { preferencesRepo.updateShowKeyPopups(enabled) }
                    },
                    showGlobeKey = preferencesState.showGlobeKey,
                    showEmojiKey = preferencesState.showEmojiKey,
                    defaultShowEmojiRow = preferencesState.showEmojiRow,
                    recentEmojis = preferencesState.recentEmojis,
                    onEmojiRowToggle = { enabled ->
                        serviceScope.launch { preferencesRepo.updateShowEmojiRow(enabled) }
                    },
                    onRecordRecentEmoji = { emoji ->
                        serviceScope.launch { preferencesRepo.recordRecentEmoji(emoji) }
                    },
                    defaultTraditionalMode = preferencesState.traditionalMode,
                    onTraditionalModeToggle = { enabled ->
                        serviceScope.launch { preferencesRepo.updateTraditionalMode(enabled) }
                    },
                    initialPinnedTools = pinnedToolbarActions,
                    initialDrawerTools = drawerToolbarActions,
                    onToolbarToolsChange = { newPinned, newDrawer ->
                        serviceScope.launch {
                            preferencesRepo.updateToolbarTools(
                                newPinned.map { it.name },
                                newDrawer.map { it.name }
                            )
                        }
                    },
                    onHeightScaleChange = { scale ->
                        serviceScope.launch {
                            preferencesRepo.updateKeyboardHeightScale(scale)
                        }
                    },
                    onDeleteSwipeMove = ::handleDeleteSwipeMove,
                    onDeleteSwipeEnd = ::handleDeleteSwipeEnd,
                    onDeleteSwipeCancel = ::handleDeleteSwipeCancel,
                    onDeleteLongPressEnd = ::handleDeleteLongPressEnd,
                    fastDeleteEnabled = preferencesState.fastDeleteEnabled &&
                        !InputModeResolver.isPasswordField(currentEditorInfoState) &&
                        !PredefinedLayouts.isNumberLayout(activeLayout.id),
                    selectiveDeleteEnabled = preferencesState.selectiveDeleteEnabled &&
                        !InputModeResolver.isPasswordField(currentEditorInfoState) &&
                        !PredefinedLayouts.isNumberLayout(activeLayout.id),
                    spacebarSwipeMode = preferencesState.spacebarSwipeMode,
                    onFastDelete = ::handleFastDelete,
                    enabledLayoutIds = preferencesState.enabledLayoutIds.toList().filter { id ->
                        id in availableLayoutIds || id == KiebordPreferences.LAYOUT_AR_ARABIC
                    }.ifEmpty { listOf(KiebordPreferences.LAYOUT_EN_QWERTY) },
                    onSwitchToLayout = ::switchToLayout,
                    onOpenLanguagesSettings = ::openLanguagesSettings,
                    onOpenInputMethodPicker = ::openInputMethodPicker,
                    onOpenThemeSettings = ::openThemeSettings,
                    defaultOneHandedMode = when (preferencesState.oneHandedMode) {
                        KiebordPreferences.ONE_HANDED_LEFT -> "LEFT"
                        KiebordPreferences.ONE_HANDED_RIGHT -> "RIGHT"
                        else -> "OFF"
                    },
                    onOneHandedModeChange = { mode ->
                        if (!preferencesState.isFloatingMode) {
                            serviceScope.launch {
                                val prefMode = when (mode) {
                                    "LEFT" -> KiebordPreferences.ONE_HANDED_LEFT
                                    "RIGHT" -> KiebordPreferences.ONE_HANDED_RIGHT
                                    else -> KiebordPreferences.ONE_HANDED_OFF
                                }
                                preferencesRepo.updateOneHandedMode(prefMode)
                            }
                        }
                    },
                    isFloatingMode = preferencesState.isFloatingMode,
                    floatingWidthPortraitDp = preferencesState.floatingWidthPortraitDp,
                    floatingWidthLandscapeDp = preferencesState.floatingWidthLandscapeDp,
                    floatingHeightScalePortrait = preferencesState.floatingHeightScalePortrait,
                    floatingHeightScaleLandscape = preferencesState.floatingHeightScaleLandscape,
                    floatingOffsetRatioXPortrait = preferencesState.floatingOffsetRatioXPortrait,
                    floatingOffsetRatioYPortrait = preferencesState.floatingOffsetRatioYPortrait,
                    floatingOffsetRatioXLandscape = preferencesState.floatingOffsetRatioXLandscape,
                    floatingOffsetRatioYLandscape = preferencesState.floatingOffsetRatioYLandscape,
                    onFloatingModeChange = { enabled ->
                        serviceScope.launch {
                            if (enabled && preferencesState.oneHandedMode != KiebordPreferences.ONE_HANDED_OFF) {
                                preferencesRepo.updateOneHandedMode(KiebordPreferences.ONE_HANDED_OFF)
                            }
                            preferencesRepo.updateFloatingMode(enabled)
                        }
                    },
                    onFloatingSizeChange = { isLandscape, widthDp, heightScale ->
                        serviceScope.launch {
                            preferencesRepo.updateFloatingSize(isLandscape, widthDp, heightScale)
                        }
                    },
                    onFloatingPositionChange = { isLandscape, ratioX, ratioY ->
                        serviceScope.launch {
                            preferencesRepo.updateFloatingPosition(isLandscape, ratioX, ratioY)
                        }
                    },
                    onFloatingTouchableRegionChanged = { region ->
                        floatingTouchableRegionInWindow = region
                        window?.window?.decorView?.requestLayout()
                    },
                    onThemeToggle = ::openThemeSettings
                )
                }
            }
            }
        }
        return composeView
    }

    override fun onWindowShown() {
        super.onWindowShown()
        isImeWindowVisible = true
        if (resetPanelsOnNextShow) {
            resetPanelsOnNextShow = false
            inputSessionId++
        }
        lifecycleOwner.onStart()
        syncNavigationBarAppearance()
        requestInputWindowInsets(postFollowUp = true)
        val info = currentEditorInfoState ?: currentInputEditorInfo
        if (!InputModeResolver.isPasswordField(info)) {
            clipboardManager.syncFromSystemClipboard(this)
            serviceScope.launch {
                delay(150)
                clipboardManager.syncFromSystemClipboard(this@KiebordService)
            }
        } else {
            clipboardManager.purgeExpiredClips()
        }
    }

    private fun readTextBeforeCursorForVoice(length: Int): String? {
        if (length <= 0) return ""
        val ic = currentInputConnection ?: return null
        return try {
            ic.getTextBeforeCursor(length, 0)?.toString()
        } catch (_: Exception) {
            null
        }
    }

    private fun applyVoiceEdit(edit: VoiceTextEdit) {
        if (edit.isNoOp) return
        val ic = currentInputConnection ?: return
        isApplyingVoiceEdit = true
        try {
            ic.beginBatchEdit()
            try {
                ic.finishComposingText()
                if (edit.deleteBeforeCursor > 0) {
                    ic.deleteSurroundingText(edit.deleteBeforeCursor, 0)
                }
                if (edit.textToInsert.isNotEmpty()) {
                    ic.commitText(edit.textToInsert, 1)
                }
            } finally {
                ic.endBatchEdit()
            }
        } finally {
            isApplyingVoiceEdit = false
        }
    }

    private fun stopVoiceTypingSession() {
        if (::voiceInputManager.isInitialized && voiceInputManager.isListening) {
            voiceInputManager.stop()
        } else {
            voiceSessionTracker.reset()
        }
    }

    override fun onWindowHidden() {
        isImeWindowVisible = false
        clearLastEditorSessionSignature()
        stopVoiceTypingSession()
        finishComposing()
        lastDeletedBatchState = null
        resetPanelsOnNextShow = true
        super.onWindowHidden()
        lifecycleOwner.onStop()
    }

    override fun onFinishInput() {
        clearLastEditorSessionSignature()
        stopVoiceTypingSession()
        finishComposing()
        symbolModeAutoReturn.reset()
        sessionInitializedInOnStartInput = false
        hardwareForceExpandSoftKeyboard = false
        hardwareKeyProcessorInstance?.reset()
        super.onFinishInput()
    }

    private fun clearLastEditorSessionSignature() {
        lastSessionPackageName = null
        lastSessionFieldId = 0
        lastSessionInputClass = -1
        lastSessionIsPassword = false
    }

    private fun isSameEditorRestart(info: EditorInfo?, restarting: Boolean): Boolean {
        if (!restarting || info == null || lastSessionInputClass == -1) return false
        val inputClass = info.inputType and InputType.TYPE_MASK_CLASS
        val isPass = InputModeResolver.isPasswordField(info)
        return info.packageName == lastSessionPackageName &&
            info.fieldId == lastSessionFieldId &&
            inputClass == lastSessionInputClass &&
            isPass == lastSessionIsPassword
    }

    private fun initializeInputSession(info: EditorInfo?, restarting: Boolean) {
        currentEditorInfoState = info
        lastDeletedBatchState = null
        val isPass = InputModeResolver.isPasswordField(info)
        val inputType = info?.inputType ?: 0
        val inputClass = inputType and InputType.TYPE_MASK_CLASS
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        val numberLayout = PredefinedLayouts.resolveNumberLayout(inputClass, variation)

        val sameEditorRestart = isSameEditorRestart(info, restarting)
        lastSessionInitWasSameEditorRestart = sameEditorRestart
        lastSessionPackageName = info?.packageName
        lastSessionFieldId = info?.fieldId ?: 0
        lastSessionInputClass = inputClass
        lastSessionIsPassword = isPass

        if (PredefinedLayouts.isBornoEasy(activeLayout.id) && !isPass) {
            val before = currentInputConnection?.getTextBeforeCursor(10, 0)?.toString() ?: ""
            updateBornoEasyStateFromText(before)
        }
        if (!sameEditorRestart) {
            isSymbolsMode = false
            returnNumberLayout = null
            symbolModeAutoReturn.reset()
        }
        if (!restarting) {
            shiftState = ShiftState.UNSHIFTED
            lastShiftTapTime = 0L
        }
        val availableMeta = layoutRepo.getAvailableLayouts().map { it.id }.toSet()
        val enabledIds = preferencesState.enabledLayoutIds.toList().filter { id ->
            id in availableMeta || id == KiebordPreferences.LAYOUT_AR_ARABIC
        }.ifEmpty { listOf(KiebordPreferences.LAYOUT_EN_QWERTY) }
        val cachedLayoutId = try {
            preferencesRepo.getRuntimePreferences()
                .getString("last_active_layout_id", null)
        } catch (_: Exception) { null }
        val resolvedLayoutId = when {
            cachedLayoutId != null && cachedLayoutId in enabledIds -> cachedLayoutId
            primaryAlphaLayout.id in enabledIds -> primaryAlphaLayout.id
            preferencesState.primaryLayoutId in enabledIds -> preferencesState.primaryLayoutId
            else -> enabledIds.first()
        }
        if (resolvedLayoutId != primaryAlphaLayout.id) {
            primaryAlphaLayout = layoutRepo.getLayout(resolvedLayoutId)
        }
        ensureLayoutProcessorInitialized(primaryAlphaLayout)
        if (!sameEditorRestart) {
            activeLayout = when {
                numberLayout != null -> numberLayout
                isPass && !isEnglishLayout(primaryAlphaLayout) -> {
                    val enLayout = layoutRepo.getLayout(KiebordPreferences.LAYOUT_EN_QWERTY)
                    ensureLayoutProcessorInitialized(enLayout)
                    enLayout
                }
                else -> primaryAlphaLayout
            }
        }
        val isNumOrSym = PredefinedLayouts.isNumberLayout(activeLayout.id) || isSymbolsMode
        if (!isPass && !isNumOrSym) {
            updateAutoCapitalizationState(currentInputConnection, info)
        } else if (isPass) {
            shiftState = ShiftState.UNSHIFTED
        }
        getTransliterationManager().reset()
        clearComposingState()
        isSpacebarTrackpadActive = false
        isDeleteLongPressActive = false
        cursorMoveRecomposeJob?.cancel()
        cursorMoveRecomposeJob = null
        deleteRecomposeJob?.cancel()
        deleteRecomposeJob = null
        lastDeleteTapTimeMs = 0L
        suppressRecomposeUntilMs = 0L
        lastKnownSelStart = info?.initialSelStart ?: -1
        lastKnownSelEnd = info?.initialSelEnd ?: -1
        lastGestureCommittedWord = ""
        isGestureAlternativeActive = false
        lastSpaceTapTime = 0L
        lastAutoSpacePunctuationTime = 0L
        selectionAnchor = null
        selectionCursor = null
        hardwareKeyProcessorInstance?.reset()
        if (!isPass && !isNumOrSym) {
            val recomposed = if (lastKnownSelStart >= 0 && lastKnownSelStart == lastKnownSelEnd) {
                recomposeWordAtCursor(currentInputConnection, lastKnownSelStart, lastKnownSelEnd)
            } else {
                recomposeWordAtCursor()
            }
            updateSuggestions(knownNotInWord = !recomposed && lastKnownSelStart >= 0 && lastKnownSelStart == lastKnownSelEnd)
        } else {
            activeSuggestions = emptyList()
        }
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        currentEditorInfoState = attribute
        sessionInitializedInOnStartInput = false
        if (::hardwareKeyboardDetector.isInitialized) {
            isHardwareKeyboardConnected = hardwareKeyboardDetector.refresh()
        }
        if (isHardwareKeyboardConnected) {
            initializeInputSession(attribute, restarting)
            sessionInitializedInOnStartInput = true
        }
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        isImeWindowVisible = true
        if (!::voiceInputManager.isInitialized || !voiceInputManager.isListening) {
            voiceSessionTracker.reset()
        }
        if (KiebordPreferences.isAdaptiveTheme(preferencesState.theme)) {
            val isDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            colorScheme = com.codepotro.borno.theme.ThemeRepository.getInstance(this).getColorScheme(preferencesState.theme, this, isDark = isDark)
        }
        syncNavigationBarAppearance()
        val isPass = InputModeResolver.isPasswordField(info)
        if (!isPass) {
            clipboardManager.syncFromSystemClipboard(this)
        } else {
            clipboardManager.purgeExpiredClips()
        }
        window?.window?.decorView?.let { decorView ->
            lifecycleOwner.attachToView(decorView)
        }
        lifecycleOwner.onStart()
        requestInputWindowInsets()
        if (!sessionInitializedInOnStartInput) {
            initializeInputSession(info, restarting)
        }
        sessionInitializedInOnStartInput = false
        if (!lastSessionInitWasSameEditorRestart) {
            inputSessionId++
        }
    }

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        lastKnownSelStart = newSelStart
        lastKnownSelEnd = newSelEnd
        if ((::voiceInputManager.isInitialized && voiceInputManager.isListening) || isApplyingVoiceEdit) {
            return
        }
        if (PredefinedLayouts.isBornoEasy(activeLayout.id) && composingBuffer.isEmpty()) {
            val before = currentInputConnection?.getTextBeforeCursor(10, 0)?.toString() ?: ""
            updateBornoEasyStateFromText(before)
        }
        val translitMgr = getTransliterationManager()
        val ic = currentInputConnection
        val info = currentEditorInfoState ?: currentInputEditorInfo
        val isPassOrPin = InputModeResolver.isPasswordField(info) ||
                InputModeResolver.isDirectCommit(info) ||
                PredefinedLayouts.isNumberLayout(activeLayout.id)

        if (isDeleteLongPressActive || isSwipeDeleting) {
            if (candidatesStart >= 0 && candidatesEnd > candidatesStart) {
                ic?.finishComposingText()
            }
            return
        }
        if (isSpacebarTrackpadActive || SystemClock.uptimeMillis() < suppressRecomposeUntilMs) {
            if (composingBuffer.isEmpty() && !translitMgr.isComposing && candidatesStart >= 0 && candidatesEnd > candidatesStart) {
                ic?.finishComposingText()
            }
            return
        }

        val isStaleSelectionCollapse = oldSelStart != oldSelEnd &&
                newSelStart == newSelEnd &&
                candidatesStart < 0 &&
                candidatesEnd < 0

        if (translitMgr.isComposing) {
            if (isStaleSelectionCollapse) {
                return
            }
            // For active phonetic/m17n transliteration, moving away from candidatesEnd commits it.
            val cursorMovedAway = candidatesStart < 0 ||
                    candidatesEnd < 0 ||
                    newSelStart != candidatesEnd ||
                    newSelEnd != candidatesEnd ||
                    newSelStart < candidatesStart ||
                    newSelEnd > candidatesEnd

            if (cursorMovedAway) {
                val wordToLearn = translitMgr.currentTransliteration.trim()
                if (canLearnFromCurrentEditor() && wordToLearn.length >= UserDictionaryRepository.MIN_LEARN_LENGTH) {
                    val prevWord = getPrecedingWord(excludeComposing = true).takeIf { it.isNotBlank() }
                    userDictionaryRepo.recordWord(wordToLearn, prevWord)
                }

                translitMgr.reset()
                clearComposingState()
                lastGestureCommittedWord = ""
                isGestureAlternativeActive = false

                ic?.finishComposingText()
                if (!isPassOrPin) {
                    val collapsed = newSelStart == newSelEnd
                    val recomposed = if (collapsed) recomposeWordAtCursor(ic, newSelStart, newSelEnd) else false
                    if (shiftState != ShiftState.CAPS_LOCK) {
                        updateAutoCapitalizationState()
                    }
                    updateSuggestions(knownNotInWord = collapsed && !recomposed)
                } else {
                    activeSuggestions = emptyList()
                }
                return
            }
            return
        }

        if (composingBuffer.isNotEmpty()) {
            if (isStaleSelectionCollapse) {
                return
            }
            val cursorInsideComposing = newSelStart == newSelEnd &&
                    candidatesStart >= 0 &&
                    candidatesEnd > candidatesStart &&
                    newSelStart in candidatesStart..candidatesEnd

            if (cursorInsideComposing) {
                pendingComposingStart = -1
                pendingComposingEnd = -1
                pendingComposingSel = -1
                composingStartOffset = candidatesStart
                val spanLen = candidatesEnd - candidatesStart
                if (spanLen == composingBuffer.length) {
                    val newOffset = (newSelStart - candidatesStart).coerceIn(0, composingBuffer.length)
                    val offsetChanged = newOffset != composingCursorOffset
                    composingCursorOffset = newOffset
                    if (offsetChanged && !isPassOrPin && activeSuggestions.isEmpty()) {
                        updateSuggestions()
                    }
                    return
                }
                // Composing span length changed externally; re-sync with editor text.
                clearComposingState()
                if (!isPassOrPin) {
                    val recomposed = recomposeWordAtCursor(ic, newSelStart, newSelEnd)
                    updateSuggestions(knownNotInWord = !recomposed)
                }
                return
            }

            // Guard against in-flight onUpdateSelection(-1, -1) callbacks or editors that
            // don't echo candidatesStart back after setComposingRegion.
            if (newSelStart == newSelEnd && candidatesStart < 0 && candidatesEnd < 0) {
                if (pendingComposingStart >= 0 && newSelStart == pendingComposingSel) {
                    return
                }
                val composingEndOffset = composingStartOffset + composingBuffer.length
                if (composingStartOffset >= 0 && newSelStart in composingStartOffset..composingEndOffset) {
                    composingCursorOffset = (newSelStart - composingStartOffset).coerceIn(0, composingBuffer.length)
                    if (pendingComposingStart < 0) {
                        val ok = try {
                            ic?.setComposingRegion(composingStartOffset, composingEndOffset) ?: false
                        } catch (_: Exception) {
                            false
                        }
                        if (ok) {
                            pendingComposingStart = composingStartOffset
                            pendingComposingEnd = composingEndOffset
                            pendingComposingSel = newSelStart
                        }
                    }
                    if (!isPassOrPin && activeSuggestions.isEmpty()) {
                        updateSuggestions()
                    }
                    return
                }
            }

            // Cursor moved outside the active composing region, selection became non-empty,
            // or the host editor invalidated the composing span.
            val wordToLearn = BengaliBstiEngine.cleanPending(composingBuffer.toString()).trim()
            if (canLearnFromCurrentEditor() && wordToLearn.length >= UserDictionaryRepository.MIN_LEARN_LENGTH) {
                val prevWord = getPrecedingWord(excludeComposing = true).takeIf { it.isNotBlank() }
                userDictionaryRepo.recordWord(wordToLearn, prevWord)
            }

            clearComposingState()
            lastGestureCommittedWord = ""
            isGestureAlternativeActive = false

            val collapsed = newSelStart == newSelEnd
            var recomposed = false
            ic?.beginBatchEdit()
            try {
                if (candidatesStart >= 0 && candidatesEnd > candidatesStart) {
                    ic?.finishComposingText()
                }
                if (!isPassOrPin && collapsed) {
                    recomposed = recomposeWordAtCursor(ic, newSelStart, newSelEnd)
                }
            } finally {
                ic?.endBatchEdit()
            }
            if (!isPassOrPin) {
                if (shiftState != ShiftState.CAPS_LOCK) {
                    updateAutoCapitalizationState()
                }
                updateSuggestions(knownNotInWord = collapsed && !recomposed)
            } else {
                activeSuggestions = emptyList()
            }
            return
        }

        if (isGestureAlternativeActive && lastGestureCommittedWord.isNotEmpty()) {
            val textBefore = ic?.getTextBeforeCursor(lastGestureCommittedWord.length + 1, 0)?.toString() ?: ""
            if (textBefore.endsWith(lastGestureCommittedWord)) {
                return
            } else {
                isGestureAlternativeActive = false
                lastGestureCommittedWord = ""
            }
        }
        if (!isPassOrPin) {
            val collapsed = newSelStart == newSelEnd
            val recomposed = if (collapsed) recomposeWordAtCursor(ic, newSelStart, newSelEnd) else false
            if (shiftState != ShiftState.CAPS_LOCK) {
                updateAutoCapitalizationState()
            }
            updateSuggestions(knownNotInWord = collapsed && !recomposed)
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        isSpacebarTrackpadActive = false
        isDeleteLongPressActive = false
        cursorMoveRecomposeJob?.cancel()
        cursorMoveRecomposeJob = null
        deleteRecomposeJob?.cancel()
        deleteRecomposeJob = null
        lastDeleteTapTimeMs = 0L
        suppressRecomposeUntilMs = 0L
        finishComposing()
        symbolModeAutoReturn.reset()
        lastKnownSelStart = -1
        lastKnownSelEnd = -1
        lastDeletedBatchState = null
        super.onFinishInputView(finishingInput)
        if (::voiceInputManager.isInitialized) {
            voiceInputManager.stop()
        }
        voiceSessionTracker.reset()
        lastGestureCommittedWord = ""
        isGestureAlternativeActive = false
        lastSpaceTapTime = 0L
        lastAutoSpacePunctuationTime = 0L
        selectionAnchor = null
        selectionCursor = null
        cancelAiSuggestions()
        activeSuggestions = emptyList()
        if (finishingInput) {
            lifecycleOwner.onStop()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        isImeWindowVisible = false
        inputComposeView = null
        lastAppliedNavWindowHash = 0
        lastAppliedNavBarColorArgb = null
        lastAppliedLightNavBars = null
        try {
            userUnlockedReceiver?.let { unregisterReceiver(it) }
            userUnlockedReceiver = null
        } catch (_: Exception) {}
        if (::hardwareKeyboardDetector.isInitialized) {
            hardwareKeyboardDetector.stop()
        }
        hardwareKeyProcessorInstance?.reset()
        hardwareKeyProcessorInstance = null
        if (::voiceInputManager.isInitialized) {
            voiceInputManager.destroy()
        }
        try {
            (getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)
                ?.removePrimaryClipChangedListener(clipboardListener)
        } catch (_: Exception) {}
        cancelAiSuggestions()
        serviceScope.cancel()
        lifecycleOwner.onDestroy()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        userDictionaryRepo.trimMemory(level)
    }

    override fun onLowMemory() {
        super.onLowMemory()
        userDictionaryRepo.trimMemory(ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
    }

    private fun switchLayoutRelative(forward: Boolean) {
        val available = layoutRepo.getAvailableLayouts().map { it.id }.toSet()
        val enabledList = preferencesState.enabledLayoutIds.toList().filter { id ->
            id in available || id == KiebordPreferences.LAYOUT_AR_ARABIC
        }.ifEmpty { listOf(KiebordPreferences.LAYOUT_EN_QWERTY) }
        if (enabledList.size <= 1) return
        val currentIndex = enabledList.indexOf(primaryAlphaLayout.id).let { if (it >= 0) it else 0 }
        val nextIndex = if (forward) {
            (currentIndex + 1) % enabledList.size
        } else {
            (currentIndex - 1 + enabledList.size) % enabledList.size
        }
        switchToLayout(enabledList[nextIndex])
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (isInputViewShown && preferencesState.volumeKeyGesturesEnabled) {
            when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_DOWN -> {
                    when (preferencesState.volumeKeyGestureAction) {
                        KiebordPreferences.VOLUME_ACTION_MOVE_CURSOR -> {
                            handleTextAction(TextAction.MOVE_LEFT, isSelecting = false)
                            return true
                        }
                        KiebordPreferences.VOLUME_ACTION_SWITCH_LAYOUT -> {
                            if (event?.repeatCount == 0) {
                                switchLayoutRelative(forward = false)
                            }
                            return true
                        }
                    }
                }
                KeyEvent.KEYCODE_VOLUME_UP -> {
                    when (preferencesState.volumeKeyGestureAction) {
                        KiebordPreferences.VOLUME_ACTION_MOVE_CURSOR -> {
                            handleTextAction(TextAction.MOVE_RIGHT, isSelecting = false)
                            return true
                        }
                        KiebordPreferences.VOLUME_ACTION_SWITCH_LAYOUT -> {
                            if (event?.repeatCount == 0) {
                                switchLayoutRelative(forward = true)
                            }
                            return true
                        }
                    }
                }
            }
        }
        if (event != null && event.deviceId != KeyCharacterMap.VIRTUAL_KEYBOARD) {
            if (getOrCreateHardwareKeyProcessor().onKeyDown(keyCode, event)) {
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        if (isInputViewShown && preferencesState.volumeKeyGesturesEnabled) {
            if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
                return true
            }
        }
        val hwProcessor = hardwareKeyProcessorInstance
        if (hwProcessor != null && event != null && event.deviceId != KeyCharacterMap.VIRTUAL_KEYBOARD) {
            if (hwProcessor.onKeyUp(keyCode, event)) {
                return true
            }
        }
        return super.onKeyUp(keyCode, event)
    }

    private fun exitSymbolsModeToPrimaryLayout() {
        if (!isSymbolsMode) return
        isSymbolsMode = false
        symbolModeAutoReturn.onExitSymbolsMode()
        val targetNumberLayout = returnNumberLayout
        returnNumberLayout = null
        if (targetNumberLayout != null) {
            activeLayout = targetNumberLayout
            shiftState = ShiftState.UNSHIFTED
            activeSuggestions = emptyList()
            return
        }
        activeLayout = primaryAlphaLayout
        updateAutoCapitalizationState()
        val editorInfo = currentEditorInfoState ?: currentInputEditorInfo
        if (InputModeResolver.isPasswordField(editorInfo)) {
            activeSuggestions = emptyList()
        } else {
            updateSuggestions()
        }
    }

    fun switchToLayout(layoutId: String) {
        finishComposing()
        returnNumberLayout = null
        isBornoEasyKarMode = false
        bornoEasyTypedCluster = ""
        shiftState = ShiftState.UNSHIFTED
        lastShiftTapTime = 0L
        primaryAlphaLayout = layoutRepo.getLayout(layoutId)
        ensureLayoutProcessorInitialized(primaryAlphaLayout)
        activeLayout = if (!isSymbolsMode) {
            primaryAlphaLayout
        } else {
            PredefinedLayouts.resolveSymbolsLayout(primaryAlphaLayout)
        }
        updateAutoCapitalizationState()
        try {
            preferencesRepo.getRuntimePreferences()
                .edit()
                .putString("last_active_layout_id", layoutId)
                .apply()
        } catch (_: Exception) {}
        serviceScope.launch {
            preferencesRepo.updatePrimaryLayoutId(layoutId)
        }
        serviceScope.launch(Dispatchers.IO) {
            ensureLanguagePackActive(primaryAlphaLayout)
        }
        updateSuggestions()
    }

    private fun getMainActivityClass(): Class<*> {
        return runCatching {
            Class.forName("${packageName}.MainActivity")
        }.getOrNull() ?: Class.forName("com.codepotro.borno.kiebord.MainActivity")
    }

    fun openLanguagesSettings() {
        try {
            val intent = Intent(this, getMainActivityClass()).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("navigate_to", "layouts")
            }
            startActivity(intent)
        } catch (_: Exception) {}
    }

    fun openThemeSettings() {
        try {
            val intent = Intent(this, getMainActivityClass()).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("navigate_to", "themes")
            }
            startActivity(intent)
        } catch (_: Exception) {}
    }

    fun openClipboardSettings() {
        try {
            val intent = Intent(this, getMainActivityClass()).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("navigate_to", "clipboard")
            }
            startActivity(intent)
        } catch (_: Exception) {}
    }

    private fun resolvePersonalDictLanguage(): String = when {
        isBanglaLayout(activeLayout) -> com.codepotro.borno.data.dictionary.PersonalDictionaryEntry.LANG_BN
        isEnglishLayout(activeLayout) -> com.codepotro.borno.data.dictionary.PersonalDictionaryEntry.LANG_EN
        else -> com.codepotro.borno.data.dictionary.PersonalDictionaryEntry.LANG_ALL
    }

    fun openPersonalDictionaryForMapping(word: String) {
        val cleanWord = word.trim()
        if (cleanWord.isEmpty()) return
        try {
            val intent = Intent(this, getMainActivityClass()).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("navigate_to", "personal_dictionary")
                putExtra("prefill_phrase", cleanWord)
                putExtra("prefill_language", resolvePersonalDictLanguage())
                putExtra("focus_shortcut", true)
            }
            startActivity(intent)
        } catch (_: Exception) {}
    }

    fun openInputMethodPicker() {
        try {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showInputMethodPicker()
        } catch (_: Exception) {}
    }

    private fun clearComposingState() {
        composingBuffer.clear()
        composingCursorOffset = 0
        composingStartOffset = -1
        pendingComposingStart = -1
        pendingComposingEnd = -1
        pendingComposingSel = -1
    }

    private fun isComposingAllowedForCurrentEditor(): Boolean {
        if (isSymbolsMode || PredefinedLayouts.isNumberLayout(activeLayout.id)) return false
        val info = currentEditorInfoState ?: currentInputEditorInfo
        if (InputModeResolver.isPasswordField(info) || InputModeResolver.isDirectCommit(info)) return false
        return true
    }

    private fun isRecomposableWordChar(c: Char): Boolean {
        return when {
            activeLayout.id == "bn_probhat" || activeLayout.processor == "bn_fixed" -> isBengaliChar(c.toString())
            activeLayout.id == "bn_easy" -> isBengaliChar(c.toString()) || c == '\u200C' || c == '\u200D'
            isTransliterationLayout() && isBanglaLayout(activeLayout) ->
                isBengaliChar(c.toString()) || c == '\u200C' || c == '\u200D'
            else -> isComposingLetter(c.toString(), activeLayout)
        }
    }

    private fun recomposeWordAtCursor(
        ic: InputConnection? = currentInputConnection,
        selStart: Int? = null,
        selEnd: Int? = null
    ): Boolean {
        if ((::voiceInputManager.isInitialized && voiceInputManager.isListening) || isApplyingVoiceEdit) return false
        if (isDeleteLongPressActive || isSwipeDeleting || isSpacebarTrackpadActive || SystemClock.uptimeMillis() < suppressRecomposeUntilMs) return false
        if (ic == null || !isComposingAllowedForCurrentEditor()) return false
        if (selStart != null && selEnd != null && selStart != selEnd) return false
        if (selStart == null || selEnd == null) {
            if (!ic.getSelectedText(0).isNullOrEmpty()) return false
        }
        if (isTransliterationLayout() && getTransliterationManager().isComposing) return false

        // Fetch text around cursor AND absolute cursor offset atomically so setComposingRegion
        // can never be misaligned with a stale selStart/lastKnownSelStart (which would underline
        // spaces/wrong characters and corrupt the sentence on edit/delete).
        var textBefore: String? = null
        var textAfter: String? = null
        var cursorPos = -1

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val surrounding = try { ic.getSurroundingText(64, 64, 0) } catch (_: Exception) { null }
            if (surrounding != null) {
                val sStart = surrounding.selectionStart
                val sEnd = surrounding.selectionEnd
                val sText = surrounding.text
                if (sStart != sEnd) return false
                if (sStart >= 0 && sStart <= sText.length && surrounding.offset >= 0) {
                    textBefore = sText.subSequence(0, sStart).toString()
                    textAfter = sText.subSequence(sStart, sText.length).toString()
                    cursorPos = surrounding.offset + sStart
                }
            }
        }

        if (textBefore == null || textAfter == null || cursorPos < 0) {
            val ext = try { ic.getExtractedText(ExtractedTextRequest(), 0) } catch (_: Exception) { null }
            val extText = ext?.text
            if (ext != null && extText != null) {
                if (ext.selectionStart != ext.selectionEnd) return false
                val relCursor = ext.selectionStart
                if (relCursor >= 0 && relCursor <= extText.length && ext.startOffset >= 0) {
                    textBefore = extText.subSequence((relCursor - 64).coerceAtLeast(0), relCursor).toString()
                    textAfter = extText.subSequence(relCursor, (relCursor + 64).coerceAtMost(extText.length)).toString()
                    cursorPos = ext.startOffset + relCursor
                }
            }
        }

        // Never guess a composing region when the editor cannot report an atomic cursor position.
        if (textBefore == null || textAfter == null || cursorPos < 0) return false

        val around = ComposingWordUtils.extractWordAroundCursor(textBefore, textAfter, ::isRecomposableWordChar)
            ?: return false
        if (around.charsBeforeCursor <= 0) return false
        if (cursorPos < around.charsBeforeCursor) return false

        val wordStart = cursorPos - around.charsBeforeCursor
        val wordEnd = cursorPos + around.charsAfterCursor
        lastKnownSelStart = cursorPos
        lastKnownSelEnd = cursorPos

        if (composingBuffer.toString() == around.word && composingStartOffset == wordStart) {
            composingCursorOffset = around.charsBeforeCursor
            return true
        }

        val ok = try {
            ic.setComposingRegion(wordStart, wordEnd)
        } catch (_: Exception) {
            false
        }
        if (ok) {
            composingBuffer.clear()
            composingBuffer.append(around.word)
            composingCursorOffset = around.charsBeforeCursor
            composingStartOffset = wordStart
            pendingComposingStart = wordStart
            pendingComposingEnd = wordEnd
            pendingComposingSel = cursorPos
            return true
        }
        return false
    }

    private fun syncComposingTextToEditor(ic: InputConnection, newText: String, newCursorOffset: Int) {
        if (newText.isEmpty()) {
            ic.setComposingText("", 1)
            ic.finishComposingText()
            clearComposingState()
            return
        }
        composingBuffer.clear()
        composingBuffer.append(newText)
        composingCursorOffset = newCursorOffset.coerceIn(0, newText.length)
        if (composingCursorOffset == newText.length || composingStartOffset < 0) {
            ic.setComposingText(newText, 1)
        } else {
            val targetCursor = composingStartOffset + composingCursorOffset
            ic.beginBatchEdit()
            ic.setComposingText(newText, 1)
            ic.setSelection(targetCursor, targetCursor)
            ic.endBatchEdit()
        }
    }

    private fun finishComposing() {
        val ic = currentInputConnection
        val translitMgr = getTransliterationManager()
        var wasComposing = false
        if (translitMgr.isComposing) {
            val word = translitMgr.currentTransliteration.trim()
            if (canLearnFromCurrentEditor() && word.length >= UserDictionaryRepository.MIN_LEARN_LENGTH) {
                val prevWord = getPrecedingWord(excludeComposing = true).takeIf { it.isNotBlank() }
                userDictionaryRepo.recordWord(word, prevWord)
            }
            translitMgr.reset()
            wasComposing = true
        }
        if (composingBuffer.isNotEmpty()) {
            val word = composingBuffer.toString().trim()
            val clean = BengaliBstiEngine.cleanPending(word)
            if (canLearnFromCurrentEditor() && clean.length >= UserDictionaryRepository.MIN_LEARN_LENGTH) {
                val prevWord = getPrecedingWord(excludeComposing = true).takeIf { it.isNotBlank() }
                userDictionaryRepo.recordWord(clean, prevWord)
            }
            if (composingBuffer.contains("\u200B")) {
                ic?.setComposingText(clean, 1)
            }
            clearComposingState()
            wasComposing = true
        }
        if (wasComposing) {
            ic?.finishComposingText()
        }
    }

    private val audioManager: android.media.AudioManager? by lazy(LazyThreadSafetyMode.NONE) {
        getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
    }

    private val vibratorService: Vibrator? by lazy(LazyThreadSafetyMode.NONE) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    private val clickVibrationEffect: VibrationEffect? by lazy(LazyThreadSafetyMode.NONE) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
        } else null
    }

    private var cachedOneShotStrength: Int = -1
    private var cachedOneShotEffect: VibrationEffect? = null

    private fun performKeyFeedback(key: KeyDef? = null) {
        if (preferencesState.soundOnKeypress) {
            try {
                val soundEffect = when (key?.type) {
                    KeyType.DELETE -> android.media.AudioManager.FX_KEYPRESS_DELETE
                    KeyType.SPACE -> android.media.AudioManager.FX_KEYPRESS_SPACEBAR
                    KeyType.ACTION -> android.media.AudioManager.FX_KEYPRESS_RETURN
                    else -> android.media.AudioManager.FX_KEYPRESS_STANDARD
                }
                val volume = (preferencesState.soundVolume / 100f).coerceIn(0.01f, 1.0f)
                audioManager?.playSoundEffect(soundEffect, volume)
            } catch (_: Exception) {}
        }
        if (!preferencesState.vibrateOnKeypress) return
        try {
            if (preferencesState.vibrationType == KiebordPreferences.VIBRATION_TYPE_HAPTIC) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    clickVibrationEffect?.let { vibratorService?.vibrate(it) }
                } else {
                    window?.window?.decorView?.performHapticFeedback(
                        HapticFeedbackConstants.KEYBOARD_TAP,
                        HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING
                    )
                }
            } else {
                // Vibration mode: duration and amplitude scaled by vibrationStrength
                val strength = preferencesState.vibrationStrength
                val durationMs = (10L + (strength * 30L / 100L)).coerceIn(5L, 60L)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    val effect = if (cachedOneShotStrength == strength && cachedOneShotEffect != null) {
                        cachedOneShotEffect!!
                    } else {
                        val amplitude = (strength * 255 / 100).coerceIn(1, 255)
                        VibrationEffect.createOneShot(durationMs, amplitude).also {
                            cachedOneShotStrength = strength
                            cachedOneShotEffect = it
                        }
                    }
                    vibratorService?.vibrate(effect)
                } else {
                    @Suppress("DEPRECATION")
                    vibratorService?.vibrate(durationMs)
                }
            }
        } catch (_: Exception) {
            try {
                window?.window?.decorView?.performHapticFeedback(
                    HapticFeedbackConstants.KEYBOARD_TAP,
                    HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING
                )
            } catch (_: Exception) {}
        }
    }

    private fun handleKeyTap(key: KeyDef) {
        isSpacebarTrackpadActive = false
        isDeleteLongPressActive = false
        cursorMoveRecomposeJob?.cancel()
        cursorMoveRecomposeJob = null
        deleteRecomposeJob?.cancel()
        deleteRecomposeJob = null
        suppressRecomposeUntilMs = 0L
        if (::voiceInputManager.isInitialized && voiceInputManager.isListening) {
            voiceInputManager.stop()
        }
        val ic = currentInputConnection ?: return

        if (key.type != KeyType.DELETE) {
            lastGestureCommittedWord = ""
            isGestureAlternativeActive = false
            lastDeleteTapTimeMs = 0L
            lastAutoCorrectUndo = null
        }
        if (key.type != KeyType.SPACE) {
            lastSpaceTapTime = 0L
            lastAutoSpacePunctuationTime = 0L
        }
        if (key.type != KeyType.SHIFT) {
            lastShiftTapTime = 0L
        }

        when (key.type) {
            KeyType.CHARACTER -> {
                lastDeletedBatchState = null
                val effectiveShift = when {
                    !activeLayout.hasShiftKey() || isDedicatedNumberKey(key) -> ShiftState.UNSHIFTED
                    else -> shiftState
                }
                val initialShiftState = shiftState
                val text = key.textToCommit(effectiveShift)
                symbolModeAutoReturn.onCharacterTyped(isSymbolsMode && activeLayout.isSymbolsLayout() && !PredefinedLayouts.isNumberLayout(activeLayout.id), text)

                val editorInfo = currentEditorInfoState ?: currentInputEditorInfo
                val isPass = InputModeResolver.isPasswordField(editorInfo)
                val isDirect = isPass || PredefinedLayouts.isNumberLayout(activeLayout.id) ||
                        (InputModeResolver.isDirectCommit(editorInfo) && !isTransliterationLayout())

                if (isDirect) {
                    composingBuffer.clear()
                    try {
                        if (editorInfo?.inputType == InputType.TYPE_NULL) {
                            for (c in text) sendKeyChar(c)
                        } else {
                            ic.beginBatchEdit()
                            ic.commitText(text, 1)
                            ic.endBatchEdit()
                        }
                    } catch (_: Exception) {
                        try {
                            for (c in text) sendKeyChar(c)
                        } catch (_: Exception) {}
                    }
                    if (initialShiftState == ShiftState.ONE_SHOT && shiftState == ShiftState.ONE_SHOT) {
                        if (!shouldAutoCapitalize() || !isSentenceTerminator(text)) {
                            shiftState = ShiftState.UNSHIFTED
                        }
                    }
                    activeSuggestions = emptyList()
                    return
                }

                when {
                    isTransliterationLayout() -> {
                        if (isTransliterableChar(text) || isBengaliOrModifier(text) || isExtraCompositionChar(text)) {
                            val translitMgr = getTransliterationManager()
                            ic.beginBatchEdit()
                            try {
                                if (!translitMgr.isComposing && composingBuffer.isNotEmpty()) {
                                    ic.finishComposingText()
                                    clearComposingState()
                                }
                                if (!translitMgr.isComposing && shouldRemoveSpaceBeforePunctuation(text)) {
                                    val textBefore = ic.getTextBeforeCursor(1, 0)
                                    if (textBefore != null && textBefore.endsWith(" ")) {
                                        ic.deleteSurroundingText(1, 0)
                                    }
                                }
                                if (translitMgr is com.codepotro.borno.feature.ime.translit.GenericTransliterationManager &&
                                    (activeLayout.id == KiebordPreferences.LAYOUT_BN_BORNO || activeLayout.id == KiebordPreferences.LAYOUT_BN_AVRO)
                                ) {
                                    translitMgr.appendRawInput(text)
                                } else {
                                    translitMgr.handleCharacter(text)
                                }
                            } finally {
                                ic.endBatchEdit()
                            }
                        } else {
                            val translitMgr = getTransliterationManager()
                            val rawWord = translitMgr.currentRawInput
                            val primaryShown = if (translitMgr.isComposing) {
                                activeSuggestions.firstOrNull { it.isPrimary && (it.rawInput == rawWord || it.rawInput == null) }?.text
                                    ?: translitMgr.currentTransliteration
                            } else ""
                            val word = primaryShown.trim().trimEnd { isPunctuationChar(it) }
                            if (canLearnFromCurrentEditor() && preferencesState.learnedWordsEnabled && !activeLayout.noLearnedWords && !primaryAlphaLayout.noLearnedWords &&
                                translitMgr.isComposing && word.length >= UserDictionaryRepository.MIN_LEARN_LENGTH
                            ) {
                                val prevWord = getPrecedingWord(excludeComposing = true)
                                userDictionaryRepo.recordWord(word, prevWord)
                            }
                            if (translitMgr is com.codepotro.borno.feature.ime.translit.GenericTransliterationManager && translitMgr.isComposing && primaryShown.isNotEmpty()) {
                                translitMgr.commitCustom(primaryShown)
                            } else {
                                finishComposing()
                            }
                            commitCharacterWithPunctuationHandling(ic, text)
                        }
                    }
                    // English and other alphabetic / extension layouts
                    !isBanglaLayout() && !PredefinedLayouts.isNumberLayout(activeLayout.id) && !activeLayout.isSymbolsLayout() -> {
                        if (InputModeResolver.isDirectCommit(editorInfo)) {
                            finishComposing()
                            commitCharacterWithPunctuationHandling(ic, text)
                        } else if (isComposingLetter(text, activeLayout)) {
                            if (composingBuffer.isEmpty() || composingCursorOffset == composingBuffer.length) {
                                composingBuffer.append(text)
                                composingCursorOffset = composingBuffer.length
                                ic.setComposingText(composingBuffer.toString(), 1)
                            } else {
                                val (updated, newOffset) = ComposingWordUtils.insertAtCursor(
                                    composingBuffer.toString(),
                                    composingCursorOffset,
                                    text
                                )
                                syncComposingTextToEditor(ic, updated, newOffset)
                            }
                        } else {
                            val word = composingBuffer.toString().trim()
                            if (canLearnFromCurrentEditor() && preferencesState.learnedWordsEnabled && word.length >= UserDictionaryRepository.MIN_LEARN_LENGTH) {
                                val prevWord = getPrecedingWord(excludeComposing = true)
                                userDictionaryRepo.recordWord(word, prevWord)
                            }
                            finishComposing()
                            commitCharacterWithPunctuationHandling(ic, text)
                        }
                    }
                    // Bengali Probhat layout
                    activeLayout.id == "bn_probhat" -> {
                        if (isBengaliChar(text)) {
                            if (composingBuffer.isEmpty() || composingCursorOffset == composingBuffer.length) {
                                composingBuffer.append(text)
                                composingCursorOffset = composingBuffer.length
                                ic.setComposingText(composingBuffer.toString(), 1)
                            } else {
                                val (updated, newOffset) = ComposingWordUtils.insertAtCursor(
                                    composingBuffer.toString(),
                                    composingCursorOffset,
                                    text
                                )
                                syncComposingTextToEditor(ic, updated, newOffset)
                            }
                        } else {
                            val word = composingBuffer.toString().trim()
                            if (canLearnFromCurrentEditor() && preferencesState.learnedWordsEnabled && word.length >= UserDictionaryRepository.MIN_LEARN_LENGTH) {
                                val prevWord = getPrecedingWord(excludeComposing = true)
                                userDictionaryRepo.recordWord(word, prevWord)
                            }
                            finishComposing()
                            commitCharacterWithPunctuationHandling(ic, text)
                        }
                    }
                    // Bengali Borno Easy layout
                    activeLayout.id == "bn_easy" -> {
                        if (isBornoEasyKarMode && key.commitText == "") {
                            // Key 0 in Kar mode tapped -> inherent vowel confirmed, no kar added
                            isBornoEasyKarMode = false
                            bornoEasyTypedCluster = ""
                        } else if (isBengaliChar(text) || text == "\u200C" || text == "\u200D") {
                            if (composingBuffer.isEmpty() || composingCursorOffset == composingBuffer.length) {
                                composingBuffer.append(text)
                                composingCursorOffset = composingBuffer.length
                                ic.setComposingText(composingBuffer.toString(), 1)
                                updateBornoEasyStateFromText(composingBuffer.toString())
                            } else {
                                val (updated, newOffset) = ComposingWordUtils.insertAtCursor(
                                    composingBuffer.toString(),
                                    composingCursorOffset,
                                    text
                                )
                                syncComposingTextToEditor(ic, updated, newOffset)
                                updateBornoEasyStateFromText(updated.substring(0, newOffset))
                            }
                        } else {
                            val word = composingBuffer.toString().trim()
                            if (canLearnFromCurrentEditor() && preferencesState.learnedWordsEnabled && word.length >= UserDictionaryRepository.MIN_LEARN_LENGTH) {
                                val prevWord = getPrecedingWord(excludeComposing = true)
                                userDictionaryRepo.recordWord(word, prevWord)
                            }
                            finishComposing()
                            commitCharacterWithPunctuationHandling(ic, text)
                            isBornoEasyKarMode = false
                            bornoEasyTypedCluster = ""
                        }
                    }
                    // Bengali National (BSTI) layout
                    activeLayout.processor == "bn_fixed" -> {
                        if (isBengaliChar(text)) {
                            if (composingBuffer.isEmpty() || composingCursorOffset == composingBuffer.length) {
                                composingBuffer.append(text)
                                val isTraditional = preferencesState.traditionalMode
                                val transformed = if (text == "র্" && isTraditional) {
                                    BengaliBstiEngine.applyRephReordering(composingBuffer.toString())
                                } else {
                                    var res = composingBuffer.toString()
                                    var idx = 0
                                    val isMacro = text.length > 1
                                    while (idx < text.length) {
                                        val cp = text.codePointAt(idx)
                                        res = BengaliBstiEngine.applyBstiRules(res, cp, isTraditional, isMacro)
                                        idx += Character.charCount(cp)
                                    }
                                    res
                                }
                                composingBuffer.clear()
                                composingBuffer.append(transformed)
                                composingCursorOffset = composingBuffer.length
                                ic.setComposingText(composingBuffer.toString(), 1)
                            } else {
                                val (updated, newOffset) = ComposingWordUtils.insertAtCursor(
                                    composingBuffer.toString(),
                                    composingCursorOffset,
                                    text
                                )
                                syncComposingTextToEditor(ic, updated, newOffset)
                            }
                        } else {
                            val cleanWord = BengaliBstiEngine.cleanPending(composingBuffer.toString().trim())
                            if (canLearnFromCurrentEditor() && preferencesState.learnedWordsEnabled && cleanWord.length >= UserDictionaryRepository.MIN_LEARN_LENGTH) {
                                val prevWord = getPrecedingWord(excludeComposing = true)
                                userDictionaryRepo.recordWord(cleanWord, prevWord)
                            }
                            finishComposing()
                            commitCharacterWithPunctuationHandling(ic, text)
                        }
                    }
                    // Other layouts (Symbols, etc.)
                    else -> {
                        val word = composingBuffer.toString().trim()
                        if (canLearnFromCurrentEditor() && preferencesState.learnedWordsEnabled && word.length >= UserDictionaryRepository.MIN_LEARN_LENGTH) {
                            val prevWord = getPrecedingWord(excludeComposing = true)
                            userDictionaryRepo.recordWord(word, prevWord)
                        }
                        finishComposing()
                        commitCharacterWithPunctuationHandling(ic, text)
                    }
                }

                // If in one-shot shift mode, revert to unshifted after one character (unless a sentence terminator just set ONE_SHOT)
                if (initialShiftState == ShiftState.ONE_SHOT && shiftState == ShiftState.ONE_SHOT) {
                    if (!shouldAutoCapitalize() || !isSentenceTerminator(text)) {
                        shiftState = ShiftState.UNSHIFTED
                    }
                }

                updateSuggestions()
            }
            KeyType.SHIFT -> {
                val now = SystemClock.uptimeMillis()
                val isDoubleTap = (now - lastShiftTapTime) <= 350L
                shiftState = when {
                    shiftState == ShiftState.CAPS_LOCK -> {
                        lastShiftTapTime = 0L
                        ShiftState.UNSHIFTED
                    }
                    shiftState == ShiftState.ONE_SHOT && isDoubleTap -> {
                        lastShiftTapTime = 0L
                        ShiftState.CAPS_LOCK
                    }
                    shiftState == ShiftState.ONE_SHOT -> {
                        lastShiftTapTime = now
                        ShiftState.UNSHIFTED
                    }
                    else -> {
                        lastShiftTapTime = now
                        ShiftState.ONE_SHOT
                    }
                }
                if (activeLayout.hasShiftKey() &&
                    !isTransliterationLayout() &&
                    composingBuffer.isEmpty() &&
                    !getTransliterationManager().isComposing &&
                    rawNextWordPredictions.isNotEmpty()
                ) {
                    nextWordManualShiftActive = true
                    refreshNextWordSuggestionCasing()
                }
            }
            KeyType.DELETE -> {
                val editorInfo = currentEditorInfoState ?: currentInputEditorInfo
                val isPass = InputModeResolver.isPasswordField(editorInfo)
                val isDirect = isPass || InputModeResolver.isDirectCommit(editorInfo) || PredefinedLayouts.isNumberLayout(activeLayout.id)

                // Backspace in an already-empty field: there is nothing to delete, so leave the
                // keyboard exactly as it is. Without this, shift was switched off and then
                // re-evaluated, which made the keys (and the space/enter labels) flicker to
                // capitals on every tap.
                if (!isDirect &&
                    composingBuffer.isEmpty() &&
                    lastGestureCommittedWord.isEmpty() &&
                    !(isTransliterationLayout() && getTransliterationManager().isComposing)
                ) {
                    val before = try { ic.getTextBeforeCursor(1, 0) } catch (_: Exception) { null }
                    val selected = try { ic.getSelectedText(0) } catch (_: Exception) { null }
                    if (before != null && before.isEmpty() && selected.isNullOrEmpty()) {
                        activeSuggestions = emptyList()
                        return
                    }
                }

                if (shiftState == ShiftState.ONE_SHOT) {
                    shiftState = ShiftState.UNSHIFTED
                }

                val selectedText = ic.getSelectedText(0)
                if (!selectedText.isNullOrEmpty()) {
                    symbolModeAutoReturn.onBulkDelete()
                    val translitMgr = getTransliterationManager()
                    if (translitMgr.isComposing) {
                        translitMgr.reset()
                    }
                    if (composingBuffer.isNotEmpty()) {
                        clearComposingState()
                    }
                    suppressRecomposeUntilMs = SystemClock.uptimeMillis() + 250L
                    ic.finishComposingText()
                    ic.commitText("", 1)
                    activeSuggestions = emptyList()
                    return
                }

                if (!isPass && isTransliterationLayout()) {
                    val translitMgr = getTransliterationManager()
                    val deleted = if (translitMgr is com.codepotro.borno.feature.ime.translit.GenericTransliterationManager &&
                        (activeLayout.id == KiebordPreferences.LAYOUT_BN_BORNO || activeLayout.id == KiebordPreferences.LAYOUT_BN_AVRO)
                    ) {
                        translitMgr.deleteRawInput()
                    } else {
                        translitMgr.handleDelete()
                    }
                    if (deleted) {
                        if (!isDirect) updateSuggestions() else activeSuggestions = emptyList()
                        return
                    }
                }

                if (isDirect) {
                    composingBuffer.clear()
                    try {
                        DirectDeleteHelper.deleteBeforeCursor(
                            ic = ic,
                            editorInfo = editorInfo,
                            isPasswordField = isPass,
                            isNumberLayout = PredefinedLayouts.isNumberLayout(activeLayout.id),
                            isDirectCommit = true
                        )
                    } catch (_: Exception) {
                        try {
                            sendNavKeyEvent(ic, KeyEvent.KEYCODE_DEL, isSelecting = false)
                        } catch (_: Exception) {}
                    }
                    activeSuggestions = emptyList()
                    symbolModeAutoReturn.onDelete(isSymbolsMode && activeLayout.isSymbolsLayout() && !PredefinedLayouts.isNumberLayout(activeLayout.id))
                    return
                }

                // One-tap Backspace-to-Undo right after a Banglish or English Space auto-correction
                val pendingUndo = lastAutoCorrectUndo
                if (pendingUndo != null && (SystemClock.uptimeMillis() - pendingUndo.timestampMs) <= 3500L) {
                    val beforeUndo = ic.getTextBeforeCursor(pendingUndo.committedWithSpace.length, 0)?.toString()
                    if (beforeUndo == pendingUndo.committedWithSpace) {
                        lastAutoCorrectUndo = null
                        ic.beginBatchEdit()
                        try {
                            ic.deleteSurroundingText(pendingUndo.committedWithSpace.length, 0)
                            if (pendingUndo.isBanglishTranslit) {
                                val mgr = getTransliterationManager() as? com.codepotro.borno.feature.ime.translit.GenericTransliterationManager
                                if (mgr != null) {
                                    mgr.restoreRawInput(pendingUndo.originalRaw)
                                } else {
                                    ic.commitText(pendingUndo.originalRaw, 1)
                                }
                            } else {
                                composingBuffer.clear()
                                composingBuffer.append(pendingUndo.originalRaw)
                                composingCursorOffset = composingBuffer.length
                                ic.setComposingText(pendingUndo.originalRaw, 1)
                            }
                        } finally {
                            ic.endBatchEdit()
                        }
                        updateSuggestions()
                        return
                    }
                }
                lastAutoCorrectUndo = null

                if (lastGestureCommittedWord.isNotEmpty()) {
                    ic.deleteSurroundingText(lastGestureCommittedWord.length, 0)
                    lastGestureCommittedWord = ""
                    isGestureAlternativeActive = false
                    updateSuggestions()
                    return
                }
                if (isTransliterationLayout() && getTransliterationManager().handleDelete()) {
                    updateSuggestions()
                    return
                }
                // If composing in English, Bengali Probhat or National
                if (composingBuffer.isNotEmpty()) {
                    val deletion = ComposingWordUtils.deleteBeforeCursor(
                        composingBuffer.toString(),
                        composingCursorOffset
                    )
                    if (deletion != null) {
                        lastDeleteTapTimeMs = SystemClock.uptimeMillis()
                        val (updated, newOffset) = deletion
                        syncComposingTextToEditor(ic, updated, newOffset)
                        if (PredefinedLayouts.isBornoEasy(activeLayout.id)) {
                            updateBornoEasyStateFromText(
                                if (composingBuffer.isNotEmpty()) {
                                    composingBuffer.substring(0, composingCursorOffset.coerceIn(0, composingBuffer.length))
                                } else ""
                            )
                        }
                        updateSuggestions()
                        return
                    }
                    // Cursor is at offset 0 of the composing word: finish composing and delete before word.
                    finishComposing()
                }

                val nowMs = SystemClock.uptimeMillis()
                val isRapidDeleteTap = (nowMs - lastDeleteTapTimeMs) < 180L
                lastDeleteTapTimeMs = nowMs

                val textBefore = ic.getTextBeforeCursor(16, 0)
                val deleteLen = if (!textBefore.isNullOrEmpty()) EmojiSearchCatalog.getDeleteLengthBeforeCursor(textBefore) else 1
                val deleted = ic.deleteSurroundingText(deleteLen, 0)
                symbolModeAutoReturn.onDelete(isSymbolsMode && activeLayout.isSymbolsLayout() && !PredefinedLayouts.isNumberLayout(activeLayout.id))
                if (deleted && lastKnownSelStart >= 0 && lastKnownSelStart == lastKnownSelEnd) {
                    lastKnownSelStart = (lastKnownSelStart - deleteLen).coerceAtLeast(0)
                    lastKnownSelEnd = lastKnownSelStart
                }
                if (!deleted && (InputModeResolver.isDirectCommit(editorInfo) || editorInfo?.inputType == InputType.TYPE_NULL)) {
                    sendNavKeyEvent(ic, KeyEvent.KEYCODE_DEL, isSelecting = false)
                }
                if (isRapidDeleteTap) {
                    activeSuggestions = emptyList()
                    suppressRecomposeUntilMs = nowMs + 180L
                    deleteRecomposeJob?.cancel()
                    deleteRecomposeJob = serviceScope.launch {
                        kotlinx.coroutines.delay(180L)
                        if (isDeleteLongPressActive) return@launch
                        suppressRecomposeUntilMs = 0L
                        val currentIc = currentInputConnection ?: return@launch
                        if (PredefinedLayouts.isBornoEasy(activeLayout.id)) {
                            val before = currentIc.getTextBeforeCursor(10, 0)?.toString() ?: ""
                            updateBornoEasyStateFromText(before)
                        }
                        val recomposed = recomposeWordAtCursor(currentIc, lastKnownSelStart, lastKnownSelEnd)
                        if (shiftState != ShiftState.CAPS_LOCK) {
                            updateAutoCapitalizationState()
                        }
                        updateSuggestions(knownNotInWord = !recomposed)
                    }
                } else {
                    if (PredefinedLayouts.isBornoEasy(activeLayout.id)) {
                        val before = ic.getTextBeforeCursor(10, 0)?.toString() ?: ""
                        updateBornoEasyStateFromText(before)
                    }
                    val recomposed = recomposeWordAtCursor(ic)
                    if (shiftState != ShiftState.CAPS_LOCK) {
                        updateAutoCapitalizationState()
                    }
                    updateSuggestions(knownNotInWord = !recomposed)
                }
            }
            KeyType.ACTION -> {
                finishComposing()
                if (PredefinedLayouts.isBornoEasy(activeLayout.id)) {
                    isBornoEasyKarMode = false
                    bornoEasyTypedCluster = ""
                }
                val editorInfo = currentEditorInfoState ?: currentInputEditorInfo
                val isPass = InputModeResolver.isPasswordField(editorInfo)
                val isDirect = isPass || InputModeResolver.isDirectCommit(editorInfo) || PredefinedLayouts.isNumberLayout(activeLayout.id)

                val visual = ActionKeyResolver.resolve(editorInfo, shiftState)
                if (visual.isAction) {
                    val actionIdToPerform = if (editorInfo?.actionId != 0 && editorInfo?.actionId != null) {
                        editorInfo.actionId
                    } else {
                        visual.actionId
                    }
                    val handled = ic.performEditorAction(actionIdToPerform)
                    if (!handled && actionIdToPerform == EditorInfo.IME_ACTION_UNSPECIFIED) {
                        sendKeyChar('\n')
                    }
                } else {
                    sendKeyChar('\n')
                    if (shouldAutoCapitalize() && shiftState == ShiftState.UNSHIFTED) {
                        shiftState = ShiftState.ONE_SHOT
                    }
                }
                if (isDirect) {
                    activeSuggestions = emptyList()
                } else {
                    updateSuggestions()
                }
            }
            KeyType.SPACE -> {
                val shouldExitSymbolsOnSpace = symbolModeAutoReturn.shouldReturnToAlphaOnSpace(
                    isSymbolsMode && activeLayout.isSymbolsLayout() && !PredefinedLayouts.isNumberLayout(activeLayout.id)
                )
                val editorInfo = currentEditorInfoState ?: currentInputEditorInfo
                val isPass = InputModeResolver.isPasswordField(editorInfo)
                val isDirect = isPass || PredefinedLayouts.isNumberLayout(activeLayout.id) ||
                        (InputModeResolver.isDirectCommit(editorInfo) && !(isTransliterationLayout() && getTransliterationManager().isComposing))

                if (isDirect) {
                    composingBuffer.clear()
                    try {
                        if (editorInfo?.inputType == InputType.TYPE_NULL) {
                            sendKeyChar(' ')
                        } else {
                            ic.beginBatchEdit()
                            ic.commitText(" ", 1)
                            ic.endBatchEdit()
                        }
                    } catch (_: Exception) {
                        try { sendKeyChar(' ') } catch (_: Exception) {}
                    }
                    lastSpaceTapTime = SystemClock.uptimeMillis()
                    activeSuggestions = emptyList()
                    if (shouldExitSymbolsOnSpace) {
                        exitSymbolsModeToPrimaryLayout()
                    }
                    return
                }

                if (PredefinedLayouts.isBornoEasy(activeLayout.id)) {
                    isBornoEasyKarMode = false
                    bornoEasyTypedCluster = ""
                }
                val translitMgr = getTransliterationManager()
                if (translitMgr.isComposing) {
                    val raw = translitMgr.currentRawInput
                    val shortcutMatch = if (raw.isNotBlank()) {
                        personalDictionaryRepo.getShortcutMatches(raw, "bn").firstOrNull()?.word
                    } else null
                    val primaryCandidate = if (shortcutMatch == null) {
                        activeSuggestions.firstOrNull { cand ->
                            cand.isPrimary &&
                                (cand.rawInput == raw || cand.rawInput == null) &&
                                cand.text.isNotBlank() &&
                                !cand.text.all { isPunctuationChar(it) }
                        }?.text
                    } else null
                    val literalTranslit = NativeEngine.transliterateSafe(activeLayout.id, raw)
                    val committed = shortcutMatch ?: primaryCandidate ?: translitMgr.currentTransliteration
                    val cleanCommitted = committed.trim().trimEnd { isPunctuationChar(it) }
                    if (canLearnFromCurrentEditor() && preferencesState.learnedWordsEnabled && !activeLayout.noLearnedWords && !primaryAlphaLayout.noLearnedWords &&
                        cleanCommitted.length >= UserDictionaryRepository.MIN_LEARN_LENGTH
                    ) {
                        val prevWord = getPrecedingWord(excludeComposing = true).takeIf { it.isNotBlank() }
                        userDictionaryRepo.recordWord(cleanCommitted, prevWord)
                    }
                    ic.commitText(committed + " ", 1)
                    if (committed != literalTranslit && committed != raw && raw.isNotBlank()) {
                        lastAutoCorrectUndo = AutoCorrectUndoState(
                            committedWithSpace = "$committed ",
                            originalRaw = raw,
                            isBanglishTranslit = true,
                            timestampMs = SystemClock.uptimeMillis()
                        )
                    }
                    translitMgr.reset()
                    lastSpaceTapTime = SystemClock.uptimeMillis()
                } else if (composingBuffer.isNotEmpty()) {
                    if (composingCursorOffset < composingBuffer.length) {
                        // Mid-word space splits the word at the cursor without replacing the whole word.
                        ic.beginBatchEdit()
                        try {
                            finishComposing()
                            ic.commitText(" ", 1)
                        } finally {
                            ic.endBatchEdit()
                        }
                        lastSpaceTapTime = SystemClock.uptimeMillis()
                    } else {
                        val raw = composingBuffer.toString()
                        val config = resolveSuggestionConfig(activeLayout)
                        val shortcutMatch = personalDictionaryRepo.getShortcutMatches(raw, config.dictLang).firstOrNull()?.word
                        val enAutoCorrect = if (
                            shortcutMatch == null &&
                            config.dictLang == "en" &&
                            preferencesState.phoneticAutoCorrect &&
                            raw.length >= 2 &&
                            raw.all { it in 'a'..'z' || it in 'A'..'Z' } &&
                            !isUrlOrCodeField() &&
                            !NativeEngine.isDictionaryWord(raw.lowercase(), "en")
                        ) {
                            ENGLISH_CONTRACTIONS[raw.lowercase()]?.let { formatSuggestionCandidateCase(it, raw) }
                                ?: activeSuggestions.firstOrNull { cand ->
                                    cand.isPrimary &&
                                        cand.rawInput == raw &&
                                        cand.text.isNotBlank() &&
                                        !cand.text.equals(raw, ignoreCase = true) &&
                                        !cand.text.all { isPunctuationChar(it) }
                                }?.text
                        } else null
                        val committed = shortcutMatch ?: enAutoCorrect ?: BengaliBstiEngine.cleanPending(raw)
                        val cleanCommitted = committed.trim()
                        if (canLearnFromCurrentEditor() && preferencesState.learnedWordsEnabled && cleanCommitted.length >= UserDictionaryRepository.MIN_LEARN_LENGTH) {
                            val prevWord = getPrecedingWord(excludeComposing = true).takeIf { it.isNotBlank() }
                            userDictionaryRepo.recordWord(cleanCommitted, prevWord)
                        }
                        ic.commitText(committed + " ", 1)
                        if (enAutoCorrect != null && !enAutoCorrect.equals(raw, ignoreCase = true)) {
                            lastAutoCorrectUndo = AutoCorrectUndoState(
                                committedWithSpace = "$committed ",
                                originalRaw = raw,
                                isBanglishTranslit = false,
                                timestampMs = SystemClock.uptimeMillis()
                            )
                        }
                        clearComposingState()
                        lastSpaceTapTime = SystemClock.uptimeMillis()
                    }
                } else {
                    val now = SystemClock.uptimeMillis()

                    // If user reflexively presses space right after auto-spaced punctuation, consume redundant space tap
                    if (lastAutoSpacePunctuationTime > 0L && (now - lastAutoSpacePunctuationTime) < 1500L) {
                        val textBefore = ic.getTextBeforeCursor(2, 0)
                        if (textBefore != null && textBefore.endsWith(" ")) {
                            lastAutoSpacePunctuationTime = 0L
                            lastSpaceTapTime = now
                            if (shouldExitSymbolsOnSpace) {
                                exitSymbolsModeToPrimaryLayout()
                            } else {
                                updateSuggestions()
                            }
                            return
                        }
                    }
                    lastAutoSpacePunctuationTime = 0L

                    val isDoubleSpace = preferencesState.doubleSpacePeriod &&
                            !activeLayout.noDoubleSpacePeriod &&
                            !primaryAlphaLayout.noDoubleSpacePeriod &&
                            !isUrlOrCodeField() &&
                            (now - lastSpaceTapTime <= 500L)

                    if (isDoubleSpace) {
                        val textBefore = ic.getTextBeforeCursor(2, 0)
                        if (textBefore != null && textBefore.endsWith(" ") && textBefore.length >= 2 &&
                            !textBefore[textBefore.length - 2].isWhitespace() &&
                            !isPunctuationChar(textBefore[textBefore.length - 2])
                        ) {
                            ic.deleteSurroundingText(1, 0)
                            val puncToInsert = if (isBanglaLayout(activeLayout)) "। " else ". "
                            ic.commitText(puncToInsert, 1)
                            if (shouldAutoCapitalize() && shiftState == ShiftState.UNSHIFTED) {
                                shiftState = ShiftState.ONE_SHOT
                            }
                            lastSpaceTapTime = 0L
                            if (shouldExitSymbolsOnSpace) {
                                exitSymbolsModeToPrimaryLayout()
                            } else {
                                updateSuggestions()
                            }
                            return
                        }
                    }

                    // Auto-capitalization if previous character was sentence-ending punctuation
                    val textBefore = ic.getTextBeforeCursor(1, 0)
                    ic.commitText(" ", 1)
                    lastSpaceTapTime = now
                    if (shouldAutoCapitalize() && shiftState == ShiftState.UNSHIFTED && textBefore != null) {
                        val lastChar = textBefore.lastOrNull()
                        if (lastChar != null && isSentenceTerminatorChar(lastChar)) {
                            shiftState = ShiftState.ONE_SHOT
                        }
                    }
                }
                if (shouldExitSymbolsOnSpace) {
                    exitSymbolsModeToPrimaryLayout()
                } else {
                    updateSuggestions()
                }
            }
            KeyType.SYMBOLS -> {
                finishComposing()
                when (key.label) {
                    "?123", "?১২৩", "*#", "* #" -> {
                        if (!isSymbolsMode) {
                            if (PredefinedLayouts.isNumberLayout(activeLayout.id)) {
                                returnNumberLayout = activeLayout
                            } else {
                                returnNumberLayout = null
                                primaryAlphaLayout = activeLayout
                            }
                            isSymbolsMode = true
                            symbolModeAutoReturn.onEnterSymbolsMode()
                        }
                        activeLayout = PredefinedLayouts.resolveSymbolsLayout(primaryAlphaLayout)
                    }
                    "=\\<", "=<" -> {
                        if (!isSymbolsMode) {
                            symbolModeAutoReturn.onEnterSymbolsMode()
                        }
                        isSymbolsMode = true
                        activeLayout = primaryAlphaLayout.effectiveMoreSymbolsLayout() ?: PredefinedLayouts.SymbolsMore
                    }
                    "ABC" -> {
                        isSymbolsMode = false
                        symbolModeAutoReturn.onExitSymbolsMode()
                        val targetNumberLayout = returnNumberLayout
                        returnNumberLayout = null
                        if (targetNumberLayout != null) {
                            activeLayout = targetNumberLayout
                            shiftState = ShiftState.UNSHIFTED
                        } else {
                            activeLayout = primaryAlphaLayout
                            updateAutoCapitalizationState()
                        }
                    }
                    else -> {
                        if (isSymbolsMode || PredefinedLayouts.isNumberLayout(activeLayout.id)) {
                            isSymbolsMode = false
                            returnNumberLayout = null
                            symbolModeAutoReturn.onExitSymbolsMode()
                            activeLayout = primaryAlphaLayout
                            updateAutoCapitalizationState()
                        } else {
                            returnNumberLayout = null
                            primaryAlphaLayout = activeLayout
                            isSymbolsMode = true
                            symbolModeAutoReturn.onEnterSymbolsMode()
                            activeLayout = PredefinedLayouts.resolveSymbolsLayout(primaryAlphaLayout)
                        }
                    }
                }
                if (isSymbolsMode || PredefinedLayouts.isNumberLayout(activeLayout.id)) {
                    activeSuggestions = emptyList()
                } else {
                    serviceScope.launch {
                        updateSuggestions()
                    }
                }
            }
            KeyType.SWITCH_LANGUAGE -> {
                val availableMeta = layoutRepo.getAvailableLayouts().map { it.id }.toSet()
                val enabledIds = preferencesState.enabledLayoutIds.toList().filter { id ->
                    id in availableMeta || id == KiebordPreferences.LAYOUT_AR_ARABIC
                }.ifEmpty { listOf(KiebordPreferences.LAYOUT_EN_QWERTY) }

                if (enabledIds.size > 1) {
                    val currentIndex = enabledIds.indexOf(primaryAlphaLayout.id)
                    val nextIndex = if (currentIndex >= 0) (currentIndex + 1) % enabledIds.size else 0
                    val nextId = enabledIds[nextIndex]
                    switchToLayout(nextId)
                }
            }
            KeyType.EMOJI -> {
                // Handled in KeyboardRootView
            }
            KeyType.MORE_KEYS -> {
                // Secondary popups
            }
        }
    }

    private fun resetOneShotShiftIfNeeded() {
        if (shiftState == ShiftState.ONE_SHOT) {
            shiftState = ShiftState.UNSHIFTED
        }
    }

    private fun handleKeyLongPress(key: KeyDef) {
        if (key.type == KeyType.SWITCH_LANGUAGE || key.type == KeyType.EMOJI) {
            return
        }
        if (key.type == KeyType.SPACE) {
            return
        }
        if (key.type == KeyType.DELETE) {
            handleLongPressDelete()
            return
        }
        if (currentInputConnection == null) return
        val currentShiftState = if (!activeLayout.hasShiftKey() || isDedicatedNumberKey(key)) ShiftState.UNSHIFTED else shiftState
        val currentMoreKeys = key.moreKeys(
            currentShiftState,
            includePrimaryShortcuts = preferencesState.longPressPrimaryShortcutsEnabled,
            primaryShortcutsSecondary = preferencesState.longPressPrimaryShortcutsSecondary
        ).filterNot { it.startsWith("ACTION_") || it.startsWith("action:") }
        val currentFlickUp = key.flickUp(currentShiftState)
        val charToInsert = when {
            currentMoreKeys.isNotEmpty() -> currentMoreKeys.first()
            !currentFlickUp.isNullOrEmpty() -> currentFlickUp
            else -> ""
        }
        if (charToInsert.isEmpty()) return

        handleKeyTap(
            KeyDef(
                label = charToInsert,
                commitText = charToInsert,
                shiftedCommitText = charToInsert,
                type = KeyType.CHARACTER
            )
        )
    }

    private var isSwipeDeleting = false
    private var swipeDeleteInitialCursor = -1
    private var swipeDeleteInitialText = ""

    private fun handleDeleteSwipeMove(deltaX: Float) {
        val ic = currentInputConnection ?: return
        val editorInfo = currentEditorInfoState ?: currentInputEditorInfo
        if (InputModeResolver.isPasswordField(editorInfo) || PredefinedLayouts.isNumberLayout(activeLayout.id)) {
            return
        }
        if (!isSwipeDeleting) {
            isSwipeDeleting = true
            finishComposing()
            val req = ExtractedTextRequest().apply { token = 0; flags = 0 }
            val ext = ic.getExtractedText(req, 0)
            swipeDeleteInitialCursor = ext?.let { it.startOffset + it.selectionEnd } ?: -1
            swipeDeleteInitialText = ic.getTextBeforeCursor(1024, 0)?.toString() ?: ""
        }

        val absDistance = (-deltaX).coerceAtLeast(0f)
        val density = resources.displayMetrics.density
        val textLen = swipeDeleteInitialText.length

        val charsToSelect = if (preferencesState.selectiveDeleteMode == KiebordPreferences.DELETE_MODE_WORD) {
            val stepPx = 28f * density
            val wordsToSelect = (absDistance / stepPx).toInt().coerceAtLeast(0)
            var idx = textLen
            var wordsFound = 0
            while (idx > 0 && wordsFound < wordsToSelect) {
                while (idx > 0 && swipeDeleteInitialText[idx - 1].isWhitespace()) {
                    idx--
                }
                while (idx > 0 && !swipeDeleteInitialText[idx - 1].isWhitespace()) {
                    idx--
                }
                wordsFound++
            }
            textLen - idx
        } else {
            val stepPx = 11f * density
            (absDistance / stepPx).toInt().coerceIn(0, textLen)
        }

        if (swipeDeleteInitialCursor != -1) {
            val cur = swipeDeleteInitialCursor.coerceIn(0, textLen)
            val start = (cur - charsToSelect).coerceIn(0, textLen)
            ic.setSelection(start, cur)
        } else {
            val start = (textLen - charsToSelect).coerceIn(0, textLen)
            ic.setSelection(start, textLen)
        }
    }

    private fun handleDeleteSwipeEnd() {
        val ic = currentInputConnection ?: return
        if (isSwipeDeleting) {
            isSwipeDeleting = false
            val translitMgr = getTransliterationManager()
            if (translitMgr.isComposing) {
                translitMgr.reset()
            }
            if (composingBuffer.isNotEmpty()) {
                clearComposingState()
            }
            val selectedText = ic.getSelectedText(0)?.toString()
            if (!selectedText.isNullOrEmpty()) {
                symbolModeAutoReturn.onBulkDelete()
                suppressRecomposeUntilMs = SystemClock.uptimeMillis() + 250L
                ic.beginBatchEdit()
                try {
                    ic.finishComposingText()
                    ic.commitText("", 1)
                } finally {
                    ic.endBatchEdit()
                }
                lastDeletedBatchState = selectedText
            }
            activeSuggestions = emptyList()
        }
    }

    private fun handleDeleteSwipeCancel() {
        val ic = currentInputConnection ?: return
        if (isSwipeDeleting) {
            isSwipeDeleting = false
            val textLen = swipeDeleteInitialText.length
            if (swipeDeleteInitialCursor != -1) {
                val cur = swipeDeleteInitialCursor.coerceIn(0, textLen)
                ic.setSelection(cur, cur)
            } else {
                ic.setSelection(textLen, textLen)
            }
        }
    }
    private fun handleFastDelete() {
        val ic = currentInputConnection ?: return
        val editorInfo = currentEditorInfoState ?: currentInputEditorInfo
        if (InputModeResolver.isPasswordField(editorInfo) || PredefinedLayouts.isNumberLayout(activeLayout.id)) {
            return
        }
        finishComposing()

        val textBefore = ic.getTextBeforeCursor(6144, 0)?.toString() ?: ""
        val selectedText = ic.getSelectedText(0)?.toString()

        val textToDelete = if (!selectedText.isNullOrEmpty()) {
            selectedText
        } else {
            textBefore
        }

        if (textToDelete.isNotEmpty()) {
            symbolModeAutoReturn.onBulkDelete()
            ic.deleteSurroundingText(textToDelete.length, 0)
            ic.finishComposingText()
            lastDeletedBatchState = textToDelete
        }

        if (isTransliterationLayout()) {
            getTransliterationManager().reset()
        }
        clearComposingState()
        lastGestureCommittedWord = ""
        updateSuggestions()
    }

    private fun handleLongPressDelete() {
        val ic = currentInputConnection ?: return

        val editorInfo = currentEditorInfoState ?: currentInputEditorInfo
        var shouldPerformDirectDelete = false
        ic.beginBatchEdit()
        try {
            if (!isDeleteLongPressActive) {
                isDeleteLongPressActive = true
                cursorMoveRecomposeJob?.cancel()
                cursorMoveRecomposeJob = null
                deleteRecomposeJob?.cancel()
                deleteRecomposeJob = null
                suppressRecomposeUntilMs = 0L
            }

            // Always ensure no composing buffer or editor underline remains while hold-deleting
            val translitMgr = getTransliterationManager()
            if (translitMgr.isComposing) {
                translitMgr.reset()
            }
            if (composingBuffer.isNotEmpty()) {
                if (composingBuffer.contains("\u200B")) {
                    ic.setComposingText(BengaliBstiEngine.cleanPending(composingBuffer.toString()), 1)
                }
                clearComposingState()
            }
            ic.finishComposingText()
            if (activeSuggestions.isNotEmpty()) {
                activeSuggestions = emptyList()
            }

            // 1. If text is highlighted / selected, delete the whole selection first
            val selectedText = ic.getSelectedText(0)
            if (!selectedText.isNullOrEmpty()) {
                ic.commitText("", 1)
                return
            }

            // 2. Gesture-committed word
            if (lastGestureCommittedWord.isNotEmpty()) {
                ic.deleteSurroundingText(lastGestureCommittedWord.length, 0)
                lastGestureCommittedWord = ""
                isGestureAlternativeActive = false
                return
            }

            shouldPerformDirectDelete = true
        } finally {
            ic.endBatchEdit()
        }

        if (shouldPerformDirectDelete) {
            val isPass = InputModeResolver.isPasswordField(editorInfo)
            val isNumLayout = PredefinedLayouts.isNumberLayout(activeLayout.id)
            val deletedCount = DirectDeleteHelper.deleteBeforeCursor(
                ic = ic,
                editorInfo = editorInfo,
                isPasswordField = isPass,
                isNumberLayout = isNumLayout,
                isDirectCommit = isPass || isNumLayout || InputModeResolver.isDirectCommit(editorInfo)
            )
            symbolModeAutoReturn.onDelete(isSymbolsMode && activeLayout.isSymbolsLayout() && !PredefinedLayouts.isNumberLayout(activeLayout.id))
            if (deletedCount > 0 && lastKnownSelStart >= 0 && lastKnownSelStart == lastKnownSelEnd) {
                lastKnownSelStart = (lastKnownSelStart - deletedCount).coerceAtLeast(0)
                lastKnownSelEnd = lastKnownSelStart
            }
        }
    }

    private fun handleDeleteLongPressEnd() {
        if (!isDeleteLongPressActive) return
        isDeleteLongPressActive = false
        suppressRecomposeUntilMs = SystemClock.uptimeMillis() + 250L
        deleteRecomposeJob?.cancel()
        deleteRecomposeJob = serviceScope.launch {
            kotlinx.coroutines.delay(250L)
            if (isDeleteLongPressActive) return@launch
            suppressRecomposeUntilMs = 0L
            val ic = currentInputConnection ?: return@launch
            ic.finishComposingText()
            if (PredefinedLayouts.isBornoEasy(activeLayout.id)) {
                val before = ic.getTextBeforeCursor(10, 0)?.toString() ?: ""
                updateBornoEasyStateFromText(before)
            }
            if (shiftState != ShiftState.CAPS_LOCK) {
                updateAutoCapitalizationState()
            }
            activeSuggestions = emptyList()
        }
    }

    private fun isTransliterableChar(text: String): Boolean {
        if (text.length != 1) return false
        val c = text[0]
        if (isM17nLayout()) {
            return (c in 'a'..'z') || (c in 'A'..'Z') || (c in '0'..'9') ||
                    c == '/' || c == '\\' || c == '.' || c == ':' || c == '$' ||
                    c == '&' || c == '*' || c == '~' || c == '^' || c == '+' ||
                    c == '-' || c == '_' || c == '\'' || c == '"' || c == '`' ||
                    c == ';' || c == '?' || c == '!'
        }
        return (c in 'a'..'z') || (c in 'A'..'Z')
    }

    private fun isComposingLetter(text: String, layout: KeyboardLayoutDef = activeLayout): Boolean {
        if (text.isEmpty()) return false
        val rules = languagePackRepo.getScriptRules(layout.language.ifEmpty { layout.id })
        if (rules != null) {
            return text.all { rules.allowedCharacters.contains(it) || rules.wordConnectors.contains(it) }
        }
        return text.all { it.isLetter() || it == '\'' || it == '’' }
    }

    private fun isUrlOrCodeField(): Boolean {
        return InputModeResolver.isUrlOrCodeField(currentInputEditorInfo)
    }

    private fun isDigitChar(c: Char): Boolean {
        return (c in '0'..'9') || (c in '\u09E6'..'\u09EF')
    }

    private fun isPunctuationChar(c: Char): Boolean {
        return c == '.' || c == ',' || c == '!' || c == '?' ||
               c == ':' || c == ';' || c == '।' || c == '॥' ||
               c == '-' || c == '/' || c == '(' || c == ')' ||
               c == '[' || c == ']' || c == '{' || c == '}' ||
               c == '"' || c == '\'' || c == '`' || c == '~' ||
               c == '@' || c == '#' || c == '$' || c == '%' ||
               c == '^' || c == '&' || c == '*' || c == '_' ||
               c == '+' || c == '=' || c == '<' || c == '>' ||
               c == '|' || c == '\\'
    }

    private fun shouldRemoveSpaceBeforePunctuation(puncText: String): Boolean {
        if (!preferencesState.removeSpaceBeforePunctuation) return false
        if (activeLayout.noRemoveSpaceBeforePunctuation || primaryAlphaLayout.noRemoveSpaceBeforePunctuation) return false
        if (isExtraCompositionChar(puncText)) return false
        if (isUrlOrCodeField()) return false
        return isRemoveSpaceBeforePunctuation(puncText)
    }

    private fun isRemoveSpaceBeforePunctuation(str: String): Boolean {
        if (str.length != 1) return false
        val c = str[0]
        return c == '.' || c == ',' || c == '!' || c == '?' ||
               c == ':' || c == ';' || c == '।' || c == '॥' ||
               c == ')' || c == ']' || c == '}' || c == '—' || c == '%'
    }

    private fun isAutoSpacePunctuation(str: String): Boolean {
        if (str.length != 1) return false
        val c = str[0]
        return c == '.' || c == ',' || c == '!' || c == '?' ||
               c == ':' || c == ';' || c == '।' || c == '॥'
    }

    private fun isSentenceTerminator(str: String): Boolean {
        return str == "." || str == "!" || str == "?" || str == "।" || str == "॥"
    }

    private fun isSentenceTerminatorChar(c: Char): Boolean {
        return c == '.' || c == '!' || c == '?' || c == '।' || c == '॥'
    }

    private fun shouldAutoSpaceAfterPunctuation(textBefore: String, puncText: String): Boolean {
        if (activeLayout.noAutoSpace || primaryAlphaLayout.noAutoSpace) return false
        val precedingChar = textBefore.lastOrNull() ?: return false
        // Do not auto-space if preceded by whitespace
        if (precedingChar.isWhitespace()) return false

        // Do not auto-space for decimal numbers, formatted thousands, or timestamps: e.g. 3.14, 1,000, 10:30, ৩.১৪
        if (isDigitChar(precedingChar) && (puncText == "." || puncText == "," || puncText == ":")) {
            return false
        }

        // Do not auto-space for repeated punctuation: e.g. .., ,, --
        if (puncText.isNotEmpty() && precedingChar == puncText[0]) {
            return false
        }

        // Do not auto-space between consecutive sentence terminators: e.g. ?!, !?, .!
        if (isSentenceTerminatorChar(precedingChar) && isSentenceTerminator(puncText)) {
            return false
        }

        // Do not auto-space for path/url-like prefixes: e.g. ./, ../
        if (precedingChar == '/' || precedingChar == '\\' || precedingChar == '~' || precedingChar == ':' || precedingChar == '@') {
            return false
        }

        val lower = textBefore.lowercase()
        if (puncText == ":" && (lower.endsWith("http") || lower.endsWith("https") || lower.endsWith("ftp"))) {
            return false
        }
        if (puncText == "." && (lower.endsWith("www") || lower.contains("://") || lower.contains("www."))) {
            return false
        }

        return true
    }

    private fun commitCharacterWithPunctuationHandling(ic: InputConnection, text: String) {
        val inUrlOrCode = isUrlOrCodeField()
        val isAutoPunc = isAutoSpacePunctuation(text)

        val canRemoveSpace = shouldRemoveSpaceBeforePunctuation(text)
        val canAutoSpace = preferencesState.autoSpaceAfterPunctuation && !inUrlOrCode && isAutoPunc

        val textBefore = ic.getTextBeforeCursor(20, 0)?.toString() ?: ""

        if (textBefore.endsWith(" ")) {
            val nonSpacePrefix = textBefore.trimEnd(' ')
            val precedingChar = nonSpacePrefix.lastOrNull()

            if (canRemoveSpace && precedingChar != null && !precedingChar.isWhitespace()) {
                // Remove the space before the punctuation
                ic.deleteSurroundingText(1, 0)

                if (canAutoSpace && shouldAutoSpaceAfterPunctuation(nonSpacePrefix, text)) {
                    ic.commitText(text + " ", 1)
                    val now = SystemClock.uptimeMillis()
                    lastSpaceTapTime = now
                    lastAutoSpacePunctuationTime = now
                    if (isSentenceTerminator(text) && shouldAutoCapitalize() && shiftState == ShiftState.UNSHIFTED) {
                        shiftState = ShiftState.ONE_SHOT
                    }
                    return
                } else {
                    ic.commitText(text, 1)
                    lastAutoSpacePunctuationTime = 0L
                    return
                }
            } else if (canAutoSpace && precedingChar != null && shouldAutoSpaceAfterPunctuation(nonSpacePrefix, text)) {
                // Space before punctuation was not removed, but auto-space is enabled
                ic.commitText(text + " ", 1)
                val now = SystemClock.uptimeMillis()
                lastSpaceTapTime = now
                lastAutoSpacePunctuationTime = now
                if (isSentenceTerminator(text) && shouldAutoCapitalize() && shiftState == ShiftState.UNSHIFTED) {
                    shiftState = ShiftState.ONE_SHOT
                }
                return
            }
        } else {
            // Not preceded by a space (e.g. typing a punctuation immediately after a word)
            if (canAutoSpace && textBefore.isNotEmpty()) {
                if (shouldAutoSpaceAfterPunctuation(textBefore, text)) {
                    ic.commitText(text + " ", 1)
                    val now = SystemClock.uptimeMillis()
                    lastSpaceTapTime = now
                    lastAutoSpacePunctuationTime = now
                    if (isSentenceTerminator(text) && shouldAutoCapitalize() && shiftState == ShiftState.UNSHIFTED) {
                        shiftState = ShiftState.ONE_SHOT
                    }
                    return
                }
            }
        }

        lastAutoSpacePunctuationTime = 0L
        ic.commitText(text, 1)
    }

    private fun isBengaliChar(text: String): Boolean {
        if (text.isEmpty()) return false
        return text.all { c ->
            (c in '\u0980'..'\u09FF') || c == '\u200B' || c == '\u200C' || c == '\u200D'
        }
    }

    private fun isWordSeparator(c: Char): Boolean {
        return c.isWhitespace() || c == '.' || c == ',' || c == '!' || c == '?' ||
               c == ':' || c == ';' || c == '।' || c == '॥' || c == '/' || c == '\\' ||
               c == '(' || c == ')' || c == '[' || c == ']' || c == '{' || c == '}' ||
               c == '<' || c == '>' || c == '"' || c == '\'' || c == '`' || c == '@' ||
               c == '#' || c == '$' || c == '%' || c == '^' || c == '&' || c == '*' ||
               c == '-' || c == '+' || c == '=' || c == '|' || c == '~'
    }

    private fun handleSpacebarTrackpadStart() {
        if (!isSpacebarTrackpadActive) {
            isSpacebarTrackpadActive = true
            cursorMoveRecomposeJob?.cancel()
            cursorMoveRecomposeJob = null
            suppressRecomposeUntilMs = 0L
            finishComposing()
        }
    }

    private fun handleSpacebarTrackpadMove(steps: Int): Boolean {
        if (steps == 0) return false
        val ic = currentInputConnection ?: return false
        handleSpacebarTrackpadStart()

        val absSteps = kotlin.math.abs(steps)
        if (lastKnownSelStart >= 0 && lastKnownSelStart == lastKnownSelEnd) {
            selectionAnchor = null
            selectionCursor = null
            if (steps < 0) {
                if (lastKnownSelStart <= 0) return false
                val before = ic.getTextBeforeCursor(absSteps * 2, 0)?.toString() ?: ""
                if (before.isEmpty()) return false
                var idx = before.length
                var remaining = absSteps
                while (remaining > 0 && idx > 0) {
                    val cp = Character.codePointBefore(before, idx)
                    idx -= Character.charCount(cp)
                    remaining--
                }
                val charDelta = before.length - idx
                if (charDelta <= 0) return false
                val newPos = (lastKnownSelStart - charDelta).coerceAtLeast(0)
                lastKnownSelStart = newPos
                lastKnownSelEnd = newPos
                ic.setSelection(newPos, newPos)
                return true
            } else {
                val after = ic.getTextAfterCursor(absSteps * 2, 0)?.toString() ?: ""
                if (after.isEmpty()) return false
                var idx = 0
                var remaining = absSteps
                while (remaining > 0 && idx < after.length) {
                    val cp = Character.codePointAt(after, idx)
                    idx += Character.charCount(cp)
                    remaining--
                }
                if (idx <= 0) return false
                val newPos = lastKnownSelEnd + idx
                lastKnownSelStart = newPos
                lastKnownSelEnd = newPos
                ic.setSelection(newPos, newPos)
                return true
            }
        }

        val action = if (steps > 0) TextAction.MOVE_RIGHT else TextAction.MOVE_LEFT
        var movedAny = false
        repeat(absSteps) {
            if (handleTextAction(action, isSelecting = false)) movedAny = true
        }
        return movedAny
    }

    private fun handleSpacebarTrackpadEnd() {
        if (!isSpacebarTrackpadActive) return
        isSpacebarTrackpadActive = false
        suppressRecomposeUntilMs = 0L
        cursorMoveRecomposeJob?.cancel()
        cursorMoveRecomposeJob = null
        val ic = currentInputConnection ?: return
        val info = currentEditorInfoState ?: currentInputEditorInfo
        val isPassOrPin = InputModeResolver.isPasswordField(info) ||
                InputModeResolver.isDirectCommit(info) ||
                PredefinedLayouts.isNumberLayout(activeLayout.id)
        if (!isPassOrPin && lastKnownSelStart >= 0 && lastKnownSelStart == lastKnownSelEnd) {
            val recomposed = recomposeWordAtCursor(ic, lastKnownSelStart, lastKnownSelEnd)
            if (shiftState != ShiftState.CAPS_LOCK) {
                updateAutoCapitalizationState()
            }
            updateSuggestions(knownNotInWord = !recomposed)
        }
    }

    private fun handleTextAction(action: TextAction, isSelecting: Boolean): Boolean {
        val ic = currentInputConnection ?: return false
        val isCursorMoveOnly = !isSelecting && when (action) {
            TextAction.MOVE_LEFT,
            TextAction.MOVE_RIGHT,
            TextAction.MOVE_UP,
            TextAction.MOVE_DOWN,
            TextAction.WORD_LEFT,
            TextAction.WORD_RIGHT,
            TextAction.LINE_START,
            TextAction.LINE_END -> true
            else -> false
        }
        if (isCursorMoveOnly) {
            if (!isSpacebarTrackpadActive) {
                // Discrete cursor move (arrow / volume keys): suppress composing briefly.
                cursorMoveRecomposeJob?.cancel()
                cursorMoveRecomposeJob = null
                suppressRecomposeUntilMs = SystemClock.uptimeMillis() + 300L
                finishComposing()
            }
        } else {
            finishComposing()
        }

        val moved: Boolean = when (action) {
            TextAction.MOVE_LEFT -> {
                if (!isSelecting && lastKnownSelStart >= 0 && lastKnownSelStart == lastKnownSelEnd) {
                    selectionAnchor = null
                    selectionCursor = null
                    if (lastKnownSelStart <= 0) {
                        false
                    } else {
                        val before = ic.getTextBeforeCursor(2, 0)
                        val step = if (before != null && before.length >= 2 &&
                            Character.isSurrogatePair(before[before.length - 2], before[before.length - 1])
                        ) 2 else 1
                        val newPos = (lastKnownSelStart - step).coerceAtLeast(0)
                        lastKnownSelStart = newPos
                        lastKnownSelEnd = newPos
                        ic.setSelection(newPos, newPos)
                        true
                    }
                } else {
                    val extracted = ic.getExtractedText(ExtractedTextRequest(), 0)
                    if (extracted != null && extracted.text != null) {
                        val textLen = extracted.text.length
                        val start = extracted.selectionStart.coerceIn(0, textLen)
                        val end = extracted.selectionEnd.coerceIn(0, textLen)
                        if (isSelecting) {
                            val anchor = selectionAnchor ?: start
                            val cur = selectionCursor ?: if (start == end) start else if (anchor == start) end else start
                            if (cur <= 0) {
                                false
                            } else {
                                val newCur = (cur - 1).coerceIn(0, textLen)
                                selectionAnchor = anchor
                                selectionCursor = newCur
                                ic.setSelection(minOf(anchor, newCur), maxOf(anchor, newCur))
                                true
                            }
                        } else {
                            selectionAnchor = null
                            selectionCursor = null
                            if (start <= 0 && end <= 0) {
                                false
                            } else {
                                val newPos = if (start != end) start else (start - 1).coerceIn(0, textLen)
                                lastKnownSelStart = newPos
                                lastKnownSelEnd = newPos
                                ic.setSelection(newPos, newPos)
                                true
                            }
                        }
                    } else {
                        val before = ic.getTextBeforeCursor(1, 0)
                        if (before.isNullOrEmpty()) {
                            false
                        } else {
                            sendNavKeyEvent(ic, KeyEvent.KEYCODE_DPAD_LEFT, isSelecting)
                            true
                        }
                    }
                }
            }
            TextAction.MOVE_RIGHT -> {
                if (!isSelecting && lastKnownSelStart >= 0 && lastKnownSelStart == lastKnownSelEnd) {
                    selectionAnchor = null
                    selectionCursor = null
                    val after = ic.getTextAfterCursor(2, 0)
                    if (after.isNullOrEmpty()) {
                        false
                    } else {
                        val step = if (after.length >= 2 && Character.isSurrogatePair(after[0], after[1])) 2 else 1
                        val newPos = lastKnownSelEnd + step
                        lastKnownSelStart = newPos
                        lastKnownSelEnd = newPos
                        ic.setSelection(newPos, newPos)
                        true
                    }
                } else {
                    val extracted = ic.getExtractedText(ExtractedTextRequest(), 0)
                    if (extracted != null && extracted.text != null) {
                        val textLen = extracted.text.length
                        val start = extracted.selectionStart.coerceIn(0, textLen)
                        val end = extracted.selectionEnd.coerceIn(0, textLen)
                        if (isSelecting) {
                            val anchor = selectionAnchor ?: start
                            val cur = selectionCursor ?: if (start == end) end else if (anchor == end) start else end
                            if (cur >= textLen) {
                                false
                            } else {
                                val newCur = (cur + 1).coerceIn(0, textLen)
                                selectionAnchor = anchor
                                selectionCursor = newCur
                                ic.setSelection(minOf(anchor, newCur), maxOf(anchor, newCur))
                                true
                            }
                        } else {
                            selectionAnchor = null
                            selectionCursor = null
                            if (start >= textLen && end >= textLen) {
                                false
                            } else {
                                val newPos = if (start != end) end else (end + 1).coerceIn(0, textLen)
                                lastKnownSelStart = newPos
                                lastKnownSelEnd = newPos
                                ic.setSelection(newPos, newPos)
                                true
                            }
                        }
                    } else {
                        val after = ic.getTextAfterCursor(1, 0)
                        if (after.isNullOrEmpty()) {
                            false
                        } else {
                            sendNavKeyEvent(ic, KeyEvent.KEYCODE_DPAD_RIGHT, isSelecting)
                            true
                        }
                    }
                }
            }
            TextAction.MOVE_UP -> {
                selectionAnchor = null
                selectionCursor = null
                val extracted = ic.getExtractedText(ExtractedTextRequest(), 0)
                if (extracted != null && extracted.text != null) {
                    val text = extracted.text.toString()
                    val start = extracted.selectionStart.coerceIn(0, text.length)
                    val firstLine = !text.substring(0, start).contains('\n')
                    if (firstLine && start <= 0) {
                        false
                    } else if (firstLine && !isSelecting) {
                        ic.setSelection(0, 0)
                        true
                    } else {
                        sendNavKeyEvent(ic, KeyEvent.KEYCODE_DPAD_UP, isSelecting)
                        true
                    }
                } else {
                    val before = ic.getTextBeforeCursor(200, 0)?.toString() ?: ""
                    if (!before.contains('\n') && before.isEmpty()) {
                        false
                    } else {
                        sendNavKeyEvent(ic, KeyEvent.KEYCODE_DPAD_UP, isSelecting)
                        true
                    }
                }
            }
            TextAction.MOVE_DOWN -> {
                selectionAnchor = null
                selectionCursor = null
                val extracted = ic.getExtractedText(ExtractedTextRequest(), 0)
                if (extracted != null && extracted.text != null) {
                    val text = extracted.text.toString()
                    val end = extracted.selectionEnd.coerceIn(0, text.length)
                    val lastLine = !text.substring(end).contains('\n')
                    if (lastLine && end >= text.length) {
                        false
                    } else if (lastLine && !isSelecting) {
                        ic.setSelection(text.length, text.length)
                        true
                    } else {
                        sendNavKeyEvent(ic, KeyEvent.KEYCODE_DPAD_DOWN, isSelecting)
                        true
                    }
                } else {
                    val after = ic.getTextAfterCursor(200, 0)?.toString() ?: ""
                    if (!after.contains('\n') && after.isEmpty()) {
                        false
                    } else {
                        sendNavKeyEvent(ic, KeyEvent.KEYCODE_DPAD_DOWN, isSelecting)
                        true
                    }
                }
            }
            TextAction.WORD_LEFT -> {
                val extracted = ic.getExtractedText(ExtractedTextRequest(), 0)
                if (extracted != null && extracted.text != null) {
                    val text = extracted.text.toString()
                    val textLen = text.length
                    val start = extracted.selectionStart.coerceIn(0, textLen)
                    val end = extracted.selectionEnd.coerceIn(0, textLen)
                    val cur = if (isSelecting) (selectionCursor ?: start) else start
                    if (cur <= 0) {
                        false
                    } else {
                        var idx = cur - 1
                        while (idx > 0 && text[idx].isWhitespace()) {
                            idx--
                        }
                        while (idx > 0 && !text[idx - 1].isWhitespace() && !isWordSeparator(text[idx - 1])) {
                            idx--
                        }
                        val target = idx.coerceIn(0, textLen)
                        if (target == cur) {
                            false
                        } else {
                            if (isSelecting) {
                                val anchor = selectionAnchor ?: start
                                selectionAnchor = anchor
                                selectionCursor = target
                                ic.setSelection(minOf(anchor, target), maxOf(anchor, target))
                            } else {
                                selectionAnchor = null
                                selectionCursor = null
                                ic.setSelection(target, target)
                            }
                            true
                        }
                    }
                } else {
                    val before = ic.getTextBeforeCursor(1, 0)
                    if (before.isNullOrEmpty()) {
                        false
                    } else {
                        sendNavKeyEvent(ic, KeyEvent.KEYCODE_DPAD_LEFT, isSelecting, isWord = true)
                        true
                    }
                }
            }
            TextAction.WORD_RIGHT -> {
                val extracted = ic.getExtractedText(ExtractedTextRequest(), 0)
                if (extracted != null && extracted.text != null) {
                    val text = extracted.text.toString()
                    val textLen = text.length
                    val start = extracted.selectionStart.coerceIn(0, textLen)
                    val end = extracted.selectionEnd.coerceIn(0, textLen)
                    val cur = if (isSelecting) (selectionCursor ?: end) else end
                    if (cur >= textLen) {
                        false
                    } else {
                        var idx = cur
                        while (idx < textLen && text[idx].isWhitespace()) {
                            idx++
                        }
                        while (idx < textLen && !text[idx].isWhitespace() && !isWordSeparator(text[idx])) {
                            idx++
                        }
                        val target = idx.coerceIn(0, textLen)
                        if (target == cur) {
                            false
                        } else {
                            if (isSelecting) {
                                val anchor = selectionAnchor ?: start
                                selectionAnchor = anchor
                                selectionCursor = target
                                ic.setSelection(minOf(anchor, target), maxOf(anchor, target))
                            } else {
                                selectionAnchor = null
                                selectionCursor = null
                                ic.setSelection(target, target)
                            }
                            true
                        }
                    }
                } else {
                    val after = ic.getTextAfterCursor(1, 0)
                    if (after.isNullOrEmpty()) {
                        false
                    } else {
                        sendNavKeyEvent(ic, KeyEvent.KEYCODE_DPAD_RIGHT, isSelecting, isWord = true)
                        true
                    }
                }
            }
            TextAction.LINE_START -> {
                val extracted = ic.getExtractedText(ExtractedTextRequest(), 0)
                if (extracted != null && extracted.text != null) {
                    val text = extracted.text.toString()
                    val textLen = text.length
                    val start = extracted.selectionStart.coerceIn(0, textLen)
                    val end = extracted.selectionEnd.coerceIn(0, textLen)
                    val cur = if (isSelecting) (selectionCursor ?: start) else start
                    if (cur <= 0) {
                        false
                    } else {
                        val prevNewline = text.lastIndexOf('\n', (cur - 1).coerceAtLeast(0))
                        val target = if (prevNewline == -1) 0 else (prevNewline + 1).coerceIn(0, textLen)
                        if (target == cur) {
                            false
                        } else {
                            if (isSelecting) {
                                val anchor = selectionAnchor ?: start
                                selectionAnchor = anchor
                                selectionCursor = target
                                ic.setSelection(minOf(anchor, target), maxOf(anchor, target))
                            } else {
                                selectionAnchor = null
                                selectionCursor = null
                                ic.setSelection(target, target)
                            }
                            true
                        }
                    }
                } else {
                    val before = ic.getTextBeforeCursor(1, 0)
                    if (before.isNullOrEmpty()) {
                        false
                    } else {
                        sendNavKeyEvent(ic, KeyEvent.KEYCODE_MOVE_HOME, isSelecting)
                        true
                    }
                }
            }
            TextAction.LINE_END -> {
                val extracted = ic.getExtractedText(ExtractedTextRequest(), 0)
                if (extracted != null && extracted.text != null) {
                    val text = extracted.text.toString()
                    val textLen = text.length
                    val start = extracted.selectionStart.coerceIn(0, textLen)
                    val end = extracted.selectionEnd.coerceIn(0, textLen)
                    val cur = if (isSelecting) (selectionCursor ?: end) else end
                    if (cur >= textLen) {
                        false
                    } else {
                        val nextNewline = text.indexOf('\n', cur)
                        val target = if (nextNewline == -1) textLen else nextNewline.coerceIn(0, textLen)
                        if (target == cur) {
                            false
                        } else {
                            if (isSelecting) {
                                val anchor = selectionAnchor ?: start
                                selectionAnchor = anchor
                                selectionCursor = target
                                ic.setSelection(minOf(anchor, target), maxOf(anchor, target))
                            } else {
                                selectionAnchor = null
                                selectionCursor = null
                                ic.setSelection(target, target)
                            }
                            true
                        }
                    }
                } else {
                    val after = ic.getTextAfterCursor(1, 0)
                    if (after.isNullOrEmpty()) {
                        false
                    } else {
                        sendNavKeyEvent(ic, KeyEvent.KEYCODE_MOVE_END, isSelecting)
                        true
                    }
                }
            }
            TextAction.SELECT -> {
                val extracted = ic.getExtractedText(ExtractedTextRequest(), 0)
                if (isSelecting) {
                    // Only enable select mode without selecting any text to the left.
                    if (extracted != null && extracted.text != null) {
                        val textLen = extracted.text.length
                        val start = extracted.selectionStart.coerceIn(0, textLen)
                        val end = extracted.selectionEnd.coerceIn(0, textLen)
                        selectionAnchor = start
                        selectionCursor = end
                    } else {
                        selectionAnchor = null
                        selectionCursor = null
                    }
                } else {
                    selectionAnchor = null
                    selectionCursor = null
                    if (extracted != null && extracted.text != null) {
                        val end = extracted.selectionEnd.coerceIn(0, extracted.text.length)
                        ic.setSelection(end, end)
                    } else {
                        sendNavKeyEvent(ic, KeyEvent.KEYCODE_DPAD_RIGHT, false)
                    }
                }
                true
            }
            TextAction.SELECT_ALL -> {
                selectionAnchor = null
                selectionCursor = null
                ic.performContextMenuAction(android.R.id.selectAll)
                true
            }
            TextAction.CUT -> {
                selectionAnchor = null
                selectionCursor = null
                finishComposing()
                val selected = ic.getSelectedText(0)?.toString()
                if (!selected.isNullOrEmpty()) {
                    clipboardManager.addClip(selected)
                    try {
                        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("text", selected))
                    } catch (_: Exception) {}
                    ic.performContextMenuAction(android.R.id.cut)
                } else {
                    // If not selected explicitly, select all text then cut
                    val before = ic.getTextBeforeCursor(100000, 0)?.toString() ?: ""
                    val after = ic.getTextAfterCursor(100000, 0)?.toString() ?: ""
                    val fullText = before + after
                    if (fullText.isNotEmpty()) {
                        clipboardManager.addClip(fullText)
                        try {
                            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("text", fullText))
                        } catch (_: Exception) {}
                        ic.performContextMenuAction(android.R.id.selectAll)
                        ic.performContextMenuAction(android.R.id.cut)
                    }
                }
                serviceScope.launch {
                    delay(80)
                    clipboardManager.syncFromSystemClipboard(this@KiebordService, forceNotify = true)
                }
                true
            }
            TextAction.COPY -> {
                selectionAnchor = null
                selectionCursor = null
                finishComposing()
                val selected = ic.getSelectedText(0)?.toString()
                if (!selected.isNullOrEmpty()) {
                    clipboardManager.addClip(selected)
                    try {
                        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("text", selected))
                    } catch (_: Exception) {}
                    ic.performContextMenuAction(android.R.id.copy)
                } else {
                    // If not selected explicitly, select all text then copy
                    val before = ic.getTextBeforeCursor(100000, 0)?.toString() ?: ""
                    val after = ic.getTextAfterCursor(100000, 0)?.toString() ?: ""
                    val fullText = before + after
                    if (fullText.isNotEmpty()) {
                        val originalCursor = before.length
                        clipboardManager.addClip(fullText)
                        try {
                            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("text", fullText))
                        } catch (_: Exception) {}
                        ic.performContextMenuAction(android.R.id.selectAll)
                        ic.performContextMenuAction(android.R.id.copy)
                        // Unselect text after copying by restoring cursor position
                        ic.setSelection(originalCursor, originalCursor)
                        serviceScope.launch {
                            delay(40)
                            ic.setSelection(originalCursor, originalCursor)
                        }
                    }
                }
                serviceScope.launch {
                    delay(80)
                    clipboardManager.syncFromSystemClipboard(this@KiebordService, forceNotify = true)
                }
                true
            }
            TextAction.PASTE -> {
                selectionAnchor = null
                selectionCursor = null
                finishComposing()
                lastGestureCommittedWord = ""
                val sysClip = (getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager)
                    ?.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()
                val textToPaste = sysClip ?: clipboardManager.clips.firstOrNull()?.text
                if (!textToPaste.isNullOrEmpty()) {
                    ic.commitText(textToPaste, 1)
                    finishComposing()
                } else {
                    ic.performContextMenuAction(android.R.id.paste)
                    finishComposing()
                }
                updateSuggestions()
                true
            }
            TextAction.UNDO -> {
                selectionAnchor = null
                selectionCursor = null
                ic.performContextMenuAction(android.R.id.undo)
                true
            }
            TextAction.REDO -> {
                selectionAnchor = null
                selectionCursor = null
                ic.performContextMenuAction(android.R.id.redo)
                true
            }
            TextAction.DELETE_BACKWARD -> {
                selectionAnchor = null
                selectionCursor = null
                val selected = ic.getSelectedText(0)
                if (!selected.isNullOrEmpty()) {
                    ic.commitText("", 1)
                } else {
                    val textBefore = ic.getTextBeforeCursor(16, 0)
                    val deleteLen = if (!textBefore.isNullOrEmpty()) EmojiSearchCatalog.getDeleteLengthBeforeCursor(textBefore) else 1
                    ic.deleteSurroundingText(deleteLen, 0)
                }
                true
            }
            TextAction.DELETE_FORWARD -> {
                selectionAnchor = null
                selectionCursor = null
                val selected = ic.getSelectedText(0)
                if (!selected.isNullOrEmpty()) {
                    ic.commitText("", 1)
                } else {
                    ic.deleteSurroundingText(0, 1)
                }
                true
            }
            TextAction.ENTER -> {
                selectionAnchor = null
                selectionCursor = null
                val visual = ActionKeyResolver.resolve(currentInputEditorInfo, shiftState)
                if (visual.isAction) {
                    val actionIdToPerform = if (currentInputEditorInfo?.actionId != 0 && currentInputEditorInfo?.actionId != null) {
                        currentInputEditorInfo!!.actionId
                    } else {
                        visual.actionId
                    }
                    val handled = ic.performEditorAction(actionIdToPerform)
                    if (!handled && actionIdToPerform == EditorInfo.IME_ACTION_UNSPECIFIED) {
                        sendKeyChar('\n')
                    }
                } else {
                    sendKeyChar('\n')
                    if (shouldAutoCapitalize() && shiftState == ShiftState.UNSHIFTED) {
                        shiftState = ShiftState.ONE_SHOT
                    }
                }
                true
            }
            TextAction.NEW_LINE -> {
                selectionAnchor = null
                selectionCursor = null
                finishComposing()
                sendKeyChar('\n')
                if (shouldAutoCapitalize() && shiftState == ShiftState.UNSHIFTED) {
                    shiftState = ShiftState.ONE_SHOT
                }
                true
            }
        }
        if (isCursorMoveOnly) {
            if (moved && !isSpacebarTrackpadActive) {
                cursorMoveRecomposeJob = serviceScope.launch {
                    delay(300L)
                    suppressRecomposeUntilMs = 0L
                    val currentIc = currentInputConnection ?: return@launch
                    val info = currentEditorInfoState ?: currentInputEditorInfo
                    val isPassOrPin = InputModeResolver.isPasswordField(info) ||
                            InputModeResolver.isDirectCommit(info) ||
                            PredefinedLayouts.isNumberLayout(activeLayout.id)
                    if (!isPassOrPin && lastKnownSelStart >= 0 && lastKnownSelStart == lastKnownSelEnd) {
                        val recomposed = recomposeWordAtCursor(currentIc, lastKnownSelStart, lastKnownSelEnd)
                        if (shiftState != ShiftState.CAPS_LOCK) {
                            updateAutoCapitalizationState()
                        }
                        updateSuggestions(knownNotInWord = !recomposed)
                    }
                }
            }
        } else {
            updateSuggestions()
        }
        return moved
    }

    private fun isPrecedingWordDelimiter(c: Char): Boolean {
        return c.isWhitespace() || when (c) {
            ',', '.', ';', ':', '!', '?', '"', '\'', '(', ')', '[', ']', '{', '}' -> true
            else -> false
        }
    }

    private fun lastToken(s: String): String {
        var end = s.length
        while (end > 0 && isPrecedingWordDelimiter(s[end - 1])) {
            end--
        }
        if (end == 0) return ""
        var start = end
        while (start > 0 && !isPrecedingWordDelimiter(s[start - 1])) {
            start--
        }
        return s.substring(start, end)
    }

    private fun secondToLastToken(s: String): String {
        var end = s.length
        while (end > 0 && isPrecedingWordDelimiter(s[end - 1])) {
            end--
        }
        while (end > 0 && !isPrecedingWordDelimiter(s[end - 1])) {
            end--
        }
        while (end > 0 && isPrecedingWordDelimiter(s[end - 1])) {
            end--
        }
        if (end == 0) return ""
        var start = end
        while (start > 0 && !isPrecedingWordDelimiter(s[start - 1])) {
            start--
        }
        return s.substring(start, end)
    }

    private fun getPrecedingWord(excludeComposing: Boolean = false): String {
        val ic = currentInputConnection ?: return ""
        val text = ic.getTextBeforeCursor(100, 0)?.toString() ?: return ""
        if (text.isEmpty()) return ""

        val translitMgr = getTransliterationManager()
        val isCurrentlyComposing = translitMgr.isComposing || composingBuffer.isNotEmpty()

        val textToProcess = if (excludeComposing && isCurrentlyComposing) {
            val composing = when {
                translitMgr.isComposing -> translitMgr.currentTransliteration
                composingBuffer.isNotEmpty() -> composingBuffer.toString()
                else -> ""
            }
            val raw = if (translitMgr.isComposing) translitMgr.currentRawInput else ""

            when {
                composing.isNotEmpty() && text.endsWith(composing) -> text.dropLast(composing.length)
                composing.isNotEmpty() && text.trimEnd().endsWith(composing) -> text.trimEnd().dropLast(composing.length)
                raw.isNotEmpty() && text.endsWith(raw) -> text.dropLast(raw.length)
                raw.isNotEmpty() && text.trimEnd().endsWith(raw) -> text.trimEnd().dropLast(raw.length)
                else -> return secondToLastToken(text)
            }
        } else {
            text
        }

        return lastToken(textToProcess)
    }

    private fun handleCandidateSelect(candidate: SuggestionCandidate) {
        performKeyFeedback()
        lastDeletedBatchState = null
        if (PredefinedLayouts.isBornoEasy(activeLayout.id)) {
            isBornoEasyKarMode = false
            bornoEasyTypedCluster = ""
        }
        val ic = currentInputConnection ?: return
        val candidateText = candidate.text.trim()
        val activeLang = activeLayout.language.ifEmpty {
            if (activeLayout.id.startsWith("bn")) "bn"
            else if (activeLayout.id.startsWith("en")) "en"
            else activeLayout.id.substringBefore('_')
        }
        val prefAutoSpaceEnabled = preferencesState.isAutoSpaceAfterSuggestionEnabled(activeLang)
        val remainingInComposing = if (composingBuffer.isNotEmpty()) {
            (composingBuffer.length - composingCursorOffset.coerceIn(0, composingBuffer.length)).coerceAtLeast(0)
        } else 0
        val rawAfterCursor = ic.getTextAfterCursor(remainingInComposing + 1, 0)
        val textAfterWord = if (composingBuffer.isNotEmpty()) {
            ComposingWordUtils.textAfterComposingWord(rawAfterCursor, composingBuffer.length, composingCursorOffset)
        } else {
            rawAfterCursor
        }
        val shouldInsertSpace = AutoSpaceUtils.shouldAutoSpaceAfterSuggestion(
            isPreferenceEnabled = prefAutoSpaceEnabled,
            layoutNoAutoSpace = activeLayout.noAutoSpace || primaryAlphaLayout.noAutoSpace,
            candidateText = candidateText,
            textAfterCursor = textAfterWord
        )
        val textToCommit = if (shouldInsertSpace) "$candidateText " else candidateText

        val isPunctuationCandidate = candidateText.isNotEmpty() &&
            candidateText.length <= 2 &&
            candidateText.all { it in "।.,?!:;-…" }
        if (isPunctuationCandidate) {
            val translitMgr = getTransliterationManager()
            if (translitMgr.isComposing) {
                val word = translitMgr.currentTransliteration.ifEmpty { translitMgr.currentRawInput }
                val suffix = if (preferencesState.autoSpaceAfterPunctuation) "$candidateText " else candidateText
                translitMgr.commitCustom(word + suffix)
            } else {
                if (preferencesState.removeSpaceBeforePunctuation &&
                    ic.getTextBeforeCursor(1, 0)?.toString() == " "
                ) {
                    ic.deleteSurroundingText(1, 0)
                }
                val suffix = if (preferencesState.autoSpaceAfterPunctuation) "$candidateText " else candidateText
                ic.commitText(suffix, 1)
                clearComposingState()
            }
            if (preferencesState.autoSpaceAfterPunctuation) {
                lastAutoSpacePunctuationTime = SystemClock.uptimeMillis()
                lastSpaceTapTime = SystemClock.uptimeMillis()
            }
            updateSuggestions(knownNotInWord = true)
            return
        }

        if (EmojiSearchCatalog.isEmoji(candidateText)) {
            val translitMgr = getTransliterationManager()
            if (translitMgr.isComposing) {
                translitMgr.commitCustom(textToCommit)
            } else {
                ic.commitText(textToCommit, 1)
                clearComposingState()
            }
            serviceScope.launch { preferencesRepo.recordRecentEmoji(candidateText) }
            if (shiftState == ShiftState.ONE_SHOT) {
                shiftState = ShiftState.UNSHIFTED
            }
            if (shouldInsertSpace) {
                lastSpaceTapTime = SystemClock.uptimeMillis()
            }
            updateSuggestions()
            return
        }

        if (isGestureAlternativeActive && lastGestureCommittedWord.isNotEmpty()) {
            val prevWord = getPrecedingWord(excludeComposing = true)
            if (canLearnFromCurrentEditor() && preferencesState.learnedWordsEnabled && candidateText.length >= UserDictionaryRepository.MIN_LEARN_LENGTH) {
                repeat(3) {
                    userDictionaryRepo.recordWord(candidateText, prevWord, isGesture = true)
                }
            }
            ic.deleteSurroundingText(lastGestureCommittedWord.length, 0)
            lastGestureCommittedWord = ""
            isGestureAlternativeActive = false
            ic.commitText(textToCommit, 1)
            if (shouldInsertSpace) lastSpaceTapTime = SystemClock.uptimeMillis()
            updateSuggestions()
            return
        }

        if (canLearnFromCurrentEditor() && preferencesState.learnedWordsEnabled && candidateText.length >= UserDictionaryRepository.MIN_LEARN_LENGTH) {
            val prevWord = getPrecedingWord(excludeComposing = true)
            userDictionaryRepo.recordWord(candidateText, prevWord)
        }
        val translitMgr = getTransliterationManager()
        if (canLearnFromCurrentEditor() &&
            preferencesState.bornoRememberSuggestionChoice &&
            activeLayout.id == KiebordPreferences.LAYOUT_BN_BORNO &&
            translitMgr.isComposing
        ) {
            val raw = translitMgr.currentRawInput.trim()
            if (raw.length > BornoSuggestionChoiceRepository.MIN_RAW_LENGTH && candidateText.isNotEmpty() && candidateText != raw) {
                bornoSuggestionChoiceRepo.recordChoice(raw, candidateText)
            }
        }
        if (translitMgr.isComposing) {
            if (prefAutoSpaceEnabled) {
                translitMgr.commitCustom(textToCommit)
            } else if (translitMgr is com.codepotro.borno.feature.ime.translit.GenericTransliterationManager) {
                translitMgr.setDisplayedComposing(candidateText)
            } else {
                translitMgr.setCustomComposing(candidateText)
            }
        } else if (composingBuffer.isNotEmpty()) {
            if (prefAutoSpaceEnabled) {
                ic.commitText(textToCommit, 1)
                clearComposingState()
            } else {
                composingBuffer.clear()
                composingBuffer.append(candidateText)
                composingCursorOffset = composingBuffer.length
                ic.setComposingText(composingBuffer.toString(), 1)
            }
        } else {
            if (prefAutoSpaceEnabled) {
                ic.commitText(textToCommit, 1)
            } else {
                composingBuffer.clear()
                composingBuffer.append(candidateText)
                composingCursorOffset = composingBuffer.length
                ic.setComposingText(composingBuffer.toString(), 1)
            }
        }
        if (shiftState == ShiftState.ONE_SHOT) {
            shiftState = ShiftState.UNSHIFTED
        }
        if (shouldInsertSpace) {
            lastSpaceTapTime = SystemClock.uptimeMillis()
        }
        updateSuggestions()
    }

    private fun isBengaliChar(c: Char): Boolean = c in '\u0980'..'\u09FF'
    private fun isBengaliOrModifier(text: String): Boolean =
        text.isNotEmpty() && text.all { c -> isBengaliChar(c) || c == '\u200C' || c == '\u200D' }
    private fun isLatinChar(c: Char): Boolean = (c in 'a'..'z') || (c in 'A'..'Z')

    private fun containsBengaliText(text: String): Boolean = text.any { isBengaliChar(it) }
    private fun containsLatinText(text: String): Boolean = text.any { isLatinChar(it) }

    private fun isBanglaLayout(layout: com.codepotro.borno.common.model.KeyboardLayoutDef = activeLayout): Boolean {
        return layout.language == "bn" || layout.id.startsWith("bn")
    }

    private fun isEnglishLayout(layout: com.codepotro.borno.common.model.KeyboardLayoutDef = activeLayout): Boolean {
        if (isBanglaLayout(layout)) return false
        return layout.language == "en" || layout.id.startsWith("en") || layout.gestureMode.equals("qwerty", ignoreCase = true)
    }

    private fun getGestureLanguage(layout: com.codepotro.borno.common.model.KeyboardLayoutDef = activeLayout): String {
        val gestureModel = layout.gestureMode?.trim()?.lowercase()?.takeIf {
            it.isNotEmpty() && it != "qwerty" && it != "spatial" && it != "direct"
        }
        return gestureModel ?: when {
            isBanglaLayout(layout) -> layout.id
            layout.language.isNotEmpty() -> layout.language
            else -> "en"
        }
    }

    private fun isQwertyBasedLayout(layoutId: String): Boolean {
        val layout = if (layoutId == activeLayout.id) activeLayout else layoutRepo.getCachedLayout(layoutId)
        return layout?.isQwertyBased()
            ?: (layoutId == "en_qwerty" || layoutId == "bn_borno" || layoutId == "bn_avro")
    }

    internal fun formatSuggestionCandidateCase(
        word: String,
        typedPrefix: String,
        currentShiftState: ShiftState = shiftState
    ): String = com.codepotro.borno.feature.ime.action.SuggestionCasingUtils.formatCandidate(word, typedPrefix, currentShiftState)

    private data class LanguageSuggestionConfig(
        val dictLang: String,
        val cleanPrefix: (String) -> String = { it },
        val isValidCandidate: (String) -> Boolean = { true }
    )

    private fun resolveSuggestionConfig(layout: com.codepotro.borno.common.model.KeyboardLayoutDef): LanguageSuggestionConfig {
        val lang = when {
            isBanglaLayout(layout) -> "bn"
            layout.language.isNotEmpty() -> layout.language.lowercase()
            layout.id.startsWith("bn") -> "bn"
            layout.id.startsWith("en") -> "en"
            else -> "en"
        }
        val pack = languagePackRepo.getPackForLayout(layout.id)
        val dictFile = pack?.let { languagePackRepo.getDictionaryFile(it.id) }
        if (dictFile != null && dictFile.exists()) {
            NativeEngine.ensureInitializedFromPath(pack.language, dictFile.absolutePath)
        }
        return when (lang) {
            "bn" -> LanguageSuggestionConfig(
                dictLang = "bn",
                cleanPrefix = { BengaliBstiEngine.cleanPending(it) },
                isValidCandidate = { !containsLatinText(it) }
            )
            "en" -> LanguageSuggestionConfig(
                dictLang = "en",
                cleanPrefix = { it },
                isValidCandidate = { !containsBengaliText(it) }
            )
            else -> LanguageSuggestionConfig(
                dictLang = lang,
                cleanPrefix = { it },
                isValidCandidate = { true }
            )
        }
    }

    private fun filterCandidatesForLayout(candidates: List<SuggestionCandidate>): List<SuggestionCandidate> {
        if (candidates.isEmpty()) return emptyList()
        val isBangla = isBanglaLayout()
        val isEnglish = isEnglishLayout()
        return candidates.filter { cand ->
            val text = cand.text
            if (cand.isLearned || cand.isEnglishOverride) {
                true
            } else if (cand.rawInput != null && cand.text == cand.rawInput) {
                true
            } else {
                when {
                    isBangla -> !containsLatinText(text)
                    isEnglish -> !containsBengaliText(text)
                    else -> true
                }
            }
        }
    }

    private fun filterAndMarkCandidates(candidates: List<SuggestionCandidate>): List<SuggestionCandidate> {
        val filtered = filterCandidatesForLayout(candidates)
        if (filtered.isEmpty()) return emptyList()
        val marked = markLearnedCandidates(filtered)
        val hasExplicitPrimary = marked.any { it.isPrimary }
        return if (hasExplicitPrimary) {
            marked
        } else {
            marked.mapIndexed { idx, cand ->
                if (cand.isPrimary != (idx == 0)) cand.copy(isPrimary = (idx == 0)) else cand
            }
        }
    }

    private var gestureCommitJob: kotlinx.coroutines.Job? = null

    private fun handleGestureCommit(
        trail: List<androidx.compose.ui.geometry.Offset>,
        centroids: List<KeyCentroid>,
        keyWidthPx: Float
    ) {
        val editorInfo = currentEditorInfoState ?: currentInputEditorInfo
        if (!preferencesState.gestureTypingEnabled || !activeLayout.isQwertyBased() ||
            InputModeResolver.isDirectCommit(editorInfo) || InputModeResolver.isPasswordField(editorInfo)) return
        if (trail.size < 2 || centroids.isEmpty()) return

        gestureCommitJob?.cancel()
        gestureCommitJob = serviceScope.launch(kotlinx.coroutines.Dispatchers.Default) {
            val lang = getGestureLanguage(activeLayout)
            val learnedWords = if (preferencesState.learnedWordsEnabled) {
                val all = userDictionaryRepo.getLearnedGestureWords(20)
                if (isBanglaLayout()) {
                    all.filter { !containsLatinText(it) }
                } else {
                    all.filter { !containsBengaliText(it) }
                }
            } else emptyList()

            val rawCandidates = gestureDecoder.decodeGesture(trail, centroids, keyWidthPx, lang, learnedWords)
            val candidates = filterCandidatesForLayout(rawCandidates)

            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                if (candidates.isNotEmpty()) {
                    val primary = candidates.first()
                    val primaryText = primary.text.trim()
                    val activeLang = activeLayout.language.ifEmpty {
                        if (activeLayout.id.startsWith("bn")) "bn"
                        else if (activeLayout.id.startsWith("en")) "en"
                        else activeLayout.id.substringBefore('_')
                    }
                    val ic = currentInputConnection
                    val shouldInsertSpace = AutoSpaceUtils.shouldAutoSpaceAfterSuggestion(
                        isPreferenceEnabled = preferencesState.isAutoSpaceAfterSuggestionEnabled(activeLang),
                        layoutNoAutoSpace = activeLayout.noAutoSpace || primaryAlphaLayout.noAutoSpace,
                        candidateText = primaryText,
                        textAfterCursor = ic?.getTextAfterCursor(1, 0)
                    )
                    val textToCommit = if (shouldInsertSpace) "$primaryText " else primaryText
                    if (canLearnFromCurrentEditor() && preferencesState.learnedWordsEnabled && primaryText.length >= UserDictionaryRepository.MIN_LEARN_LENGTH) {
                        val prevWord = getPrecedingWord()
                        userDictionaryRepo.recordWord(primaryText, prevWord, isGesture = false)
                    }
                    finishComposing()
                    lastGestureCommittedWord = textToCommit
                    isGestureAlternativeActive = true
                    ic?.commitText(textToCommit, 1)
                    if (shouldInsertSpace) {
                        lastSpaceTapTime = SystemClock.uptimeMillis()
                    }

                    activeSuggestions = filterAndMarkCandidates(candidates.take(12))
                }
            }
        }
    }

    private fun predictLiveGestureCandidate(
        trail: List<androidx.compose.ui.geometry.Offset>,
        centroids: List<KeyCentroid>,
        keyWidthPx: Float
    ): String? {
        if (!preferencesState.gestureTypingEnabled || !activeLayout.isQwertyBased()) return null
        if (trail.size < 4 || centroids.isEmpty()) return null
        val lang = getGestureLanguage(activeLayout)
        val rawCandidates = gestureDecoder.decodeGesture(trail, centroids, keyWidthPx, lang, emptyList())
        val candidates = filterCandidatesForLayout(rawCandidates)
        return candidates.firstOrNull()?.text?.trim()
    }

    private fun markLearnedCandidates(candidates: List<SuggestionCandidate>): List<SuggestionCandidate> {
        val checkLearnedWords = preferencesState.learnedWordsEnabled
        val checkBornoChoices = preferencesState.bornoRememberSuggestionChoice && activeLayout.id == KiebordPreferences.LAYOUT_BN_BORNO
        if (!checkLearnedWords && !checkBornoChoices) return candidates

        return candidates.map { cand ->
            if (cand.isLearned) cand else {
                val isLearnedInDict = checkLearnedWords && userDictionaryRepo.isLearned(cand.text)
                val isLearnedInChoice = checkBornoChoices && bornoSuggestionChoiceRepo.isChoiceWord(cand.text)
                cand.copy(isLearned = isLearnedInDict || isLearnedInChoice)
            }
        }
    }

    private fun hasDoubleOrGreaterSpacing(): Boolean {
        val ic = currentInputConnection ?: return false
        val textBefore = ic.getTextBeforeCursor(40, 0)?.toString() ?: return false
        val trailingWhitespace = textBefore.takeLastWhile { it.isWhitespace() }
        if (trailingWhitespace.length >= 2 || trailingWhitespace.contains('\n')) return true
        val nonWhitespace = textBefore.dropLast(trailingWhitespace.length)
        if (nonWhitespace.isNotEmpty() && isSentenceTerminatorChar(nonWhitespace.last())) {
            return true
        }
        return false
    }

    private fun refreshNextWordSuggestionCasing() {
        if (rawNextWordPredictions.isEmpty() || !activeLayout.hasShiftKey()) return
        val formattedMerged = rawNextWordPredictions.map {
            com.codepotro.borno.feature.ime.action.SuggestionCasingUtils.formatNextWordCandidate(
                word = it,
                shiftState = shiftState,
                forceLowercaseWhenUnshifted = nextWordManualShiftActive
            )
        }.distinct()
        activeSuggestions = filterAndMarkCandidates(formattedMerged.mapIndexed { idx, word ->
            SuggestionCandidate(text = word, isPrimary = idx == 0)
        })
    }

    private fun updateSuggestions(knownNotInWord: Boolean = false) {
        val editorInfo = currentEditorInfoState ?: currentInputEditorInfo
        if (!preferencesState.suggestionsEnabled || activeLayout.noSuggestions || primaryAlphaLayout.noSuggestions ||
            isSymbolsMode || PredefinedLayouts.isNumberLayout(activeLayout.id) ||
            InputModeResolver.isPasswordField(editorInfo) ||
            InputModeResolver.isDirectCommit(editorInfo) ||
            InputModeResolver.shouldSuppressSuggestions(editorInfo)) {
            rawNextWordPredictions = emptyList()
            nextWordManualShiftActive = false
            cancelAiSuggestions()
            activeSuggestions = emptyList()
            return
        }

        if (isGestureAlternativeActive && lastGestureCommittedWord.isNotEmpty()) {
            rawNextWordPredictions = emptyList()
            nextWordManualShiftActive = false
            return
        }

        if (isTransliterationLayout()) {
            rawNextWordPredictions = emptyList()
            nextWordManualShiftActive = false
            val translitMgr = getTransliterationManager()
            if (translitMgr.isComposing) {
                val raw = translitMgr.currentRawInput
                val prevWord = getPrecedingWord(excludeComposing = true)
                val bnDict = NativeEngine.getFallbackDict("bn")
                val enDict = NativeEngine.getFallbackDict("en")

                val personalShortcuts = if (raw.isNotBlank()) {
                    personalDictionaryRepo.getShortcutMatches(raw, "bn")
                } else emptyList()
                val personalShortcutWord = personalShortcuts.firstOrNull()?.word

                val isBornoRememberedChoice = preferencesState.bornoRememberSuggestionChoice &&
                        activeLayout.id == KiebordPreferences.LAYOUT_BN_BORNO &&
                        bornoSuggestionChoiceRepo.hasChoice(raw)
                val rememberedChoiceWord = if (isBornoRememberedChoice) {
                    bornoSuggestionChoiceRepo.getChoice(raw)
                } else null

                val useGboardDecoder = bnDict != null &&
                    (activeLayout.id == KiebordPreferences.LAYOUT_BN_BORNO || activeLayout.id == KiebordPreferences.LAYOUT_BN_AVRO)

                val list = mutableListOf<SuggestionCandidate>()
                if (useGboardDecoder) {
                    val translitLiteral = NativeEngine.transliterateSafe(activeLayout.id, raw)
                    val learnedCompletions = if (preferencesState.learnedWordsEnabled && translitLiteral.isNotEmpty()) {
                        userDictionaryRepo.getCompletions(translitLiteral, 5) { !containsLatinText(it) }
                    } else emptyList()
                    val userNextWords = if (preferencesState.learnedWordsEnabled && prevWord.isNotBlank()) {
                        userDictionaryRepo.getNextWords(prevWord, 8) { !containsLatinText(it) }
                    } else emptyList()

                    val decodeResult = com.codepotro.borno.feature.ime.dict.GboardPhoneticDecoder.decode(
                        rawInput = raw,
                        prevWord = prevWord,
                        bnDict = bnDict,
                        enDict = enDict,
                        smartPhoneticEnabled = preferencesState.bengaliSmartPhonetic && preferencesState.phoneticAutoCorrect,
                        showRawInputCandidate = preferencesState.bengaliShowRawInputCandidate,
                        rememberedChoice = rememberedChoiceWord,
                        personalShortcut = personalShortcutWord,
                        userLearnedWords = learnedCompletions,
                        userDictFreq = { w ->
                            if (preferencesState.learnedWordsEnabled) userDictionaryRepo.getWordFrequency(w) else 0
                        },
                        userBigramWords = userNextWords,
                        literalTransliterator = { input -> NativeEngine.transliterateSafe(activeLayout.id, input) },
                        alternativesProvider = { input -> NativeEngine.queryTransliterationAlternatives(activeLayout.id, input) },
                        limit = 12
                    )

                    (translitMgr as? com.codepotro.borno.feature.ime.translit.GenericTransliterationManager)
                        ?.setDisplayedComposing(decodeResult.composingText)

                    for (entry in personalShortcuts.drop(1)) {
                        if (list.none { it.text == entry.word }) {
                            list.add(SuggestionCandidate(text = entry.word, isPrimary = false, rawInput = raw, isLearned = true))
                        }
                    }
                    list.addAll(decodeResult.candidates)

                    val personalPrefixes = (if (raw.isNotBlank()) personalDictionaryRepo.getPrefixMatches(raw, "bn", 3) else emptyList()) +
                            (if (decodeResult.composingText.isNotEmpty()) personalDictionaryRepo.getPrefixMatches(decodeResult.composingText, "bn", 3) else emptyList())
                    for (entry in personalPrefixes) {
                        if (list.size < 12 && list.none { it.text == entry.word }) {
                            list.add(SuggestionCandidate(text = entry.word, isPrimary = false, rawInput = raw, isLearned = true))
                        }
                    }
                } else {
                    val translit = translitMgr.currentTransliteration
                    val primaryWord = if (translit.isNotEmpty() && !containsLatinText(translit)) translit else ""

                    if (personalShortcuts.isNotEmpty()) {
                        for (entry in personalShortcuts) {
                            if (list.none { it.text == entry.word }) {
                                list.add(SuggestionCandidate(text = entry.word, isPrimary = list.isEmpty(), rawInput = raw, isLearned = true))
                            }
                        }
                        if (list.none { it.text == raw }) {
                            list.add(SuggestionCandidate(text = raw, isPrimary = false, rawInput = raw))
                        }
                    } else if (preferencesState.bengaliShowRawInputCandidate && raw.isNotBlank()) {
                        list.add(SuggestionCandidate(text = raw, isPrimary = false, rawInput = raw))
                    }

                    if (primaryWord.isNotEmpty() && list.none { it.text == primaryWord }) {
                        list.add(
                            SuggestionCandidate(
                                text = primaryWord,
                                isPrimary = list.none { it.isPrimary },
                                rawInput = raw,
                                isLearned = isBornoRememberedChoice
                            )
                        )
                    }

                    val phoneticAlts = if (raw.isNotBlank() && (activeLayout.id == KiebordPreferences.LAYOUT_BN_BORNO || activeLayout.id == KiebordPreferences.LAYOUT_BN_AVRO)) {
                        NativeEngine.queryTransliterationAlternatives(activeLayout.id, raw)
                            .filter { it.isNotEmpty() && it != primaryWord && !containsLatinText(it) }
                    } else emptyList()

                    for (alt in phoneticAlts) {
                        if (list.size < 12 && list.none { it.text == alt } &&
                            (userDictionaryRepo.isLearned(alt) || NativeEngine.isDictionaryWord(alt, "bn"))
                        ) {
                            list.add(SuggestionCandidate(text = alt, isPrimary = false, rawInput = raw))
                        }
                    }

                    if (primaryWord.isNotEmpty() && list.size < 12) {
                        val dictMatches = NativeEngine.querySuggestions(primaryWord, activeLayout.id, 12)
                            .filter { it != primaryWord && !containsLatinText(it) }
                        for (match in dictMatches) {
                            if (list.size < 12 && list.none { it.text == match }) {
                                list.add(SuggestionCandidate(text = match, isPrimary = false, rawInput = raw))
                            }
                        }
                    }
                }

                // Offline English completions for mixed Banglish-English typing (e.g. "meet"->"meeting")
                if (raw.length >= 3 && raw.all { it in 'a'..'z' || it in 'A'..'Z' } && list.size < 12) {
                    val rawLower = raw.lowercase()
                    val enMatches = NativeEngine.querySuggestions(rawLower, "en", 3)
                        .filter { it.length >= 3 && it.all { ch -> ch in 'a'..'z' || ch in 'A'..'Z' || ch == '\'' } }
                    val exactEn = if (NativeEngine.isDictionaryWord(rawLower, "en")) raw else null
                    val mixedEn = buildList {
                        if (exactEn != null) add(exactEn)
                        for (m in enMatches) {
                            if (size >= 2) break
                            if (none { it.equals(m, ignoreCase = true) }) add(m)
                        }
                    }
                    for (enWord in mixedEn) {
                        if (list.size < 12 && list.none { it.text.equals(enWord, ignoreCase = true) }) {
                            list.add(
                                SuggestionCandidate(
                                    text = enWord,
                                    isPrimary = false,
                                    rawInput = raw,
                                    isEnglishOverride = true
                                )
                            )
                        }
                    }
                }

                insertEmojiSuggestions(list, raw)
                val baseCandidates = filterAndMarkCandidates(list.take(12))
                activeSuggestions = baseCandidates
                scheduleAiSuggestions(
                    editorInfo = editorInfo,
                    languageCode = "bn",
                    isBengaliPhonetic = true,
                    typedInput = raw,
                    baseCandidates = baseCandidates
                )
                return
            } else if (composingBuffer.isEmpty()) {
                val notInWord = if (knownNotInWord) {
                    true
                } else {
                    val ic = currentInputConnection
                    val textBefore = ic?.getTextBeforeCursor(2, 0)?.toString() ?: ""
                    val textAfter = ic?.getTextAfterCursor(2, 0)?.toString() ?: ""
                    ComposingWordUtils.shouldPredictNextWord(textBefore, textAfter, ::isRecomposableWordChar)
                }
                if (!preferencesState.nextWordPrediction ||
                    hasDoubleOrGreaterSpacing() ||
                    !notInWord
                ) {
                    activeSuggestions = emptyList()
                    return
                }
                val prev = getPrecedingWord()
                val learnedNext = if (preferencesState.learnedWordsEnabled && prev.isNotEmpty()) {
                    userDictionaryRepo.getNextWords(prev, 5) { !containsLatinText(it) }
                } else emptyList()
                val predLang = if (isBanglaLayout(activeLayout)) "bn" else activeLayout.id
                val predictions = if (prev.isNotEmpty()) {
                    NativeEngine.queryNextWords(prev, predLang, 10).filter { !containsLatinText(it) }
                } else emptyList()
                val merged = (learnedNext + predictions).distinct().take(9)
                val baseCandidates = filterAndMarkCandidates(
                    merged.mapIndexed { idx, word ->
                        SuggestionCandidate(text = word, isPrimary = idx == 0)
                    }
                ).toMutableList()
                appendVisiblePunctuation(baseCandidates, prev, isBangla = true)
                activeSuggestions = baseCandidates
                scheduleAiSuggestions(
                    editorInfo = editorInfo,
                    languageCode = "bn",
                    isBengaliPhonetic = true,
                    typedInput = "",
                    baseCandidates = baseCandidates
                )
                return
            }
            // When !translitMgr.isComposing && composingBuffer.isNotEmpty(), fall through
            // to whole-word dictionary suggestions for the re-composed word under the cursor.
        }

        val config = resolveSuggestionConfig(activeLayout)
        val prefix = config.cleanPrefix(composingBuffer.toString())
        if (prefix.isNotEmpty()) {
            rawNextWordPredictions = emptyList()
            nextWordManualShiftActive = false
            val queryPrefix = if (containsLatinText(prefix)) prefix.lowercase() else prefix
            val personalShortcuts = personalDictionaryRepo.getShortcutMatches(prefix, config.dictLang)
            val shortcutWords = personalShortcuts.map { it.word }.distinct()
            val personalPrefixes = personalDictionaryRepo.getPrefixMatches(prefix, config.dictLang, 4)
            val otherPersonalWords = personalPrefixes.map { it.word }.filter { it !in shortcutWords && it != prefix }.distinct()

            val personalWords = (personalShortcuts + personalPrefixes).distinctBy { it.id }.map { it.word }

            val learned = if (preferencesState.learnedWordsEnabled) {
                val direct = userDictionaryRepo.getCompletions(prefix, 4, config.isValidCandidate)
                val lower = if (containsLatinText(prefix) && prefix != prefix.lowercase()) {
                    userDictionaryRepo.getCompletions(prefix.lowercase(), 4, config.isValidCandidate)
                } else emptyList()
                (direct + lower).distinct()
            } else emptyList()
            val matches = NativeEngine.querySuggestions(queryPrefix, config.dictLang, 12)
                .filter(config.isValidCandidate)
            val contractionMatch = if (config.dictLang == "en" && prefix.length >= 2) {
                ENGLISH_CONTRACTIONS[prefix.lowercase()]?.let { formatSuggestionCandidateCase(it, prefix) }
            } else null

            val rawMergedWords = buildList {
                if (shortcutWords.isNotEmpty()) {
                    addAll(shortcutWords)
                    contractionMatch?.let { add(it) }
                    add(prefix)
                    addAll(otherPersonalWords)
                } else {
                    contractionMatch?.let { add(it) }
                    addAll(personalWords)
                }
                addAll(learned)
                addAll(matches)
            }.distinct().take(12)

            val mergedWords = rawMergedWords.map { formatSuggestionCandidateCase(it, prefix) }.distinct()

            val candidateList = if (mergedWords.isNotEmpty()) {
                mergedWords.mapIndexed { i, w ->
                    val isPersonal = personalWords.any { it.equals(w, ignoreCase = true) }
                    SuggestionCandidate(
                        text = w,
                        isPrimary = i == 0,
                        rawInput = prefix,
                        isLearned = isPersonal
                    )
                }.toMutableList()
            } else {
                val formattedPrefix = formatSuggestionCandidateCase(prefix, prefix)
                if (config.isValidCandidate(formattedPrefix)) {
                    mutableListOf(SuggestionCandidate(text = formattedPrefix, isPrimary = true))
                } else mutableListOf()
            }

            val isEnglishLayout = config.dictLang == "en" || activeLayout.language == "en" || (!isBanglaLayout(activeLayout) && activeLayout.id.startsWith("en"))
            if (isEnglishLayout) {
                insertEmojiSuggestions(candidateList, prefix)
            }

            val baseCandidates = filterAndMarkCandidates(candidateList)
            activeSuggestions = baseCandidates
            scheduleAiSuggestions(
                editorInfo = editorInfo,
                languageCode = config.dictLang,
                isBengaliPhonetic = false,
                typedInput = prefix,
                baseCandidates = baseCandidates
            )
        } else {
            val notInWord = if (knownNotInWord) {
                true
            } else {
                val ic = currentInputConnection
                val textBefore = ic?.getTextBeforeCursor(2, 0)?.toString() ?: ""
                val textAfter = ic?.getTextAfterCursor(2, 0)?.toString() ?: ""
                ComposingWordUtils.shouldPredictNextWord(textBefore, textAfter, ::isRecomposableWordChar)
            }
            if (!preferencesState.nextWordPrediction ||
                hasDoubleOrGreaterSpacing() ||
                !notInWord
            ) {
                rawNextWordPredictions = emptyList()
                nextWordManualShiftActive = false
                activeSuggestions = emptyList()
                return
            }
            val prev = getPrecedingWord()
            val learnedNext = if (preferencesState.learnedWordsEnabled && prev.isNotEmpty()) {
                userDictionaryRepo.getNextWords(prev, 5, config.isValidCandidate)
            } else emptyList()
            val predictions = if (prev.isNotEmpty()) {
                NativeEngine.queryNextWords(prev, config.dictLang, 10).filter(config.isValidCandidate)
            } else emptyList()
            val merged = (learnedNext + predictions).distinct().take(12)
            rawNextWordPredictions = merged
            nextWordManualShiftActive = false
            val formattedMerged = if (activeLayout.hasShiftKey()) {
                merged.map {
                    com.codepotro.borno.feature.ime.action.SuggestionCasingUtils.formatNextWordCandidate(
                        word = it,
                        shiftState = shiftState,
                        forceLowercaseWhenUnshifted = false
                    )
                }.distinct()
            } else {
                merged
            }
            val baseCandidates = filterAndMarkCandidates(formattedMerged.mapIndexed { idx, word ->
                SuggestionCandidate(text = word, isPrimary = idx == 0)
            }).toMutableList()
            appendVisiblePunctuation(
                baseCandidates,
                prev,
                isBangla = config.dictLang.startsWith("bn") || isBanglaLayout(activeLayout)
            )
            activeSuggestions = baseCandidates
            scheduleAiSuggestions(
                editorInfo = editorInfo,
                languageCode = config.dictLang,
                isBengaliPhonetic = false,
                typedInput = "",
                baseCandidates = baseCandidates
            )
        }
    }

    private fun cancelAiSuggestions() {
        aiSuggestionRequestId++
        aiSuggestionJob?.cancel()
        aiSuggestionJob = null
    }

    private fun computeSmartOfflinePunctuation(precedingText: String, isBangla: Boolean): List<String> {
        val text = precedingText.trim()
        if (text.isEmpty()) return emptyList()
        val lower = text.lowercase()
        val lastChar = text.last()
        // Do not suggest sentence terminators right after another terminator
        if (lastChar in "।.,?!:;-…") return emptyList()

        val bnQuestionMarkers = listOf("কি", "কী", "কেমন", "কেন", "কোথায়", "কোথায়", "কখন", "কত", "কে", "কার", "কোন", "পারো", "পারবেন", "আছো", "আছেন", "করছো", "করছেন", "গেছো", "খাইছো")
        val enQuestionMarkers = listOf("what", "why", "how", "when", "where", "who", "which", "is", "are", "was", "were", "do", "does", "did", "can", "could", "will", "would", "should", "have", "has")
        val tokens = lower.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val isQuestion = if (isBangla) {
            tokens.any { it in bnQuestionMarkers }
        } else {
            tokens.firstOrNull() in enQuestionMarkers
        }

        val terminator = if (isBangla) "।" else "."
        return if (isQuestion) {
            listOf("?", ",", terminator)
        } else {
            listOf(terminator, ",", "?")
        }
    }

    private fun appendVisiblePunctuation(
        target: MutableList<SuggestionCandidate>,
        precedingWord: String,
        isBangla: Boolean
    ) {
        val context = currentInputConnection?.getTextBeforeCursor(48, 0)?.toString().orEmpty().ifBlank { precedingWord }
        val punctList = computeSmartOfflinePunctuation(context, isBangla)
        if (punctList.isEmpty()) return
        val seen = target.map { it.text }.toMutableSet()
        // Place top 2 punctuation marks in immediately visible slots (after top 2 word predictions)
        var insertAt = minOf(2, target.size)
        for (p in punctList.take(2)) {
            if (!seen.add(p)) continue
            target.add(insertAt, SuggestionCandidate(text = p, isPrimary = false))
            insertAt++
        }
        val extra = punctList.drop(2).firstOrNull()
        if (extra != null && seen.add(extra) && target.size < 12) {
            target.add(minOf(insertAt, target.size), SuggestionCandidate(text = extra, isPrimary = false))
        }
    }

    private fun mergeAiSuggestions(
        base: List<SuggestionCandidate>,
        aiOutput: AiSuggestionOutput,
        rawInput: String,
        isBengaliPhonetic: Boolean = false
    ): List<SuggestionCandidate> {
        // Strip previous offline punctuation placeholders so AI's contextual order takes precedence
        val merged = base.filterNot { cand ->
            cand.text.length <= 2 && cand.text.all { it in "।.,?!:;-…" }
        }.toMutableList()
        val seen = merged.map { it.text.lowercase() }.toMutableSet()

        // In Bengali phonetic mode, proactively promote the top context-aware AI word first
        // (even if the literal transliteration exists in bn.dict, e.g. 'bol'->'বলে', 'am'->'আমি'),
        // unless the user explicitly locked a personal shortcut or remembered Borno choice.
        val firstNonRawIndex = merged.indexOfFirst { cand ->
            cand.rawInput == null || cand.text != cand.rawInput
        }.let { if (it >= 0) it else 0 }
        val firstTranslit = merged.getOrNull(firstNonRawIndex)
        val shouldPromoteCorrected = isBengaliPhonetic &&
            rawInput.isNotEmpty() &&
            aiOutput.words.isNotEmpty() &&
            (firstTranslit == null || !firstTranslit.isLearned)

        val insertIndex = if (shouldPromoteCorrected) {
            firstNonRawIndex
        } else {
            if (merged.isNotEmpty()) 1 else 0
        }

        var offset = 0
        for (word in aiOutput.words) {
            val clean = word.trim()
            if (clean.isEmpty()) continue
            val lower = clean.lowercase()
            val isFirstPromoted = shouldPromoteCorrected && offset == 0
            val existingIdx = merged.indexOfFirst { it.text.lowercase() == lower }
            if (existingIdx >= 0) {
                if (!shouldPromoteCorrected) continue
                // Re-rank existing offline candidate into AI's contextually prioritized slot
                val existing = merged.removeAt(existingIdx)
                val targetIdx = (insertIndex + offset).coerceAtMost(merged.size)
                if (isFirstPromoted) {
                    for (i in merged.indices) {
                        if (merged[i].isPrimary) merged[i] = merged[i].copy(isPrimary = false)
                    }
                }
                merged.add(
                    targetIdx,
                    existing.copy(
                        isPrimary = isFirstPromoted || (existing.isPrimary && !shouldPromoteCorrected),
                        rawInput = rawInput.ifEmpty { existing.rawInput }
                    )
                )
                seen.add(lower)
                offset++
                continue
            }
            if (!seen.add(lower)) continue
            val candidate = SuggestionCandidate(
                text = clean,
                isPrimary = isFirstPromoted || merged.isEmpty(),
                rawInput = rawInput.ifEmpty { null }
            )
            if (isFirstPromoted) {
                for (i in merged.indices) {
                    if (merged[i].isPrimary) merged[i] = merged[i].copy(isPrimary = false)
                }
            }
            val idx = (insertIndex + offset).coerceAtMost(merged.size)
            merged.add(idx, candidate)
            offset++
        }

        // Insert correctly spelled English words for mixed Banglish-English typing
        for (enWord in aiOutput.englishWords) {
            val clean = enWord.trim()
            if (clean.isEmpty() || !seen.add(clean.lowercase())) continue
            val candidate = SuggestionCandidate(
                text = clean,
                isPrimary = false,
                rawInput = rawInput.ifEmpty { null },
                isEnglishOverride = true
            )
            val idx = (insertIndex + offset).coerceAtMost(merged.size)
            merged.add(idx, candidate)
            offset++
        }

        // Keep room for up to 3 punctuation marks and insert the top 2 in immediately visible slots (index 2-3)
        val punctToAdd = aiOutput.punctuation
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(3)
            .ifEmpty {
                val fallbackCtx = currentInputConnection?.getTextBeforeCursor(48, 0)?.toString().orEmpty()
                computeSmartOfflinePunctuation(fallbackCtx, isBengaliPhonetic || isBanglaLayout(activeLayout))
            }

        val maxWords = (12 - punctToAdd.size).coerceAtLeast(3)
        val trimmedWords = merged.take(maxWords).toMutableList()
        val punctInsertStart = minOf(if (rawInput.isEmpty()) 2 else 3, trimmedWords.size)
        var pOffset = 0
        for (punct in punctToAdd) {
            if (trimmedWords.any { it.text == punct }) continue
            val idx = (punctInsertStart + pOffset).coerceAtMost(trimmedWords.size)
            trimmedWords.add(idx, SuggestionCandidate(text = punct, isPrimary = false))
            pOffset++
        }

        return filterAndMarkCandidates(trimmedWords)
    }

    private fun scheduleAiSuggestions(
        editorInfo: EditorInfo?,
        languageCode: String,
        isBengaliPhonetic: Boolean,
        typedInput: String,
        baseCandidates: List<SuggestionCandidate>
    ) {
        if (!preferencesState.aiSuggestionsEnabled || GeminiSuggestionEngine.isSensitiveField(editorInfo)) {
            cancelAiSuggestions()
            return
        }
        val translitText = if (isBengaliPhonetic) getTransliterationManager().currentTransliteration else ""
        val contextBefore = currentInputConnection?.getTextBeforeCursor(180, 0)?.toString().orEmpty()
            .let { text ->
                when {
                    translitText.isNotEmpty() && text.endsWith(translitText) -> text.dropLast(translitText.length)
                    typedInput.isNotEmpty() && text.endsWith(typedInput) -> text.dropLast(typedInput.length)
                    else -> text
                }
            }
            .trim()
        if (typedInput.isEmpty() && contextBefore.isEmpty()) {
            cancelAiSuggestions()
            return
        }

        val requestId = ++aiSuggestionRequestId
        aiSuggestionJob?.cancel()

        // Instant hit if cached — zero network wait!
        geminiSuggestionEngine.getCached(
            languageCode = languageCode,
            isBengaliPhonetic = isBengaliPhonetic,
            precedingContext = contextBefore,
            currentInput = typedInput
        )?.let { cached ->
            val merged = mergeAiSuggestions(baseCandidates, cached, typedInput, isBengaliPhonetic)
            activeSuggestions = merged
            if (isBengaliPhonetic && typedInput.isNotEmpty()) {
                val mgr = getTransliterationManager() as? com.codepotro.borno.feature.ime.translit.GenericTransliterationManager
                val topWord = merged.firstOrNull { it.isPrimary }?.text
                if (mgr != null && mgr.isComposing && mgr.currentRawInput == typedInput && !topWord.isNullOrEmpty() && !containsLatinText(topWord)) {
                    mgr.setDisplayedComposing(topWord)
                }
            }
            return
        }

        val debounceMs = if (isBengaliPhonetic) 150L else 220L
        aiSuggestionJob = serviceScope.launch {
            kotlinx.coroutines.delay(debounceMs)
            if (requestId != aiSuggestionRequestId) return@launch
            when (val result = geminiSuggestionEngine.suggest(
                languageCode = languageCode,
                isBengaliPhonetic = isBengaliPhonetic,
                precedingContext = contextBefore,
                currentInput = typedInput
            )) {
                is AiSuggestionResult.Success -> {
                    if (requestId == aiSuggestionRequestId &&
                        preferencesState.aiSuggestionsEnabled &&
                        (result.output.words.isNotEmpty() ||
                            result.output.englishWords.isNotEmpty() ||
                            result.output.punctuation.isNotEmpty())
                    ) {
                        val merged = mergeAiSuggestions(baseCandidates, result.output, typedInput, isBengaliPhonetic)
                        activeSuggestions = merged
                        if (isBengaliPhonetic && typedInput.isNotEmpty()) {
                            val mgr = getTransliterationManager() as? com.codepotro.borno.feature.ime.translit.GenericTransliterationManager
                            val topWord = merged.firstOrNull { it.isPrimary }?.text
                            if (mgr != null && mgr.isComposing && mgr.currentRawInput == typedInput && !topWord.isNullOrEmpty() && !containsLatinText(topWord)) {
                                mgr.setDisplayedComposing(topWord)
                            }
                        }
                    }
                }
                is AiSuggestionResult.Error -> {
                    // Preserve offline KBDC/phonetic suggestions cleanly on transient AI errors
                    android.util.Log.w("KiebordService", "AI suggestion unavailable: ${result.message}")
                }
            }
        }
    }

    private fun insertEmojiSuggestions(
        candidateList: MutableList<SuggestionCandidate>,
        rawPrefix: String
    ) {
        val isScrollable = preferencesState.suggestionBarMode == KiebordPreferences.SUGGESTION_BAR_MODE_SCROLLABLE
        EmojiSearchCatalog.insertEmojiSuggestions(
            candidateList = candidateList,
            rawPrefix = rawPrefix,
            isScrollable = isScrollable,
            emojiSuggestionsEnabled = preferencesState.emojiSuggestions
        )
    }

    private fun sendNavKeyEvent(
        ic: InputConnection,
        keyCode: Int,
        isSelecting: Boolean,
        isWord: Boolean = false
    ) {
        var meta = 0
        if (isSelecting) {
            meta = meta or KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
        }
        if (isWord) {
            meta = meta or KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
        }
        DirectDeleteHelper.sendVirtualKeyEvent(ic, keyCode, meta, SystemClock.uptimeMillis())
    }

    private companion object {
        val ENGLISH_CONTRACTIONS: Map<String, String> = mapOf(
            "im" to "I'm",
            "ive" to "I've",
            "ill" to "I'll",
            "id" to "I'd",
            "dont" to "don't",
            "cant" to "can't",
            "wont" to "won't",
            "didnt" to "didn't",
            "doesnt" to "doesn't",
            "isnt" to "isn't",
            "arent" to "aren't",
            "wasnt" to "wasn't",
            "werent" to "weren't",
            "havent" to "haven't",
            "hasnt" to "hasn't",
            "hadnt" to "hadn't",
            "wouldnt" to "wouldn't",
            "couldnt" to "couldn't",
            "shouldnt" to "shouldn't",
            "thats" to "that's",
            "whats" to "what's",
            "whos" to "who's",
            "heres" to "here's",
            "theres" to "there's",
            "lets" to "let's",
            "youre" to "you're",
            "youll" to "you'll",
            "youve" to "you've",
            "theyre" to "they're",
            "theyve" to "they've",
            "theyll" to "they'll",
            "weve" to "we've",
            "hes" to "he's",
            "shes" to "she's",
            "itll" to "it'll",
            "oclock" to "o'clock"
        )
    }
}
