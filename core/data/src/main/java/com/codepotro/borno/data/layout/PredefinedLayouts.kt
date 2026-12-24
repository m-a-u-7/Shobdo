package com.codepotro.borno.data.layout

import com.codepotro.borno.common.model.KeyDef
import com.codepotro.borno.common.model.KeyRow
import com.codepotro.borno.common.model.KeyType
import com.codepotro.borno.common.model.KeyboardLayoutDef
import com.codepotro.borno.common.model.LayoutFlags

object PredefinedLayouts {

    val NumberRowAr: KeyRow = KeyRow(
        listOf(
            KeyDef("١", shiftedLabel = "!", moreKeys = listOf("1", "١")),
            KeyDef("٢", shiftedLabel = "@", moreKeys = listOf("2", "٢")),
            KeyDef("٣", shiftedLabel = "#", moreKeys = listOf("3", "٣")),
            KeyDef("٤", shiftedLabel = "$", moreKeys = listOf("4", "٤")),
            KeyDef("٥", shiftedLabel = "٪", moreKeys = listOf("5", "٥", "%")),
            KeyDef("٦", shiftedLabel = "^", moreKeys = listOf("6", "٦")),
            KeyDef("٧", shiftedLabel = "&", moreKeys = listOf("7", "٧")),
            KeyDef("٨", shiftedLabel = "*", moreKeys = listOf("8", "٨")),
            KeyDef("٩", shiftedLabel = ")", moreKeys = listOf("9", "٩")),
            KeyDef("٠", shiftedLabel = "(", moreKeys = listOf("0", "٠"))
        )
    )

    val NumberRowBn: KeyRow = KeyRow(
        listOf(
            KeyDef("১", shiftedLabel = "!", moreKeys = listOf("1", "১")),
            KeyDef("২", shiftedLabel = "@", moreKeys = listOf("2", "২")),
            KeyDef("৩", shiftedLabel = "#", moreKeys = listOf("3", "৩")),
            KeyDef("৪", shiftedLabel = "৳", moreKeys = listOf("4", "৪", "$", "₹")),
            KeyDef("৫", shiftedLabel = "%", moreKeys = listOf("5", "৫")),
            KeyDef("৬", shiftedLabel = "^", moreKeys = listOf("6", "৬")),
            KeyDef("৭", shiftedLabel = "&", moreKeys = listOf("7", "৭")),
            KeyDef("৮", shiftedLabel = "*", moreKeys = listOf("8", "৮")),
            KeyDef("৯", shiftedLabel = "(", moreKeys = listOf("9", "৯")),
            KeyDef("০", shiftedLabel = ")", moreKeys = listOf("0", "০"))
        )
    )

    val NumberRowEn: KeyRow = KeyRow(
        listOf(
            KeyDef("1", shiftedLabel = "!", moreKeys = listOf("1", "¹", "½", "১")),
            KeyDef("2", shiftedLabel = "@", moreKeys = listOf("2", "²", "⅔", "২")),
            KeyDef("3", shiftedLabel = "#", moreKeys = listOf("3", "³", "¾", "৩")),
            KeyDef("4", shiftedLabel = "$", moreKeys = listOf("4", "⁴", "৪")),
            KeyDef("5", shiftedLabel = "%", moreKeys = listOf("5", "⁵", "৫")),
            KeyDef("6", shiftedLabel = "^", moreKeys = listOf("6", "⁶", "৬")),
            KeyDef("7", shiftedLabel = "&", moreKeys = listOf("7", "⁷", "৭")),
            KeyDef("8", shiftedLabel = "*", moreKeys = listOf("8", "⁸", "৮")),
            KeyDef("9", shiftedLabel = "(", moreKeys = listOf("9", "⁹", "৯")),
            KeyDef("0", shiftedLabel = ")", moreKeys = listOf("0", "⁰", "০", "∅"))
        )
    )

    fun createNumberRow(language: String): KeyRow {
        return when (language) {
            "bn" -> NumberRowBn
            "ar" -> NumberRowAr
            else -> NumberRowEn
        }
    }


    val Symbols = KeyboardLayoutDef(
        id = "symbols_1",
        name = "Symbols",
        language = "sym",
        rows = listOf(
            KeyRow(
                listOf(
                    KeyDef("1", moreKeys = listOf("1", "¹", "½", "⅓", "¼", "⅛", "১")),
                    KeyDef("2", moreKeys = listOf("2", "²", "⅔", "২")),
                    KeyDef("3", moreKeys = listOf("3", "³", "¾", "⅜", "৩")),
                    KeyDef("4", moreKeys = listOf("4", "⁴", "৪")),
                    KeyDef("5", moreKeys = listOf("5", "⅝", "৫")),
                    KeyDef("6", moreKeys = listOf("6", "৬")),
                    KeyDef("7", moreKeys = listOf("7", "⅞", "৭")),
                    KeyDef("8", moreKeys = listOf("8", "৮")),
                    KeyDef("9", moreKeys = listOf("9", "৯")),
                    KeyDef("0", moreKeys = listOf("0", "ⁿ", "∅", "০"))
                )
            ),
            KeyRow(
                listOf(
                    KeyDef("@"),
                    KeyDef("#"),
                    KeyDef("$", moreKeys = listOf("$", "৳", "₹", "€", "£", "¥", "¢")),
                    KeyDef("%", moreKeys = listOf("%", "‰")),
                    KeyDef("&"),
                    KeyDef("-", moreKeys = listOf("-", "_", "–", "—", "·", "⁻")),
                    KeyDef("+", moreKeys = listOf("+", "±", "⁺")),
                    KeyDef("(", moreKeys = listOf("(", "[", "{", "<")),
                    KeyDef(")", moreKeys = listOf(")", "]", "}", ">")),
                    KeyDef("ZW\nNJ", commitText = "\u200C", moreKeys = listOf("ZWJ", "/"))
                )
            ),
            KeyRow(
                listOf(
                    KeyDef("=\\<", type = KeyType.SYMBOLS, widthWeight = 1.5f),
                    KeyDef("*", moreKeys = listOf("*", "★", "†", "‡")),
                    KeyDef("\"", moreKeys = listOf("\"", "”", "“", "„", "»", "«")),
                    KeyDef("'", moreKeys = listOf("'", "’", "‘", "‚", "›", "‹")),
                    KeyDef(":", moreKeys = listOf(":", "ঃ")),
                    KeyDef(";", moreKeys = listOf(";")),
                    KeyDef("!", moreKeys = listOf("!", "¡")),
                    KeyDef("?", moreKeys = listOf("?", "¿")),
                    KeyDef(type = KeyType.DELETE, icon = "backspace", widthWeight = 1.5f)
                )
            ),
            KeyRow(
                listOf(
                    KeyDef("ABC", type = KeyType.SYMBOLS, widthWeight = 1.5f),
                    KeyDef(",", widthWeight = 1.0f, moreKeys = listOf("ACTION_SETTINGS", "ACTION_ONE_HANDED")),
                    KeyDef("_", widthWeight = 1.0f),
                    KeyDef(" ", type = KeyType.SPACE, icon = "space", widthWeight = 3.0f),
                    KeyDef("/", widthWeight = 1.0f),
                    KeyDef(".", widthWeight = 1.0f, moreKeys = listOf(".", "…")),
                    KeyDef(type = KeyType.ACTION, icon = "enter", widthWeight = 1.5f, moreKeys = listOf("ACTION_EMOJI"))
                )
            )
        )
    )

    val SymbolsWithNumberRow = KeyboardLayoutDef(
        id = "symbols_1",
        name = "Symbols",
        language = "sym",
        rows = listOf(
            Symbols.rows[0],
            KeyRow(
                listOf(
                    KeyDef("~"),
                    KeyDef("<", moreKeys = listOf("<", "«", "≤")),
                    KeyDef(">", moreKeys = listOf(">", "»", "≥")),
                    KeyDef("_"),
                    KeyDef("`"),
                    KeyDef("º", moreKeys = listOf("º", "°")),
                    KeyDef("\\"),
                    KeyDef("=", moreKeys = listOf("=", "≠", "≈", "∞")),
                    KeyDef("{"),
                    KeyDef("}")
                )
            ),
            Symbols.rows[1],
            Symbols.rows[2],
            Symbols.rows[3]
        )
    )

