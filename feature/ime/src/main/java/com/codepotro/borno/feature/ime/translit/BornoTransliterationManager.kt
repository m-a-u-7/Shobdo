package com.codepotro.borno.feature.ime.translit

import android.view.inputmethod.InputConnection
import com.codepotro.borno.feature.ime.NativeEngine

/**
 * Common interface for layout transliteration managers.
 */
interface TransliterationManager {
    val layoutId: String
    val isComposing: Boolean
    val currentRawInput: String
    val currentTransliteration: String
    fun handleCharacter(char: String): Boolean
    fun handleDelete(): Boolean
    fun commitCustom(text: String)
    fun setCustomComposing(text: String)
    fun finishComposing()
    fun reset()
}

/**
 * Generic transliteration manager supporting any phonetic/transliteration layout.
 */
open class GenericTransliterationManager(
    override val layoutId: String,
    private val inputConnectionProvider: () -> InputConnection?,
    var isAutoCorrectEnabled: Boolean = true
) : TransliterationManager {
    var suggestionChoiceProvider: ((raw: String) -> String?)? = null
    protected val buffer = StringBuilder()
    private var cachedTransliteration: String = ""
    private var isTransliterationDirty: Boolean = false

    override val isComposing: Boolean
        get() = buffer.isNotEmpty()

    val isAutoCorrected: Boolean
        get() = isAutoCorrectEnabled && (layoutId == "bn_borno" || layoutId == "bn_avro") &&
                buffer.isNotEmpty() && PhoneticAutoCorrect.lookup(buffer.toString()) != null

    protected fun resolveTransliteration(raw: String): String {
        if (raw.isEmpty()) return ""
        val customChoice = suggestionChoiceProvider?.invoke(raw)
        if (!customChoice.isNullOrEmpty()) {
            return customChoice
        }
        if (!NativeEngine.isTransliterationAvailable(layoutId)) return raw
        val target = if (isAutoCorrectEnabled && (layoutId == "bn_borno" || layoutId == "bn_avro")) {
            PhoneticAutoCorrect.lookup(raw) ?: raw
        } else {
            raw
        }
        return NativeEngine.transliterateSafe(layoutId, target)
    }

    override fun handleCharacter(char: String): Boolean {
        if (!NativeEngine.isTransliterationAvailable(layoutId)) {
            return false
        }

        val ic = inputConnectionProvider() ?: return false
        buffer.append(char)
        val transliterated = resolveTransliteration(buffer.toString())
        cachedTransliteration = transliterated
        isTransliterationDirty = false
        ic.setComposingText(transliterated, 1)
        return true
    }

    override fun handleDelete(): Boolean {
        if (!isComposing) return false
        val ic = inputConnectionProvider() ?: return false

        if (buffer.isNotEmpty()) {
            val codePoint = buffer.codePointBefore(buffer.length)
            val charCount = Character.charCount(codePoint)
            buffer.delete(buffer.length - charCount, buffer.length)
        }
        if (buffer.isEmpty()) {
            cachedTransliteration = ""
            isTransliterationDirty = false
            ic.setComposingText("", 1)
            ic.finishComposingText()
        } else {
            val transliterated = resolveTransliteration(buffer.toString())
            cachedTransliteration = transliterated
            isTransliterationDirty = false
            ic.setComposingText(transliterated, 1)
        }
        return true
    }

    override val currentRawInput: String
        get() = buffer.toString()

    override val currentTransliteration: String
        get() {
            if (buffer.isEmpty()) return ""
            if (isTransliterationDirty) {
                cachedTransliteration = resolveTransliteration(buffer.toString())
                isTransliterationDirty = false
            }
            return cachedTransliteration
        }

    override fun commitCustom(text: String) {
        val ic = inputConnectionProvider()
        ic?.commitText(text, 1)
        buffer.clear()
        cachedTransliteration = ""
        isTransliterationDirty = false
    }

    override fun setCustomComposing(text: String) {
        val ic = inputConnectionProvider()
        ic?.setComposingText(text, 1)
        buffer.clear()
        buffer.append(text)
        cachedTransliteration = text
        isTransliterationDirty = false
    }

    /**
     * Appends raw Roman/input characters to the buffer without updating InputConnection yet,
     * allowing the caller to display the top-ranked candidate atomically via [setDisplayedComposing].
     */
    fun appendRawInput(char: String): Boolean {
        if (!NativeEngine.isTransliterationAvailable(layoutId)) return false
        inputConnectionProvider() ?: return false
        buffer.append(char)
        isTransliterationDirty = true
        return true
    }

    /**
     * Deletes the last raw Roman code point from [buffer]. Clears composing text immediately
     * when [buffer] becomes empty; otherwise marks transliteration dirty for re-decoding.
     */
    fun deleteRawInput(): Boolean {
        if (!isComposing) return false
        val ic = inputConnectionProvider() ?: return false
        if (buffer.isNotEmpty()) {
            val codePoint = buffer.codePointBefore(buffer.length)
            val charCount = Character.charCount(codePoint)
            buffer.delete(buffer.length - charCount, buffer.length)
        }
        if (buffer.isEmpty()) {
            cachedTransliteration = ""
            isTransliterationDirty = false
            ic.setComposingText("", 1)
            ic.finishComposingText()
        } else {
            isTransliterationDirty = true
        }
        return true
    }

    /**
     * Projects [displayText] into the editor composing span while keeping the raw Roman [buffer] intact
     * (Gboard Section 3.1/4 mechanism).
     */
    fun setDisplayedComposing(displayText: String) {
        val ic = inputConnectionProvider() ?: return
        cachedTransliteration = displayText
        isTransliterationDirty = false
        ic.setComposingText(displayText, 1)
    }

    /**
     * Restores a raw Latin composing buffer after undoing an auto-correction via Backspace.
     */
    fun restoreRawInput(raw: String) {
        val ic = inputConnectionProvider() ?: return
        buffer.clear()
        buffer.append(raw)
        cachedTransliteration = raw
        isTransliterationDirty = false
        ic.setComposingText(raw, 1)
    }

    override fun finishComposing() {
        if (!isComposing) return
        val ic = inputConnectionProvider()
        ic?.finishComposingText()
        buffer.clear()
        cachedTransliteration = ""
        isTransliterationDirty = false
    }

    fun refreshComposing() {
        if (!isComposing) return
        val ic = inputConnectionProvider() ?: return
        val transliterated = resolveTransliteration(buffer.toString())
        cachedTransliteration = transliterated
        isTransliterationDirty = false
        ic.setComposingText(transliterated, 1)
    }

    override fun reset() {
        buffer.clear()
        cachedTransliteration = ""
        isTransliterationDirty = false
    }
}

