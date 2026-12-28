package sigma.adapter.web

import org.springframework.web.util.UriUtils
import sigma.application.SearchResult
import sigma.application.StudentUebersicht
import sigma.domain.Benutzerkennung

/** The search for students (user story U17). */
const val STUDENTEN = "/studenten"

/** What the search is called, as its heading and as the link to it. */
const val STUDENTEN_TITLE = "Studierende"

private const val UNKNOWN = "nicht bekannt"

/**
 * The address of the Uebersicht of a student. It contains nothing but the Kennung, which logs may
 * contain as well (architecture, section 8.7).
 */
val Benutzerkennung.uebersichtUrl: String
    get() = "$STUDENTEN/${UriUtils.encode(value, Charsets.UTF_8)}"

/** The caption of the table with the hits, which are at least one. */
val SearchResult.caption: String
    get() =
        if (hasMore) {
            "Die ersten ${found.size} Treffer, es gibt noch mehr. " +
                "Bitte geben Sie weitere Suchbegriffe ein."
        } else {
            "Treffer: ${found.size}"
        }

/** With the name, or only the ID if the Studiengang is not in the list any more. */
val StudentUebersicht.studiengangText: String
    get() = studiengang?.text ?: studium?.studiengang?.value ?: UNKNOWN

val StudentUebersicht.fachsemesterText: String
    get() = studium?.fachsemester?.toString() ?: UNKNOWN