    val SymbolsMore = KeyboardLayoutDef(
        id = "symbols_2",
        name = "More Symbols",
        language = "sym",
        rows = listOf(
            KeyRow(
                listOf(
                    KeyDef("~"),
                    KeyDef("`"),
                    KeyDef("|"),
                    KeyDef("•", moreKeys = listOf("•", "♪", "♥", "♠", "♦", "♣")),
                    KeyDef("√"),
                    KeyDef("π", moreKeys = listOf("π", "Π")),
                    KeyDef("÷"),
                    KeyDef("×"),
                    KeyDef("¶", moreKeys = listOf("¶", "§")),
                    KeyDef("∆")
                )
            ),
            KeyRow(
                keys = listOf(
                    KeyDef("£"),
                    KeyDef("¢"),
                    KeyDef("€"),
                    KeyDef("¥"),
                    KeyDef("^", moreKeys = listOf("^", "↑", "↓", "←", "→")),
                    KeyDef("°", moreKeys = listOf("°", "′", "″")),
                    KeyDef("=", moreKeys = listOf("=", "≠", "≈", "∞")),
                    KeyDef("{"),
                    KeyDef("}")
                ),
                startPaddingWeight = 0.5f,
                endPaddingWeight = 0.5f
            ),
            KeyRow(
                listOf(
                    KeyDef("?123", type = KeyType.SYMBOLS, widthWeight = 1.5f),
                    KeyDef("\\"),
                    KeyDef("©"),
                    KeyDef("®"),
                    KeyDef("™"),
                    KeyDef("℅"),
                    KeyDef("["),
                    KeyDef("]"),
                    KeyDef(type = KeyType.DELETE, icon = "backspace", widthWeight = 1.5f)
                )
            ),
            KeyRow(
                listOf(
                    KeyDef("ABC", type = KeyType.SYMBOLS, widthWeight = 1.5f),
                    KeyDef(",", widthWeight = 1.0f, moreKeys = listOf("ACTION_SETTINGS", "ACTION_ONE_HANDED")),
                    KeyDef("<", widthWeight = 1.0f, moreKeys = listOf("<", "«", "≤")),
                    KeyDef(" ", type = KeyType.SPACE, icon = "space", widthWeight = 3.0f),
                    KeyDef(">", widthWeight = 1.0f, moreKeys = listOf(">", "»", "≥")),
                    KeyDef(".", widthWeight = 1.0f, moreKeys = listOf(".", "…")),
                    KeyDef(type = KeyType.ACTION, icon = "enter", widthWeight = 1.5f, moreKeys = listOf("ACTION_EMOJI"))
                )
            )
        )
    )

    val SymbolsMoreWithNumberRow = KeyboardLayoutDef(
        id = "symbols_2",
        name = "More Symbols",
        language = "sym",
        rows = listOf(
            SymbolsMore.rows[0],
            KeyRow(
                listOf(
                    KeyDef("≠"),
                    KeyDef("≤"),
                    KeyDef("≥"),
                    KeyDef("∫"),
                    KeyDef("Σ"),
                    KeyDef("≈"),
                    KeyDef("±"),
                    KeyDef("∓"),
                    KeyDef("½"),
                    KeyDef("∞")
                )
            ),
            SymbolsMore.rows[1],
            SymbolsMore.rows[2],
            SymbolsMore.rows[3]
        )
    )

    val EnglishQwerty = KeyboardLayoutDef(
        id = "en_qwerty",
        name = "English (QWERTY)",
        displayName = "English",
        description = "Standard Latin layout with gesture typing",
        language = "en",
        gestureMode = "qwerty",
        numberRow = NumberRowEn,
        symbolsLayout = Symbols,
        moreSymbolsLayout = SymbolsMore,
        rows = listOf(
            KeyRow(
                listOf(
                    KeyDef("q", "Q", flickUp = "1", moreKeys = listOf("1")),
                    KeyDef("w", "W", flickUp = "2", moreKeys = listOf("2")),
                    KeyDef("e", "E", flickUp = "3", moreKeys = listOf("3", "é", "è", "ê", "ë", "ē")),
                    KeyDef("r", "R", flickUp = "4", moreKeys = listOf("4")),
                    KeyDef("t", "T", flickUp = "5", moreKeys = listOf("5")),
                    KeyDef("y", "Y", flickUp = "6", moreKeys = listOf("6")),
                    KeyDef("u", "U", flickUp = "7", moreKeys = listOf("7", "ú", "ù", "û", "ü", "ū")),
                    KeyDef("i", "I", flickUp = "8", moreKeys = listOf("8", "í", "ì", "î", "ï", "ī")),
                    KeyDef("o", "O", flickUp = "9", moreKeys = listOf("9", "ó", "ò", "ô", "ö", "œ", "ø", "ō", "õ")),
                    KeyDef("p", "P", flickUp = "0", moreKeys = listOf("0"))
                )
            ),
            KeyRow(
                keys = listOf(
                    KeyDef("a", "A", flickUp = "@", moreKeys = listOf("@", "à", "á", "â", "ä", "æ", "ã", "å", "ā")),
                    KeyDef("s", "S", flickUp = "#", moreKeys = listOf("#", "ß")),
                    KeyDef("d", "D", flickUp = "$", moreKeys = listOf("$")),
                    KeyDef("f", "F", flickUp = "%", moreKeys = listOf("%")),
                    KeyDef("g", "G", flickUp = "&", moreKeys = listOf("&")),
                    KeyDef("h", "H", flickUp = "-", moreKeys = listOf("-", "_")),
                    KeyDef("j", "J", flickUp = "+", moreKeys = listOf("+")),
                    KeyDef("k", "K", flickUp = "(", moreKeys = listOf("(")),
                    KeyDef("l", "L", flickUp = ")", moreKeys = listOf(")"))
                ),
                startPaddingWeight = 0.5f,
                endPaddingWeight = 0.5f
            ),
            KeyRow(
                listOf(
                    KeyDef(type = KeyType.SHIFT, icon = "shift", widthWeight = 1.5f),
                    KeyDef("z", "Z", flickUp = "*", moreKeys = listOf("ACTION_SELECT_ALL", "*")),
                    KeyDef("x", "X", flickUp = "\"", moreKeys = listOf("ACTION_CUT", "\"")),
                    KeyDef("c", "C", flickUp = "'", moreKeys = listOf("ACTION_COPY", "'", "ç")),
                    KeyDef("v", "V", flickUp = ":", moreKeys = listOf("ACTION_PASTE", ":")),
                    KeyDef("b", "B", flickUp = ";", moreKeys = listOf(";")),
                    KeyDef("n", "N", flickUp = "!", moreKeys = listOf("!", "ñ")),
                    KeyDef("m", "M", flickUp = "?", moreKeys = listOf("?")),
                    KeyDef(type = KeyType.DELETE, icon = "backspace", widthWeight = 1.5f)
                )
            ),
            KeyRow(
                listOf(
                    KeyDef("?123", type = KeyType.SYMBOLS, widthWeight = 1.5f, slidingInput = true),
                    KeyDef(",", widthWeight = 1.0f, moreKeys = listOf("ACTION_SETTINGS", "ACTION_ONE_HANDED")),
                    KeyDef(type = KeyType.SWITCH_LANGUAGE, icon = "globe", widthWeight = 1.0f),
                    KeyDef(" ", type = KeyType.SPACE, icon = "space", widthWeight = 4.0f),
                    KeyDef(".", widthWeight = 1.0f, moreKeysColumns = 8, moreKeys = listOf(",", "?", "!", "#", ")", "(", "/", ";", "'", "@", ":", "-", "\"", "+", "%", "&")),
                    KeyDef(type = KeyType.ACTION, icon = "enter", widthWeight = 1.5f, moreKeys = listOf("ACTION_EMOJI"))
                )
            )
        )
    )

