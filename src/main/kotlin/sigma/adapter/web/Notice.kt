package sigma.adapter.web

import jakarta.servlet.http.HttpSession

/** What a page says once about the action that has led to it. */
enum class Notice(
    text: String,
    kind: MessageKind = MessageKind.SUCCESS,
) {
    CREATED("Der Prüfungsblock wurde angelegt."),
    CHANGED("Der Prüfungsblock wurde geändert."),
    UNCHANGED(
        "Es wurde nichts gespeichert, weil die Angaben unverändert sind.",
        MessageKind.WARNING,
    ),
    REMOVED("Der Prüfungsblock wurde entfernt."),
    CLOSED(
        "Der Prüfungsblock wurde abgeschlossen. Die Studierenden sehen jetzt ihre Bewertungen.",
    ),
    ABSCHLUSS_REVOKED(
        "Der Abschluss wurde aufgehoben. Die Studierenden sehen die Bewertungen nicht mehr. " +
            "Bitte informieren Sie die Prüfer*innen.",
    ),

    // Without the name and the Matrikelnummer, because a notice waits in the Sitzung.
    BEWERTUNG_ADDED("Die Bewertung wurde hinzugefügt."),
    BEWERTUNG_CHANGED("Die Bewertung wurde geändert."),
    BEWERTUNG_DELETED("Die Bewertung wurde gelöscht."),
    LAST_BEWERTUNG_DELETED("Die letzte Bewertung wurde gelöscht und der Abschluss aufgehoben."),
    ;

    val message = Message(text, kind)
}

/** The [message] waits for the page with the address [path]. */
private data class WaitingNotice(
    val path: String,
    val message: Message,
)

private const val NOTICE = "sigma.notice"

/**
 * Remembers the [notice] for the page with the address [path], to which the answer redirects. Only
 * that page shows it. A later notice replaces it.
 */
fun HttpSession.setNotice(
    path: String,
    notice: Notice,
) = setAttribute(NOTICE, WaitingNotice(path, notice.message))

/** The [text] says with numbers what the action has done, like the one after an import. */
fun HttpSession.setNotice(
    path: String,
    text: String,
) = setAttribute(NOTICE, WaitingNotice(path, Message(text, MessageKind.SUCCESS)))

/** The notice for the page with the address [path], if one waits for it. It is shown only once. */
fun HttpSession.takeNotice(path: String): Message? {
    val waiting = getAttribute(NOTICE) as WaitingNotice?
    if (waiting?.path != path) return null
    removeAttribute(NOTICE)
    return waiting.message
}
