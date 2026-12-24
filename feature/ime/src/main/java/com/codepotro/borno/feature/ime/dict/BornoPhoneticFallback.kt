package com.codepotro.borno.feature.ime.dict

/**
 * Pure-Kotlin Avro/Borno-compatible Bengali phonetic transliterator fallback.
 * Activates automatically when the Rust native library `libborno_engine.so` is absent.
 */
object BornoPhoneticFallback {

    private const val HASANTA = '\u09CD'

    private val independentVowels = mapOf(
        "o" to "অ",
        "a" to "আ",
        "aa" to "আ",
        "i" to "ই",
        "I" to "ঈ",
        "ee" to "ঈ",
        "u" to "উ",
        "oo" to "উ",
        "U" to "ঊ",
        "uu" to "ঊ",
        "rri" to "ঋ",
        "e" to "এ",
        "OI" to "ঐ",
        "oi" to "ঐ",
        "O" to "ও",
        "OU" to "ঔ",
        "ou" to "ঔ"
    )

    private val vowelKars = mapOf(
        "o" to "",
        "a" to "া",
        "aa" to "া",
        "i" to "ি",
        "I" to "ী",
        "ee" to "ী",
        "u" to "ু",
        "oo" to "ু",
        "U" to "ূ",
        "uu" to "ূ",
        "rri" to "ৃ",
        "e" to "ে",
        "OI" to "ৈ",
        "oi" to "ৈ",
        "O" to "ো",
        "OU" to "ৌ",
        "ou" to "ৌ"
    )

    private val consonants = mapOf(
        "k" to "ক", "kh" to "খ", "g" to "গ", "gh" to "ঘ", "Ng" to "ঙ", "ng" to "ং",
        "c" to "চ", "ch" to "ছ", "j" to "জ", "jh" to "ঝ", "NG" to "ঞ",
        "T" to "ট", "Th" to "ঠ", "D" to "ড", "Dh" to "ঢ", "N" to "ণ",
        "t" to "ত", "th" to "থ", "d" to "দ", "dh" to "ধ", "n" to "ন",
        "p" to "প", "ph" to "ফ", "f" to "ফ", "b" to "ব", "bh" to "ভ", "v" to "ভ", "m" to "ম",
        "z" to "য", "y" to "য়", "r" to "র", "l" to "ল",
        "sh" to "শ", "S" to "শ", "Sh" to "ষ", "s" to "স", "h" to "হ",
        "R" to "ড়", "Rh" to "ঢ়", "Y" to "য়", "w" to "ও", "x" to "ক্স",
        "q" to "ক", "Q" to "ক", "G" to "গ", "K" to "ক", "J" to "জ",
        "P" to "প", "B" to "ব", "M" to "ম", "L" to "ল", "H" to "ঃ",
        "C" to "চ", "F" to "ফ", "V" to "ভ", "Z" to "য", "^" to "ঁ",
        "t`" to "ৎ", "`" to ""
    )

    private val specialTokens = mapOf(
        "kSh" to "ক্ষ", "ksh" to "ক্ষ", "kS" to "ক্ষ", "kkh" to "ক্ষ",
        "ng" to "ং", "Ng" to "ঙ", "NG" to "ঞ",
        "rri" to "ঋ", "OI" to "ঐ", "OU" to "ঔ",
        "oo" to "ু", "uu" to "ূ", "ee" to "ী", "aa" to "া",
        "ph" to "ফ", "bh" to "ভ", "kh" to "খ", "gh" to "ঘ",
        "chh" to "ছ", "ch" to "ছ", "jh" to "ঝ", "th" to "থ", "dh" to "ধ",
        "Th" to "ঠ", "Dh" to "ঢ", "Rh" to "ঢ়", "sh" to "শ", "Sh" to "ষ"
    )

    private val digits = mapOf(
        '0' to '০', '1' to '১', '2' to '২', '3' to '৩', '4' to '৪',
        '5' to '৫', '6' to '৬', '7' to '৭', '8' to '৮', '9' to '৯'
    )

    private val vowelStarts = setOf('a', 'e', 'i', 'o', 'u', 'A', 'E', 'I', 'O', 'U')

