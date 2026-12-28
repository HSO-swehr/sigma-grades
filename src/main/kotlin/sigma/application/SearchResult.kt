package sigma.application

import sigma.domain.Benutzer

private const val MAX_RESULTS = 20

/** The first people that a search has found, and whether there are more of them. */
class SearchResult(
    val found: List<Benutzer>,
    val hasMore: Boolean,
)

/**
 * Asks for the words of the [text], and for one person more than the result contains. Returns
 * `null` without a question if there is no word.
 */
internal fun searchPeople(
    text: String,
    search: (words: List<String>, limit: Int) -> List<Benutzer>,
): SearchResult? {
    val words = words(text)
    if (words.isEmpty()) return null
    val found = search(words, MAX_RESULTS + 1)
    return SearchResult(found.take(MAX_RESULTS), hasMore = found.size > MAX_RESULTS)
}
