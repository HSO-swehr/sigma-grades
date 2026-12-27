package sigma.domain

/**
 * Whether the text contains control or format characters, which would make different texts look the
 * same. Checks code points, because some of these characters consist of two [Char]s.
 */
fun String.hasInvisibleCharacters(): Boolean =
    codePoints().anyMatch {
        Character.isISOControl(it) || Character.getType(it) == Character.FORMAT.toInt()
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