    private fun isVowelToken(token: String): Boolean {
        return independentVowels.containsKey(token)
    }

    private fun matchToken(input: String, index: Int): String? {
        val rem = input.length - index
        if (rem >= 3) {
            val s3 = input.substring(index, index + 3)
            if (s3 == "rri" || s3 == "kSh" || s3 == "ksh" || s3 == "kkh" || s3 == "chh") return s3
        }
        if (rem >= 2) {
            val s2 = input.substring(index, index + 2)
            if (specialTokens.containsKey(s2) || independentVowels.containsKey(s2) || consonants.containsKey(s2)) {
                return s2
            }
        }
        return input.substring(index, index + 1)
    }

    fun transliterate(input: String): String {
        if (input.isEmpty()) return ""
        val out = StringBuilder(input.length * 2)
        var i = 0
        var afterConsonant = false

        while (i < input.length) {
            val ch = input[i]
            val digit = digits[ch]
            if (digit != null) {
                out.append(digit)
                afterConsonant = false
                i++
                continue
            }
            if (ch == '.') {
                out.append('।')
                afterConsonant = false
                i++
                continue
            }
            if (!ch.isLetter() && ch != '^' && ch != '`') {
                out.append(ch)
                afterConsonant = false
                i++
                continue
            }

            // Normalize uppercase vowels for phonetic consistency except O/I/U
            val token = matchToken(input, i) ?: break
            when {
                token == "kSh" || token == "ksh" || token == "kS" || token == "kkh" -> {
                    if (afterConsonant) out.append(HASANTA)
                    out.append("ক্ষ")
                    afterConsonant = true
                }
                token == "chh" -> {
                    if (afterConsonant) out.append(HASANTA)
                    out.append("ছ")
                    afterConsonant = true
                }
                token == "ng" -> {
                    out.append("ং")
                    afterConsonant = false
                }
                token == "Ng" -> {
                    if (afterConsonant) out.append(HASANTA)
                    out.append("ঙ")
                    afterConsonant = true
                }
                token == "NG" -> {
                    if (afterConsonant) out.append(HASANTA)
                    out.append("ঞ")
                    afterConsonant = true
                }
                token == "rri" -> {
                    out.append(if (afterConsonant) "ৃ" else "ঋ")
                    afterConsonant = false
                }
                isVowelToken(token) -> {
                    val v = if (afterConsonant) vowelKars[token] else independentVowels[token]
                    out.append(v ?: "")
                    afterConsonant = false
                }
                token == "^" -> {
                    out.append("ঁ")
                    afterConsonant = false
                }
                token == "`" -> {
                    // Explicit joiner / vowel suppressor
                    afterConsonant = false
                }
                token == "y" && afterConsonant -> {
                    // ya-phala after consonant
                    out.append(HASANTA).append('য')
                    afterConsonant = true
                }
                token == "w" && afterConsonant -> {
                    // ba-phala after consonant
                    out.append(HASANTA).append('ব')
                    afterConsonant = true
                }
                consonants.containsKey(token) -> {
                    val c = consonants[token]!!
                    if (token == "t`" || token == "H") {
                        out.append(c)
                        afterConsonant = false
                    } else {
                        if (afterConsonant) {
                            out.append(HASANTA)
                        }
                        out.append(c)
                        afterConsonant = true
                    }
                }
                else -> {
                    if (ch in vowelStarts) {
                        val lower = ch.lowercaseChar().toString()
                        out.append(if (afterConsonant) vowelKars[lower] ?: "" else independentVowels[lower] ?: ch.toString())
                        afterConsonant = false
                    } else {
                        out.append(ch)
                        afterConsonant = false
                    }
                }
            }
            i += token.length
        }
        return out.toString()
    }

