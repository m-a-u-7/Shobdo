package com.codepotro.borno.feature.ime.dict

import com.codepotro.borno.feature.ime.translit.PhoneticAutoCorrect
import com.codepotro.borno.feature.ime.ui.suggestion.SuggestionCandidate
import java.util.PriorityQueue

/**
 * Gboard-style Bangla Phonetic FST Decoder & Literal-vs-Bengali Ranker.
 *
 * Implements the 3-part offline architecture:
 * 1. Keeps the raw Roman buffer intact while dynamically projecting the winning candidate into
 *    the editor composing span.
 * 2. Beam-searches the KBDC Bangla Trie (`bn.dict`) with Roman-to-Bengali phonetic transitions
 *    (inherent vowel 'o', conjunct virama bridging, retroflex/aspirate disambiguation, omitted
 *    vowels, double-letter collapse, single QWERTY typos, and subtree completions).
 * 3. Always scores the literal Roman/English candidate (`en.dict` + user history) against
 *    Bengali candidates (unigram freq + preceding-word bigram context + user history), switching
 *    inline composing seamlessly when Bengali overtakes literal (e.g., "a" -> "am" -> "আমি").
 */
object GboardPhoneticDecoder {

    private const val VIRAMA = 0x09CD
    private const val NUKTA = 0x09BC
    private const val YA = 0x09AF
    private const val BA = 0x09AC
    private const val RA = 0x09B0
    private const val MAX_OUTPUT_LEN = 40
    private const val MAX_EXPANSIONS = 680

    data class DecodeResult(
        val composingText: String,
        val isLiteralWinning: Boolean,
        val candidates: List<SuggestionCandidate>
    )

    private data class Transition(
        val units: IntArray,
        val cost: Float,
        val nextAfterConsonant: Boolean
    )

    private data class BeamState(
        val node: Int,
        val pos: Int,
        val text: String,
        val afterConsonant: Boolean,
        val cost: Float,
        val skipsUsed: Int,
        val typosUsed: Int,
        val bound: Float,
        val isCompletion: Boolean = false
    ) : Comparable<BeamState> {
        override fun compareTo(other: BeamState): Int = other.bound.compareTo(this.bound)
    }

    private data class ScoredWord(
        val text: String,
        val score: Float,
        val cost: Float,
        val isExact: Boolean,
        val isLiteral: Boolean = false,
        val isLearned: Boolean = false,
        val isEnglishOverride: Boolean = false
    )

    private val COMMON_EN_SHORT_WORDS = setOf(
        "am", "an", "as", "at", "be", "by", "do", "go", "he", "hi",
        "if", "in", "is", "it", "me", "my", "no", "of", "ok", "on",
        "or", "ox", "so", "to", "up", "us", "we", "pc", "tv", "id"
    )

    // High-frequency 2-letter Bengali words that beat ambiguous short Roman tokens immediately
    private val PRIORITY_BN_ROMAN_SHORT = setOf(
        "na", "ki", "to", "je", "se", "er", "oi", "ba", "ha", "ei", "ta"
    )

    private val QWERTY_NEIGHBORS: Map<Char, String> = mapOf(
        'q' to "wa", 'w' to "qeas", 'e' to "wrds", 'r' to "etdf", 't' to "ryfg",
        'y' to "tugh", 'u' to "yihj", 'i' to "uojk", 'o' to "ipkl", 'p' to "ol",
        'a' to "qwsz", 's' to "awedxz", 'd' to "serfcx", 'f' to "drtgvc", 'g' to "ftyhbv",
        'h' to "gyujnb", 'j' to "huikmn", 'k' to "jiolm", 'l' to "kop",
        'z' to "asx", 'x' to "zsdc", 'c' to "xdfv", 'v' to "cfgb",
        'b' to "vghn", 'n' to "bhjm", 'm' to "njk"
    )

    private val COMMON_SKIP_KARS = intArrayOf(
        0x09BE, // া
        0x09BF, // ি
        0x09C7, // ে
        0x09C1, // ু
        0x09CB  // ো
    )
    private val RARE_SKIP_KARS = intArrayOf(
        0x09C0, // ী
        0x09C2, // ূ
        0x09C8, // ৈ
        0x09CC, // ৌ
        0x09C3  // ৃ
    )
    private val ALL_SKIP_KARS = COMMON_SKIP_KARS + RARE_SKIP_KARS