    val BengaliBornoSymbols: KeyboardLayoutDef = KeyboardLayoutDef(
        id = "bn_borno_symbols",
        name = "বর্ণ ফোনেটিক Symbols",
        displayName = "বর্ণ ফোনেটিক",
        language = "sym",
        rows = listOf(
            KeyRow(
                listOf(
                    KeyDef("১", moreKeys = listOf("1", "¹", "½", "⅓", "¼", "⅛", "১")),
                    KeyDef("২", moreKeys = listOf("2", "²", "⅔", "২")),
                    KeyDef("৩", moreKeys = listOf("3", "³", "¾", "⅜", "৩")),
                    KeyDef("৪", moreKeys = listOf("4", "⁴", "৪")),
                    KeyDef("৫", moreKeys = listOf("5", "⅝", "৫")),
                    KeyDef("৬", moreKeys = listOf("6", "৬")),
                    KeyDef("৭", moreKeys = listOf("7", "⅞", "৭")),
                    KeyDef("৮", moreKeys = listOf("8", "৮")),
                    KeyDef("৯", moreKeys = listOf("9", "৯")),
                    KeyDef("০", moreKeys = listOf("0", "ⁿ", "∅", "০"))
                )
            ),
            KeyRow(
                listOf(
                    KeyDef("@"),
                    KeyDef("#"),
                    KeyDef("৳", moreKeys = listOf("৳", "$", "₹", "€", "£", "¥", "¢")),
                    KeyDef("%", moreKeys = listOf("%", "‰")),
                    KeyDef("&"),
                    KeyDef("-", moreKeys = listOf("-", "_", "–", "—", "·", "⁻")),
                    KeyDef("+", moreKeys = listOf("+", "±", "⁺")),
                    KeyDef("(", moreKeys = listOf("(", "[", "{", "<")),
                    KeyDef(")", moreKeys = listOf(")", "]", "}", ">")),
                    KeyDef("ZW\nNJ", commitText = "\u200C", moreKeys = listOf("ZWJ", "/"))
                )
            ),
            KeyRow(
                listOf(
                    KeyDef("=\\<", type = KeyType.SYMBOLS, widthWeight = 1.5f),
                    KeyDef("*", moreKeys = listOf("*", "★", "†", "‡")),
                    KeyDef("\"", moreKeys = listOf("\"", "”", "“", "„", "»", "«")),
                    KeyDef("'", moreKeys = listOf("'", "’", "‘", "‚", "›", "‹")),
                    KeyDef(":", moreKeys = listOf(":", "ঃ")),
                    KeyDef(";", moreKeys = listOf(";")),
                    KeyDef("!", moreKeys = listOf("!", "¡")),
                    KeyDef("?", moreKeys = listOf("?", "¿")),
                    KeyDef(type = KeyType.DELETE, icon = "backspace", widthWeight = 1.5f)
                )
            ),
            KeyRow(
                listOf(
                    KeyDef("ABC", type = KeyType.SYMBOLS, widthWeight = 1.5f),
                    KeyDef(",", widthWeight = 1.0f, moreKeys = listOf("ACTION_SETTINGS", "ACTION_ONE_HANDED")),
                    KeyDef("_", widthWeight = 1.0f),
                    KeyDef(" ", type = KeyType.SPACE, icon = "space", widthWeight = 3.0f),
                    KeyDef("/", widthWeight = 1.0f),
                    KeyDef(".", widthWeight = 1.0f, moreKeys = listOf(".", "…")),
                    KeyDef(type = KeyType.ACTION, icon = "enter", widthWeight = 1.5f, moreKeys = listOf("ACTION_EMOJI"))
                )
            )
        )
    )

    val BengaliSymbols: KeyboardLayoutDef = BengaliBornoSymbols

    val BengaliBorno = KeyboardLayoutDef(
        id = "bn_borno",
        name = "Banglish",
        displayName = "Banglish",
        description = "বর্ণ ও অভ্র-এর সেরা সমন্বয়: দ্রুত টাইপিং, ভুল সংশোধন, ইংরেজি শব্দ ও AI সাজেশন।",
        language = "bn",
        flag = LayoutFlags.NO_AUTO_CAPITALIZATION,
        symbolsLayout = BengaliBornoSymbols,
        numberRow = NumberRowBn,
        rows = listOf(
            KeyRow(
                listOf(
                    KeyDef("q", "Q", flickUp = "1", moreKeys = listOf("১", "1")),
                    KeyDef("w", "W", flickUp = "2", moreKeys = listOf("২", "2")),
                    KeyDef("e", "E", flickUp = "3", moreKeys = listOf("৩", "3")),
                    KeyDef("r", "R", flickUp = "4", moreKeys = listOf("৪", "4")),
                    KeyDef("t", "T", flickUp = "5", moreKeys = listOf("ৎ", "৫", "5")),
                    KeyDef("y", "Y", flickUp = "6", moreKeys = listOf("`", "৬", "6")),
                    KeyDef("u", "U", flickUp = "7", moreKeys = listOf("৭", "7")),
                    KeyDef("i", "I", flickUp = "8", moreKeys = listOf("৮", "8")),
                    KeyDef("o", "O", flickUp = "9", moreKeys = listOf("৯", "9")),
                    KeyDef("p", "P", flickUp = "0", moreKeys = listOf("০", "0"))
                )
            ),
            KeyRow(
                keys = listOf(
                    KeyDef("a", "A", flickUp = "ঁ", moreKeys = listOf("ঁ", "@")),
                    KeyDef("s", "S", flickUp = "#", moreKeys = listOf("#")),
                    KeyDef("d", "D", flickUp = "৳", moreKeys = listOf("৳", "$")),
                    KeyDef("f", "F", flickUp = "%", moreKeys = listOf("%")),
                    KeyDef("g", "G", flickUp = "&", moreKeys = listOf("্", "্\u200c", "়", "&")),
                    KeyDef("h", "H", flickUp = "-", moreKeys = listOf("-")),
                    KeyDef("j", "J", flickUp = "+", moreKeys = listOf("+")),
                    KeyDef("k", "K", flickUp = "(", moreKeys = listOf("(")),
                    KeyDef("l", "L", flickUp = ")", moreKeys = listOf(")", "ঃ"))
                ),
                startPaddingWeight = 0.5f,
                endPaddingWeight = 0.5f
            ),
            KeyRow(
                listOf(
                    KeyDef(type = KeyType.SHIFT, icon = "shift", widthWeight = 1.5f),
                    KeyDef("z", "Z", flickUp = "*", moreKeys = listOf("ACTION_SELECT_ALL", "*")),
                    KeyDef("x", "X", flickUp = "\"", moreKeys = listOf("ACTION_CUT", "\"")),
                    KeyDef("c", "C", flickUp = "'", moreKeys = listOf("ACTION_COPY", "'")),
                    KeyDef("v", "V", flickUp = ":", moreKeys = listOf("ACTION_PASTE", ":")),
                    KeyDef("b", "B", flickUp = ";", moreKeys = listOf(";")),
                    KeyDef("n", "N", flickUp = "!", moreKeys = listOf("!")),
                    KeyDef("m", "M", flickUp = "?", moreKeys = listOf("?")),
                    KeyDef(type = KeyType.DELETE, icon = "backspace", widthWeight = 1.5f)
                )
            ),
            KeyRow(
                listOf(
                    KeyDef("?১২৩", type = KeyType.SYMBOLS, widthWeight = 1.5f, slidingInput = true),
                    KeyDef(",", widthWeight = 1.0f, moreKeys = listOf("ACTION_SETTINGS", "ACTION_ONE_HANDED")),
                    KeyDef(type = KeyType.SWITCH_LANGUAGE, icon = "globe", widthWeight = 1.0f),
                    KeyDef(" ", type = KeyType.SPACE, icon = "space", widthWeight = 4.0f),
                    KeyDef("।", widthWeight = 1.0f, moreKeysColumns = 9, moreKeys = listOf(".", ",", "?", "!", "#", ")", "(", "/", ";", "'", "@", ":", "-", "\"", "+", "%", "&")),
                    KeyDef(type = KeyType.ACTION, icon = "enter", widthWeight = 1.5f, moreKeys = listOf("ACTION_EMOJI"))
                )
            )
        )
    )

