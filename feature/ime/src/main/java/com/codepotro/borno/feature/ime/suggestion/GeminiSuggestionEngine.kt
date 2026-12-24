package com.codepotro.borno.feature.ime.suggestion

import android.text.InputType
import android.util.Log
import android.view.inputmethod.EditorInfo
import com.codepotro.borno.feature.ime.action.InputModeResolver
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

data class AiSuggestionOutput(
    val words: List<String>,
    val englishWords: List<String> = emptyList(),
    val punctuation: List<String> = emptyList()
)

sealed interface AiSuggestionResult {
    data class Success(val output: AiSuggestionOutput) : AiSuggestionResult
    data class Error(val message: String) : AiSuggestionResult
}

/**
 * Low-latency multilingual, Bengali phonetic & punctuation suggestion engine
 * powered by Firebase AI Logic (`gemini-3.5-flash-lite` with `ThinkingLevel.MINIMAL`).
 * Uses App Check attestation — no API key required.
 */
class GeminiSuggestionEngine {

    private val suggestionSchema = Schema.obj(
        properties = mapOf(
            "words" to Schema.array(
                items = Schema.string(),
                description = "Up to 4 accurate word completions, typo-corrected words, or next-word predictions in the target script."
            ),
            "englishWords" to Schema.array(
                items = Schema.string(),
                description = "0 to 2 correctly spelled English words if the typed Banglish/phonetic input looks like an English word (e.g. 'meting'->'meeting', 'ofis'->'office', 'pls'->'please', 'phone'->'phone'). Empty array otherwise."
            ),
            "punctuation" to Schema.array(
                items = Schema.string(),
                description = "ALWAYS return 2 to 3 likely next punctuation marks based on sentence context (e.g. for Bengali: '।', '?', ',', '!'; for English: '.', '?', ',', '!'). Never return an empty array when text exists."
            )
        ),
        optionalProperties = listOf("englishWords")
    )