    private val INIT_VOWELS_A = listOf(
        Transition(intArrayOf(0x0986), 0.00f, false), // আ
        Transition(intArrayOf(0x0985), 0.06f, false), // অ
        Transition(intArrayOf(0x098F), 0.14f, false), // এ
        Transition(intArrayOf(0x0985, VIRAMA, YA, 0x09BE), 0.12f, false) // অ্যা
    )
    private val KAR_VOWELS_A = listOf(
        Transition(intArrayOf(0x09BE), 0.00f, false), // া
        Transition(intArrayOf(), 0.14f, false), // ""
        Transition(intArrayOf(0x09C7), 0.24f, false), // ে (rare English-vowel translit only)
        Transition(intArrayOf(VIRAMA, YA, 0x09BE), 0.10f, false) // ্যা
    )
    private val INIT_VOWELS_O = listOf(
        Transition(intArrayOf(0x0985), 0.02f, false), // অ
        Transition(intArrayOf(0x0993), 0.02f, false), // ও
        Transition(intArrayOf(0x0989), 0.18f, false)  // উ
    )
    private val KAR_VOWELS_O = listOf(
        Transition(intArrayOf(), 0.01f, false),       // inherent অ (karon, kore, hobe, shob)
        Transition(intArrayOf(0x09CB), 0.03f, false), // ো
        Transition(intArrayOf(0x09C1), 0.13f, false), // ু
        Transition(intArrayOf(0x09CC), 0.22f, false)  // ৌ
    )
    private val INIT_VOWELS_CAP_O = listOf(
        Transition(intArrayOf(0x0993), 0.00f, false), // ও
        Transition(intArrayOf(0x0985), 0.08f, false)  // অ
    )
    private val KAR_VOWELS_CAP_O = listOf(
        Transition(intArrayOf(0x09CB), 0.00f, false), // ো
        Transition(intArrayOf(), 0.06f, false)        // ""
    )
    private val INIT_VOWELS_I = listOf(
        Transition(intArrayOf(0x0987), 0.00f, false), // ই
        Transition(intArrayOf(0x0988), 0.08f, false), // ঈ
        Transition(intArrayOf(0x098F), 0.16f, false)  // এ
    )
    private val KAR_VOWELS_I = listOf(
        Transition(intArrayOf(0x09BF), 0.00f, false), // ি
        Transition(intArrayOf(0x09C0), 0.14f, false), // ী (use 'ee'/'I' for explicit ী)
        Transition(intArrayOf(0x0987), 0.14f, false), // ই (tui, bhai)
        Transition(intArrayOf(0x09C7), 0.18f, false)  // ে
    )
    private val INIT_VOWELS_CAP_I = listOf(
        Transition(intArrayOf(0x0988), 0.00f, false), // ঈ
        Transition(intArrayOf(0x0987), 0.08f, false)  // ই
    )
    private val KAR_VOWELS_CAP_I = listOf(
        Transition(intArrayOf(0x09C0), 0.00f, false), // ী
        Transition(intArrayOf(0x09BF), 0.07f, false)  // ি
    )
    private val INIT_VOWELS_U = listOf(
        Transition(intArrayOf(0x0989), 0.00f, false), // উ
        Transition(intArrayOf(0x098A), 0.10f, false), // ঊ
        Transition(intArrayOf(0x0993), 0.14f, false)  // ও
    )
    private val KAR_VOWELS_U = listOf(
        Transition(intArrayOf(0x09C1), 0.00f, false), // ু
        Transition(intArrayOf(0x09C2), 0.09f, false), // ূ
        Transition(intArrayOf(0x0989), 0.16f, false), // উ
        Transition(intArrayOf(0x09CB), 0.16f, false)  // ো
    )
    private val INIT_VOWELS_CAP_U = listOf(
        Transition(intArrayOf(0x098A), 0.00f, false), // ঊ
        Transition(intArrayOf(0x0989), 0.08f, false)  // উ
    )
    private val KAR_VOWELS_CAP_U = listOf(
        Transition(intArrayOf(0x09C2), 0.00f, false), // ূ
        Transition(intArrayOf(0x09C1), 0.08f, false)  // ু
    )
    private val INIT_VOWELS_E = listOf(
        Transition(intArrayOf(0x098F), 0.00f, false), // এ
        Transition(intArrayOf(0x0985, VIRAMA, YA, 0x09BE), 0.10f, false), // অ্যা
        Transition(intArrayOf(0x0987), 0.16f, false)  // ই
    )
    private val KAR_VOWELS_E = listOf(
        Transition(intArrayOf(0x09C7), 0.00f, false), // ে
        Transition(intArrayOf(0x09BF), 0.14f, false), // ি
        Transition(intArrayOf(VIRAMA, YA, 0x09BE), 0.12f, false), // ্যা
        Transition(intArrayOf(), 0.20f, false) // silent e
    )

