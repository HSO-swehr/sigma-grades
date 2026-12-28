package sigma.application

import sigma.domain.Studiengang
import sigma.domain.StudiengangId
import sigma.domain.normalizedName
import sigma.ports.StudiengangDirectory

private const val MAX_RESULTS = 20

/** The first entries that a search has found, and whether there are more of them. */
class SearchResult<T>(
    val found: List<T>,
    val hasMore: Boolean,
)

/**
 * Asks for the words of the [text], and for one entry more than the result contains. Returns
 * `null` without a question if there is no word.
 */
internal fun <T> search(
    text: String,
    search: (words: List<String>, limit: Int) -> List<T>,
): SearchResult<T>? {
    val words = words(text)
    if (words.isEmpty()) return null
    val found = search(words, MAX_RESULTS + 1)
    return SearchResult(found.take(MAX_RESULTS), hasMore = found.size > MAX_RESULTS)
}

/**
 * The Studiengaenge whose name or ID contains every one of the [words], upper and lower case
 * are the same, in the order of [StudiengangDirectory.all], without the [without] ones and at most
 * [limit]. Of the name, other spellings count as well: Kuenstliche for Künstliche. The caller
 * limits the length of the words, see [normalizedName].
 */
internal fun StudiengangDirectory.search(
    words: List<String>,
    without: Set<StudiengangId>,
    limit: Int,
): List<Studiengang> {
    val spellings = words.associateWith(::normalizedName)
    return all()
        .filter { it.id !in without }
        .filter { studiengang ->
            val name = normalizedName(studiengang.name)
            spellings.all { (word, normalized) ->
                studiengang.name.contains(word, ignoreCase = true) ||
                    studiengang.id.value.contains(word, ignoreCase = true) ||
                    // The normalized name keeps the space between its parts. Otherwise "EI" would
                    // be in "Angewandte Informatik". Without a letter or a digit nothing is left.
                    (normalized.isNotEmpty() && normalized in name)
            }
        }.take(limit)
}