    val BengaliAvro = KeyboardLayoutDef(
        id = "bn_avro",
        name = "অভ্র",
        displayName = "অভ্র",
        description = "Popular Bangla Phonetic Layout by OmicronLab.",
        language = "bn",
        flag = LayoutFlags.NO_AUTO_CAPITALIZATION,
        symbolsLayout = BengaliSymbols,
        numberRow = NumberRowBn,
        rows = listOf(
            KeyRow(
                listOf(
                    KeyDef("q", "Q", flickUp = "1", moreKeys = listOf("১", "1")),
                    KeyDef("w", "W", flickUp = "2", moreKeys = listOf("২", "2")),
                    KeyDef("e", "E", flickUp = "3", moreKeys = listOf("৩", "3")),
                    KeyDef("r", "R", flickUp = "4", moreKeys = listOf("৪", "4")),
                    KeyDef("t", "T", flickUp = "5", moreKeys = listOf("ৎ", "৫", "5")),
                    KeyDef("y", "Y", flickUp = "6", moreKeys = listOf("`", "৬", "6")),
                    KeyDef("u", "U", flickUp = "7", moreKeys = listOf("৭", "7")),
                    KeyDef("i", "I", flickUp = "8", moreKeys = listOf("৮", "8")),
                    KeyDef("o", "O", flickUp = "9", moreKeys = listOf("৯", "9")),
                    KeyDef("p", "P", flickUp = "0", moreKeys = listOf("০", "0"))
                )
            ),
            KeyRow(
                keys = listOf(
                    KeyDef("a", "A", flickUp = "@", moreKeys = listOf("@")),
                    KeyDef("s", "S", flickUp = "#", moreKeys = listOf("#")),
                    KeyDef("d", "D", flickUp = "৳", moreKeys = listOf("৳", "$")),
                    KeyDef("f", "F", flickUp = "%", moreKeys = listOf("%")),
                    KeyDef("g", "G", flickUp = "&", moreKeys = listOf("্", "্\u200c", "়", "&")),
                    KeyDef("h", "H", flickUp = "-", moreKeys = listOf("-")),
                    KeyDef("j", "J", flickUp = "+", moreKeys = listOf("+")),
                    KeyDef("k", "K", flickUp = "(", moreKeys = listOf("(")),
                    KeyDef("l", "L", flickUp = ")", moreKeys = listOf(")"))
                ),
                startPaddingWeight = 0.5f,
                endPaddingWeight = 0.5f
            ),
            KeyRow(
                listOf(
                    KeyDef(type = KeyType.SHIFT, icon = "shift", widthWeight = 1.5f),
                    KeyDef("z", "Z", flickUp = "*", moreKeys = listOf("ACTION_SELECT_ALL", "*")),
                    KeyDef("x", "X", flickUp = "\"", moreKeys = listOf("ACTION_CUT", "\"")),
                    KeyDef("c", "C", flickUp = "'", moreKeys = listOf("ACTION_COPY", "'")),
                    KeyDef("v", "V", flickUp = ":", moreKeys = listOf("ACTION_PASTE", ":")),
                    KeyDef("b", "B", flickUp = ";", moreKeys = listOf(";")),
                    KeyDef("n", "N", flickUp = "!", moreKeys = listOf("!")),
                    KeyDef("m", "M", flickUp = "?", moreKeys = listOf("?")),
                    KeyDef(type = KeyType.DELETE, icon = "backspace", widthWeight = 1.5f)
                )
            ),
            KeyRow(
                listOf(
                    KeyDef("?১২৩", type = KeyType.SYMBOLS, widthWeight = 1.5f, slidingInput = true),
                    KeyDef(",", widthWeight = 1.0f, moreKeys = listOf("ACTION_SETTINGS", "ACTION_ONE_HANDED")),
                    KeyDef(type = KeyType.SWITCH_LANGUAGE, icon = "globe", widthWeight = 1.0f),
                    KeyDef(" ", type = KeyType.SPACE, icon = "space", widthWeight = 4.0f),
                    KeyDef("।", widthWeight = 1.0f, moreKeysColumns = 9, moreKeys = listOf(".", ",", "?", "!", "#", ")", "(", "/", ";", "'", "@", ":", "-", "\"", "+", "%", "&")),
                    KeyDef(type = KeyType.ACTION, icon = "enter", widthWeight = 1.5f, moreKeys = listOf("ACTION_EMOJI"))
                )
            )
        )
    )

    val BengaliProbhat = KeyboardLayoutDef(
        id = "bn_probhat",
        name = "প্রভাত",
        displayName = "প্রভাত",
        description = "Fixed traditional layout",
        language = "bn",
        processor = "bn_fixed",
        flag = LayoutFlags.NO_AUTO_CAPITALIZATION,
        symbolsLayout = BengaliSymbols,
        numberRow = NumberRowBn,
        rows = listOf(
            KeyRow(
                listOf(
                    KeyDef("দ", "ধ", flickUp = "ধ", moreKeys = listOf("ধ")),
                    KeyDef("ূ", "ঊ", flickUp = "ঊ", moreKeys = listOf("ঊ")),
                    KeyDef("ী", "ঈ", flickUp = "ঈ", moreKeys = listOf("ঈ")),
                    KeyDef("র", "ড়", flickUp = "ড়", moreKeys = listOf("ড়", "র্", "্র", "র\u200d্য")),
                    KeyDef("ট", "ঠ", flickUp = "ঠ", moreKeys = listOf("ঠ", "৳")),
                    KeyDef("এ", "ঐ", flickUp = "ঐ", moreKeys = listOf("ঐ", "ঞ")),
                    KeyDef("ু", "উ", flickUp = "উ", moreKeys = listOf("উ", "ৎ")),
                    KeyDef("ি", "ই", flickUp = "ই", moreKeys = listOf("ই")),
                    KeyDef("ও", "ঔ", flickUp = "ঔ", moreKeys = listOf("ঔ")),
                    KeyDef("প", "ফ", flickUp = "ফ", moreKeys = listOf("ফ")),
                    KeyDef("ে", "ৈ", flickUp = "ৈ", moreKeys = listOf("ৈ")),
                    KeyDef("ো", "ৌ", flickUp = "ৌ", moreKeys = listOf("ৌ"))
                )
            ),
            KeyRow(
                keys = listOf(
                    KeyDef("া", "অ", flickUp = "অ", moreKeys = listOf("অ")),
                    KeyDef("স", "ষ", flickUp = "ষ", moreKeys = listOf("ষ")),
                    KeyDef("ড", "ঢ", flickUp = "ঢ", moreKeys = listOf("ঢ")),
                    KeyDef("ত", "থ", flickUp = "থ", moreKeys = listOf("থ", "ৎ")),
                    KeyDef("গ", "ঘ", flickUp = "ঘ", moreKeys = listOf("ঘ")),
                    KeyDef("হ", "ঃ", flickUp = "ঃ", moreKeys = listOf("ঃ")),
                    KeyDef("জ", "ঝ", flickUp = "ঝ", moreKeys = listOf("ঝ")),
                    KeyDef("ক", "খ", flickUp = "খ", moreKeys = listOf("খ")),
                    KeyDef("ল", "ং", flickUp = "ং", moreKeys = listOf("ং"))
                ),
                startPaddingWeight = 0.5f,
                endPaddingWeight = 0.5f
            ),
            KeyRow(
                listOf(
                    KeyDef(type = KeyType.SHIFT, icon = "shift", widthWeight = 1.25f),
                    KeyDef("য়", "য", flickUp = "য", moreKeys = listOf("য", "্য")),
                    KeyDef("শ", "ঢ়", flickUp = "ঢ়", moreKeys = listOf("ACTION_SELECT_ALL", "ঢ়")),
                    KeyDef("চ", "ছ", flickUp = "ছ", moreKeys = listOf("ACTION_CUT", "ছ")),
                    KeyDef("আ", "ঋ", flickUp = "ঋ", moreKeys = listOf("ACTION_COPY", "ঋ")),
                    KeyDef("ব", "ভ", flickUp = "ভ", moreKeys = listOf("ACTION_PASTE", "ভ")),
                    KeyDef("ন", "ণ", flickUp = "ণ", moreKeys = listOf("ণ")),
                    KeyDef("ম", "ঙ", flickUp = "ঙ", moreKeys = listOf("ঙ")),
                    KeyDef("ৃ", "।", flickUp = "।", moreKeys = listOf("।")),
                    KeyDef("্", "ঁ", flickUp = "ঁ", moreKeys = listOf("ঁ", "়")),
                    KeyDef(type = KeyType.DELETE, icon = "backspace", widthWeight = 1.25f)
                )
            ),
            KeyRow(
                listOf(
                    KeyDef("?১২৩", type = KeyType.SYMBOLS, widthWeight = 1.5f, slidingInput = true),
                    KeyDef(",", widthWeight = 1.0f, moreKeys = listOf("ACTION_SETTINGS", "ACTION_ONE_HANDED")),
                    KeyDef(type = KeyType.SWITCH_LANGUAGE, icon = "globe", widthWeight = 1.0f),
                    KeyDef(" ", type = KeyType.SPACE, icon = "space", widthWeight = 4.0f),
                    KeyDef("।", widthWeight = 1.0f, moreKeysColumns = 9, moreKeys = listOf(".", ",", "?", "!", "#", ")", "(", "/", ";", "'", "@", ":", "-", "\"", "+", "%", "&")),
                    KeyDef(type = KeyType.ACTION, icon = "enter", widthWeight = 1.5f, moreKeys = listOf("ACTION_EMOJI"))
                )
            )
        )
    )

