package sigma.adapter.web

import jakarta.servlet.http.HttpSession
import org.springframework.util.MultiValueMap
import sigma.application.AngemeldeterBenutzer
import sigma.application.PruefungsblockSelection
import sigma.application.Rechte
import sigma.domain.Semester
import sigma.domain.StudiengangId

/** The value of the field for the Semester that selects all of them. */
const val ALL_SEMESTERS = "alle"

/** The value of the button that ends the selection. */
const val RESET = "zuruecksetzen"

/** The value of the button that searches for a Studiengang. */
const val SEARCH_STUDIENGAENGE = "suchenStudiengaenge"

/** A name of a Pruefungsblock is not longer either. */
const val MAX_SEARCH_LENGTH = 200

/** The submitted form above the list. Invalid values count as if nothing was selected. */
class PruefungsblockSelectionForm(
    private val parameters: MultiValueMap<String, String>,
) {
    /** The selection, or `null` if it ends. */
    val selection: PruefungsblockSelection? =
        if (value("aktion") == RESET) {
            null
        } else {
            PruefungsblockSelection(
                semester = Semester.of(value("semester")),
                allSemesters = value("semester") == ALL_SEMESTERS,
                studiengang = StudiengangId.of(value("studiengang")),
                onlyWithoutPruefer = value("ohnePruefer").isNotEmpty(),
                search = value("suche").take(MAX_SEARCH_LENGTH),
                studiengangSearch = value("studiengangSuche").take(MAX_SEARCH_LENGTH),
            )
        }

    val searchesStudiengaenge = value("aktion") == SEARCH_STUDIENGAENGE

    private fun value(name: String): String = parameters.getFirst(name).orEmpty()
}

private const val SELECTION = "sigma.selection"
private const val STUDIENGAENGE_SEARCHED = "sigma.studiengaengeSearched"

/**
 * Remembers the [selection] for the list until the Sitzung ends, or forgets it with `null`. It is
 * not part of the address, because that must not contain the search (architecture, section 8.7).
 */
fun HttpSession.setSelection(selection: PruefungsblockSelection?) =
    setAttribute(SELECTION, selection)

/**
 * The remembered selection, if there is one. It has no effect for a Benutzer who must not filter
 * the list any more, because the Rolle is read for every request (ADR 10).
 */
fun HttpSession.selection(benutzer: AngemeldeterBenutzer): PruefungsblockSelection? =
    (getAttribute(SELECTION) as PruefungsblockSelection?)?.takeIf { Rechte.mayFilter(benutzer) }

/**
 * Remembers for the next page of the list whether somebody has just searched for a Studiengang. It
 * is not part of the selection, otherwise every visit would say again that a word was missing.
 */
fun HttpSession.setStudiengaengeSearched(searched: Boolean) =
    setAttribute(STUDIENGAENGE_SEARCHED, searched)

/** Returns it only once. */
fun HttpSession.takeStudiengaengeSearched(): Boolean {
    val searched = getAttribute(STUDIENGAENGE_SEARCHED) == true
    removeAttribute(STUDIENGAENGE_SEARCHED)
    return searched
}

/**
 * Where a page about a Pruefungsblock leads back to: the list with the remembered selection, or
 * without one the list of the [semester], see [listUrl].
 */
fun HttpSession.listUrl(
    benutzer: AngemeldeterBenutzer,
    semester: Semester?,
): String = if (selection(benutzer) != null) LISTE else listUrl(semester)