    fun decode(
        rawInput: String,
        prevWord: String,
        bnDict: KbdcDictionary?,
        enDict: KbdcDictionary?,
        smartPhoneticEnabled: Boolean = true,
        showRawInputCandidate: Boolean = true,
        rememberedChoice: String? = null,
        personalShortcut: String? = null,
        userLearnedWords: List<String> = emptyList(),
        userDictFreq: (String) -> Int = { 0 },
        userBigramWords: List<String> = emptyList(),
        literalTransliterator: (String) -> String = { BornoPhoneticFallback.transliterate(it) },
        alternativesProvider: (String) -> List<String> = { BornoPhoneticFallback.generateAlternatives(it, 10) },
        limit: Int = 12
    ): DecodeResult {
        val raw = rawInput.trim()
        if (raw.isEmpty()) {
            return DecodeResult(composingText = "", isLiteralWinning = false, candidates = emptyList())
        }

        // If smart phonetic is off or input isn't ASCII phonetic, behave cleanly as rule-based transliteration
        val isPureAsciiWord = raw.all { it in 'a'..'z' || it in 'A'..'Z' || it == '\'' || it == '^' || it == '`' }
        val baseTranslit = literalTransliterator(raw).takeIf { it.isNotEmpty() } ?: raw
        if (!smartPhoneticEnabled || !isPureAsciiWord) {
            val simpleList = buildList {
                if (personalShortcut != null) {
                    add(SuggestionCandidate(personalShortcut, isPrimary = true, rawInput = raw, isLearned = true))
                } else {
                    add(SuggestionCandidate(baseTranslit, isPrimary = true, rawInput = raw))
                }
                if (showRawInputCandidate && none { it.text == raw }) {
                    add(SuggestionCandidate(raw, isPrimary = false, rawInput = raw))
                }
            }
            return DecodeResult(
                composingText = simpleList.first().text,
                isLiteralWinning = simpleList.first().text == raw,
                candidates = simpleList
            )
        }

        val bnBigrams = if (prevWord.isNotBlank() && bnDict != null) {
            bnDict.predictNextWithScores(prevWord, limit = 24)
        } else emptyMap()
        val userBigramSet = userBigramWords.mapIndexed { idx, w -> w to (25 - idx).coerceAtLeast(5) }.toMap()
        val inBengaliContext = prevWord.any { it in '\u0980'..'\u09FF' }

        val candidateScores = HashMap<String, ScoredWord>(24)

        fun registerCandidate(
            text: String,
            score: Float,
            cost: Float,
            isExact: Boolean,
            isLiteral: Boolean = false,
            isLearned: Boolean = false,
            isEnglishOverride: Boolean = false
        ) {
            if (text.isEmpty()) return
            val existing = candidateScores[text]
            if (existing == null || score > existing.score) {
                candidateScores[text] = ScoredWord(
                    text = text,
                    score = score,
                    cost = cost,
                    isExact = isExact,
                    isLiteral = isLiteral || existing?.isLiteral == true,
                    isLearned = isLearned || existing?.isLearned == true,
                    isEnglishOverride = isEnglishOverride
                )
            }
        }

        fun scoreBengaliWord(word: String, cost: Float, isExact: Boolean, dictFreqHint: Int = -1): Float {
            val dictFreq = if (dictFreqHint >= 0) dictFreqHint else (bnDict?.wordFreq(word) ?: 0)
            val userFreq = userDictFreq(word)
            val bgScore = bnBigrams[word] ?: 0
            val userBg = userBigramSet[word] ?: 0

            val exactBonus = if (isExact && dictFreq > 0) 52.0f else if (isExact) 18.0f else 0.0f
            val nuktaParityBonus = if (dictFreq in 1..114 && word.any { it == '\u09DC' || it == '\u09DD' || it == '\u09DF' || it == '\u09BC' }) 14.0f else 0.0f
            val contextBonus = (bgScore * 0.25f) + (userBg * 2.0f) + if (inBengaliContext && dictFreq > 0) 14.0f else 0.0f
            val userBonus = if (userFreq > 0) 64.0f + minOf(48.0f, userFreq * 8.0f) else 0.0f
            val completionPenalty = if (!isExact) 18.0f else 0.0f

            return dictFreq.toFloat() + exactBonus + nuktaParityBonus + contextBonus + userBonus - (cost * 165.0f) - completionPenalty
        }

        // 1. Personal shortcut & remembered choice (highest user preference)
        if (!personalShortcut.isNullOrBlank()) {
            registerCandidate(
                text = personalShortcut,
                score = 600.0f,
                cost = 0.0f,
                isExact = true,
                isLearned = true
            )
        }
        if (!rememberedChoice.isNullOrBlank()) {
            registerCandidate(
                text = rememberedChoice,
                score = 450.0f,
                cost = 0.0f,
                isExact = true,
                isLearned = true
            )
        }

        // 2. Beam search bn.dict Trie directly using Gboard-style Roman->Bengali FST arcs
        if (bnDict != null && raw.length <= 24) {
            val rawLower = raw.lowercase()
            val trieHits = searchBnTrie(bnDict, raw, rawLower)
            for (hit in trieHits) {
                val sc = scoreBengaliWord(hit.text, hit.cost, hit.isExact, hit.dictFreq)
                registerCandidate(
                    text = hit.text,
                    score = sc,
                    cost = hit.cost,
                    isExact = hit.isExact,
                    isLearned = userDictFreq(hit.text) > 0
                )
            }
        }

        // 3. PhoneticAutoCorrect + BornoPhoneticFallback literal & heuristic variants
        val autoCorrectedRaw = PhoneticAutoCorrect.lookup(raw)
        if (autoCorrectedRaw != null) {
            val acBangla = literalTransliterator(autoCorrectedRaw)
            if (acBangla.isNotEmpty() && acBangla.none { it in 'a'..'z' || it in 'A'..'Z' }) {
                val freq = bnDict?.wordFreq(acBangla) ?: 0
                val sc = if (freq > 0) scoreBengaliWord(acBangla, 0.04f, true, freq) else 95.0f
                registerCandidate(acBangla, sc, 0.04f, isExact = true, isLearned = userDictFreq(acBangla) > 0)
            }
        }

        if (baseTranslit.isNotEmpty() && baseTranslit.none { it in 'a'..'z' || it in 'A'..'Z' }) {
            val litBnFreq = bnDict?.wordFreq(baseTranslit) ?: 0
            // Slight lift if dictionary contains literal translit, otherwise keep conservative so valid dictionary beats nonsense
            val litBnScore = if (litBnFreq > 0) {
                scoreBengaliWord(baseTranslit, 0.02f, true, litBnFreq)
            } else {
                34.0f + minOf(30.0f, userDictFreq(baseTranslit) * 10.0f)
            }
            registerCandidate(baseTranslit, litBnScore, 0.02f, isExact = true, isLearned = userDictFreq(baseTranslit) > 0)
        }

        for (alt in alternativesProvider(raw)) {
            if (alt.isEmpty() || alt.any { it in 'a'..'z' || it in 'A'..'Z' }) continue
            if (candidateScores.containsKey(alt)) continue
            val freq = bnDict?.wordFreq(alt) ?: 0
            if (freq > 0 || userDictFreq(alt) > 0) {
                val sc = scoreBengaliWord(alt, 0.14f, isExact = true, dictFreqHint = freq)
                registerCandidate(alt, sc, 0.14f, isExact = true, isLearned = userDictFreq(alt) > 0)
            }
        }

        // User-learned Bengali prefix completions matching top Bengali stem
        if (userLearnedWords.isNotEmpty()) {
            for (lw in userLearnedWords) {
                if (lw.any { it in '\u0980'..'\u09FF' }) {
                    val sc = scoreBengaliWord(lw, 0.14f, isExact = false)
                    registerCandidate(lw, sc, 0.14f, isExact = false, isLearned = true)
                }
            }
        }

        // 4. Always populate Literal Roman / English candidate (Gboard Section 3.3ঘ & Section 4)
        val rawLower = raw.lowercase()
        val enFreq = if (raw.length >= 2 && raw.all { it in 'a'..'z' || it in 'A'..'Z' || it == '\'' }) {
            enDict?.wordFreq(rawLower) ?: 0
        } else 0
        val userLiteralFreq = userDictFreq(raw) + (if (raw != rawLower) userDictFreq(rawLower) else 0)
        val isShortEnCommon = rawLower in COMMON_EN_SHORT_WORDS && rawLower !in PRIORITY_BN_ROMAN_SHORT

        val literalScore = when {
            raw.length == 1 -> 190.0f // Gboard Section 4: 1-char "a"/"i"/... stays literal inline while Bangla candidates wait in strip
            userLiteralFreq >= 2 -> 190.0f + minOf(90.0f, userLiteralFreq * 12.0f)
            isShortEnCommon -> 174.0f
            enFreq >= 80 -> {
                // High-frequency English words win literal inline over phonetic loanwords (e.g., "meeting", "office", "sorry")
                82.0f + enFreq * 0.56f + (userLiteralFreq * 18.0f)
            }
            enFreq > 0 -> {
                36.0f + enFreq * 0.40f + (userLiteralFreq * 18.0f)
            }
            userLiteralFreq > 0 -> 115.0f
            else -> 22.0f
        }

        registerCandidate(
            text = raw,
            score = literalScore,
            cost = 0.0f,
            isExact = true,
            isLiteral = true,
            isLearned = userLiteralFreq >= 2,
            isEnglishOverride = enFreq > 0
        )

        // 5. Sort candidates by descending Gboard score & select inline winner
        val sortedAll = candidateScores.values.sortedWith(
            compareByDescending<ScoredWord> { it.score }
                .thenBy { it.cost }
                .thenBy { it.text.length }
        )

        val winner = sortedAll.firstOrNull()
        val isLiteralWinning = winner?.isLiteral == true

        // Build ordered SuggestionCandidate list:
        // - Slot 0 is ALWAYS the primary winner (shown highlighted & synced inline in composing text)
        // - If showRawInputCandidate is true and literal wasn't #1, keep literal easily accessible right next to #1 (index 1)
        val finalCandidates = ArrayList<SuggestionCandidate>(limit)
        val seenTexts = HashSet<String>(limit * 2)

        if (winner != null) {
            finalCandidates.add(
                SuggestionCandidate(
                    text = winner.text,
                    isPrimary = true,
                    rawInput = raw,
                    isLearned = winner.isLearned,
                    isEnglishOverride = winner.isEnglishOverride
                )
            )
            seenTexts.add(winner.text)
        }

        if (showRawInputCandidate && !isLiteralWinning && seenTexts.add(raw)) {
            val litEntry = candidateScores[raw]
            finalCandidates.add(
                SuggestionCandidate(
                    text = raw,
                    isPrimary = false,
                    rawInput = raw,
                    isLearned = litEntry?.isLearned == true,
                    isEnglishOverride = litEntry?.isEnglishOverride == true
                )
            )
        }

        for (sw in sortedAll) {
            if (finalCandidates.size >= limit) break
            if (sw.isLiteral && !showRawInputCandidate && !isLiteralWinning) continue
            if (!seenTexts.add(sw.text)) continue
            finalCandidates.add(
                SuggestionCandidate(
                    text = sw.text,
                    isPrimary = false,
                    rawInput = raw,
                    isLearned = sw.isLearned,
                    isEnglishOverride = sw.isEnglishOverride
                )
            )
        }

        val composing = winner?.text ?: baseTranslit
        return DecodeResult(
            composingText = composing,
            isLiteralWinning = isLiteralWinning,
            candidates = finalCandidates
        )
    }

