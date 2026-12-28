package sigma.application

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import sigma.PRUEFUNGSBLOCK_ID
import sigma.STAMMDATEN
import sigma.TestDatabase
import sigma.adapter.persistence.JooqPruefungsblockQueries
import sigma.adapter.persistence.JooqPruefungsblockRepository
import sigma.adapter.persistence.benutzerdatenbank.JooqBenutzerDirectory
import sigma.domain.ActionOutcome
import sigma.domain.Aenderungsvorgang
import sigma.domain.BenutzerRolle
import sigma.domain.Bewertung
import sigma.domain.BewertungEingetragen
import sigma.domain.BewertungGeaendert
import sigma.domain.BewertungGeloescht
import sigma.domain.EventNummer
import sigma.domain.Matrikelnummer
import sigma.domain.PruefungsblockAbgeschlossen
import sigma.domain.PruefungsblockAngelegt
import sigma.domain.PruefungsblockEvent
import sigma.domain.PruefungsblockFilter
import sigma.domain.PruefungsblockId
import sigma.domain.Semester
import sigma.kennung
import sigma.main.studiengaenge
import sigma.matrikelnummer
import sigma.ports.BenutzerDirectory
import sigma.pruefungsblockId
import sigma.studiengangId
import sigma.studiengangIds
import java.time.Clock
import java.time.LocalDate

private val PRUEFUNGSAMT =
    AngemeldeterBenutzer(kennung("uhoffmann"), "Ute", "Hoffmann", BenutzerRolle.Pruefungsamt)
private val WS_2026 = Semester.of("2026-WS")!!
private val CURRENT = LocalDate.of(2027, 2, 1)
private val BY_HAND = Aenderungsvorgang(kennung("irichter"), BenutzerRolle.Pruefungsamt, "Test")

private val PRUEFER =
    AngemeldeterBenutzer(kennung("tfischer"), "Thomas", "Fischer", BenutzerRolle.Pruefer)
private val STUDENT =
    AngemeldeterBenutzer(
        kennung("amueller"),
        "Anna",
        "Müller",
        BenutzerRolle.Student(matrikelnummer("100001"), null),
    )

/**
 * What the pages of the Pruefungsbloecke ask the Benutzerverzeichnis for, and how the selection of
 * the list applies.
 */
class PruefungsbloeckeTest {
    private val database = TestDatabase().withBenutzer()
    private val repository =
        JooqPruefungsblockRepository(database.asApplication(), Clock.systemUTC())
    private val directory = StudentRequests(JooqBenutzerDirectory(database.asApplication()))
    private val pruefungsbloecke =
        Pruefungsbloecke(
            repository,
            JooqPruefungsblockQueries(database.asApplication()),
            directory,
            studiengaenge(),
            WS_2026,
        )

    @Test
    fun `students are asked for once per page, and only if there are Bewertungen`() {
        store(PruefungsblockAngelegt(STAMMDATEN))
        assertThat(pruefungsbloecke.find(PRUEFUNGSAMT, PRUEFUNGSBLOCK_ID)!!.bewertungen).isEmpty()
        assertThat(directory.requests).isEmpty()

        store(
            BewertungEingetragen(matrikelnummer("100001"), Bewertung.NOTE_1_0),
            BewertungEingetragen(matrikelnummer("999999"), Bewertung.KRANK),
        )
        val bewertungen = pruefungsbloecke.find(PRUEFUNGSAMT, PRUEFUNGSBLOCK_ID)!!.bewertungen

        assertThat(bewertungen).hasSize(2)
        assertThat(directory.requests)
            .containsExactly(setOf(matrikelnummer("100001"), matrikelnummer("999999")))
        // Logs must not contain any of it.
        assertThat("$bewertungen").isEqualTo("[BewertungAnsicht, BewertungAnsicht]")
        // The list shows only the Zustand.
        directory.requests.clear()
        val list = pruefungsbloecke.list(PRUEFUNGSAMT, PruefungsblockSelection())!!
        assertThat(list.pruefungsbloecke).hasSize(1)
        assertThat(directory.requests).isEmpty()
    }

