package sigma.adapter.web

import sigma.application.Aktion
import sigma.application.AngemeldeterBenutzer
import sigma.application.Rechte
import sigma.application.Umfang

/**
 * What the [benutzer] may open from every page. The first entry is the page that appears after the
 * login. Every Rolle has at least one.
 */
fun navigation(benutzer: AngemeldeterBenutzer): List<NavigationEntry> {
    val liste =
        when (Rechte.umfang(benutzer, Aktion.PRUEFUNGSBLOECKE_SEHEN)) {
            Umfang.NEIN -> null
            Umfang.EIGENE -> NavigationEntry(listTitle(onlyOwn = true), LISTE)
            Umfang.JA -> NavigationEntry(listTitle(onlyOwn = false), LISTE)
        }
    val noten =
        NavigationEntry("Meine Noten", NOTEN)
            .takeIf { Rechte.darf(benutzer, Aktion.EIGENE_BEWERTUNGEN_SEHEN) }
    return listOfNotNull(liste, noten)
}
