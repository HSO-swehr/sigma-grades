package sigma.application

import sigma.application.Umfang.EIGENE
import sigma.application.Umfang.JA
import sigma.application.Umfang.NEIN
import sigma.domain.BenutzerRolle
import sigma.domain.Benutzerkennung

/** The rows of the table of permissions (requirements, section 2.2). */
enum class Aktion(
    private val student: Umfang,
    private val pruefer: Umfang,
    private val pruefungsamt: Umfang,
) {
    EIGENE_BEWERTUNGEN_SEHEN(JA, NEIN, NEIN),
    PRUEFUNGSBLOECKE_SEHEN(NEIN, EIGENE, JA),
    BEWERTUNGEN_SEHEN(NEIN, EIGENE, JA),
    HOCHLADEN_UND_ABSCHLIESSEN(NEIN, EIGENE, JA),
    ABSCHLUSS_AUFHEBEN(NEIN, NEIN, JA),
    EINZELNE_BEWERTUNG_AENDERN(NEIN, NEIN, JA),
    GELOESCHTE_BEWERTUNGEN_SEHEN(NEIN, NEIN, JA),
    HISTORIE_SEHEN(NEIN, NEIN, JA),
    STUDENTEN_SUCHEN(NEIN, NEIN, JA),
    KATALOG_BEARBEITEN(NEIN, NEIN, JA),
    ;

    internal fun umfang(rolle: BenutzerRolle): Umfang =
        when (rolle) {
            is BenutzerRolle.Student -> student
            BenutzerRolle.Pruefer -> pruefer
            BenutzerRolle.Pruefungsamt -> pruefungsamt
        }
}

/** The values of the table. [JA] also stands for "alle". */
enum class Umfang {
    NEIN,

    /** Only for a Pruefungsblock to which the Pruefer is assigned. */
    EIGENE,
    JA,
}

/** The only place that decides who may do what (ADR 10). */
object Rechte {
    /** For lists, which contain a selection depending on the result. */
    fun umfang(
        benutzer: AngemeldeterBenutzer,
        aktion: Aktion,
    ): Umfang = aktion.umfang(benutzer.rolle)

    /** [pruefer] are those who are assigned to the affected Pruefungsblock, if there is one. */
    fun darf(
        benutzer: AngemeldeterBenutzer,
        aktion: Aktion,
        pruefer: Set<Benutzerkennung> = emptySet(),
    ): Boolean =
        when (umfang(benutzer, aktion)) {
            NEIN -> false
            EIGENE -> benutzer.kennung in pruefer
            JA -> true
        }
}