    private data class TrieHit(
        val text: String,
        val cost: Float,
        val dictFreq: Int,
        val isExact: Boolean
    )

    private fun searchBnTrie(
        dict: KbdcDictionary,
        raw: String,
        rawLower: String
    ): List<TrieHit> {
        val maxCost = when {
            raw.length <= 2 -> 0.45f
            raw.length <= 4 -> 0.78f
            else -> 1.05f
        }
        val queue = PriorityQueue<BeamState>(64)
        val bestResults = HashMap<String, TrieHit>(16)
        val visited = HashMap<Long, Float>(256)

        val root = dict.rootNode()
        val rootMax = dict.maxSubtreeFreqAt(root).toFloat()
        queue.add(
            BeamState(
                node = root,
                pos = 0,
                text = "",
                afterConsonant = false,
                cost = 0.0f,
                skipsUsed = 0,
                typosUsed = 0,
                bound = rootMax + 40.0f
            )
        )

        var expansions = 0
        while (queue.isNotEmpty() && expansions < MAX_EXPANSIONS) {
            val state = queue.poll() ?: break
            expansions++
            if (state.cost > maxCost || state.text.length > MAX_OUTPUT_LEN) continue

            // Reached end of Roman input: collect exact match + high-frequency subtree completions
            if (state.pos == raw.length) {
                val isExactHit = !state.isCompletion
                if (dict.isWordAt(state.node)) {
                    val f = dict.freqAt(state.node)
                    val prev = bestResults[state.text]
                    if (prev == null || (isExactHit && !prev.isExact) || (isExactHit == prev.isExact && state.cost < prev.cost)) {
                        bestResults[state.text] = TrieHit(state.text, state.cost, f, isExact = isExactHit)
                    }
                }
                // Subtree completions up to +5 chars for clean partial typing only (never stack on top of typos/skips)
                if (state.typosUsed == 0 && state.skipsUsed == 0 && state.cost <= 0.16f &&
                    state.text.length < raw.length + 5 && bestResults.size < 20
                ) {
                    val start = dict.childStartAt(state.node)
                    val count = dict.childCountAt(state.node)
                    val compCost = state.cost + 0.18f
                    if (compCost <= maxCost) {
                        for (e in start until start + count) {
                            val childNode = e + 1
                            val lbl = dict.edgeLabelAt(e)
                            if (lbl == 0xFFFF) continue
                            val nextText = state.text + lbl.toChar()
                            val childMf = dict.maxSubtreeFreqAt(childNode).toFloat()
                            val childBound = (childMf * 0.45f) - (compCost * 260.0f) + (state.pos * 20.0f) - 18.0f
                            enqueueIfBetter(
                                queue, visited,
                                BeamState(
                                    node = childNode,
                                    pos = state.pos,
                                    text = nextText,
                                    afterConsonant = false,
                                    cost = compCost,
                                    skipsUsed = state.skipsUsed,
                                    typosUsed = state.typosUsed,
                                    bound = childBound,
                                    isCompletion = true
                                )
                            )
                        }
                    }
                }
                continue
            }

            val rem = raw.length - state.pos
            val ch = raw[state.pos]
            val chL = rawLower[state.pos]

            // Helper to step through a Transition's UTF-16 units in Trie
            fun pushTransition(
                nextPos: Int,
                units: IntArray,
                stepCost: Float,
                nextAfterC: Boolean,
                nextSkips: Int = state.skipsUsed,
                nextTypos: Int = state.typosUsed
            ) {
                val totalCost = state.cost + stepCost
                if (totalCost > maxCost) return
                var curNode = state.node
                for (u in units) {
                    curNode = dict.findChild(curNode, u)
                    if (curNode < 0) return
                }
                val sb = StringBuilder(state.text.length + units.size)
                sb.append(state.text)
                for (u in units) sb.append(u.toChar())
                val nextText = sb.toString()
                val mf = dict.maxSubtreeFreqAt(curNode).toFloat()
                val exactPotential = if (nextPos == raw.length) 35.0f else 0.0f
                val bound = (mf * 0.45f) + exactPotential + (nextPos * 20.0f) - (totalCost * 260.0f)
                enqueueIfBetter(
                    queue, visited,
                    BeamState(
                        node = curNode,
                        pos = nextPos,
                        text = nextText,
                        afterConsonant = nextAfterC,
                        cost = totalCost,
                        skipsUsed = nextSkips,
                        typosUsed = nextTypos,
                        bound = bound,
                        isCompletion = false
                    )
                )
            }

            fun pushConsonant(nextPos: Int, units: IntArray, baseCost: Float, nextAfterC: Boolean = true) {
                if (state.afterConsonant) {
                    // 1. Conjunct bridging via Virama (্): amra -> আমরা, bangla -> বাংলা, kintu -> কিন্তু
                    val viramaCost = if (units.size == 1 && (units[0] == RA || units[0] == YA || units[0] == BA)) 0.01f else 0.015f
                    val joined = IntArray(units.size + 1)
                    joined[0] = VIRAMA
                    units.copyInto(joined, 1)
                    pushTransition(nextPos, joined, baseCost + viramaCost, nextAfterC)

                    // 2. Implicit inherent 'অ' between consonants when user omitted 'o' (e.g. kbr -> খবর, kmn -> কেমন)
                    pushTransition(nextPos, units, baseCost + 0.18f, nextAfterC)
                } else {
                    pushTransition(nextPos, units, baseCost, nextAfterC)
                }
            }

            // A. Multi-character digraph/trigraph tokens
            if (rem >= 3) {
                val s3 = raw.substring(state.pos, state.pos + 3)
                val s3L = rawLower.substring(state.pos, state.pos + 3)
                when {
                    s3L == "ksh" || s3L == "kkh" -> {
                        pushConsonant(state.pos + 3, intArrayOf(0x0995, VIRAMA, 0x09B7), 0.00f)
                    }
                    s3L == "chh" -> {
                        pushConsonant(state.pos + 3, intArrayOf(0x099B), 0.01f)
                        pushConsonant(state.pos + 3, intArrayOf(0x099A, VIRAMA, 0x099B), 0.02f)
                    }
                    s3L == "cch" -> {
                        pushConsonant(state.pos + 3, intArrayOf(0x099A, VIRAMA, 0x099B), 0.00f)
                        pushConsonant(state.pos + 3, intArrayOf(0x099B), 0.06f)
                    }
                    s3L == "rri" -> {
                        val u = if (state.afterConsonant) intArrayOf(0x09C3) else intArrayOf(0x098B)
                        pushTransition(state.pos + 3, u, 0.00f, false)
                    }
                    s3 == "bhl" -> Unit // handled naturally
                }
            }

            if (rem >= 2) {
                val s2 = raw.substring(state.pos, state.pos + 2)
                val s2L = rawLower.substring(state.pos, state.pos + 2)
                when (s2L) {
                    "kh" -> {
                        pushConsonant(state.pos + 2, intArrayOf(0x0996), 0.00f)
                        pushConsonant(state.pos + 2, intArrayOf(0x0995, VIRAMA, 0x09B7), 0.14f)
                    }
                    "gh" -> pushConsonant(state.pos + 2, intArrayOf(0x0998), 0.00f)
                    "ng" -> {
                        val isCapNg = s2 == "Ng"
                        val isCapNG = s2 == "NG"
                        pushTransition(state.pos + 2, intArrayOf(0x0982), if (isCapNg || isCapNG) 0.14f else 0.00f, false) // ং
                        pushConsonant(state.pos + 2, intArrayOf(0x0999), if (isCapNg) 0.00f else 0.05f) // ঙ
                        pushConsonant(state.pos + 2, intArrayOf(0x0999, VIRAMA, 0x0997), 0.03f) // ঙ্গ
                        pushConsonant(state.pos + 2, intArrayOf(0x099E), if (isCapNG) 0.00f else 0.16f) // ঞ
                    }
                    "ch" -> {
                        pushConsonant(state.pos + 2, intArrayOf(0x099A), 0.01f) // চ
                        pushConsonant(state.pos + 2, intArrayOf(0x099B), 0.03f) // ছ
                    }
                    "jh" -> pushConsonant(state.pos + 2, intArrayOf(0x099D), 0.00f)
                    "th" -> {
                        val cap = s2 == "Th"
                        pushConsonant(state.pos + 2, intArrayOf(0x09A5), if (cap) 0.14f else 0.00f) // থ
                        pushConsonant(state.pos + 2, intArrayOf(0x09A0), if (cap) 0.00f else 0.10f) // ঠ
                    }
                    "dh" -> {
                        val cap = s2 == "Dh"
                        pushConsonant(state.pos + 2, intArrayOf(0x09A7), if (cap) 0.14f else 0.00f) // ধ
                        pushConsonant(state.pos + 2, intArrayOf(0x09A2), if (cap) 0.00f else 0.12f) // ঢ
                        pushConsonant(state.pos + 2, intArrayOf(0x09DD), 0.14f) // ঢ়
                    }
                    "nn" -> {
                        pushConsonant(state.pos + 2, intArrayOf(0x09A8, VIRAMA, 0x09AF), 0.04f) // ন্য (jonno -> জন্য, dhonnobad -> ধন্যবাদ)
                    }
                    "jj" -> {
                        pushConsonant(state.pos + 2, intArrayOf(0x09AF, VIRAMA, 0x09AF), 0.05f) // য্য (sahajjo -> সাহায্য)
                    }
                    "ph" -> pushConsonant(state.pos + 2, intArrayOf(0x09AB), 0.00f)
                    "bh" -> pushConsonant(state.pos + 2, intArrayOf(0x09AD), 0.00f)
                    "sh" -> {
                        val cap = s2 == "Sh"
                        pushConsonant(state.pos + 2, intArrayOf(0x09B6), if (cap) 0.12f else 0.00f) // শ
                        pushConsonant(state.pos + 2, intArrayOf(0x09B8), 0.04f) // স (shob -> সব)
                        pushConsonant(state.pos + 2, intArrayOf(0x09B7), if (cap) 0.00f else 0.08f) // ষ
                    }
                    "rh" -> {
                        pushConsonant(state.pos + 2, intArrayOf(0x09DD), 0.00f) // ঢ়
                        pushConsonant(state.pos + 2, intArrayOf(0x09A2, NUKTA), 0.02f)
                    }
                    "ee" -> {
                        val list = if (state.afterConsonant) KAR_VOWELS_CAP_I else INIT_VOWELS_CAP_I
                        for (t in list) pushTransition(state.pos + 2, t.units, t.cost, false)
                    }
                    "oo" -> {
                        val list = if (state.afterConsonant) KAR_VOWELS_CAP_U else INIT_VOWELS_CAP_U
                        for (t in list) pushTransition(state.pos + 2, t.units, t.cost, false)
                        if (state.afterConsonant) {
                            pushTransition(state.pos + 2, intArrayOf(0x09CB), 0.08f, false) // ো
                        }
                    }
                    "uu" -> {
                        val list = if (state.afterConsonant) KAR_VOWELS_CAP_U else INIT_VOWELS_CAP_U
                        for (t in list) pushTransition(state.pos + 2, t.units, t.cost, false)
                    }
                    "aa" -> {
                        val list = if (state.afterConsonant) KAR_VOWELS_A else INIT_VOWELS_A
                        for (t in list) pushTransition(state.pos + 2, t.units, t.cost, false)
                    }
                    "oi" -> {
                        val u = if (state.afterConsonant) intArrayOf(0x09C8) else intArrayOf(0x0990)
                        pushTransition(state.pos + 2, u, 0.00f, false)
                        val u2 = if (state.afterConsonant) intArrayOf(0x0987) else intArrayOf(0x0993, 0x0987)
                        pushTransition(state.pos + 2, u2, 0.08f, false) // koi -> কই
                    }
                    "ou" -> {
                        val u = if (state.afterConsonant) intArrayOf(0x09CC) else intArrayOf(0x0994)
                        pushTransition(state.pos + 2, u, 0.00f, false)
                        val u2 = if (state.afterConsonant) intArrayOf(0x0989) else intArrayOf(0x0993, 0x0989)
                        pushTransition(state.pos + 2, u2, 0.08f, false) // bou -> বউ
                    }
                    "ri" -> {
                        if (state.afterConsonant) {
                            pushTransition(state.pos + 2, intArrayOf(0x09C3), 0.05f, false) // ৃ (krishi)
                        } else {
                            pushTransition(state.pos + 2, intArrayOf(0x098B), 0.07f, false) // ঋ
                        }
                    }
                }
            }

            // B. Single-character vowel & consonant transitions
            when (chL) {
                'a' -> {
                    val list = if (state.afterConsonant) KAR_VOWELS_A else INIT_VOWELS_A
                    for (t in list) pushTransition(state.pos + 1, t.units, t.cost, false)
                }
                'o' -> {
                    val list = if (state.afterConsonant) {
                        if (ch == 'O') KAR_VOWELS_CAP_O else KAR_VOWELS_O
                    } else {
                        if (ch == 'O') INIT_VOWELS_CAP_O else INIT_VOWELS_O
                    }
                    for (t in list) pushTransition(state.pos + 1, t.units, t.cost, false)
                }
                'i' -> {
                    val list = if (state.afterConsonant) {
                        if (ch == 'I') KAR_VOWELS_CAP_I else KAR_VOWELS_I
                    } else {
                        if (ch == 'I') INIT_VOWELS_CAP_I else INIT_VOWELS_I
                    }
                    for (t in list) pushTransition(state.pos + 1, t.units, t.cost, false)
                }
                'u' -> {
                    val list = if (state.afterConsonant) {
                        if (ch == 'U') KAR_VOWELS_CAP_U else KAR_VOWELS_U
                    } else {
                        if (ch == 'U') INIT_VOWELS_CAP_U else INIT_VOWELS_U
                    }
                    for (t in list) pushTransition(state.pos + 1, t.units, t.cost, false)
                }
                'e' -> {
                    val list = if (state.afterConsonant) KAR_VOWELS_E else INIT_VOWELS_E
                    for (t in list) pushTransition(state.pos + 1, t.units, t.cost, false)
                }
                'k' -> {
                    pushConsonant(state.pos + 1, intArrayOf(0x0995), 0.00f)
                    pushConsonant(state.pos + 1, intArrayOf(0x0996), 0.16f)
                }
                'q' -> pushConsonant(state.pos + 1, intArrayOf(0x0995), 0.04f)
                'g' -> {
                    pushConsonant(state.pos + 1, intArrayOf(0x0997), 0.00f)
                    pushConsonant(state.pos + 1, intArrayOf(0x0998), 0.18f)
                }
                'c' -> {
                    pushConsonant(state.pos + 1, intArrayOf(0x099A), 0.02f) // চ
                    pushConsonant(state.pos + 1, intArrayOf(0x099B), 0.08f) // ছ
                    pushConsonant(state.pos + 1, intArrayOf(0x09B8), 0.12f) // স
                    pushConsonant(state.pos + 1, intArrayOf(0x0995), 0.14f) // ক
                }
                'j' -> {
                    pushConsonant(state.pos + 1, intArrayOf(0x099C), 0.00f) // জ
                    pushConsonant(state.pos + 1, intArrayOf(0x09AF), 0.05f) // য (jodi, jao, jacchi)
                    pushConsonant(state.pos + 1, intArrayOf(0x099D), 0.20f) // ঝ
                }
                'z' -> {
                    pushConsonant(state.pos + 1, intArrayOf(0x09AF), 0.02f) // য
                    pushConsonant(state.pos + 1, intArrayOf(0x099C), 0.04f) // জ
                }
                't' -> {
                    val cap = ch == 'T'
                    pushConsonant(state.pos + 1, intArrayOf(0x09A4), if (cap) 0.12f else 0.00f) // ত
                    pushConsonant(state.pos + 1, intArrayOf(0x099F), if (cap) 0.00f else 0.05f) // ট (ekta, taka)
                    pushTransition(state.pos + 1, intArrayOf(0x09CE), 0.09f, false) // ৎ
                    pushConsonant(state.pos + 1, intArrayOf(0x09A5), 0.22f) // থ
                }
                'd' -> {
                    val cap = ch == 'D'
                    pushConsonant(state.pos + 1, intArrayOf(0x09A6), if (cap) 0.12f else 0.00f) // দ
                    pushConsonant(state.pos + 1, intArrayOf(0x09A1), if (cap) 0.00f else 0.06f) // ড
                    pushConsonant(state.pos + 1, intArrayOf(0x09DC), 0.18f) // ড়
                    pushConsonant(state.pos + 1, intArrayOf(0x09A7), 0.22f) // ধ
                }
                'n' -> {
                    val cap = ch == 'N'
                    val prefersRetroflexN = !cap && state.text.length >= 2 && (
                        state.text.endsWith("র") || state.text.endsWith("রা") ||
                        state.text.endsWith("ষ") || state.text.endsWith("ৃ")
                    )
                    pushConsonant(state.pos + 1, intArrayOf(0x09A8), if (cap) 0.12f else if (prefersRetroflexN) 0.02f else 0.00f) // ন
                    pushConsonant(state.pos + 1, intArrayOf(0x09A3), if (cap || prefersRetroflexN) 0.00f else 0.05f) // ণ (কারণ, সাধারণ)
                    pushTransition(state.pos + 1, intArrayOf(0x0982), 0.20f, false) // ং
                    pushTransition(state.pos + 1, intArrayOf(0x0981), 0.10f, false) // ঁ (chand -> চাঁদ, hya -> হ্যাঁ)
                }
                'p' -> {
                    pushConsonant(state.pos + 1, intArrayOf(0x09AA), 0.00f)
                    pushConsonant(state.pos + 1, intArrayOf(0x09AB), 0.20f)
                }
                'f' -> pushConsonant(state.pos + 1, intArrayOf(0x09AB), 0.00f)
                'b' -> {
                    pushConsonant(state.pos + 1, intArrayOf(0x09AC), 0.00f)
                    pushConsonant(state.pos + 1, intArrayOf(0x09AD), 0.10f) // valo/balo -> ভালো
                }
                'v' -> {
                    pushConsonant(state.pos + 1, intArrayOf(0x09AD), 0.00f) // ভ (valo -> ভালো)
                    pushConsonant(state.pos + 1, intArrayOf(0x09AC), 0.14f) // ব
                }
                'm' -> pushConsonant(state.pos + 1, intArrayOf(0x09AE), 0.00f)
                'y' -> {
                    if (state.afterConsonant) {
                        pushTransition(state.pos + 1, intArrayOf(VIRAMA, YA), 0.02f, true) // ্য
                    }
                    pushConsonant(state.pos + 1, intArrayOf(0x09DF), 0.02f) // য়
                    pushConsonant(state.pos + 1, intArrayOf(YA, NUKTA), 0.03f)
                    pushConsonant(state.pos + 1, intArrayOf(YA), 0.10f)
                    pushTransition(state.pos + 1, intArrayOf(0x0987), 0.16f, false)
                }
                'r' -> {
                    val cap = ch == 'R'
                    pushConsonant(state.pos + 1, intArrayOf(RA), if (cap) 0.12f else 0.00f) // র
                    pushConsonant(state.pos + 1, intArrayOf(0x09DC), if (cap) 0.00f else 0.008f) // ড় (bari, boro)
                    pushConsonant(state.pos + 1, intArrayOf(0x09A1, NUKTA), if (cap) 0.02f else 0.015f)
                }
                'l' -> pushConsonant(state.pos + 1, intArrayOf(0x09B2), 0.00f)
                's' -> {
                    val cap = ch == 'S'
                    pushConsonant(state.pos + 1, intArrayOf(0x09B8), if (cap) 0.10f else 0.00f) // স
                    pushConsonant(state.pos + 1, intArrayOf(0x09B6), if (cap) 0.00f else 0.05f) // শ
                    pushConsonant(state.pos + 1, intArrayOf(0x09B7), 0.09f) // ষ
                }
                'h' -> {
                    pushConsonant(state.pos + 1, intArrayOf(0x09B9), 0.00f)
                    if (ch == 'H') pushTransition(state.pos + 1, intArrayOf(0x0983), 0.02f, false)
                }
                'w' -> {
                    if (state.afterConsonant) {
                        pushTransition(state.pos + 1, intArrayOf(VIRAMA, BA), 0.03f, true) // ্ব
                    }
                    pushTransition(state.pos + 1, intArrayOf(0x0993), 0.04f, false) // ও
                    pushConsonant(state.pos + 1, intArrayOf(BA), 0.10f)
                }
                'x' -> {
                    pushConsonant(state.pos + 1, intArrayOf(0x0995, VIRAMA, 0x09B8), 0.04f) // ক্স
                    pushConsonant(state.pos + 1, intArrayOf(0x0995, VIRAMA, 0x09B7), 0.08f) // ক্ষ
                }
                '^' -> pushTransition(state.pos + 1, intArrayOf(0x0981), 0.00f, false) // ঁ
                '`' -> {
                    // Explicit break: re-evaluate state without consuming output
                    enqueueIfBetter(queue, visited, state.copy(pos = state.pos + 1, afterConsonant = false))
                }
            }

            // C. Repeated-letter collapse (e.g. "valoo" -> "ভালো", "ammi" -> "আমি")
            if (rem >= 2 && chL == rawLower[state.pos + 1]) {
                enqueueIfBetter(
                    queue, visited,
                    state.copy(
                        pos = state.pos + 1,
                        cost = state.cost + 0.09f,
                        bound = state.bound + 20.0f - (0.09f * 260.0f)
                    )
                )
            }

            // D. Omitted vowel skip (e.g. "kmn" -> "কেমন", "tmi" -> "তুমি", "jdi" -> "যদি")
            val commonSkipCost = if (state.skipsUsed == 0) 0.17f else 0.24f
            if (state.skipsUsed < 2 && raw.length >= 2 && state.afterConsonant && state.cost + commonSkipCost <= maxCost) {
                for (kar in COMMON_SKIP_KARS) {
                    pushTransition(
                        nextPos = state.pos,
                        units = intArrayOf(kar),
                        stepCost = commonSkipCost,
                        nextAfterC = false,
                        nextSkips = state.skipsUsed + 1
                    )
                }
                val rareSkipCost = if (state.skipsUsed == 0) 0.25f else 0.32f
                if (state.cost + rareSkipCost <= maxCost) {
                    for (kar in RARE_SKIP_KARS) {
                        pushTransition(
                            nextPos = state.pos,
                            units = intArrayOf(kar),
                            stepCost = rareSkipCost,
                            nextAfterC = false,
                            nextSkips = state.skipsUsed + 1
                        )
                    }
                }
            }

            // E. Single QWERTY neighbor typo / extra-letter deletion for words >= 3 chars
            if (state.typosUsed == 0 && raw.length >= 3) {
                // Skip an accidental extra character
                if (state.pos > 0 && state.cost + 0.56f <= maxCost) {
                    enqueueIfBetter(
                        queue, visited,
                        state.copy(
                            pos = state.pos + 1,
                            cost = state.cost + 0.56f,
                            typosUsed = 1,
                            bound = state.bound + 20.0f - (0.56f * 260.0f)
                        )
                    )
                }
                // Neighbor key substitution mapped to common Bangla edges
                val neighbors = QWERTY_NEIGHBORS[chL]
                if (neighbors != null && state.cost + 0.48f <= maxCost) {
                    for (nb in neighbors) {
                        val altUnits = quickPrimaryUnitsForChar(nb, state.afterConsonant)
                        for (uArr in altUnits) {
                            val isNextAfterC = uArr.isNotEmpty() && uArr.last() !in ALL_SKIP_KARS && uArr.last() !in 0x0985..0x0994
                            pushTransition(
                                nextPos = state.pos + 1,
                                units = uArr,
                                stepCost = 0.48f,
                                nextAfterC = isNextAfterC,
                                nextTypos = 1
                            )
                        }
                    }
                }
            }
        }

        return bestResults.values.sortedWith(
            compareByDescending<TrieHit> { (if (it.isExact) 52 else 0) + it.dictFreq - (it.cost * 165.0f) }
        )
    }

