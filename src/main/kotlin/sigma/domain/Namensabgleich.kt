package sigma.domain

import java.text.Normalizer

/** A Vorname or a Nachname from a file has at most this many characters (user story U8). */
const val MAX_NAME_LENGTH = 100

private val MARKS = Regex("\\p{M}+")

/**
 * Letters that have no accent to remove, with what stands for them. The dotless i of Turkish
 * needs no entry: it becomes an i with the lower case.
 */
private val WITHOUT_ACCENT =
    mapOf(
        'ß' to "ss",
        'æ' to "ae",
        'œ' to "oe",
        'ø' to "o",
        'ł' to "l",
        'đ' to "d",
        'ð' to "d",
        'þ' to "th",
    )

/**
 * An umlaut that is written out: Mueller for Müller. Every following "e" goes, so that a
 * normalized name stays as it is when it is normalized again.
 */
private val WRITTEN_OUT = Regex("([aou])e+")

/**
 * The name in the notation in which names are compared (user stories U8, U17, U21 and U30): lower
 * case, without accents, and with one space between its parts. Müller, Mueller and Muller are the
 * same, and so are René and Rene, Groß and Gross, Karl-Heinz and Karl Heinz. A few different names
 * become the same as well, for example Bauer and Baur.
 *
 * The caller limits the length of the [text], see [MAX_NAME_LENGTH]: normalizing a prepared text
 * can take much longer than the text is long.
 */
fun normalizedName(text: String): String = nameParts(text).joinToString(" ") { it.text }

/**
 * Whether the [name] from a file fits the [known] one of the Benutzerverzeichnis (requirements,
 * section 4.3). The Namensabgleich is there to find a wrong Matrikelnummer, not every other
 * notation of a name:
 *
 * - The Nachname fits if its letters are the same. Whatever stands between them does not count,
 *   so Schwarz Erle is Schwarz-Erle. A part of a double surname does not fit.
 * - The Vornamen fit if their letters are the same, if one of them is the same on both sides, or
 *   if one of them is an abbreviation of one on the other side: A. for Anna.
 * - The name also fits if Vorname and Nachname are swapped.
 *
 * A name without any letter fits nothing. The caller limits the length of the [name], see
 * [normalizedName].
 */
fun namesMatch(
    name: PersonName,
    known: PersonName,
): Boolean {
    val vornamen = nameParts(name.vorname)
    val nachnamen = nameParts(name.nachname)
    val knownVornamen = nameParts(known.vorname)
    val knownNachnamen = nameParts(known.nachname)
    return (sameLetters(nachnamen, knownNachnamen) && vornamenMatch(vornamen, knownVornamen)) ||
        (sameLetters(vornamen, knownNachnamen) && vornamenMatch(nachnamen, knownVornamen))
}

/**
 * A word of a search for people (user story U17). Unlike the Namensabgleich, it already fits a name
 * that contains it. The caller limits the length of the word, see [normalizedName].
 */
class NameWord(
    word: String,
) {
    private val folded = foldCase(word)
    private val normalized = letters(nameParts(word))

    /**
     * Whether the Vorname or the Nachname contains the word, either as it was typed, or in the
     * notation of [normalizedName] and without what separates the parts of a name. The first
     * comparison finds "ela" in Manuela, whose normalized name is "manula". A word without a letter
     * or a digit has nothing to normalize, so only the first one counts for it.
     */
    fun isPartOf(name: PersonName): Boolean = isPartOf(name.vorname) || isPartOf(name.nachname)

    private fun isPartOf(name: String): Boolean {
        if (folded.isEmpty()) return false
        if (folded in foldCase(name)) return true
        if (normalized.isEmpty()) return false
        val parts = nameParts(name)
        // Without the spaces, two parts can meet like an umlaut that is written out: Maria Elena.
        return normalized in letters(parts) || normalized in parts.joinToString("") { it.text }
    }
}

/** A part of a name in the notation of [normalizedName]. */
private class NamePart(
    val text: String,
    /** A dot follows it in the name. */
    private val withDot: Boolean,
) {
    /** A single letter is an abbreviation as well: Anna M for Anna Maria. */
    fun abbreviates(other: NamePart): Boolean =
        (withDot || text.codePointCount(0, text.length) == 1) && other.text.startsWith(text)
}

/** Everything that is neither a letter nor a digit separates the parts of a name. */
private fun nameParts(name: String): List<NamePart> {
    // The compatibility form also takes apart characters like a ligature.
    val decomposed = foldCase(Normalizer.normalize(name, Normalizer.Form.NFKD))
    val letters =
        buildString {
            MARKS.replace(decomposed, "").forEach { append(WITHOUT_ACCENT[it] ?: "$it") }
        }
    val parts = mutableListOf<NamePart>()
    val part = StringBuilder()

    fun end(withDot: Boolean) {
        if (part.isNotEmpty()) parts += NamePart(withoutWrittenOut("$part"), withDot)
        part.clear()
    }
    letters.codePoints().forEach {
        if (Character.isLetterOrDigit(it)) part.appendCodePoint(it) else end(it == '.'.code)
    }
    end(withDot = false)
    return parts
}

private fun withoutWrittenOut(text: String) = WRITTEN_OUT.replace(text, "$1")

/** The parts without anything between them. Two of them can end and begin like an umlaut. */
private fun letters(parts: List<NamePart>) = withoutWrittenOut(parts.joinToString("") { it.text })

private fun sameLetters(
    parts: List<NamePart>,
    others: List<NamePart>,
) = parts.isNotEmpty() && letters(parts) == letters(others)

private fun vornamenMatch(
    vornamen: List<NamePart>,
    others: List<NamePart>,
) = sameLetters(vornamen, others) ||
    vornamen.any { vorname ->
        others.any {
            vorname.text == it.text || vorname.abbreviates(it) || it.abbreviates(vorname)
        }
    }
