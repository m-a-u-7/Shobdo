package com.codepotro.borno.feature.ime.dict

import java.util.PriorityQueue

/**
 * Pure-Kotlin reader for Kiebord's compact big-endian KBDC v4/v5 binary Trie dictionaries
 * (`bn.dict` with 237,958 words / 7,380 bigrams and `en.dict` with 120,373 words / 352,308 bigrams).
 * Used automatically when the Rust native library `libborno_engine.so` is unavailable.
 */
class KbdcDictionary private constructor(
    private val bytes: ByteArray,
    val wordCount: Int,
    private val nodeCount: Int,
    private val labelsAreU8: Boolean,
    private val symbolsTable: IntArray,
    private val childCountOff: Int,
    private val checkpointsOff: Int,
    private val edgeLabelOff: Int,
    private val freqOff: Int,
    private val maxSubtreeOff: Int,
    private val isWordOff: Int,
    private val bigramHeadNodesOff: Int,
    private val bigramRunStartOff: Int,
    private val bigramFollowersOff: Int,
    private val bigramFreqsOff: Int,
    private val bigramHeadCount: Int
) {
    private val checkpointCount = (nodeCount ushr CHECKPOINT_SHIFT) + 1

    private fun readU16BE(offset: Int): Int {
        return ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)
    }

    private fun readU32BE(offset: Int): Int {
        return ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)
    }

    private fun checkpoint(k: Int): Int = readU32BE(checkpointsOff + k * 4)

    private fun childStart(node: Int): Int {
        val cpIdx = node ushr CHECKPOINT_SHIFT
        val cpVal = checkpoint(cpIdx)
        val startNode = node and (CHECKPOINT_STRIDE - 1).inv()
        var sum = 0
        for (i in startNode until node) {
            sum += bytes[childCountOff + i].toInt() and 0xFF
        }
        return cpVal + sum
    }

    private fun childCount(node: Int): Int = bytes[childCountOff + node].toInt() and 0xFF

    private fun edgeLabel(edge: Int): Int {
        return if (labelsAreU8) {
            val symIdx = bytes[edgeLabelOff + edge].toInt() and 0xFF
            symbolsTable[symIdx]
        } else {
            readU16BE(edgeLabelOff + edge * 2)
        }
    }

    private fun isWord(node: Int): Boolean {
        val b = bytes[isWordOff + (node ushr 3)].toInt() and 0xFF
        return ((b ushr (node and 7)) and 1) != 0
    }

    private fun freq(node: Int): Int = bytes[freqOff + node].toInt() and 0xFF

    private fun maxSubtreeFreq(node: Int): Int = bytes[maxSubtreeOff + node].toInt() and 0xFF

    internal fun rootNode(): Int = 0

    internal fun isWordAt(node: Int): Boolean = node in 1 until nodeCount && isWord(node)

    internal fun freqAt(node: Int): Int = if (node in 0 until nodeCount) freq(node) else 0

    internal fun maxSubtreeFreqAt(node: Int): Int = if (node in 0 until nodeCount) maxSubtreeFreq(node) else 0

    internal fun childStartAt(node: Int): Int = if (node in 0 until nodeCount) childStart(node) else 0

    internal fun childCountAt(node: Int): Int = if (node in 0 until nodeCount) childCount(node) else 0

    internal fun edgeLabelAt(edge: Int): Int = edgeLabel(edge)

    internal fun findChild(node: Int, unit: Int): Int = child(node, unit)

    fun wordFreq(word: String): Int {
        if (word.isBlank()) return 0
        val node = findNode(word.trim())
        return if (node > 0 && isWord(node)) freq(node) else 0
    }

    private fun child(node: Int, unit: Int): Int {
        val start = childStart(node)
        val count = childCount(node)
        if (count == 0) return -1
        var lo = start
        var hi = start + count - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val lbl = edgeLabel(mid)
            when {
                lbl < unit -> lo = mid + 1
                lbl > unit -> hi = mid - 1
                else -> return mid + 1
            }
        }
        return -1
    }

    private fun findNode(word: String): Int {
        var curr = 0
        var exactOk = true
        for (i in word.indices) {
            val next = child(curr, word[i].code)
            if (next < 0) {
                exactOk = false
                break
            }
            curr = next
        }
        if (exactOk) return curr

        // Case-insensitive ASCII traversal fallback
        var currentNodes = IntArray(1) { 0 }
        for (i in word.indices) {
            val u = word[i].code
            val alt = when (u) {
                in 'a'.code..'z'.code -> u - 32
                in 'A'.code..'Z'.code -> u + 32
                else -> -1
            }
            val nextList = ArrayList<Int>(currentNodes.size * 2)
            for (node in currentNodes) {
                val n1 = child(node, u)
                if (n1 >= 0) nextList.add(n1)
                if (alt >= 0) {
                    val n2 = child(node, alt)
                    if (n2 >= 0) nextList.add(n2)
                }
            }
            if (nextList.isEmpty()) return -1
            currentNodes = nextList.toIntArray()
        }
        for (n in currentNodes) {
            if (isWord(n)) return n
        }
        return currentNodes[0]
    }

    private fun parentNode(node: Int): Int {
        if (node <= 0 || node >= nodeCount) return -1
        val edge = node - 1
        var lo = 0
        var hi = checkpointCount - 1
        var bestK = 0
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (checkpoint(mid) <= edge) {
                bestK = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        var p = bestK shl CHECKPOINT_SHIFT
        var running = checkpoint(bestK)
        val maxP = minOf(p + CHECKPOINT_STRIDE, nodeCount)
        while (p < maxP) {
            running += bytes[childCountOff + p].toInt() and 0xFF
            if (edge < running) return p
            p++
        }
        return -1
    }

    private fun wordAtNode(node: Int): String? {
        if (node <= 0 || node >= nodeCount || !isWord(node)) return null
        val chars = StringBuilder(16)
        var curr = node
        var safety = 0
        while (curr != 0 && safety < 128) {
            val label = edgeLabel(curr - 1)
            if (label == UNUSED_SYMBOL) return null
            chars.append(label.toChar())
            curr = parentNode(curr)
            if (curr < 0) return null
            safety++
        }
        return chars.reverse().toString()
    }

    fun containsWord(word: String): Boolean {
        if (word.isBlank()) return false
        val node = findNode(word.trim())
        return node >= 0 && isWord(node)
    }

    private fun findBigramHead(headNode: Int): Int {
        if (bigramHeadCount == 0) return -1
        var lo = 0
        var hi = bigramHeadCount - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val v = readU32BE(bigramHeadNodesOff + mid * 4)
            when {
                v < headNode -> lo = mid + 1
                v > headNode -> hi = mid - 1
                else -> return mid
            }
        }
        return -1
    }

    fun predictNext(prevWord: String, limit: Int = 6): List<String> {
        val clean = prevWord.trim()
        if (clean.isEmpty() || limit <= 0) return emptyList()
        var headNode = findNode(clean.lowercase())
        if (headNode < 0 || !isWord(headNode)) {
            headNode = findNode(clean)
        }
        if (headNode < 0 || !isWord(headNode)) return emptyList()

        val headIdx = findBigramHead(headNode)
        if (headIdx < 0) return emptyList()

        val start = readU32BE(bigramRunStartOff + headIdx * 4)
        val end = readU32BE(bigramRunStartOff + (headIdx + 1) * 4)
        val count = minOf(end - start, limit)
        if (count <= 0) return emptyList()

        val results = ArrayList<String>(count)
        for (i in 0 until count) {
            val followerNode = readU32BE(bigramFollowersOff + (start + i) * 4)
            val word = wordAtNode(followerNode)
            if (!word.isNullOrEmpty()) {
                results.add(word)
            }
        }
        return results
    }

    fun predictNextWithScores(prevWord: String, limit: Int = 24): Map<String, Int> {
        val clean = prevWord.trim()
        if (clean.isEmpty() || limit <= 0) return emptyMap()
        var headNode = findNode(clean.lowercase())
        if (headNode < 0 || !isWord(headNode)) {
            headNode = findNode(clean)
        }
        if (headNode < 0 || !isWord(headNode)) return emptyMap()

        val headIdx = findBigramHead(headNode)
        if (headIdx < 0) return emptyMap()

        val start = readU32BE(bigramRunStartOff + headIdx * 4)
        val end = readU32BE(bigramRunStartOff + (headIdx + 1) * 4)
        val count = minOf(end - start, limit)
        if (count <= 0) return emptyMap()

        val scores = HashMap<String, Int>(count)
        for (i in 0 until count) {
            val idx = start + i
            val followerNode = readU32BE(bigramFollowersOff + idx * 4)
            val word = wordAtNode(followerNode)
            if (!word.isNullOrEmpty()) {
                val bFreq = if (bigramFreqsOff > 0 && bigramFreqsOff + idx < bytes.size) {
                    bytes[bigramFreqsOff + idx].toInt() and 0xFF
                } else {
                    (limit - i) * 10
                }
                scores[word] = bFreq
            }
        }
        return scores
    }

    private class SearchItem(
        val node: Int,
        val text: String,
        val bound: Int
    ) : Comparable<SearchItem> {
        override fun compareTo(other: SearchItem): Int = other.bound.compareTo(this.bound)
    }

    /**
     * Fast frequency-ranked prefix completion using `max_subtree_freq` best-first search.
     * Supports ASCII case-insensitive prefix matching for Latin scripts and exact matching for Bangla.
     */
    fun suggest(prefix: String, limit: Int = 12): List<String> {
        val trimmed = prefix.trim()
        if (trimmed.isEmpty() || limit <= 0) return emptyList()

        val isAllUpper = trimmed.any { it.isLetter() } && trimmed.all { !it.isLetter() || it.isUpperCase() }
        val isTitleCase = !isAllUpper && trimmed.first().isUpperCase()
        val searchLower = trimmed.lowercase()

        var rootNode = findNode(searchLower)
        var actualPrefix = searchLower
        if (rootNode < 0 && searchLower != trimmed) {
            rootNode = findNode(trimmed)
            actualPrefix = trimmed
        }
        val queue = PriorityQueue<SearchItem>(64)
        var found = ArrayList<Pair<String, Int>>(limit * 2)
        val seen = HashSet<String>(limit * 2)

        if (rootNode >= 0) {
            queue.add(SearchItem(rootNode, actualPrefix, maxSubtreeFreq(rootNode)))
        }
        var expanded = 0
        val maxExpand = 180

        while (queue.isNotEmpty() && expanded < maxExpand) {
            val item = queue.poll() ?: break
            // Early exit once best remaining bound cannot improve our full result list
            if (found.size >= limit) {
                val worstAccepted = found.minOf { it.second }
                if (item.bound <= worstAccepted && expanded > limit * 2) break
            }
            expanded++

            if (item.node != 0 && isWord(item.node)) {
                val key = item.text
                if (seen.add(key)) {
                    val f = freq(item.node)
                    val exactBonus = if (item.node == rootNode) 300 else 0
                    found.add(key to (f + exactBonus))
                }
            }

            val start = childStart(item.node)
            val count = childCount(item.node)
            if (item.text.length < MAX_WORD_LEN && count > 0) {
                for (e in start until start + count) {
                    val childNode = e + 1
                    val lbl = edgeLabel(e)
                    if (lbl == UNUSED_SYMBOL) continue
                    val nextText = item.text + lbl.toChar()
                    queue.add(SearchItem(childNode, nextText, maxSubtreeFreq(childNode)))
                }
            }
        }

        // Fast edit-distance-1 fuzzy fallback (transposition, fat-finger deletion, QWERTY neighbor, vowel insert)
        // whenever exact prefix lookup yields fewer than 3 candidates (e.g. "teh"->"the", "freind"->"friend", "helllo"->"hello").
        if (found.size < 3 && searchLower.length >= 3 && searchLower.all { it in 'a'..'z' }) {
            addFuzzyEnglishMatches(searchLower, found, seen, limit)
        }

        if (found.isEmpty()) return emptyList()

        found.sortByDescending { it.second }
        val result = ArrayList<String>(minOf(limit, found.size))
        for (i in 0 until minOf(limit, found.size)) {
            val raw = found[i].first
            val formatted = when {
                isAllUpper && raw.any { it.isLetter() } -> raw.uppercase()
                isTitleCase && raw.isNotEmpty() && raw[0].isLowerCase() ->
                    raw.replaceFirstChar { it.uppercaseChar() }
                else -> raw
            }
            if (!result.contains(formatted)) {
                result.add(formatted)
            }
        }
        return result
    }

    private fun addFuzzyEnglishMatches(
        word: String,
        found: ArrayList<Pair<String, Int>>,
        seen: HashSet<String>,
        limit: Int
    ) {
        fun tryCandidate(cand: String, bonus: Int) {
            if (cand.isEmpty() || cand == word || cand in seen) return
            val node = findNode(cand)
            if (node >= 0 && isWord(node)) {
                seen.add(cand)
                found.add(cand to (freq(node) + bonus))
            }
        }

        // 1. Adjacent transpositions (highest confidence: "teh"->"the", "whta"->"what", "freind"->"friend")
        val chars = word.toCharArray()
        for (i in 0 until chars.lastIndex) {
            if (chars[i] == chars[i + 1]) continue
            val tmp = chars[i]
            chars[i] = chars[i + 1]
            chars[i + 1] = tmp
            tryCandidate(String(chars), bonus = 90)
            chars[i + 1] = chars[i]
            chars[i] = tmp
        }

        // 2. Single deletion (extra/fat-finger key: "helllo"->"hello", "whtat"->"what")
        for (i in chars.indices) {
            val cand = word.removeRange(i, i + 1)
            if (cand.length >= 2) {
                tryCandidate(cand, bonus = 75)
            }
        }

        // 3. Single QWERTY-neighbor substitution (e.g. "yuo"->"you", "godd"->"good")
        for (i in chars.indices) {
            val neighbors = QWERTY_NEIGHBORS[chars[i]] ?: continue
            val orig = chars[i]
            for (n in neighbors) {
                chars[i] = n
                tryCandidate(String(chars), bonus = 55)
            }
            chars[i] = orig
        }

        // 4. Single vowel insertion for missing-vowel typos (e.g. "thnks"->"thanks" handled by len>=4, "wht"->"what")
        if (found.size < limit) {
            for (i in 1..chars.size) {
                for (v in ASCII_VOWELS) {
                    val cand = word.substring(0, i) + v + word.substring(i)
                    tryCandidate(cand, bonus = 40)
                }
            }
        }
    }

    companion object {
        private const val MAGIC = 0x4B424443 // "KBDC"
        private const val FLAG_LABELS_U8 = 1
        private const val CHECKPOINT_STRIDE = 32
        private const val CHECKPOINT_SHIFT = 5
        private const val UNUSED_SYMBOL = 0xFFFF
        private const val MAX_WORD_LEN = 40
        private val ASCII_VOWELS = charArrayOf('a', 'e', 'i', 'o', 'u')
        private val QWERTY_NEIGHBORS = mapOf(
            'q' to "wa", 'w' to "qeas", 'e' to "wrds", 'r' to "etdf", 't' to "ryfg",
            'y' to "tugh", 'u' to "yihj", 'i' to "uojk", 'o' to "ipkl", 'p' to "ol",
            'a' to "qwsz", 's' to "awedxz", 'd' to "serfcx", 'f' to "drtgvc", 'g' to "ftyhbv",
            'h' to "gyujnb", 'j' to "huikmn", 'k' to "jiolm", 'l' to "kop",
            'z' to "asx", 'x' to "zsdc", 'c' to "xdfv", 'v' to "cfgb",
            'b' to "vghn", 'n' to "bhjm", 'm' to "njk"
        )

        private fun readU16BE(bytes: ByteArray, offset: Int): Int {
            return ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)
        }

        private fun readU32BE(bytes: ByteArray, offset: Int): Int {
            return ((bytes[offset].toInt() and 0xFF) shl 24) or
                ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
                ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
                (bytes[offset + 3].toInt() and 0xFF)
        }

        fun fromBytes(bytes: ByteArray): KbdcDictionary? {
            val headerMin = 4 + 2 + 2 + 4 * 6 + 11 * 4
            if (bytes.size < headerMin) return null

            val magic = readU32BE(bytes, 0)
            if (magic != MAGIC) return null

            val version = readU16BE(bytes, 4)
            if (version != 5 && version != 4) return null

            val flags = readU16BE(bytes, 6)
            val wordCount = readU32BE(bytes, 8)
            val nodeCount = readU32BE(bytes, 12)
            val symbolCount = readU32BE(bytes, 20)
            val bigramHeadCount = readU32BE(bytes, 28)
            if (nodeCount <= 0) return null

            val labelsAreU8 = (flags and FLAG_LABELS_U8) != 0
            val offsets = IntArray(11) { i -> readU32BE(bytes, 32 + i * 4) }

            val symbolsTable = IntArray(256) { UNUSED_SYMBOL }
            if (labelsAreU8) {
                val count = minOf(symbolCount, 256)
                for (i in 0 until count) {
                    val pos = offsets[0] + i * 2
                    if (pos + 2 <= bytes.size) {
                        symbolsTable[i] = readU16BE(bytes, pos)
                    }
                }
            }

            return KbdcDictionary(
                bytes = bytes,
                wordCount = wordCount,
                nodeCount = nodeCount,
                labelsAreU8 = labelsAreU8,
                symbolsTable = symbolsTable,
                childCountOff = offsets[1],
                checkpointsOff = offsets[2],
                edgeLabelOff = offsets[3],
                freqOff = offsets[4],
                maxSubtreeOff = offsets[5],
                isWordOff = offsets[6],
                bigramHeadNodesOff = offsets[7],
                bigramRunStartOff = offsets[8],
                bigramFollowersOff = offsets[9],
                bigramFreqsOff = offsets[10],
                bigramHeadCount = bigramHeadCount
            )
        }
    }
}
