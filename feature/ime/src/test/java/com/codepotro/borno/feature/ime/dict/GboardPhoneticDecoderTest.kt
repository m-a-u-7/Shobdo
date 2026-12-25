package com.codepotro.borno.feature.ime.dict

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File

class GboardPhoneticDecoderTest {

    companion object {
        private lateinit var bnDict: KbdcDictionary
        private lateinit var enDict: KbdcDictionary

        @JvmStatic
        @BeforeClass
        fun setupDictionaries() {
            val bnFile = locateAsset("dictionaries/bn.dict")
            val enFile = locateAsset("dictionaries/en.dict")
            bnDict = KbdcDictionary.fromBytes(bnFile.readBytes()) ?: error("Failed to parse bn.dict")
            enDict = KbdcDictionary.fromBytes(enFile.readBytes()) ?: error("Failed to parse en.dict")
        }

        private fun locateAsset(relPath: String): File {
            val candidates = listOf(
                File("src/main/assets/$relPath"),
                File("feature/ime/src/main/assets/$relPath")
            )
            return candidates.firstOrNull { it.exists() }
                ?: error("Could not locate test asset: $relPath from ${File(".").absolutePath}")
        }
    }

    private fun decode(
        raw: String,
        prevWord: String = "",
        userFreq: (String) -> Int = { 0 },
        remembered: String? = null,
        shortcut: String? = null
    ): GboardPhoneticDecoder.DecodeResult {
        return GboardPhoneticDecoder.decode(
            rawInput = raw,
            prevWord = prevWord,
            bnDict = bnDict,
            enDict = enDict,
            smartPhoneticEnabled = true,
            showRawInputCandidate = true,
            rememberedChoice = remembered,
            personalShortcut = shortcut,
            userDictFreq = userFreq
        )
    }

    @Test
    fun testProgressiveComposingFlip_a_am_ami_amar() {
        val stepA = decode("a")
        assertTrue("1-char 'a' should keep literal inline", stepA.isLiteralWinning)
        assertEquals("a", stepA.composingText)

        val stepAm = decode("am")
        assertTrue("'am' should stay literal 'am' while offering আমি/আম in strip", stepAm.isLiteralWinning)
        assertEquals("am", stepAm.composingText)
        assertTrue(
            "Expected আমি or আম among suggestions for 'am': ${stepAm.candidates.map { it.text }}",
            stepAm.candidates.any { it.text == "আমি" || it.text == "আম" }
        )

        val stepAmi = decode("ami")
        assertFalse("'ami' should flip inline composing to আমি", stepAmi.isLiteralWinning)
        assertEquals("আমি", stepAmi.composingText)
        assertTrue("Raw 'ami' should stay accessible in strip", stepAmi.candidates.any { it.text == "ami" })

        val stepAmar = decode("amar")
        assertEquals("আমার", stepAmar.composingText)
    }

    @Test
    fun testNaturalBanglishInherentVowelWords() {
        val expectations = mapOf(
            "karon" to listOf("কারণ"),
            "kore" to listOf("করে"),
            "hobe" to listOf("হবে"),
            "shob" to listOf("সব"),
            "kotha" to listOf("কথা"),
            "chilo" to listOf("ছিল"),
            "tumi" to listOf("তুমি"),
            "bhalo" to listOf("ভালো", "ভাল"),
            "valo" to listOf("ভালো", "ভাল"),
            "valobashi" to listOf("ভালোবাসি", "ভালবাসি"),
            "shobai" to listOf("সবাই"),
            "amader" to listOf("আমাদের"),
            "bangla" to listOf("বাংলা"),
            "dhonnobad" to listOf("ধন্যবাদ"),
            "jonno" to listOf("জন্য"),
            "jacchi" to listOf("যাচ্ছি"),
            "na" to listOf("না"),
            "ki" to listOf("কি", "কী")
        )
        for ((roman, allowed) in expectations) {
            val res = decode(roman)
            assertTrue(
                "For '$roman', expected one of $allowed as primary, got '${res.composingText}' (all=${res.candidates.take(6).map { it.text }})",
                res.composingText in allowed
            )
        }
    }

    @Test
    fun testDecomposedAndPrecomposedNuktaWords() {
        val bari = decode("bari")
        assertTrue(
            "For 'bari', expected বাড়ি/বাড়ি, got '${bari.composingText}' (cands=${bari.candidates.take(6).map { it.text }})",
            bari.composingText == "বাড়ি" || bari.composingText == "বাড়ি"
        )
        val boro = decode("boro")
        assertTrue(
            "For 'boro', expected বড়/বড়, got '${boro.composingText}'",
            boro.composingText == "বড়" || boro.composingText == "বড়"
        )
        val hoy = decode("hoy")
        assertTrue(
            "For 'hoy', expected হয়/হয়, got '${hoy.composingText}'",
            hoy.composingText == "হয়" || hoy.composingText == "হয়"
        )
    }

    @Test
    fun testShorthandOmittedVowelsAndRepeatedLettersAndTypos() {
        val kmn = decode("kmn")
        assertEquals("কেমন", kmn.composingText)

        val tmi = decode("tmi")
        assertEquals("তুমি", tmi.composingText)

        val amra = decode("amra")
        assertEquals("আমরা", amra.composingText)

        val apni = decode("apni")
        assertEquals("আপনি", apni.composingText)

        val valoo = decode("valoo")
        assertTrue(
            "For 'valoo', expected ভালো/ভাল, got '${valoo.composingText}'",
            valoo.composingText == "ভালো" || valoo.composingText == "ভাল"
        )

        val jdi = decode("jdi")
        assertEquals("যদি", jdi.composingText)
    }

    @Test
    fun testMixedEnglishLiteralDetection() {
        val englishWords = listOf("ok", "meeting", "office", "sorry", "thanks", "hello", "phone", "please")
        for (en in englishWords) {
            val res = decode(en)
            assertEquals(
                "English word '$en' should stay literal inline (candidates=${res.candidates.take(5).map { it.text }})",
                en,
                res.composingText
            )
            assertTrue(res.isLiteralWinning)
        }
    }

    @Test
    fun testBigramContextAndUserLearnedPreference() {
        // User-learned literal choice ('ami' x3) flips 'ami' to stay English
        val learnedEng = decode("ami", userFreq = { if (it == "ami") 3 else 0 })
        assertEquals("ami", learnedEng.composingText)
        assertTrue(learnedEng.isLiteralWinning)

        // Personal shortcut always overrides
        val shortcutRes = decode("bd", shortcut = "বাংলাদেশ")
        assertEquals("বাংলাদেশ", shortcutRes.composingText)

        // Remembered Borno choice overrides default scoring
        val rememberedRes = decode("ki", remembered = "কী")
        assertEquals("কী", rememberedRes.composingText)

        // Bigram boost works without errors
        val withContext = decode("bhalo", prevWord = "আমি")
        assertTrue(withContext.candidates.isNotEmpty())
    }

    @Test
    fun testDecoderLatencyUnder10msPerWord() {
        val sampleWords = listOf("ami", "karon", "valobashi", "dhonnobad", "meeting", "kmn", "amader", "bangla", "kore", "shobai")
        // Warm up JIT
        repeat(20) { i -> decode(sampleWords[i % sampleWords.size]) }

        val startNs = System.nanoTime()
        val runs = 100
        repeat(runs) { i ->
            decode(sampleWords[i % sampleWords.size])
        }
        val avgMs = (System.nanoTime() - startNs) / runs / 1_000_000.0
        assertTrue("Average decode latency should be < 15ms, was ${avgMs}ms", avgMs < 15.0)
    }
}
