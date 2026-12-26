package sigma.adapter.persistence

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatIllegalStateException
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import sigma.OTHER_STAMMDATEN
import sigma.STAMMDATEN
import sigma.TestDatabase
import sigma.application.Aktion
import sigma.application.AngemeldeterBenutzer
import sigma.application.Rechte
import sigma.domain.ActionOutcome.Accepted
import sigma.domain.BenutzerRolle
import sigma.domain.Bewertung.NOTE_1_3
import sigma.domain.BewertungEingetragen
import sigma.domain.BewertungGeloescht
import sigma.domain.PruefungsblockAbgeschlossen
import sigma.domain.PruefungsblockAbschlussAufgehoben
import sigma.domain.PruefungsblockAngelegt
import sigma.domain.PruefungsblockEntfernt
import sigma.domain.PruefungsblockEvent
import sigma.domain.PruefungsblockId
import sigma.domain.PruefungsblockScope
import sigma.domain.PruefungsblockStammdaten
import sigma.domain.PruefungsblockStammdatenGeaendert
import sigma.domain.Semester
import sigma.domain.Vorgang
import sigma.domain.ZustandPruefungsblock.ABGESCHLOSSEN
import sigma.domain.ZustandPruefungsblock.BEWERTUNGEN_EINGETRAGEN
import sigma.domain.ZustandPruefungsblock.OHNE_BEWERTUNGEN
import sigma.execute
import sigma.kennung
import sigma.matrikelnummer
import sigma.pruefungsblockId
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime

private val VORGANG = Vorgang(kennung("amt"), BenutzerRolle.Pruefungsamt, "Test")
private val A = matrikelnummer("1111")
private val B = matrikelnummer("2222")
private val WS_2026 = Semester.of("2026-WS")!!
private val SS_2027 = Semester.of("2027-SS")!!

/** The lists read the derived tables with the rights of the application. */
class JooqPruefungsblockQueriesTest {
    private val database = TestDatabase().migrated()
    private val repository =
        JooqPruefungsblockRepository(database.asApplication(), Clock.systemUTC())
    private val queries = JooqPruefungsblockQueries(database.asApplication())

    /** Only `Rechte` creates a scope, so the tests ask it like the application does. */
    private val all = scope("amt", BenutzerRolle.Pruefungsamt)

    @Test
    fun `the scope of the Pruefungsamt returns every Pruefungsblock of the Semester`() {
        assertThat(all).isInstanceOf(PruefungsblockScope.All::class.java)
        create(1, STAMMDATEN)
        create(2, STAMMDATEN.copy(namen = listOf("Ohne Prüfer"), pruefer = emptySet()))
        create(3, OTHER_STAMMDATEN)

        assertThat(ids(all, WS_2026)).containsExactly(1, 2)
        assertThat(ids(all, SS_2027)).containsExactly(3)
        assertThat(ids(all, SS_2027.next)).isEmpty()
        assertThat(ids(all, WS_2026.previous)).isEmpty()
    }

    /** Requirements, section 4.1: the Semester follows from the Datum. */
    @ParameterizedTest
    @CsvSource(
        "2027-02-28, 2026-WS",
        "2027-03-01, 2027-SS",
        "2027-08-31, 2027-SS",
        "2027-09-01, 2027-WS",
        "2028-02-29, 2027-WS",
        "2028-03-01, 2028-SS",
    )
    fun `a Pruefungsblock is in the list of the Semester that contains its Datum`(
        datum: LocalDate,
        expected: String,
    ) {
        create(1, STAMMDATEN.copy(datum = datum))
        val semesters =
            listOf("2026-SS", "2026-WS", "2027-SS", "2027-WS", "2028-SS", "2028-WS")

        assertThat(semesters.filter { ids(all, Semester.of(it)!!).isNotEmpty() })
            .containsExactly(expected)
    }