/**
 * Borno phonetic transliteration manager.
 */
class BornoTransliterationManager(
    inputConnectionProvider: () -> InputConnection?,
    isAutoCorrectEnabled: Boolean = true
) : GenericTransliterationManager("bn_borno", inputConnectionProvider, isAutoCorrectEnabled)

/**
 * M17n rule-based input manager.
 * Strictly executes the compiled m17n rules table and never applies phonetic heuristics.
 */
class M17nTransliterationManager(
    override val layoutId: String,
    private val inputConnectionProvider: () -> InputConnection?
) : TransliterationManager {
    private val buffer = StringBuilder()
    private var cachedOutput: String = ""

    override val isComposing: Boolean
        get() = buffer.isNotEmpty()

    override val currentRawInput: String
        get() = buffer.toString()

    override val currentTransliteration: String
        get() = cachedOutput

    override fun handleCharacter(char: String): Boolean {
        if (!NativeEngine.isAvailable()) return false
        val ic = inputConnectionProvider() ?: return false
        buffer.append(char)
        val transliterated = NativeEngine.transliterateM17n(layoutId, buffer.toString())
        cachedOutput = transliterated
        ic.setComposingText(transliterated, 1)
        return true
    }

    override fun handleDelete(): Boolean {
        if (!isComposing) return false
        val ic = inputConnectionProvider() ?: return false
        if (buffer.isNotEmpty()) {
            val codePoint = buffer.codePointBefore(buffer.length)
            val charCount = Character.charCount(codePoint)
            buffer.delete(buffer.length - charCount, buffer.length)
        }
        if (buffer.isEmpty()) {
            cachedOutput = ""
            ic.setComposingText("", 1)
            ic.finishComposingText()
        } else {
            val transliterated = NativeEngine.transliterateM17n(layoutId, buffer.toString())
            cachedOutput = transliterated
            ic.setComposingText(transliterated, 1)
        }
        return true
    }

    override fun commitCustom(text: String) {
        val ic = inputConnectionProvider()
        ic?.commitText(text, 1)
        buffer.clear()
        cachedOutput = ""
    }

    override fun setCustomComposing(text: String) {
        val ic = inputConnectionProvider()
        ic?.setComposingText(text, 1)
        buffer.clear()
        buffer.append(text)
        cachedOutput = text
    }

    override fun finishComposing() {
        if (!isComposing) return
        val ic = inputConnectionProvider()
        ic?.finishComposingText()
        buffer.clear()
        cachedOutput = ""
    }

    override fun reset() {
        buffer.clear()
        cachedOutput = ""
    }
}

object TransliterationManagerFactory {
    private val phoneticLayoutCache = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    fun isTransliterationLayout(layoutId: String): Boolean {
        phoneticLayoutCache[layoutId]?.let { return it }
        return if (NativeEngine.isAvailable()) {
            val res = NativeEngine.isPhoneticLayout(layoutId)
            phoneticLayoutCache[layoutId] = res
            res
        } else {
            layoutId == "bn_borno" || layoutId == "bn_avro"
        }
    }

    fun create(
        layoutId: String,
        isAutoCorrectEnabled: Boolean = true,
        inputConnectionProvider: () -> InputConnection?
    ): TransliterationManager {
        if (NativeEngine.isM17nLayoutReady(layoutId)) {
            return M17nTransliterationManager(layoutId, inputConnectionProvider)
        }
        return GenericTransliterationManager(layoutId, inputConnectionProvider, isAutoCorrectEnabled)
    }
}
