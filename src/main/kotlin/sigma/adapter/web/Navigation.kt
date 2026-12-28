package sigma.adapter.web

import sigma.application.Aktion
import sigma.application.AngemeldeterBenutzer
import sigma.application.Rechte
import sigma.application.Umfang
import sigma.domain.PruefungsblockId
import sigma.domain.PruefungsblockStammdaten

/**
 * What the [benutzer] may open from every page. The first entry is the page that appears after the
 * login. Every Rolle has at least one.
 */
fun navigation(benutzer: AngemeldeterBenutzer): List<NavigationEntry> {
    val liste = listTitle(benutzer)?.let { NavigationEntry(it, LISTE) }
    val studenten =
        NavigationEntry(STUDENTEN_TITLE, STUDENTEN)
            .takeIf { Rechte.darf(benutzer, Aktion.STUDENTEN_SUCHEN) }
    val noten =
        NavigationEntry("Meine Noten", NOTEN)
            .takeIf { Rechte.darf(benutzer, Aktion.EIGENE_BEWERTUNGEN_SEHEN) }
    return listOfNotNull(liste, studenten, noten)
}

/** The link from a page below the list back to the list with the address [url]. */
fun backToList(
    benutzer: AngemeldeterBenutzer,
    url: String = LISTE,
) = BackLink(checkNotNull(listTitle(benutzer)), url)

/** The link from a page about a single Pruefungsblock back to the Pruefungsblock itself. */
fun backToPruefungsblock(
    id: PruefungsblockId,
    stammdaten: PruefungsblockStammdaten,
) = BackLink(stammdaten.title, id.url)

/** What the list is called for the [benutzer], or `null` if he has none. */
private fun listTitle(benutzer: AngemeldeterBenutzer): String? =
    when (Rechte.umfang(benutzer, Aktion.PRUEFUNGSBLOECKE_SEHEN)) {
        Umfang.NEIN -> null
        Umfang.EIGENE -> listTitle(onlyOwn = true)
        Umfang.JA -> listTitle(onlyOwn = false)
    }