    /**
     * Generates common Bengali phonetic spelling alternatives for ambiguous Latin letters
     * (e.g., t/T, d/D, n/N, o/O, s/S, r/R, i/I, u/U, j/z, e/a).
     */
    fun generateAlternatives(rawInput: String, maxCount: Int = 12): List<String> {
        if (rawInput.isBlank()) return emptyList()
        val results = LinkedHashSet<String>(maxCount + 1)
        val canonical = transliterate(rawInput)
        if (canonical.isNotEmpty()) results.add(canonical)

        // 1. Collapse stretched/repeated letters (e.g. "valoo" -> "valo", "bhalooo" -> "bhalo", "kkmn" -> "kmn")
        val collapsed = collapseRepeatedLetters(rawInput)
        if (collapsed != rawInput && collapsed.isNotEmpty()) {
            val alt = transliterate(collapsed)
            if (alt.isNotEmpty()) results.add(alt)
        }

        val chars = rawInput.toCharArray()
        for (i in chars.indices) {
            if (results.size >= maxCount) break
            val c = chars[i]
            val flips = when (c) {
                't' -> charArrayOf('T')
                'T' -> charArrayOf('t')
                'd' -> charArrayOf('D')
                'D' -> charArrayOf('d')
                'n' -> charArrayOf('N')
                'N' -> charArrayOf('n')
                'o' -> charArrayOf('O', 'a')
                'O' -> charArrayOf('o')
                's' -> charArrayOf('S')
                'S' -> charArrayOf('s')
                'r' -> charArrayOf('R')
                'R' -> charArrayOf('r')
                'i' -> charArrayOf('I', 'e')
                'I' -> charArrayOf('i')
                'u' -> charArrayOf('U', 'o')
                'U' -> charArrayOf('u')
                'j' -> charArrayOf('z')
                'z' -> charArrayOf('j')
                'e' -> charArrayOf('a', 'i')
                'a' -> charArrayOf('e', 'o')
                else -> continue
            }
            val orig = chars[i]
            for (rep in flips) {
                if (results.size >= maxCount) break
                chars[i] = rep
                val alt = transliterate(String(chars))
                if (alt.isNotEmpty()) results.add(alt)
            }
            chars[i] = orig
        }

        // 2. Common Banglish typo/shorthand substitutions (e.g., valo->bhalo, fon->phon, sob->shob, kisu->kichu)
        val banglishRules = listOf(
            "v" to "bh", "bh" to "v",
            "f" to "ph", "ph" to "f",
            "sh" to "s", "s" to "sh",
            "c" to "ch", "ch" to "c",
            "oo" to "u", "ee" to "i", "aa" to "a",
            "kh" to "k", "gh" to "g", "th" to "t", "dh" to "d",
            "z" to "j", "w" to "o", "oi" to "o", "ou" to "o"
        )
        val baseInputs = if (collapsed != rawInput) listOf(rawInput, collapsed) else listOf(rawInput)
        for (base in baseInputs) {
            for ((from, to) in banglishRules) {
                if (results.size >= maxCount) break
                if (base.contains(from)) {
                    val alt = transliterate(base.replaceFirst(from, to))
                    if (alt.isNotEmpty()) results.add(alt)
                }
            }
        }

        // 3. For short vowel-less Banglish shorthands (e.g. "vl", "bhl", "kmn", "kbr"), probe single vowel insertions
        if (results.size < maxCount && rawInput.length in 2..5 && rawInput.none { it in "aeiouAEIOU" } && rawInput.all { it.isLetter() }) {
            val vowels = charArrayOf('o', 'a', 'e', 'i', 'u')
            val probeBase = if (collapsed.length in 2..4) collapsed else rawInput
            outer@ for (pos in 1 until probeBase.length) {
                for (v in vowels) {
                    if (results.size >= maxCount) break@outer
                    val candidate = probeBase.substring(0, pos) + v + probeBase.substring(pos)
                    val alt = transliterate(candidate)
                    if (alt.isNotEmpty()) results.add(alt)
                }
            }
        }

        return results.toList()
    }

    private fun collapseRepeatedLetters(input: String): String {
        if (input.length < 2) return input
        val sb = StringBuilder(input.length)
        var prev = '\u0000'
        for (c in input) {
            if (!c.isLetter() || c.lowercaseChar() != prev.lowercaseChar()) {
                sb.append(c)
                prev = c
            }
        }
        return sb.toString()
    }
}
