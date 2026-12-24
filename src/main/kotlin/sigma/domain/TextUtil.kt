package sigma.domain

/**
 * Whether the text contains control or format characters, which would make different texts look the
 * same. Checks code points, because some of these characters consist of two [Char]s.
 */
fun String.hasInvisibleCharacters(): Boolean =
    codePoints().anyMatch {
        Character.isISOControl(it) || Character.getType(it) == Character.FORMAT.toInt()
    }
