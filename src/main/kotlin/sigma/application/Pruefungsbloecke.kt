package sigma.application

import sigma.domain.Benutzer
import sigma.domain.Benutzerkennung
import sigma.domain.EventNummer
import sigma.domain.Matrikelnummer
import sigma.domain.PruefungsblockBewertungen
import sigma.domain.PruefungsblockFilter
import sigma.domain.PruefungsblockId
import sigma.domain.PruefungsblockScope
import sigma.domain.PruefungsblockStammdaten
import sigma.domain.Semester
import sigma.domain.Studiengang
import sigma.domain.StudiengangId
import sigma.domain.ZustandPruefungsblock
import sigma.ports.BenutzerDirectory
import sigma.ports.PruefungsblockQueries
import sigma.ports.PruefungsblockRepository
import sigma.ports.StudiengangDirectory
import java.time.LocalDate

/** Shows Pruefungsbloecke with their Zustand. */
class Pruefungsbloecke(
    private val repository: PruefungsblockRepository,
    private val queries: PruefungsblockQueries,
    private val directory: BenutzerDirectory,
    private val studiengaenge: StudiengangDirectory,
    private val currentSemester: Semester,
) {
    /** The Semester that the lists offer (requirements, section 4.5). */
    private val semesters =
        listOf(currentSemester.previous, currentSemester, currentSemester.next)

    /**
     * The Pruefungsbloecke that the Benutzer may see and has selected. Returns `null` if the
     * Benutzer has no list.
     */
    fun list(
        benutzer: AngemeldeterBenutzer,
        selection: PruefungsblockSelection,
    ): PruefungsblockListe? {
        val scope = Rechte.scope(benutzer, Aktion.PRUEFUNGSBLOECKE_SEHEN) ?: return null
        val mayFilter = Rechte.mayFilter(benutzer)
        val applied = applied(selection, mayFilter)
        val words = words(applied.search)
        val filter =
            PruefungsblockFilter(
                applied.semester,
                applied.studiengang,
                applied.onlyWithoutPruefer,
                words,
            )
        val found = queries.list(scope, filter)
        // One question for all of them, because the Pruefungsamt sees hundreds.
        val pruefer = directory.findMany(found.flatMap { it.stammdaten.pruefer }.toSet())
        return PruefungsblockListe(
            semesters = semesters,
            currentSemester = currentSemester,
            studiengaenge = if (mayFilter) studiengangAuswahl(applied) else null,
            selection = applied,
            isFiltered =
                applied.studiengang != null || applied.onlyWithoutPruefer || words.isNotEmpty(),
            mayFilter = mayFilter,
            onlyOwn = scope is PruefungsblockScope.AssignedTo,
            pruefungsbloecke =
                found.map { ansicht(it.id, it.stammdaten, it.zustand, pruefer::get) },
        )
    }

    /**
     * What the list really uses of the [selection]. A Semester that is not offered counts as the
     * current one, and an unknown Studiengang as none. Without [mayFilter] only the Semester
     * counts, so a selection that is left from a former Rolle has no effect.
     */
    private fun applied(
        selection: PruefungsblockSelection,
        mayFilter: Boolean,
    ): PruefungsblockSelection {
        val offered = selection.semester?.takeIf { it in semesters } ?: currentSemester
        return if (mayFilter) {
            PruefungsblockSelection(
                semester = offered.takeUnless { selection.allSemesters },
                allSemesters = selection.allSemesters,
                studiengang = selection.studiengang?.takeIf { studiengaenge.find(it) != null },
                onlyWithoutPruefer = selection.onlyWithoutPruefer,
                search = selection.search,
                studiengangSearch = selection.studiengangSearch,
            )
        } else {
            PruefungsblockSelection(offered)
        }
    }

    /** The Studiengang of the list and the hits of the search for others. */
    private fun studiengangAuswahl(selection: PruefungsblockSelection) =
        StudiengangAuswahl(
            selected = selection.studiengang?.let(studiengaenge::find),
            searched = selection.studiengangSearch,
            hits =
                search(selection.studiengangSearch) { words, limit ->
                    studiengaenge.search(words, without = emptySet(), limit)
                },
        )

    /**
     * A single Pruefungsblock with its Bewertungen. Returns `null` if it does not exist or the
     * Benutzer must not see it. Nobody can tell the difference (architecture, section 8.5).
     */
    fun find(
        benutzer: AngemeldeterBenutzer,
        id: PruefungsblockId,
    ): PruefungsblockDetails? {
        val pruefungsblock = repository.find(id) ?: return null
        val stammdaten = pruefungsblock.stammdaten
        if (!Rechte.darf(benutzer, Aktion.PRUEFUNGSBLOECKE_SEHEN, stammdaten.pruefer)) return null
        val seesBewertungen = Rechte.darf(benutzer, Aktion.BEWERTUNGEN_SEHEN, stammdaten.pruefer)
        val corrects =
            pruefungsblock.abgeschlossen &&
                Rechte.darf(benutzer, Aktion.EINZELNE_BEWERTUNG_AENDERN, stammdaten.pruefer)
        return PruefungsblockDetails(
            ansicht(id, stammdaten, pruefungsblock.zustand, directory::find),
            pruefungsblock.letzteEventNummer,
            if (seesBewertungen) bewertungen(pruefungsblock) else emptyList(),
            if (corrects) {
                pruefungsblock.bewertungen.mapValues { it.value.letzteEventNummer }
            } else {
                emptyMap()
            },
        )
    }

    /** One question for all students of the Pruefungsblock. */
    private fun bewertungen(pruefungsblock: PruefungsblockBewertungen): List<BewertungAnsicht> {
        val werte = pruefungsblock.werte
        return if (werte.isEmpty()) {
            emptyList()
        } else {
            ansichten(werte, directory.findStudenten(werte.keys))
        }
    }

    /**
     * The offered Semester whose list contains a Pruefungsblock with this [datum], or `null` if
     * no list does. It says to which list a page about such a Pruefungsblock leads.
     */
    fun semesterOf(datum: LocalDate): Semester? = semesters.find { datum in it }

    private fun ansicht(
        id: PruefungsblockId,
        stammdaten: PruefungsblockStammdaten,
        zustand: ZustandPruefungsblock,
        findPruefer: (Benutzerkennung) -> Benutzer?,
    ) = PruefungsblockAnsicht(
        id,
        stammdaten,
        zustand,
        stammdaten.pruefer.associateWith(findPruefer),
        stammdaten.studiengaenge.associateWith(studiengaenge::find),
        semesterOf(stammdaten.datum),
    )
}

