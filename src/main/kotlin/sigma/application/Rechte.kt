package sigma.application

import sigma.application.Umfang.EIGENE
import sigma.application.Umfang.JA
import sigma.application.Umfang.NEIN
import sigma.domain.BenutzerRolle
import sigma.domain.Benutzerkennung
import sigma.domain.CreatesScope
import sigma.domain.EigeneBewertungenScope
import sigma.domain.PruefungsblockScope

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
    ALLE_BEWERTUNGEN_LOESCHEN(NEIN, EIGENE, JA),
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
    /** The cell of the table. Lists get their Pruefungsbloecke with [scope]. */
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

    /**
     * Which Pruefungsbloecke a list for the [aktion] may contain, or `null` if there is no such
     * list for the Benutzer. Nothing else creates a scope, so every query for a list depends on
     * this decision.
     */
    @OptIn(CreatesScope::class)
    fun scope(
        benutzer: AngemeldeterBenutzer,
        aktion: Aktion,
    ): PruefungsblockScope? =
        // A "ja" for students means their own Bewertungen and never whole Pruefungsbloecke.
        if (benutzer.rolle is BenutzerRolle.Student) {
            null
        } else {
            when (umfang(benutzer, aktion)) {
                NEIN -> null
                EIGENE -> PruefungsblockScope.AssignedTo(benutzer.kennung)
                JA -> PruefungsblockScope.All()
            }
        }

    /**
     * Whether the Benutzer may filter and search the list of the Pruefungsbloecke: only if it
     * contains all of them (user story U14).
     */
    fun mayFilter(benutzer: AngemeldeterBenutzer): Boolean =
        umfang(benutzer, Aktion.PRUEFUNGSBLOECKE_SEHEN) == JA

    /**
     * Whose Bewertungen a student may see: only the own ones. `null` for every other Rolle. The
     * Matrikelnummer is the one of the [benutzer], so it never comes from a request (architecture,
     * section 8.5). Like [scope], this is the only place that creates it.
     */
    @OptIn(CreatesScope::class)
    fun eigeneBewertungen(benutzer: AngemeldeterBenutzer): EigeneBewertungenScope? =
        benutzer.matrikelnummer
            ?.takeIf { darf(benutzer, Aktion.EIGENE_BEWERTUNGEN_SEHEN) }
            ?.let(::EigeneBewertungenScope)
}