    val BengaliNational = KeyboardLayoutDef(
        id = "bn_national",
        name = "বাংলা (Ridmik)",
        displayName = "বাংলা (Ridmik)",
        description = "Ridmik কিবোর্ডের মতো দ্রুত ও পরিচিত বাংলা লেআউট।",
        language = "bn",
        processor = "bn_fixed",
        flag = LayoutFlags.NO_AUTO_CAPITALIZATION,
        symbolsLayout = BengaliSymbols,
        numberRow = NumberRowBn,
        rows = listOf(
            KeyRow(
                listOf(
                    KeyDef("ঙ", "ং", shiftedFlickUp = "ঙ্ক", shiftedMoreKeys = listOf("ঙ্ক")),
                    KeyDef("য", "য়", shiftedFlickUp = "ঞ্ঝ", shiftedMoreKeys = listOf("ঞ্ঝ")),
                    KeyDef("ড", "ঢ"),
                    KeyDef("প", "ফ"),
                    KeyDef("ট", "ঠ"),
                    KeyDef("চ", "ছ", shiftedFlickUp = "ঞ্ছ", shiftedMoreKeys = listOf("ঞ্ছ")),
                    KeyDef("জ", "ঝ", shiftedFlickUp = "জ্ঞ", shiftedMoreKeys = listOf("জ্ঞ")),
                    KeyDef("হ", "ঞ", shiftedFlickUp = "ঞ্জ", shiftedMoreKeys = listOf("ঞ্জ")),
                    KeyDef("গ", "ঘ", shiftedFlickUp = "ঙ্গ", shiftedMoreKeys = listOf("ঙ্গ")),
                    KeyDef("ড়", "ঢ়")
                )
            ),
            KeyRow(
                keys = listOf(
                    KeyDef("ৃ", "র্", flickUp = "ঋ", moreKeys = listOf("ঋ"), shiftedMoreKeys = emptyList()),
                    KeyDef("ু", "ূ", flickUp = "উ", moreKeys = listOf("উ"), shiftedFlickUp = "ঊ", shiftedMoreKeys = listOf("ঊ")),
                    KeyDef("ি", "ী", flickUp = "ই", moreKeys = listOf("ই"), shiftedFlickUp = "ঈ", shiftedMoreKeys = listOf("ঈ")),
                    KeyDef("া", "অ", flickUp = "আ", moreKeys = listOf("আ"), shiftedMoreKeys = emptyList()),
                    KeyDef("্", "ঁ"),
                    KeyDef("ব", "ভ"),
                    KeyDef("ক", "খ", shiftedFlickUp = "ক্ষ", shiftedMoreKeys = listOf("ক্ষ")),
                    KeyDef("ত", "থ", flickUp = "ৎ", moreKeys = listOf("ৎ"), shiftedMoreKeys = emptyList()),
                    KeyDef("দ", "ধ")
                ),
                startPaddingWeight = 0.5f,
                endPaddingWeight = 0.5f
            ),
            KeyRow(
                listOf(
                    KeyDef(type = KeyType.SHIFT, icon = "shift", widthWeight = 1.5f),
                    KeyDef("্র", "্য"),
                    KeyDef("ো", "ৌ", flickUp = "ও", moreKeys = listOf("ও"), shiftedFlickUp = "ঔ", shiftedMoreKeys = listOf("ঔ")),
                    KeyDef("ে", "ৈ", flickUp = "এ", moreKeys = listOf("এ"), shiftedFlickUp = "ঐ", shiftedMoreKeys = listOf("ঐ")),
                    KeyDef("র", "ল", shiftedFlickUp = "ব়্য", shiftedMoreKeys = listOf("ব়্য")),
                    KeyDef("ন", "ণ", shiftedFlickUp = "ঞ্চ", shiftedMoreKeys = listOf("ঞ্চ")),
                    KeyDef("স", "ষ", shiftedFlickUp = "ষ্ণ", shiftedMoreKeys = listOf("ষ্ণ")),
                    KeyDef("ম", "শ", flickUp = "ঃ", moreKeys = listOf("ঃ"), shiftedFlickUp = "হ্ম", shiftedMoreKeys = listOf("হ্ম")),
                    KeyDef(type = KeyType.DELETE, icon = "backspace", widthWeight = 1.5f)
                )
            ),
            KeyRow(
                listOf(
                    KeyDef("?১২৩", type = KeyType.SYMBOLS, widthWeight = 1.5f, slidingInput = true),
                    KeyDef(",", widthWeight = 1.0f, moreKeys = listOf("ACTION_SETTINGS", "ACTION_ONE_HANDED")),
                    KeyDef(type = KeyType.SWITCH_LANGUAGE, icon = "globe", widthWeight = 1.0f),
                    KeyDef(" ", type = KeyType.SPACE, icon = "space", widthWeight = 4.0f),
                    KeyDef("।", widthWeight = 1.0f, moreKeysColumns = 9, moreKeys = listOf(".", ",", "?", "!", "#", ")", "(", "/", ";", "'", "@", ":", "-", "\"", "+", "%", "&")),
                    KeyDef(type = KeyType.ACTION, icon = "enter", widthWeight = 1.5f, moreKeys = listOf("ACTION_EMOJI"))
                )
            )
        )
    )


    val BengaliBornoEasyVowelRow: KeyRow = KeyRow(
        listOf(
            KeyDef("অ"),
            KeyDef("আ", flickUp = "া"),
            KeyDef("ই", flickUp = "ি"),
            KeyDef("ঈ", flickUp = "ী"),
            KeyDef("উ", flickUp = "ু"),
            KeyDef("ঊ", flickUp = "ূ"),
            KeyDef("ঋ", flickUp = "ৃ"),
            KeyDef("এ", flickUp = "ে"),
            KeyDef("ঐ", flickUp = "ৈ"),
            KeyDef("ও", flickUp = "ো"),
            KeyDef("ঔ", flickUp = "ৌ")
        )
    )

