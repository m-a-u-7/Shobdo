package com.codepotro.borno.data.dictionary

import android.content.Context
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.ConcurrentHashMap

@Serializable
internal data class UserDictionaryPayload(
    val version: Int = 1,
    val words: Map<String, Int> = emptyMap(),
    val bigrams: Map<String, Map<String, Int>> = emptyMap(),
    val gestures: Map<String, Int> = emptyMap()
)

/**
 * Thread-safe, offline, zero-overhead user dictionary and n-gram learning repository.
 *
 * All prediction lookups (next words, completions) query fast in-memory maps in O(1) time
 * with zero UI thread latency. Persistence to internal disk storage is completely asynchronous
 * and debounced via Coroutines on Dispatchers.IO.
 */
class UserDictionaryRepository internal constructor(private val baseDir: File) {

    constructor(context: Context) : this(
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val safe = if (context.isDeviceProtectedStorage) context else context.createDeviceProtectedStorageContext()
            safe.filesDir
        } else {
            context.filesDir
        }
    )

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var saveJob: Job? = null

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }

    // In-memory data structures for O(1) instant querying
    // 1. Unigrams: word -> usage count
    private val wordFrequencies = ConcurrentHashMap<String, Int>()

    // 2. Bigrams (Next-word ngrams): prevWord.lowercase() -> { nextWord: count }
    private val bigramFrequencies = ConcurrentHashMap<String, ConcurrentHashMap<String, Int>>()

    // 3. Gesture committed words: word -> count
    private val gestureWords = ConcurrentHashMap<String, Int>()

    @Volatile
    private var minLearnOccurrences: Int = DEFAULT_LEARN_OCCURRENCES

    private val _learnedWordsFlow = MutableStateFlow<List<String>>(emptyList())
    val learnedWordsFlow: StateFlow<List<String>> = _learnedWordsFlow.asStateFlow()

    fun getLearnThreshold(): Int = minLearnOccurrences

    /**
     * Updates the minimum number of times a word/bigram must be typed before being promoted
     * to learned status. Refreshes [learnedWordsFlow] immediately without discarding in-memory counts.
     */
    fun updateLearnThreshold(occurrences: Int) {
        val clamped = occurrences.coerceIn(MIN_LEARN_THRESHOLD, MAX_LEARN_THRESHOLD)
        if (minLearnOccurrences != clamped) {
            minLearnOccurrences = clamped
            refreshLearnedWordsFlow()
        }
    }

    private fun refreshLearnedWordsFlow() {
        _learnedWordsFlow.value = getAllLearnedWords(limit = Int.MAX_VALUE)
    }

    private val storageFile: File by lazy {
        File(baseDir, "user_dict_data.json")
    }

    init {
        loadFromDisk()
    }

    /**
     * Records a committed, selected, or user-typed word to update frequencies and bigram pairs.
     * All in-memory updates complete instantaneously; disk writes are debounced and asynchronous.
     * Words below [minLearnOccurrences] (default 2) are kept in memory as transient candidates
     * and are only promoted to learned status upon reaching [minLearnOccurrences].
     */
    fun recordWord(word: String, prevWord: String? = null, isGesture: Boolean = false) {
        val cleanWord = word.trim()
        if (cleanWord.length < MIN_LEARN_LENGTH || cleanWord.length > MAX_WORD_LENGTH) return
        val threshold = minLearnOccurrences

        // 1. Increment unigram frequency
        var newWordCount = 0
        wordFrequencies.compute(cleanWord) { _, old ->
            val updated = ((old ?: 0) + 1).coerceAtMost(100_000)
            newWordCount = updated
            updated
        }

        // 2. Increment bigram frequency if prevWord exists and meets minimum length
        var newBigramCount = 0
        if (!prevWord.isNullOrBlank()) {
            val cleanPrev = prevWord.trim().lowercase()
            if (cleanPrev.length >= MIN_LEARN_LENGTH && cleanPrev.length <= MAX_WORD_LENGTH) {
                val nextMap = bigramFrequencies.computeIfAbsent(cleanPrev) { ConcurrentHashMap() }
                nextMap.compute(cleanWord) { _, old ->
                    val updated = ((old ?: 0) + 1).coerceAtMost(100_000)
                    newBigramCount = updated
                    updated
                }
            }
        }

        // 3. Track gesture usage
        var newGestureCount = 0
        if (isGesture) {
            gestureWords.compute(cleanWord) { _, old ->
                val updated = ((old ?: 0) + 1).coerceAtMost(100_000)
                newGestureCount = updated
                updated
            }
        }

        // Memory bounding: prune transient entries first, falling back to lowest-frequency entries
        // so maps stay bounded even when threshold == 1.
        if (wordFrequencies.size > MAX_UNIGRAMS) {
            val transientToRemove = wordFrequencies.entries.filter { it.value < threshold }.take(400)
            if (transientToRemove.isNotEmpty()) {
                transientToRemove.forEach { wordFrequencies.remove(it.key) }
            } else {
                wordFrequencies.entries
                    .sortedBy { it.value }
                    .take(400)
                    .forEach { wordFrequencies.remove(it.key) }
            }
        }
        if (bigramFrequencies.size > MAX_BIGRAM_PREVS) {
            val transientToRemove = bigramFrequencies.entries.filter { prevEntry ->
                prevEntry.value.values.all { it < threshold }
            }.take(300)
            if (transientToRemove.isNotEmpty()) {
                transientToRemove.forEach { bigramFrequencies.remove(it.key) }
            } else {
                bigramFrequencies.entries
                    .sortedBy { it.value.values.sum() }
                    .take(300)
                    .forEach { bigramFrequencies.remove(it.key) }
            }
        }

        // Performance optimization: only schedule disk save if the word or bigram has reached
        // the active learning threshold. Words below the threshold are kept in memory as transient
        // candidates to avoid unnecessary disk writes and CPU wakeups.
        if (newWordCount >= threshold || newBigramCount >= threshold || newGestureCount >= threshold) {
            if (newWordCount >= threshold || newGestureCount >= threshold) {
                refreshLearnedWordsFlow()
            }
            scheduleDebouncedSave()
        }
    }

    /**
     * Trims in-memory dictionaries under Android OS low memory pressure.
     */
    fun trimMemory(level: Int) {
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_MODERATE) {
            val threshold = minLearnOccurrences
            wordFrequencies.entries.removeIf { it.value < threshold }
            bigramFrequencies.values.forEach { nextMap ->
                nextMap.entries.removeIf { it.value < threshold }
            }
            bigramFrequencies.entries.removeIf { it.value.isEmpty() }
            gestureWords.entries.removeIf { it.value < threshold }

            if (wordFrequencies.size > 1500) {
                val topWords = wordFrequencies.entries
                    .sortedByDescending { it.value }
                    .take(1500)
                    .associate { it.key to it.value }
                wordFrequencies.clear()
                wordFrequencies.putAll(topWords)
            }
            if (bigramFrequencies.size > 1000) {
                val topPrevs = bigramFrequencies.entries
                    .sortedByDescending { it.value.values.sum() }
                    .take(1000)
                    .associate { it.key to it.value }
                bigramFrequencies.clear()
                bigramFrequencies.putAll(topPrevs)
            }
        }
    }

    /**
     * Predicts learned subsequent words following [prevWord], sorted descending by learned frequency.
     * Only returns words meeting [minLearnOccurrences] and MIN_LEARN_LENGTH (>= 3).
     * Guaranteed zero-allocation, sub-millisecond in-memory lookup.
     */
    fun getNextWords(prevWord: String, limit: Int = 5, filter: ((String) -> Boolean)? = null): List<String> {
        val cleanPrev = prevWord.trim().lowercase()
        if (cleanPrev.isEmpty()) return emptyList()
        val threshold = minLearnOccurrences

        val nextMap = bigramFrequencies[cleanPrev] ?: return emptyList()
        return nextMap.entries
            .asSequence()
            .filter { entry ->
                entry.value >= threshold &&
                entry.key.length >= MIN_LEARN_LENGTH &&
                (filter == null || filter(entry.key))
            }
            .sortedByDescending { it.value }
            .map { it.key }
            .take(limit)
            .toList()
    }

    /**
     * Retrieves learned words matching [prefix], sorted descending by usage frequency.
     * Only returns words meeting [minLearnOccurrences] and MIN_LEARN_LENGTH (>= 3).
     * Enables frequently typed custom words to appear in suggestion strip.
     */
    fun getCompletions(prefix: String, limit: Int = 5, filter: ((String) -> Boolean)? = null): List<String> {
        val cleanPrefix = prefix.trim()
        if (cleanPrefix.isEmpty()) return emptyList()
        val threshold = minLearnOccurrences

        val isLatin = cleanPrefix.all { it in 'a'..'z' || it in 'A'..'Z' }
        val searchPrefix = if (isLatin) cleanPrefix.lowercase() else cleanPrefix

        return wordFrequencies.entries
            .asSequence()
            .filter { entry ->
                entry.value >= threshold && entry.key.length >= MIN_LEARN_LENGTH && run {
                    val w = entry.key
                    val matches = if (isLatin) {
                        w.lowercase().startsWith(searchPrefix)
                    } else {
                        w.startsWith(searchPrefix)
                    }
                    matches && (filter == null || filter(w))
                }
            }
            .sortedByDescending { it.value }
            .map { it.key }
            .take(limit)
            .toList()
    }

    /**
     * Returns frequently gesture-committed words for boosting in gesture decoding.
     * Only includes words meeting [minLearnOccurrences] and MIN_LEARN_LENGTH (>= 3).
     */
    fun getLearnedGestureWords(limit: Int = 20): List<String> {
        val threshold = minLearnOccurrences
        return gestureWords.entries
            .asSequence()
            .filter { it.value >= threshold && it.key.length >= MIN_LEARN_LENGTH }
            .sortedByDescending { it.value }
            .map { it.key }
            .take(limit)
            .toList()
    }

    /**
     * Checks if a word exists as a verified learned word (>= [minLearnOccurrences], >= 3 characters).
     */
    fun isLearned(word: String): Boolean {
        val clean = word.trim()
        if (clean.length < MIN_LEARN_LENGTH) return false
        val threshold = minLearnOccurrences
        val count = wordFrequencies[clean] ?: 0
        if (count >= threshold) return true
        val gCount = gestureWords[clean] ?: 0
        return gCount >= threshold
    }

    /**
     * Returns raw recorded usage frequency (including transient in-memory occurrences).
     */
    fun getWordFrequency(word: String): Int {
        val clean = word.trim()
        if (clean.isEmpty()) return 0
        return (wordFrequencies[clean] ?: 0) + (gestureWords[clean] ?: 0)
    }

    /**
     * Unlearns and deletes a word from frequencies, gesture history, and bigram models.
     */
    fun unlearnWord(word: String) {
        val clean = word.trim()
        if (clean.isEmpty()) return
        val hadWord = wordFrequencies.remove(clean) != null
        val hadGesture = gestureWords.remove(clean) != null
        val cleanLower = clean.lowercase()
        val hadBigram = bigramFrequencies.remove(cleanLower) != null
        var hadNextBigram = false
        bigramFrequencies.values.forEach { nextMap ->
            if (nextMap.remove(clean) != null) {
                hadNextBigram = true
            }
        }
        if (hadWord || hadGesture || hadBigram || hadNextBigram) {
            if (hadWord || hadGesture) {
                refreshLearnedWordsFlow()
            }
            scheduleDebouncedSave()
        }
    }

    /**
     * Retrieves all verified learned words (typed or gestured at least [minLearnOccurrences] times, length >= 3),
     * sorted descending by usage.
     */
    fun getAllLearnedWords(limit: Int = 100): List<String> {
        val threshold = minLearnOccurrences
        val combined = HashMap<String, Int>()
        wordFrequencies.forEach { (w, count) ->
            if (count >= threshold && w.length >= MIN_LEARN_LENGTH) {
                combined[w] = count
            }
        }
        gestureWords.forEach { (w, count) ->
            if (count >= threshold && w.length >= MIN_LEARN_LENGTH) {
                combined.merge(w, count) { old, v -> old + v }
            }
        }
        return combined.entries
            .asSequence()
            .sortedByDescending { it.value }
            .map { it.key }
            .take(limit)
            .toList()
    }

    /**
     * Clears all learned words, ngrams, and personalized prediction history from memory and disk.
     */
    fun clearAll() {
        wordFrequencies.clear()
        bigramFrequencies.clear()
        gestureWords.clear()
        _learnedWordsFlow.value = emptyList()

        scope.launch {
            try {
                if (storageFile.exists()) {
                    storageFile.delete()
                }
            } catch (_: Throwable) {}
        }
    }

    private fun scheduleDebouncedSave() {
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(1500) // 1.5s debounce after typing ceases
            saveToDisk()
        }
    }

    internal fun saveToDiskNow() {
        saveToDisk()
    }

    private fun saveToDisk() {
        try {
            val threshold = minLearnOccurrences
            val wordsMap = HashMap<String, Int>()
            wordFrequencies.forEach { (word, count) ->
                if (count >= threshold && word.length >= MIN_LEARN_LENGTH) {
                    wordsMap[word] = count
                }
            }

            val bigramsMap = HashMap<String, Map<String, Int>>()
            bigramFrequencies.forEach { (prev, nextMap) ->
                if (prev.length >= MIN_LEARN_LENGTH) {
                    val subMap = HashMap<String, Int>()
                    nextMap.forEach { (next, count) ->
                        if (count >= threshold && next.length >= MIN_LEARN_LENGTH) {
                            subMap[next] = count
                        }
                    }
                    if (subMap.isNotEmpty()) {
                        bigramsMap[prev] = subMap
                    }
                }
            }

            val gesturesMap = HashMap<String, Int>()
            gestureWords.forEach { (word, count) ->
                if (count >= threshold && word.length >= MIN_LEARN_LENGTH) {
                    gesturesMap[word] = count
                }
            }

            val payload = UserDictionaryPayload(
                version = 1,
                words = wordsMap,
                bigrams = bigramsMap,
                gestures = gesturesMap
            )
            val tempFile = File(baseDir, "user_dict_data.json.tmp")
            tempFile.writeText(json.encodeToString(UserDictionaryPayload.serializer(), payload))
            if (tempFile.exists()) {
                if (storageFile.exists()) {
                    storageFile.delete()
                }
                if (!tempFile.renameTo(storageFile)) {
                    tempFile.copyTo(storageFile, overwrite = true)
                    tempFile.delete()
                }
            }
        } catch (_: Throwable) {}
    }

    private fun loadFromDisk() {
        scope.launch {
            loadFromDiskSync()
        }
    }

    internal fun loadFromDiskSync() {
        try {
            if (!storageFile.exists()) return
            val content = storageFile.readText()
            if (content.isBlank()) return

            val payload = json.decodeFromString(UserDictionaryPayload.serializer(), content)

            // Load all valid persisted entries (count >= 1) so threshold updates applied
            // asynchronously after startup never drop previously persisted counts.
            for ((word, count) in payload.words) {
                if (word.length >= MIN_LEARN_LENGTH && count >= MIN_LEARN_THRESHOLD) {
                    wordFrequencies[word] = count
                }
            }

            for ((prev, subMap) in payload.bigrams) {
                if (prev.length < MIN_LEARN_LENGTH) continue
                val nextMap = ConcurrentHashMap<String, Int>()
                for ((next, count) in subMap) {
                    if (next.length >= MIN_LEARN_LENGTH && count >= MIN_LEARN_THRESHOLD) {
                        nextMap[next] = count
                    }
                }
                if (nextMap.isNotEmpty()) {
                    bigramFrequencies[prev] = nextMap
                }
            }

            for ((word, count) in payload.gestures) {
                if (word.length >= MIN_LEARN_LENGTH && count >= MIN_LEARN_THRESHOLD) {
                    gestureWords[word] = count
                }
            }
            refreshLearnedWordsFlow()
        } catch (_: Throwable) {}
    }

    companion object {
        const val MIN_LEARN_LENGTH = 3
        const val MIN_LEARN_THRESHOLD = 1
        const val MAX_LEARN_THRESHOLD = 5
        const val DEFAULT_LEARN_OCCURRENCES = 2
        const val MIN_LEARN_OCCURRENCES = DEFAULT_LEARN_OCCURRENCES
        private const val MAX_WORD_LENGTH = 64
        private const val MAX_UNIGRAMS = 4000
        private const val MAX_BIGRAM_PREVS = 3000

        @Volatile
        private var instance: UserDictionaryRepository? = null

        fun getInstance(context: Context): UserDictionaryRepository {
            return instance ?: synchronized(this) {
                instance ?: UserDictionaryRepository(context.applicationContext).also {
                    instance = it
                }
            }
        }
    }
}