    @Test
    fun `only the Pruefungsamt corrects single Bewertungen, and only after the Abschluss`() {
        val first = matrikelnummer("100001")
        val second = matrikelnummer("100002")

        fun korrigierbar(benutzer: AngemeldeterBenutzer) =
            pruefungsbloecke.find(benutzer, PRUEFUNGSBLOCK_ID)!!.korrigierbar
        store(PruefungsblockAngelegt(STAMMDATEN.copy(pruefer = setOf(PRUEFER.kennung))))
        store(
            BewertungEingetragen(first, Bewertung.NOTE_1_0),
            BewertungEingetragen(second, Bewertung.KRANK),
        )
        assertThat(korrigierbar(PRUEFUNGSAMT)).isEmpty()

        store(PruefungsblockAbgeschlossen(2))
        // Each with the number of its last event. A deleted one is not there any more.
        assertThat(korrigierbar(PRUEFUNGSAMT)).isEqualTo(
            mapOf(
                first to EventNummer(2),
                second to EventNummer(3),
            ),
        )
        store(
            BewertungGeaendert(first, Bewertung.NOTE_1_0, Bewertung.NOTE_1_3),
            BewertungGeloescht(second, Bewertung.KRANK),
        )
        assertThat(korrigierbar(PRUEFUNGSAMT)).isEqualTo(mapOf(first to EventNummer(5)))
        assertThat(korrigierbar(PRUEFER)).isEmpty()
        assertThat(pruefungsbloecke.find(STUDENT, PRUEFUNGSBLOCK_ID)).isNull()
    }

    // ---------- Selection of the list (user story U14) ----------

    @Test
    fun `the Pruefungsamt combines the Semester, the filters and the search`() {
        createExamples()

        val current = list(PRUEFUNGSAMT)
        assertThat(names(current)).containsExactly("Algebra", "Analysis", "Datenbanken")
        assertThat(current.selection.semester).isEqualTo(WS_2026)
        assertThat(current.isFiltered).isFalse()
        assertThat(current.mayFilter).isTrue()
        assertThat(current.studiengaenge?.hits).isNull()

        val everything = list(PRUEFUNGSAMT, PruefungsblockSelection(allSemesters = true))
        assertThat(names(everything))
            .containsExactly("Algebra alt", "Algebra", "Analysis", "Datenbanken")
        assertThat(everything.selection.allSemesters).isTrue()
        assertThat(everything.selection.semester).isNull()
        assertThat(everything.isFiltered).isFalse()

        val filters =
            listOf(
                PruefungsblockSelection(studiengang = studiengangId("WIN-B")) to
                    listOf("Analysis"),
                PruefungsblockSelection(onlyWithoutPruefer = true) to listOf("Datenbanken"),
                PruefungsblockSelection(search = " AN,al ") to listOf("Analysis"),
                PruefungsblockSelection(WS_2026.previous, search = "a") to emptyList(),
                PruefungsblockSelection(allSemesters = true, search = "alg") to
                    listOf("Algebra alt", "Algebra"),
                PruefungsblockSelection(
                    allSemesters = true,
                    studiengang = studiengangId("AI-B"),
                    onlyWithoutPruefer = true,
                    search = "daten",
                ) to listOf("Datenbanken"),
            )
        filters.forEach { (selection, expected) ->
            val found = list(PRUEFUNGSAMT, selection)
            assertThat(names(found)).isEqualTo(expected)
            assertThat(found.isFiltered).isTrue()
        }
    }

    @Test
    fun `values that the list does not offer count as if nothing was selected`() {
        createExamples()

        listOf(WS_2026.next.next, WS_2026.previous.previous).forEach {
            val found = list(PRUEFUNGSAMT, PruefungsblockSelection(it))
            assertThat(found.selection.semester).isEqualTo(WS_2026)
        }
        val unknown = PruefungsblockSelection(studiengang = studiengangId("XYZ"))
        val found = list(PRUEFUNGSAMT, unknown)

        assertThat(names(found)).hasSize(3)
        assertThat(found.selection.studiengang).isNull()
        assertThat(found.isFiltered).isFalse()
    }

