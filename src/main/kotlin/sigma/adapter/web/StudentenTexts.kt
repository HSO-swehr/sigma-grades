package sigma.adapter.web

import org.springframework.web.util.UriUtils
import sigma.application.SearchResult
import sigma.application.StudentUebersicht
import sigma.domain.Benutzerkennung
import java.util.Base64

/** The search for students (user story U17). */
const val STUDENTEN = "/studenten"

/** What the search is called, as its heading and as the link to it. */
const val STUDENTEN_TITLE = "Studierende"

private const val UNKNOWN = "nicht bekannt"

/** Marks a Kennung in an address that is written in Base64. */
private const val BASE64 = "~"

/**
 * What does not arrive as a part of a path, even with a percent encoding: the server rejects these
 * characters, and a browser resolves one or two dots.
 */
private val NOT_IN_PATH = Regex(".*[%/;\\\\].*|\\.\\.?|$BASE64.*")

/**
 * The address of the Uebersicht of a student. It contains nothing but the Kennung, which logs may
 * contain as well (architecture, section 8.7). [kennungInPath] reads it.
 */
val Benutzerkennung.uebersichtUrl: String
    get() {
        val part =
            if (NOT_IN_PATH.matches(value)) {
                val encoder = Base64.getUrlEncoder().withoutPadding()
                BASE64 + encoder.encodeToString(value.toByteArray())
            } else {
                UriUtils.encode(value, Charsets.UTF_8)
            }
        return "$STUDENTEN/$part"
    }

/** The Kennung in the last [part] of an [uebersichtUrl], or `null` if it is none. */
fun kennungInPath(part: String): Benutzerkennung? {
    if (!part.startsWith(BASE64)) return Benutzerkennung.of(part)
    return try {
        Benutzerkennung.of(String(Base64.getUrlDecoder().decode(part.removePrefix(BASE64))))
    } catch (_: IllegalArgumentException) {
        null
    }
}

/** The caption of the table with the hits, which are at least one. */
val SearchResult<*>.caption: String
    get() =
        if (hasMore) {
            "Die ersten ${found.size} Treffer, es gibt noch mehr. " +
                "Bitte geben Sie weitere Suchbegriffe ein."
        } else {
            "Treffer: ${found.size}"
        }

/** With the name, or only the ID if the Studiengang is not in the list any more. */
val StudentUebersicht.studiengangText: String
    get() = studiengang?.text ?: kohorte?.studiengang?.value ?: UNKNOWN

val StudentUebersicht.fachsemesterText: String
    get() = kohorte?.fachsemester?.toString() ?: UNKNOWN
