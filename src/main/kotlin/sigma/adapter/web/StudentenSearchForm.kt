package sigma.adapter.web

import jakarta.servlet.http.HttpSession
import org.springframework.util.MultiValueMap
import sigma.application.words

/** The submitted form of the search for students. */
class StudentenSearchForm(
    parameters: MultiValueMap<String, String>,
) {
    /** The text as it was entered, or `null` if the search ends or contains no word. */
    val search: String? =
        parameters
            .getFirst("suche")
            .orEmpty()
            .take(MAX_SEARCH_LENGTH)
            .takeIf { parameters.getFirst("aktion") != RESET && words(it).isNotEmpty() }
}

private const val SEARCH = "sigma.studenten-search"

/** Unlike a [String], it does not show the [text] when it is written to a log. */
private class RememberedSearch(
    val text: String,
)

/**
 * Remembers the search for students until the Sitzung ends, or forgets it with `null`. No
 * permission depends on it (ADR 10).
 */
fun HttpSession.setStudentenSearch(text: String?) =
    setAttribute(SEARCH, text?.let(::RememberedSearch))

/** The remembered search, empty if there is none. */
fun HttpSession.studentenSearch(): String =
    (getAttribute(SEARCH) as RememberedSearch?)?.text.orEmpty()