    @Test
    fun `a search without a word is no search`() {
        createExamples()

        listOf("", " ", ",", " , ,\t", "\u0000", "\u00a0\u2003").forEach {
            val found = list(PRUEFUNGSAMT, PruefungsblockSelection(search = it))
            assertThat(names(found)).hasSize(3)
            assertThat(found.isFiltered).isFalse()
        }
    }

    @Test
    fun `for a Pruefer nothing but the Semester has an effect`() {
        createExamples()

        val everything =
            PruefungsblockSelection(
                WS_2026.next,
                allSemesters = true,
                studiengang = studiengangId("WIN-B"),
                onlyWithoutPruefer = true,
                search = "nothing",
            )
        val next = list(PRUEFER, everything)
        assertThat(next.selection.semester).isEqualTo(WS_2026.next)

        val current = list(PRUEFER, PruefungsblockSelection(allSemesters = true, search = "x"))
        assertThat(names(current)).containsExactly("Algebra")
        assertThat(current.selection.semester).isEqualTo(WS_2026)

        assertThat(listOf(next, current)).allSatisfy {
            assertThat(it.selection.allSemesters).isFalse()
            assertThat(it.selection.studiengang).isNull()
            assertThat(it.selection.onlyWithoutPruefer).isFalse()
            assertThat(it.selection.search).isEmpty()
            assertThat(it.isFiltered).isFalse()
            assertThat(it.mayFilter).isFalse()
            assertThat(it.studiengaenge).isNull()
        }
    }

    @Test
    fun `a student gets no list, whatever is selected`() {
        createExamples()

        assertThat(pruefungsbloecke.list(STUDENT, PruefungsblockSelection())).isNull()
        val everything = PruefungsblockSelection(allSemesters = true)
        assertThat(pruefungsbloecke.list(STUDENT, everything)).isNull()
    }

    @Test
    fun `the search never appears as text`() {
        val selection = PruefungsblockSelection(search = "Algebra")
        val filter = PruefungsblockFilter(semester = null, words = listOf("Algebra"))

        assertThat("$selection").isEqualTo("PruefungsblockSelection")
        assertThat("$filter").isEqualTo("PruefungsblockFilter")
        assertThat("${list(PRUEFUNGSAMT, selection)}").doesNotContain("Algebra")
    }

    private fun list(
        benutzer: AngemeldeterBenutzer,
        selection: PruefungsblockSelection = PruefungsblockSelection(),
    ) = pruefungsbloecke.list(benutzer, selection)!!

    private fun names(liste: PruefungsblockListe) =
        liste.pruefungsbloecke.map { it.stammdaten.namen.single() }

    /** Three in the current Semester and one that is older than all offered ones. */
    private fun createExamples() {
        fun create(
            number: Int,
            name: String,
            studiengang: String,
            vararg pruefer: String,
        ) = store(
            PruefungsblockAngelegt(
                STAMMDATEN.copy(
                    datum = if (name.endsWith("alt")) LocalDate.of(2019, 1, 15) else CURRENT,
                    namen = listOf(name),
                    pruefer = pruefer.map(::kennung).toSet(),
                    studiengaenge = studiengangIds(studiengang),
                ),
            ),
            id = pruefungsblockId(number),
        )
        create(1, "Algebra", "AI-B", "tfischer")
        create(2, "Analysis", "WIN-B", "sfischer")
        create(3, "Datenbanken", "AI-B")
        create(4, "Algebra alt", "AI-B", "tfischer")
    }

    private fun store(
        vararg events: PruefungsblockEvent,
        id: PruefungsblockId = PRUEFUNGSBLOCK_ID,
    ) {
        val outcome =
            repository.change(id, BY_HAND) { ActionOutcome.Accepted(events.toList()) }
        check(outcome is ActionOutcome.Accepted)
    }
}

/** Remembers the Matrikelnummern of every request for students. */
private class StudentRequests(
    private val directory: BenutzerDirectory,
) : BenutzerDirectory by directory {
    val requests = mutableListOf<Set<Matrikelnummer>>()

    override fun findStudenten(matrikelnummern: Set<Matrikelnummer>) =
        directory.findStudenten(matrikelnummern).also { requests += matrikelnummern }
}
