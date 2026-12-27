package sigma.adapter.web

import jakarta.servlet.http.HttpSession

/** What a page says once about the action that has led to it. */
enum class Notice(
    val text: String,
) {
    CREATED("Der Prüfungsblock wurde angelegt."),
    CHANGED("Der Prüfungsblock wurde geändert."),
    UNCHANGED("Es wurde nichts gespeichert, weil die Angaben unverändert sind."),
    REMOVED("Der Prüfungsblock wurde entfernt."),
    CLOSED(
        "Der Prüfungsblock wurde abgeschlossen. Die Studierenden sehen jetzt ihre Bewertungen.",
    ),
}

/** The [text] waits for the page with the address [path]. */
private data class WaitingNotice(
    val path: String,
    val text: String,
)

private const val NOTICE = "sigma.notice"

/**
 * Remembers the [notice] for the page with the address [path], to which the answer redirects. Only
 * that page shows it. A later notice replaces it.
 */
fun HttpSession.setNotice(
    path: String,
    notice: Notice,
) = setNotice(path, notice.text)

/** For a notice with numbers, like the one after an import. */
fun HttpSession.setNotice(
    path: String,
    text: String,
) = setAttribute(NOTICE, WaitingNotice(path, text))

/** The notice for the page with the address [path], if one waits for it. It is shown only once. */
fun HttpSession.takeNotice(path: String): String? {
    val waiting = getAttribute(NOTICE) as WaitingNotice?
    if (waiting?.path != path) return null
    removeAttribute(NOTICE)
    return waiting.text
}