    @Test
    fun `the scope of a Pruefer returns only the Pruefungsbloecke to which he is assigned`() {
        val pmeier = scope("pmeier", BenutzerRolle.Pruefer)
        assertThat((pmeier as PruefungsblockScope.AssignedTo).pruefer).isEqualTo(kennung("pmeier"))
        // One of several Pruefer, the only one, none, and somebody else.
        create(1, STAMMDATEN)
        create(2, STAMMDATEN.copy(namen = listOf("Allein"), pruefer = setOf(kennung("pmeier"))))
        create(3, STAMMDATEN.copy(namen = listOf("Ohne"), pruefer = emptySet()))
        create(4, STAMMDATEN.copy(namen = listOf("Fremd"), pruefer = setOf(kennung("pmeier2"))))
        // In another Semester.
        create(5, OTHER_STAMMDATEN.copy(pruefer = setOf(kennung("pmeier"))))

        assertThat(ids(pmeier, WS_2026)).containsExactly(2, 1)
        assertThat(ids(pmeier, SS_2027)).containsExactly(5)
        assertThat(ids(scope("amüller", BenutzerRolle.Pruefer), WS_2026)).containsExactly(1)
        assertThat(ids(scope("pmeier2", BenutzerRolle.Pruefer), WS_2026)).containsExactly(4)
        assertThat(ids(scope("pmeie", BenutzerRolle.Pruefer), WS_2026)).isEmpty()
        assertThat(ids(all, WS_2026)).containsExactly(2, 1, 4, 3)
    }

    @Test
    fun `every entry has the Stammdaten and the Zustand that follow from the events`() {
        val eingetragen = BewertungEingetragen(A, NOTE_1_3)
        val geloescht = BewertungGeloescht(A, NOTE_1_3)
        val abgeschlossen = PruefungsblockAbgeschlossen(1)
        val cases =
            listOf(
                emptyList<PruefungsblockEvent>() to OHNE_BEWERTUNGEN,
                listOf(eingetragen) to BEWERTUNGEN_EINGETRAGEN,
                listOf(eingetragen, abgeschlossen) to ABGESCHLOSSEN,
                listOf(eingetragen, abgeschlossen, PruefungsblockAbschlussAufgehoben) to
                    BEWERTUNGEN_EINGETRAGEN,
                // The last Bewertung has been deleted.
                listOf(eingetragen, geloescht) to OHNE_BEWERTUNGEN,
                listOf(eingetragen, BewertungEingetragen(B, NOTE_1_3), geloescht) to
                    BEWERTUNGEN_EINGETRAGEN,
                // Deleted after the Abschluss.
                listOf(eingetragen, abgeschlossen, geloescht) to ABGESCHLOSSEN,
            )
        cases.forEachIndexed { index, (events, _) ->
            // Several names keep their order, which is not the alphabetical one.
            val namen = listOf("Name ${index + 1}", "Algebra")
            create(index + 1, STAMMDATEN.copy(namen = namen), *events.toTypedArray())
        }

        val list = queries.list(all, WS_2026)

        assertThat(list.map { it.zustand }).isEqualTo(cases.map { it.second })
        assertThat(list).hasSize(cases.size).allSatisfy {
            val pruefungsblock = repository.find(it.id)!!
            assertThat(it.stammdaten).isEqualTo(pruefungsblock.stammdaten)
            assertThat(it.zustand).isEqualTo(pruefungsblock.zustand)
        }
        assertThat(list.first().stammdaten.namen).containsExactly("Name 1", "Algebra")
    }

    @Test
    fun `reads Stammdaten without Pruefer and Studiengaenge`() {
        create(1, OTHER_STAMMDATEN)

        assertThat(queries.list(all, SS_2027).single().stammdaten).isEqualTo(OTHER_STAMMDATEN)
    }

    @Test
    fun `the list follows changed Stammdaten and contains no removed Pruefungsblock`() {
        val amueller = scope("amüller", BenutzerRolle.Pruefer)
        val neu = scope("neu", BenutzerRolle.Pruefer)
        create(1, STAMMDATEN)
        assertThat(ids(amueller, WS_2026)).containsExactly(1)
        assertThat(ids(neu, WS_2026)).isEmpty()

        // One Pruefer is replaced by another.
        val replaced = STAMMDATEN.copy(pruefer = setOf(kennung("pmeier"), kennung("neu")))
        change(1, PruefungsblockStammdatenGeaendert(STAMMDATEN, replaced))
        assertThat(ids(amueller, WS_2026)).isEmpty()
        assertThat(ids(neu, WS_2026)).containsExactly(1)

        // Another Datum is another Semester.
        val moved = replaced.copy(datum = LocalDate.of(2027, 7, 8), namen = listOf("Neu"))
        change(1, PruefungsblockStammdatenGeaendert(replaced, moved))
        assertThat(ids(neu, WS_2026)).isEmpty()
        assertThat(queries.list(neu, SS_2027).single().stammdaten).isEqualTo(moved)

        change(1, PruefungsblockEntfernt(moved))
        assertThat(ids(neu, SS_2027)).isEmpty()
        assertThat(ids(all, SS_2027)).isEmpty()
    }