    private fun quickPrimaryUnitsForChar(ch: Char, afterConsonant: Boolean): List<IntArray> {
        return when (ch) {
            'a' -> listOf(intArrayOf(if (afterConsonant) 0x09BE else 0x0986))
            'e' -> listOf(intArrayOf(if (afterConsonant) 0x09C7 else 0x098F))
            'i' -> listOf(intArrayOf(if (afterConsonant) 0x09BF else 0x0987))
            'o' -> if (afterConsonant) listOf(intArrayOf(0x09CB), intArrayOf()) else listOf(intArrayOf(0x0985), intArrayOf(0x0993))
            'u' -> listOf(intArrayOf(if (afterConsonant) 0x09C1 else 0x0989))
            'k' -> listOf(intArrayOf(0x0995))
            'g' -> listOf(intArrayOf(0x0997))
            'c' -> listOf(intArrayOf(0x099A))
            'j' -> listOf(intArrayOf(0x099C), intArrayOf(0x09AF))
            't' -> listOf(intArrayOf(0x09A4), intArrayOf(0x099F))
            'd' -> listOf(intArrayOf(0x09A6), intArrayOf(0x09A1))
            'n' -> listOf(intArrayOf(0x09A8), intArrayOf(0x09A3))
            'p' -> listOf(intArrayOf(0x09AA))
            'f' -> listOf(intArrayOf(0x09AB))
            'b' -> listOf(intArrayOf(0x09AC))
            'v' -> listOf(intArrayOf(0x09AD))
            'm' -> listOf(intArrayOf(0x09AE))
            'r' -> listOf(intArrayOf(0x09B0))
            'l' -> listOf(intArrayOf(0x09B2))
            's' -> listOf(intArrayOf(0x09B8), intArrayOf(0x09B6))
            'h' -> listOf(intArrayOf(0x09B9))
            else -> emptyList()
        }
    }

    private fun enqueueIfBetter(
        queue: PriorityQueue<BeamState>,
        visited: HashMap<Long, Float>,
        state: BeamState
    ) {
        val key = (state.node.toLong() shl 16) or
            ((state.pos.toLong() and 0xFFL) shl 4) or
            ((state.skipsUsed.toLong() and 3L) shl 2) or
            ((state.typosUsed.toLong() and 1L) shl 1) or
            (if (state.afterConsonant) 1L else 0L)
        val prev = visited[key]
        if (prev != null && prev <= state.cost + 0.001f) return
        visited[key] = state.cost
        queue.add(state)
    }
}
