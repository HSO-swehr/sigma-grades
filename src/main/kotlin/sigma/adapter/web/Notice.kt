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
}

/** The [notice] waits for the page with the address [path]. */
private data class WaitingNotice(
    val path: String,
    val notice: Notice,
)

private const val NOTICE = "sigma.notice"

/**
 * Remembers the [notice] for the page with the address [path], to which the answer redirects. Only
 * that page shows it. A later notice replaces it.
 */
fun HttpSession.setNotice(
    path: String,
    notice: Notice,
) = setAttribute(NOTICE, WaitingNotice(path, notice))

/** The notice for the page with the address [path], if one waits for it. It is shown only once. */
fun HttpSession.takeNotice(path: String): Notice? {
    val waiting = getAttribute(NOTICE) as WaitingNotice?
    if (waiting?.path != path) return null
    removeAttribute(NOTICE)
    return waiting.notice
}