class PruefungsblockAnsicht(
    val id: PruefungsblockId,
    val stammdaten: PruefungsblockStammdaten,
    val zustand: ZustandPruefungsblock,
    /** With `null` for those who are missing in the Benutzerverzeichnis. */
    val pruefer: Map<Benutzerkennung, Benutzer?>,
    /** With `null` for those who are not in the list any more. */
    val studiengaenge: Map<StudiengangId, Studiengang?>,
    /** The Semester whose list contains it. `null` if no offered Semester contains its Datum. */
    val semester: Semester?,
)

/**
 * What the page of a single Pruefungsblock shows. All of it is the state with the [version], which
 * an Abschluss names (ADR 7).
 */
class PruefungsblockDetails(
    val pruefungsblock: PruefungsblockAnsicht,
    val version: EventNummer,
    /** The valid ones by name. Empty if the Benutzer must not see them. */
    val bewertungen: List<BewertungAnsicht>,
    /**
     * The valid ones that the Benutzer can correct now, each with the number of its last event.
     * They are none before the Abschluss (user story U15).
     */
    val korrigierbar: Map<Matrikelnummer, EventNummer>,
)

/** What somebody has selected for the list, also with values that the list does not offer. */
class PruefungsblockSelection(
    /** `null` for the current one, or for all if [allSemesters] is set. */
    val semester: Semester? = null,
    val allSemesters: Boolean = false,
    val studiengang: StudiengangId? = null,
    /** Only those to which nobody is assigned. */
    val onlyWithoutPruefer: Boolean = false,
    /** Every word of it occurs in one of the names. */
    val search: String = "",
    /** Every word of it occurs in the name or the ID of a Studiengang that the list offers. */
    val studiengangSearch: String = "",
) {
    /** Logs must not contain what somebody searches for (architecture, section 8.11). */
    override fun toString() = "PruefungsblockSelection"
}

/** The Studiengang that the list is restricted to, and the hits of the search for others. */
class StudiengangAuswahl(
    /** `null` if the list is not restricted to one. */
    val selected: Studiengang?,
    /** The text of the search, which is empty if there is none. */
    val searched: String,
    /** `null` without a search. */
    val hits: SearchResult<Studiengang>?,
)

/** The selected Pruefungsbloecke, by Datum, Beginn and names. */
class PruefungsblockListe(
    /** Those that can be selected. */
    val semesters: List<Semester>,
    val currentSemester: Semester,
    /** The Studiengang that is selected, and the hits of its search. `null` without [mayFilter]. */
    val studiengaenge: StudiengangAuswahl?,
    /** As it was applied. Its Semester is only `null` if the list contains all of them. */
    val selection: PruefungsblockSelection,
    /** Whether a Studiengang, the missing Pruefer or a word restricts the list. */
    val isFiltered: Boolean,
    /** Whether the Benutzer may select more than one of the [semesters]. */
    val mayFilter: Boolean,
    /** Whether the list only contains the Pruefungsbloecke to which the Benutzer is assigned. */
    val onlyOwn: Boolean,
    val pruefungsbloecke: List<PruefungsblockAnsicht>,
)
