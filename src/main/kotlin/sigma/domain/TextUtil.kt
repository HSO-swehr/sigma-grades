package sigma.domain

/**
 * Invisible characters that Unicode counts as letters, marks or symbols, or has not assigned yet.
 * They are those with the property `Default_Ignorable_Code_Point`, which Java does not know, and
 * two blank symbols.
 */
private val INVISIBLE =
    listOf(
        // Combining grapheme joiner.
        0x034F..0x034F,
        // Fillers of Hangul, also 3164 and FFA0, and vowels of Khmer.
        0x115F..0x1160,
        0x17B4..0x17B5,
        // Variation selectors of Mongolian.
        0x180B..0x180F,
        0x2065..0x2065,
        // Braille without a dot.
        0x2800..0x2800,
        0x3164..0x3164,
        // Variation selectors.
        0xFE00..0xFE0F,
        0xFFA0..0xFFA0,
        0xFFF0..0xFFF8,
        // Musical null notehead.
        0x1D159..0x1D159,
        // Tags and more variation selectors.
        0xE0000..0xE0FFF,
    )

/**
 * Whether the text contains characters that nobody sees. They would make different texts look the
 * same, and a text of them would look empty. Spaces do not count. Checks code points, because some
 * of these characters consist of two [Char]s.
 */
fun String.hasInvisibleCharacters(): Boolean =
    codePoints().anyMatch {
        Character.isISOControl(it) ||
            Character.getType(it) == Character.FORMAT.toInt() ||
            INVISIBLE.any { range -> it in range }
    }

/**
 * The text in lower case, with every letter converted on its own. `lowercase()` depends on the
 * position: it converts the same Greek letter differently at the end of a word. The upper case
 * comes first, because several lower case letters can have the same one.
 */
fun foldCase(text: String): String =
    buildString {
        text.codePoints().forEach {
            appendCodePoint(Character.toLowerCase(Character.toUpperCase(it)))
        }
    }