    fun getBornoEasyFirstRow(isKarMode: Boolean, cluster: String = ""): KeyRow {
        if (!isKarMode) return BengaliBornoEasyVowelRow

        val c = cluster.ifEmpty { "" }
        return KeyRow(
            listOf(
                KeyDef(
                    label = "ZW\nNJ",
                    commitText = "\u200C"
                ),
                KeyDef(
                    label = if (c.isNotEmpty()) "$c\u09BE" else "\u09BE",
                    commitText = "\u09BE",
                    flickUp = "আ"
                ),
                KeyDef(
                    label = if (c.isNotEmpty()) "$c\u09BF" else "\u09BF",
                    commitText = "\u09BF",
                    flickUp = "ই"
                ),
                KeyDef(
                    label = if (c.isNotEmpty()) "$c\u09C0" else "\u09C0",
                    commitText = "\u09C0",
                    flickUp = "ঈ"
                ),
                KeyDef(
                    label = if (c.isNotEmpty()) "$c\u09C1" else "\u09C1",
                    commitText = "\u09C1",
                    flickUp = "উ"
                ),
                KeyDef(
                    label = if (c.isNotEmpty()) "$c\u09C2" else "\u09C2",
                    commitText = "\u09C2",
                    flickUp = "ঊ"
                ),
                KeyDef(
                    label = if (c.isNotEmpty()) "$c\u09C3" else "\u09C3",
                    commitText = "\u09C3",
                    flickUp = "ঋ"
                ),
                KeyDef(
                    label = if (c.isNotEmpty()) "$c\u09C7" else "\u09C7",
                    commitText = "\u09C7",
                    flickUp = "এ"
                ),
                KeyDef(
                    label = if (c.isNotEmpty()) "$c\u09C8" else "\u09C8",
                    commitText = "\u09C8",
                    flickUp = "ঐ"
                ),
                KeyDef(
                    label = if (c.isNotEmpty()) "$c\u09CB" else "\u09CB",
                    commitText = "\u09CB",
                    flickUp = "ও"
                ),
                KeyDef(
                    label = if (c.isNotEmpty()) "$c\u09CC" else "\u09CC",
                    commitText = "\u09CC",
                    flickUp = "ঔ"
                )
            )
        )
    }

    val BengaliBornoEasySymbols: KeyboardLayoutDef = KeyboardLayoutDef(
        id = "bn_easy_symbols",
        name = "বর্ণ ইজি Symbols",
        displayName = "বর্ণ ইজি",
        language = "bn",
        numberRow = NumberRowBn,
        rows = listOf(
            NumberRowBn,
            KeyRow(
                listOf(
                    KeyDef("1"),
                    KeyDef("2"),
                    KeyDef("3"),
                    KeyDef("4"),
                    KeyDef("5"),
                    KeyDef("6"),
                    KeyDef("7"),
                    KeyDef("8"),
                    KeyDef("9"),
                    KeyDef("0")
                )
            ),
            KeyRow(
                listOf(
                    KeyDef("!"),
                    KeyDef("@"),
                    KeyDef("#"),
                    KeyDef("৳", moreKeys = listOf("৳", "$", "₹")),
                    KeyDef("%"),
                    KeyDef("^"),
                    KeyDef("&"),
                    KeyDef("*"),
                    KeyDef("("),
                    KeyDef(")")
                )
            ),
            KeyRow(
                listOf(
                    KeyDef("-"),
                    KeyDef("_"),
                    KeyDef("="),
                    KeyDef("+"),
                    KeyDef("["),
                    KeyDef("]"),
                    KeyDef("{"),
                    KeyDef("}"),
                    KeyDef(";"),
                    KeyDef(":")
                )
            ),
            KeyRow(
                listOf(
                    KeyDef("'"),
                    KeyDef("\""),
                    KeyDef("`"),
                    KeyDef("~"),
                    KeyDef("<"),
                    KeyDef(">"),
                    KeyDef("?"),
                    KeyDef("/"),
                    KeyDef("|"),
                    KeyDef("\\")
                )
            ),
            KeyRow(
                listOf(
                    KeyDef("ABC", type = KeyType.SYMBOLS, widthWeight = 1.5f),
                    KeyDef(",", widthWeight = 1.0f, moreKeys = listOf("ACTION_SETTINGS", "ACTION_ONE_HANDED")),
                    KeyDef(type = KeyType.SWITCH_LANGUAGE, icon = "globe", widthWeight = 1.0f),
                    KeyDef(" ", type = KeyType.SPACE, icon = "space", widthWeight = 4.0f),
                    KeyDef("।", widthWeight = 1.0f, moreKeys = listOf(".", "…")),
                    KeyDef(type = KeyType.ACTION, icon = "enter", widthWeight = 1.5f, moreKeys = listOf("ACTION_EMOJI"))
                )
            )
        )
    )

    val BengaliBornoEasySymbolsWithNumberRow: KeyboardLayoutDef = KeyboardLayoutDef(
        id = "bn_easy_symbols",
        name = "বর্ণ ইজি Symbols",
        displayName = "বর্ণ ইজি",
        language = "bn",
        numberRow = NumberRowBn,
        rows = listOf(
            NumberRowBn,
            BengaliBornoEasySymbols.rows[1],
            KeyboardLayoutDef.SymbolsEnQwertyRow,
            BengaliBornoEasySymbols.rows[2],
            BengaliBornoEasySymbols.rows[3],
            BengaliBornoEasySymbols.rows[4],
            BengaliBornoEasySymbols.rows[5]
        )
    )

    val BengaliBornoEasySymbolsMore: KeyboardLayoutDef = KeyboardLayoutDef(
        id = "bn_easy_symbols_more",
        name = "বর্ণ ইজি Symbols More",
        displayName = "বর্ণ ইজি",
        language = "bn",
        numberRow = NumberRowBn,
        rows = listOf(
            NumberRowBn,
            KeyRow(
                listOf(
                    KeyDef("~"),
                    KeyDef("`"),
                    KeyDef("|"),
                    KeyDef("•", moreKeys = listOf("•", "♪", "♥", "♠", "♦", "♣")),
                    KeyDef("√"),
                    KeyDef("π", moreKeys = listOf("π", "Π")),
                    KeyDef("÷"),
                    KeyDef("×"),
                    KeyDef("¶", moreKeys = listOf("¶", "§")),
                    KeyDef("∆")
                )
            ),
            KeyRow(
                listOf(
                    KeyDef("£"),
                    KeyDef("¢"),
                    KeyDef("€"),
                    KeyDef("¥"),
                    KeyDef("^", moreKeys = listOf("^", "↑", "↓", "←", "→")),
                    KeyDef("°", moreKeys = listOf("°", "′", "″")),
                    KeyDef("=", moreKeys = listOf("=", "≠", "≈", "∞")),
                    KeyDef("{"),
                    KeyDef("}"),
                    KeyDef("\\")
                )
            ),
            KeyRow(
                listOf(
                    KeyDef("™"),
                    KeyDef("®"),
                    KeyDef("©"),
                    KeyDef("§"),
                    KeyDef("°"),
                    KeyDef("º"),
                    KeyDef("±"),
                    KeyDef("∓"),
                    KeyDef("≠"),
                    KeyDef(type = KeyType.DELETE, icon = "backspace", widthWeight = 1.0f)
                )
            ),
            KeyRow(
                listOf(
                    KeyDef("≤"),
                    KeyDef("≥"),
                    KeyDef("∫"),
                    KeyDef("Σ"),
                    KeyDef("≈"),
                    KeyDef("∓"),
                    KeyDef("½"),
                    KeyDef("∞"),
                    KeyDef("‰"),
                    KeyDef(type = KeyType.DELETE, icon = "backspace", widthWeight = 1.0f)
                )
            ),
            KeyRow(
                listOf(
                    KeyDef("ABC", type = KeyType.SYMBOLS, widthWeight = 1.5f),
                    KeyDef(",", widthWeight = 1.0f, moreKeys = listOf("ACTION_SETTINGS", "ACTION_ONE_HANDED")),
                    KeyDef(type = KeyType.SWITCH_LANGUAGE, icon = "globe", widthWeight = 1.0f),
                    KeyDef(" ", type = KeyType.SPACE, icon = "space", widthWeight = 4.0f),
                    KeyDef("।", widthWeight = 1.0f, moreKeys = listOf(".", "…")),
                    KeyDef(type = KeyType.ACTION, icon = "enter", widthWeight = 1.5f, moreKeys = listOf("ACTION_EMOJI"))
                )
            )
        )
    )

