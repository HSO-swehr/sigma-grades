package sigma.domain

/** User name for the login. Upper and lower case are the same, so it only contains lower case. */
@JvmInline
value class Benutzerkennung private constructor(
    val value: String,
) {
    companion object {
        /** Returns `null` if the text is empty or contains spaces or invisible characters. */
        fun of(text: String): Benutzerkennung? =
            text
                .trim()
                .takeIf { it.isNotEmpty() && it.none(::isSpaceOrInvisible) }
                ?.let { Benutzerkennung(foldCase(it)) }

        /**
         * Converts every letter on its own. `lowercase()` depends on the position: it converts the
         * same Greek letter differently at the end of a word. The upper case comes first, because
         * several lower case letters can have the same one.
         */
        private fun foldCase(text: String): String =
            buildString {
                text.codePoints().forEach {
                    appendCodePoint(Character.toLowerCase(Character.toUpperCase(it)))
                }
            }

        private fun isSpaceOrInvisible(char: Char) =
            char.isWhitespace() || char.isISOControl() || char.category == CharCategory.FORMAT
    }
}