    private val model: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = MODEL_NAME,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = suggestionSchema
                temperature = 0.2f
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.MINIMAL
                }
            },
            systemInstruction = content {
                text(
                    "You are an ultra-fast, proactive context-aware mobile keyboard autocorrect and suggestion engine. " +
                        "Return only valid JSON matching the schema with concise single words or short phrases. " +
                        "When mode is bengali_phonetic: " +
                        "(1) ALWAYS read 'context_before' carefully (previous words, subject pronoun like আমি/তুমি/আপনি/সে/তারা/আমরা, tense, topic, question vs statement). " +
                        "(2) Aggressively fix ANY Banglish mistake in 'typed_prefix' — missing vowels, extra/repeated letters, swapped/transposed letters, adjacent-key typos (e.g. g/h, m/n, v/b, i/o/u, e/r/w, a/s), shorthand, or phonetic confusion (v/bh, f/ph, s/sh, c/ch, z/j, o/a) — AND put the single BEST contextually right Bengali-script word FIRST in 'words'. " +
                        "Do NOT stop at literal transliteration even if it forms a valid dictionary word when context clearly expects another word " +
                        "(e.g. after 'সে আমাকে', 'bol'->'বলে' not 'বল'; after 'তুমি কেমন', 'ac'/'ach'/'aso'->'আছো'; after 'আপনি কেমন', 'ac'/'ach'->'আছেন'; after 'সে কেমন', 'ac'->'আছে'; 'am'->'আমি'/'আমার'; 'vlo'/'vlao'/'blo'/'valoo'/'bhl'->'ভালো'; 'kmn'/'kemn'/'kmnn'->'কেমন'; 'amdr'/'amder'->'আমাদের'; 'tmk'/'tmke'->'তোমাকে'; 'kor'/'kr'/'krte'->'করে'/'করতে'; 'dhnnbd'->'ধন্যবাদ'; 'bngldsh'->'বাংলাদেশ'; 'khb'->'খুব'; 'ekhn'/'akhn'->'এখন'). " +
                        "(3) If 'typed_prefix' or context clearly intends an English word mixed into Bengali (even misspelled/abbreviated like 'meting', 'ofis', 'msg', 'pls', 'sry', 'tnx', 'fon', 'video', 'photo', 'online', 'setting', 'update', 'group', 'friend', 'meeting', 'phone', 'thanks', 'sorry', 'please', 'okay', 'bro'), put 1-2 correctly spelled English words in 'englishWords'. Do NOT fill 'englishWords' for purely Bengali words. " +
                        "(4) ALWAYS return 2 to 3 contextual punctuation marks in 'punctuation' (for Bengali/Banglish use '।', ',', '?', '!'; for English/other use '.', ',', '?', '!'). Put '?' first for questions, '!' first for greetings/exclamations, and '।' or '.' first for statements. " +
                        "Never include explanations, numbering, or markdown."
                )
            }
        )
    }

    private val cacheLock = Any()
    private val cache = object : LinkedHashMap<String, AiSuggestionOutput>(MAX_CACHE_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, AiSuggestionOutput>?): Boolean {
            return size > MAX_CACHE_ENTRIES
        }
    }

    fun getCached(
        languageCode: String,
        isBengaliPhonetic: Boolean,
        precedingContext: String,
        currentInput: String
    ): AiSuggestionOutput? {
        val key = buildCacheKey(languageCode, isBengaliPhonetic, precedingContext, currentInput)
        return synchronized(cacheLock) { cache[key] }
    }

    suspend fun suggest(
        languageCode: String,
        isBengaliPhonetic: Boolean,
        precedingContext: String,
        currentInput: String
    ): AiSuggestionResult {
        val cleanInput = currentInput.trim()
        val cleanContext = precedingContext.trim().takeLast(MAX_CONTEXT_CHARS)
        if (cleanInput.isEmpty() && cleanContext.isEmpty()) {
            return AiSuggestionResult.Success(AiSuggestionOutput(emptyList(), emptyList()))
        }

        val key = buildCacheKey(languageCode, isBengaliPhonetic, cleanContext, cleanInput)
        synchronized(cacheLock) { cache[key] }?.let { cached ->
            return AiSuggestionResult.Success(cached)
        }

        val mode = when {
            isBengaliPhonetic -> "bengali_phonetic"
            languageCode.startsWith("bn") -> "bengali"
            else -> languageCode.ifBlank { "auto" }
        }
        val prompt = buildString {
            append("mode: ").append(mode).append('\n')
            if (cleanContext.isNotEmpty()) {
                append("context_before: ").append(cleanContext).append('\n')
            }
            if (cleanInput.isNotEmpty()) {
                append("typed_prefix: ").append(cleanInput).append('\n')
                append("task: using context_before, proactively fix any Banglish/spelling mistakes and put the most contextually accurate word first, plus optional englishWords and 2-3 likely punctuation marks")
            } else {
                append("task: using context_before, predict next words and 2-3 likely punctuation marks")
            }
        }

        return try {
            val jsonString = withTimeout(REQUEST_TIMEOUT_MS) {
                val buffer = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        buffer.append(delta)
                    }
                }
                buffer.toString()
            }

            if (jsonString.isBlank()) {
                Log.w(TAG, "Gemini returned empty suggestion payload")
                return AiSuggestionResult.Error("Empty AI suggestion response.")
            }

            val obj = JSONObject(jsonString)
            val words = parseCleanArray(obj, "words", maxItems = 4, maxLen = 40)
            val englishWords = if (isBengaliPhonetic) {
                parseCleanArray(obj, "englishWords", maxItems = 2, maxLen = 32)
                    .filter { w -> w.any { it in 'a'..'z' || it in 'A'..'Z' } }
            } else {
                emptyList()
            }
            val punctuation = parseCleanArray(obj, "punctuation", maxItems = 3, maxLen = 3)
                .filter { it.isNotEmpty() && it.all { ch -> ch in ALLOWED_PUNCTUATION } }

            val output = AiSuggestionOutput(
                words = words,
                englishWords = englishWords,
                punctuation = punctuation
            )
            synchronized(cacheLock) {
                cache[key] = output
            }
            AiSuggestionResult.Success(output)
        } catch (e: TimeoutCancellationException) {
            Log.w(TAG, "Gemini suggestion timed out after ${REQUEST_TIMEOUT_MS}ms", e)
            AiSuggestionResult.Error("AI suggestion timed out.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Gemini suggestion failed", e)
            AiSuggestionResult.Error(e.localizedMessage ?: "AI suggestion failed.")
        }
    }

    fun clearCache() {
        synchronized(cacheLock) { cache.clear() }
    }

    private fun parseCleanArray(obj: JSONObject, key: String, maxItems: Int, maxLen: Int): List<String> {
        val arr = obj.optJSONArray(key) ?: return emptyList()
        val result = ArrayList<String>(minOf(arr.length(), maxItems))
        for (i in 0 until arr.length()) {
            if (result.size >= maxItems) break
            val item = arr.optString(i, "").trim()
            if (item.isNotEmpty() && item.length <= maxLen && !result.contains(item)) {
                result.add(item)
            }
        }
        return result
    }

    private fun buildCacheKey(
        languageCode: String,
        isBengaliPhonetic: Boolean,
        precedingContext: String,
        currentInput: String
    ): String {
        val recentWords = precedingContext
            .trim()
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
            .takeLast(5)
            .joinToString(" ")
            .takeLast(64)
        return "$languageCode|$isBengaliPhonetic|$recentWords|$currentInput"
    }

    companion object {
        private const val TAG = "GeminiSuggestion"
        private const val MODEL_NAME = "gemini-3.5-flash-lite"
        private const val REQUEST_TIMEOUT_MS = 6_000L
        private const val MAX_CONTEXT_CHARS = 160
        private const val MAX_CACHE_ENTRIES = 200
        private val ALLOWED_PUNCTUATION = setOf('।', '.', ',', '?', '!', ':', ';', '-', '…')

        fun isSensitiveField(info: EditorInfo?): Boolean {
            if (info == null) return true
            if (InputModeResolver.isPasswordField(info) ||
                InputModeResolver.isEmailField(info) ||
                InputModeResolver.isDirectCommit(info) ||
                InputModeResolver.shouldSuppressSuggestions(info)
            ) {
                return true
            }
            val variation = info.inputType and InputType.TYPE_MASK_VARIATION
            return variation == InputType.TYPE_TEXT_VARIATION_URI ||
                variation == InputType.TYPE_TEXT_VARIATION_FILTER ||
                variation == InputType.TYPE_TEXT_VARIATION_PERSON_NAME
        }
    }
}
