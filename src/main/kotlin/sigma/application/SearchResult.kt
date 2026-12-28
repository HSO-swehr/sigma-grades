package sigma.application

import sigma.domain.Studiengang
import sigma.domain.StudiengangId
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
 * [limit].
 */
internal fun StudiengangDirectory.search(
    words: List<String>,
    without: Set<StudiengangId>,
    limit: Int,
): List<Studiengang> =
    all()
        .filter { studiengang ->
            studiengang.id !in without &&
                words.all { word ->
                    studiengang.name.contains(word, ignoreCase = true) ||
                        studiengang.id.value.contains(word, ignoreCase = true)
                }
        }.take(limit)