    val BengaliBornoEasy: KeyboardLayoutDef = KeyboardLayoutDef(
        id = "bn_easy",
        name = "বাংলা (সহজ)",
        displayName = "বাংলা (সহজ)",
        description = "Gboard-এর মতো সহজ বর্ণানুক্রমিক বাংলা লেআউট।",
        language = "bn",
        processor = "bn_fixed",
        flag = LayoutFlags.NO_AUTO_CAPITALIZATION,
        symbolsLayout = BengaliBornoEasySymbols,
        moreSymbolsLayout = BengaliBornoEasySymbolsMore,
        numberRow = NumberRowBn,
        rows = listOf(
            BengaliBornoEasyVowelRow,
            KeyRow(
                listOf(
                    KeyDef("ক", moreKeys = listOf("ক্ষ", "ক্ত", "ক্ক", "ক্ল", "ক্স")),
                    KeyDef("খ"),
                    KeyDef("গ", moreKeys = listOf("গ্ধ", "গ্ন", "গ্ল", "গ্ম", "গ্ব")),
                    KeyDef("ঘ", moreKeys = listOf("ঘ্ন")),
                    KeyDef("ঙ", moreKeys = listOf("ঙ্ক", "ঙ্গ", "ঙ্খ", "ঙ্ঘ", "ঙ্ক্ষ")),
                    KeyDef("চ", moreKeys = listOf("চ্ছ", "চ্চ", "চ্ঞ")),
                    KeyDef("ছ"),
                    KeyDef("জ", moreKeys = listOf("জ্ঞ", "জ্ব", "জ্জ", "জ্ঝ")),
                    KeyDef("ঝ"),
                    KeyDef("ঞ", moreKeys = listOf("ঞ্চ", "ঞ্জ", "ঞ্ছ", "ঞ্ঝ"))
                )
            ),
            KeyRow(
                listOf(
                    KeyDef("ট", moreKeys = listOf("ট্ট")),
                    KeyDef("ঠ"),
                    KeyDef("ড", moreKeys = listOf("ড্ড")),
                    KeyDef("ঢ"),
                    KeyDef("ণ", moreKeys = listOf("ণ্ট", "ণ্ঠ", "ণ্ড", "ণ্ণ", "ণ্ম")),
                    KeyDef("ত", moreKeys = listOf("ত্ত", "ত্ব", "ত্ম", "ত্ন", "ত্থ")),
                    KeyDef("থ", moreKeys = listOf("থ্ব")),
                    KeyDef("দ", moreKeys = listOf("দ্ধ", "দ্ব", "দ্ভ", "দ্দ", "দ্ম", "দ্ঘ", "দ্গ")),
                    KeyDef("ধ", moreKeys = listOf("ধ্ব", "ধ্ন")),
                    KeyDef("ন", moreKeys = listOf("ন্ত", "ন্দ", "ন্ধ", "ন্ন", "ন্ম", "ন্থ", "ন্ব", "ন্ট", "ন্স"))
                )
            ),
            KeyRow(
                listOf(
                    KeyDef("প", moreKeys = listOf("প্ত", "প্ল", "প্ন", "প্প", "প্স")),
                    KeyDef("ফ", moreKeys = listOf("ফ্ল", "ফ্ট")),
                    KeyDef("ব", moreKeys = listOf("ব্ধ", "ব্দ", "ব্ল", "ব্ব", "ব্জ")),
                    KeyDef("ভ"),
                    KeyDef("ম", moreKeys = listOf("ম্প", "ম্ব", "ম্ভ", "ম্ম", "ম্ল", "ম্ন", "ম্ফ")),
                    KeyDef("য", moreKeys = listOf("্য")),
                    KeyDef("র", moreKeys = listOf("্র", "র্")),
                    KeyDef("ল", moreKeys = listOf("ল্প", "ল্ল", "ল্ট", "ল্ক", "ল্ড", "ল্ম", "ল্ফ", "ল্গ")),
                    KeyDef("শ", moreKeys = listOf("শ্ব", "শ্চ", "শ্ন", "শ্ম", "শ্ল", "শ্ছ")),
                    KeyDef("ষ", moreKeys = listOf("ষ্ট", "ষ্ঠ", "ষ্ণ", "ষ্প", "ষ্ক", "ষ্ম", "ষ্ফ", "ক্ষ"))
                )
            ),
            KeyRow(
                listOf(
                    KeyDef("স", moreKeys = listOf("স্ত", "স্থ", "স্প", "স্ব", "স্ম", "স্ক", "স্ট", "স্ন", "স্ল", "স্ফ", "স্খ", "ACTION_SELECT_ALL")),
                    KeyDef("হ", moreKeys = listOf("হ্ম", "হ্ন", "হ্ব", "হ্ণ", "হ্ল", "হৃ", "ACTION_CUT")),
                    KeyDef("ড়", moreKeys = listOf("ড়্গ", "ACTION_COPY")),
                    KeyDef("ঢ়", moreKeys = listOf("ACTION_PASTE")),
                    KeyDef("য়"),
                    KeyDef("ৎ"),
                    KeyDef("ং", moreKeys = listOf("ঃ")),
                    KeyDef("ঃ", moreKeys = listOf("ং")),
                    KeyDef("ঁ"),
                    KeyDef("্", moreKeys = listOf("্য", "্র", "়")),
                    KeyDef(type = KeyType.DELETE, icon = "backspace", widthWeight = 1.25f)
                )
            ),
            KeyRow(
                listOf(
                    KeyDef("?১২৩", type = KeyType.SYMBOLS, widthWeight = 1.5f, slidingInput = true),
                    KeyDef(",", widthWeight = 1.0f, moreKeys = listOf("ACTION_SETTINGS", "ACTION_ONE_HANDED")),
                    KeyDef(type = KeyType.SWITCH_LANGUAGE, icon = "globe", widthWeight = 1.0f),
                    KeyDef(" ", type = KeyType.SPACE, icon = "space", widthWeight = 4.0f),
                    KeyDef("।", widthWeight = 1.0f, moreKeysColumns = 9, moreKeys = listOf(".", ",", "?", "!", "#", ")", "(", "/", ";", "'", "@", ":", "-", "\"", "+", "%", "&")),
                    KeyDef(type = KeyType.ACTION, icon = "enter", widthWeight = 1.5f, moreKeys = listOf("ACTION_EMOJI"))
                )
            )
        )
    )

    fun isBornoEasy(id: String): Boolean = id == "bn_easy" || id == "borno_easy" || id.startsWith("bn_easy") || id.startsWith("borno_easy")

    val NumberPadExtended = KeyboardLayoutDef(
        id = "num_extended",
        name = "Number Pad Extended",
        displayName = "Number Pad",
        language = "sym",
        rows = listOf(
            KeyRow(
                listOf(
                    KeyDef("+", widthWeight = 1.4f, moreKeys = listOf("(", ")", "#"), flickUp = "("),
                    KeyDef("1", widthWeight = 2.4f),
                    KeyDef("2", widthWeight = 2.4f),
                    KeyDef("3", widthWeight = 2.4f),
                    KeyDef("≠", widthWeight = 1.4f, moreKeys = listOf("≈", "≡", "/"), flickUp = "≈")
                )
            ),
            KeyRow(
                listOf(
                    KeyDef("-", widthWeight = 1.4f, moreKeys = listOf("—", "–"), flickUp = "—"),
                    KeyDef("4", widthWeight = 2.4f),
                    KeyDef("5", widthWeight = 2.4f),
                    KeyDef("6", widthWeight = 2.4f),
                    KeyDef("=", widthWeight = 1.4f, moreKeys = listOf("±"), flickUp = "±")
                )
            ),
            KeyRow(
                listOf(
                    KeyDef("*", widthWeight = 1.4f, moreKeys = listOf("×", "/"), flickUp = "×"),
                    KeyDef("7", widthWeight = 2.4f),
                    KeyDef("8", widthWeight = 2.4f),
                    KeyDef("9", widthWeight = 2.4f),
                    KeyDef(type = KeyType.DELETE, icon = "backspace", widthWeight = 1.4f)
                )
            ),
            KeyRow(
                listOf(
                    KeyDef("ABC", type = KeyType.SYMBOLS, widthWeight = 1.4f),
                    KeyDef(" ", type = KeyType.SPACE, icon = "space", widthWeight = 2.4f),
                    KeyDef("0", widthWeight = 2.4f),
                    KeyDef(".", widthWeight = 1.2f),
                    KeyDef(",", widthWeight = 1.2f),
                    KeyDef(type = KeyType.ACTION, icon = "enter", widthWeight = 1.4f)
                )
            )
        )
    )