    @Test
    fun `sorts by Datum, Beginn and names like German text`() {
        fun stammdaten(
            datum: Int,
            beginn: Int,
            vararg namen: String,
        ) = STAMMDATEN.copy(
            datum = LocalDate.of(2027, 2, datum),
            beginn = LocalTime.of(beginn, 0),
            namen = namen.toList(),
        )
        val sorted =
            listOf(
                stammdaten(1, 8, "Zoologie"),
                stammdaten(2, 8, "Zoologie"),
                stammdaten(2, 10, "Analysis"),
                stammdaten(2, 10, "Mathematik"),
                stammdaten(2, 10, "Mathematik", "Algebra"),
                // In the order of the bytes, an umlaut would come after all other letters.
                stammdaten(2, 10, "Ökologie"),
                stammdaten(2, 10, "Physik"),
                stammdaten(2, 10, "Zoologie"),
                // The same once more, then the ID decides.
                stammdaten(2, 10, "Zoologie"),
                stammdaten(2, 13, "Analysis"),
                stammdaten(3, 8, "Analysis"),
            )
        // The IDs are in another order, and the last one is created first.
        val numbers = listOf(7, 3, 11, 5, 1, 9, 4, 8, 10, 2, 6)
        numbers.zip(sorted).reversed().forEach { (number, stammdaten) ->
            create(number, stammdaten)
        }

        val list = queries.list(all, WS_2026)

        assertThat(list.map { it.id }).isEqualTo(numbers.map(::pruefungsblockId))
        assertThat(list.map { it.stammdaten }).isEqualTo(sorted)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "UPDATE pruefungsblock_pruefer SET kennung = 'P Meier' WHERE kennung = 'pmeier'",
            "UPDATE pruefungsblock_pruefer SET kennung = 'PMEIER' WHERE kennung = 'pmeier'",
            "UPDATE pruefungsblock_studiengang SET studiengang = studiengang || '3'",
            "UPDATE pruefungsblock SET namen = '{}'",
            "UPDATE pruefungsblock SET namen = '{Informatik 1,NULL}'",
            "UPDATE pruefungsblock SET beginn = '08:00:30'",
        ],
    )
    fun `an invalid value in the derived tables is an error that reveals no names`(sql: String) {
        create(1, STAMMDATEN)
        execute(database.asApplication(), sql)

        assertThatIllegalStateException()
            .isThrownBy { queries.list(all, WS_2026) }
            .withMessageStartingWith("Pruefungsblock ${pruefungsblockId(1)} in the derived tables")
            .satisfies({
                assertThat(it.stackTraceToString())
                    .doesNotContain("Informatik", "pmeier", "PMEIER", "P Meier", "AI-B")
            })
    }

    @Test
    fun `a summary shows only its ID as text`() {
        create(1, STAMMDATEN)

        assertThat(queries.list(all, WS_2026).single())
            .hasToString("PruefungsblockSummary(${pruefungsblockId(1)})")
    }

    private fun scope(
        kennung: String,
        rolle: BenutzerRolle,
    ): PruefungsblockScope {
        val benutzer = AngemeldeterBenutzer(kennung(kennung), "Vera", "Beispiel", rolle)
        return Rechte.scope(benutzer, Aktion.PRUEFUNGSBLOECKE_SEHEN)!!
    }

    /** The numbers of [create] in the order of the list. */
    private fun ids(
        scope: PruefungsblockScope,
        semester: Semester,
    ): List<Int> = queries.list(scope, semester).map { number(it.id) }

    /** The opposite of [pruefungsblockId]. */
    private fun number(id: PruefungsblockId): Int = id.value.leastSignificantBits.toInt()

    private fun create(
        number: Int,
        stammdaten: PruefungsblockStammdaten,
        vararg events: PruefungsblockEvent,
    ): PruefungsblockId {
        change(number, PruefungsblockAngelegt(stammdaten), *events)
        return pruefungsblockId(number)
    }

    private fun change(
        number: Int,
        vararg events: PruefungsblockEvent,
    ) {
        val outcome =
            repository.change(pruefungsblockId(number), VORGANG) { Accepted(events.toList()) }
        check(outcome is Accepted)
    }
}