    val NumberPadNormal = KeyboardLayoutDef(
        id = "num_normal",
        name = "Number Pad",
        displayName = "123",
        language = "sym",
        rows = listOf(
            KeyRow(
                listOf(
                    KeyDef("1", widthWeight = 1.0f),
                    KeyDef("2", widthWeight = 1.0f),
                    KeyDef("3", widthWeight = 1.0f),
                    KeyDef("-", widthWeight = 1.0f, moreKeys = listOf("+"), flickUp = "+")
                )
            ),
            KeyRow(
                listOf(
                    KeyDef("4", widthWeight = 1.0f),
                    KeyDef("5", widthWeight = 1.0f),
                    KeyDef("6", widthWeight = 1.0f),
                    KeyDef(",", widthWeight = 1.0f, moreKeys = listOf("."))
                )
            ),
            KeyRow(
                listOf(
                    KeyDef("7", widthWeight = 1.0f),
                    KeyDef("8", widthWeight = 1.0f),
                    KeyDef("9", widthWeight = 1.0f),
                    KeyDef(type = KeyType.DELETE, icon = "backspace", widthWeight = 1.0f)
                )
            ),
            KeyRow(
                listOf(
                    KeyDef(".", widthWeight = 1.0f, moreKeys = listOf(",")),
                    KeyDef("0", widthWeight = 1.0f),
                    KeyDef("", commitText = " ", type = KeyType.SPACE, icon = "space", widthWeight = 1.0f),
                    KeyDef(type = KeyType.ACTION, icon = "enter", widthWeight = 1.0f)
                )
            )
        )
    )

    val NumberPadDateTime = KeyboardLayoutDef(
        id = "num_datetime",
        name = "Date Time Pad",
        displayName = "Date & Time",
        language = "sym",
        rows = listOf(
            KeyRow(
                listOf(
                    KeyDef("1", widthWeight = 1.0f),
                    KeyDef("2", widthWeight = 1.0f),
                    KeyDef("3", widthWeight = 1.0f),
                    KeyDef("-", widthWeight = 1.0f, moreKeys = listOf("+"), flickUp = "+")
                )
            ),
            KeyRow(
                listOf(
                    KeyDef("4", widthWeight = 1.0f),
                    KeyDef("5", widthWeight = 1.0f),
                    KeyDef("6", widthWeight = 1.0f),
                    KeyDef(".", widthWeight = 1.0f, moreKeys = listOf("AM", "PM"))
                )
            ),
            KeyRow(
                listOf(
                    KeyDef("7", widthWeight = 1.0f),
                    KeyDef("8", widthWeight = 1.0f),
                    KeyDef("9", widthWeight = 1.0f),
                    KeyDef(type = KeyType.DELETE, icon = "backspace", widthWeight = 1.0f)
                )
            ),
            KeyRow(
                listOf(
                    KeyDef("/", widthWeight = 1.0f, moreKeys = listOf(":")),
                    KeyDef("0", widthWeight = 1.0f),
                    KeyDef(":", widthWeight = 1.0f, moreKeys = listOf("/")),
                    KeyDef(type = KeyType.ACTION, icon = "enter", widthWeight = 1.0f)
                )
            )
        )
    )

    val NumberPadPhone = KeyboardLayoutDef(
        id = "num_phone",
        name = "Phone Pad",
        displayName = "Phone",
        language = "sym",
        rows = listOf(
            KeyRow(
                listOf(
                    KeyDef("1", widthWeight = 1.0f),
                    KeyDef("2", shiftedLabel = "ABC", flickUp = "ABC", widthWeight = 1.0f),
                    KeyDef("3", shiftedLabel = "DEF", flickUp = "DEF", widthWeight = 1.0f),
                    KeyDef("-", widthWeight = 1.0f, moreKeys = listOf("+"), flickUp = "+")
                )
            ),
            KeyRow(
                listOf(
                    KeyDef("4", shiftedLabel = "GHI", flickUp = "GHI", widthWeight = 1.0f),
                    KeyDef("5", shiftedLabel = "JKL", flickUp = "JKL", widthWeight = 1.0f),
                    KeyDef("6", shiftedLabel = "MNO", flickUp = "MNO", widthWeight = 1.0f),
                    KeyDef(".", widthWeight = 1.0f)
                )
            ),
            KeyRow(
                listOf(
                    KeyDef("7", shiftedLabel = "PQRS", flickUp = "PQRS", widthWeight = 1.0f),
                    KeyDef("8", shiftedLabel = "TUV", flickUp = "TUV", widthWeight = 1.0f),
                    KeyDef("9", shiftedLabel = "WXYZ", flickUp = "WXYZ", widthWeight = 1.0f),
                    KeyDef(type = KeyType.DELETE, icon = "backspace", widthWeight = 1.0f)
                )
            ),
            KeyRow(
                listOf(
                    KeyDef("*#", type = KeyType.SYMBOLS, widthWeight = 1.0f, moreKeys = listOf("*", "#", "(", ")")),
                    KeyDef("0", widthWeight = 1.0f, moreKeys = listOf("+"), flickUp = "+"),
                    KeyDef(" ", type = KeyType.SPACE, icon = "space", widthWeight = 1.0f),
                    KeyDef(type = KeyType.ACTION, icon = "enter", widthWeight = 1.0f)
                )
            )
        )
    )

    fun isNumberLayout(id: String): Boolean =
        id == "num_extended" || id == "num_normal" || id == "num_datetime" || id == "num_phone" || id == "num_password"

    fun resolveNumberLayout(inputClass: Int, variation: Int): KeyboardLayoutDef? {
        return when (inputClass) {
            android.text.InputType.TYPE_CLASS_PHONE -> NumberPadPhone
            android.text.InputType.TYPE_CLASS_DATETIME -> NumberPadDateTime
            android.text.InputType.TYPE_CLASS_NUMBER -> NumberPadNormal
            else -> null
        }
    }

    fun getSymbolsLayout(id: String, hasNumberRow: Boolean): KeyboardLayoutDef {
        return when (id) {
            "symbols_2" -> if (hasNumberRow) SymbolsMoreWithNumberRow else SymbolsMore
            "bn_easy_symbols" -> if (hasNumberRow) BengaliBornoEasySymbolsWithNumberRow else BengaliBornoEasySymbols
            else -> if (hasNumberRow) SymbolsWithNumberRow else Symbols
        }
    }

    fun resolveSymbolsLayout(layout: KeyboardLayoutDef): KeyboardLayoutDef {
        return layout.effectiveSymbolsLayout() ?: if (layout.language == "bn") BengaliSymbols else Symbols
    }

    val allPredefined: List<KeyboardLayoutDef> by lazy {
        listOf(EnglishQwerty, BengaliBorno, BengaliAvro, BengaliBornoEasy, BengaliNational, BengaliProbhat)
    }

    fun fromId(id: String): KeyboardLayoutDef {
        return when (id) {
            "bn_easy", "borno_easy" -> BengaliBornoEasy
            "bn_borno" -> BengaliBorno
            "bn_avro" -> BengaliAvro
            "bn_probhat" -> BengaliProbhat
            "bn_national" -> BengaliNational
            "bn_borno_symbols", "symbols_bn", "bn_symbols" -> BengaliSymbols
            "symbols_1" -> Symbols
            "symbols_2" -> SymbolsMore
            "num_extended" -> NumberPadExtended
            "num_normal", "num_password" -> NumberPadNormal
            "num_datetime" -> NumberPadDateTime
            "num_phone" -> NumberPadPhone
            else -> EnglishQwerty
        }
    }

    var customLayoutResolver: ((String) -> String?)? = null

    fun displayName(id: String): String {
        customLayoutResolver?.invoke(id)?.let { return it }
        return when (id) {
            "bn_easy", "borno_easy" -> "বাংলা (সহজ)"
            "bn_borno", "bn_avro" -> "Banglish"
            "bn_probhat" -> "প্রভাত"
            "bn_national", "bn_national_2004", "bn_national_plus" -> "বাংলা (Ridmik)"
            "ar_arabic" -> "Arabic"
            "en_qwerty" -> "English"
            "num_extended" -> "Number Pad"
            "num_normal", "num_password" -> "123"
            "num_datetime" -> "Date & Time"
            "num_phone" -> "Phone"
            else -> "English"
        }
    }

}