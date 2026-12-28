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
import sigma.domain.Aenderungsvorgang
import sigma.domain.BenutzerRolle
import sigma.domain.Bewertung
import sigma.domain.Bewertung.KRANK
import sigma.domain.Bewertung.NOTE_1_3
import sigma.domain.Bewertung.NOTE_2_7
import sigma.domain.Bewertung.NOTE_5_0
import sigma.domain.BewertungEingetragen
import sigma.domain.BewertungGeaendert
import sigma.domain.BewertungGeloescht
import sigma.domain.EigeneBewertung
import sigma.domain.Matrikelnummer
import sigma.domain.PruefungsblockAbgeschlossen
import sigma.domain.PruefungsblockAbschlussAufgehoben
import sigma.domain.PruefungsblockAngelegt
import sigma.domain.PruefungsblockEntfernt
import sigma.domain.PruefungsblockEvent
import sigma.domain.PruefungsblockFilter
import sigma.domain.PruefungsblockId
import sigma.domain.PruefungsblockScope
import sigma.domain.PruefungsblockStammdaten
import sigma.domain.PruefungsblockStammdatenGeaendert
import sigma.domain.Semester
import sigma.domain.StudentBewertung
import sigma.domain.ZustandPruefungsblock
import sigma.domain.ZustandPruefungsblock.ABGESCHLOSSEN
import sigma.domain.ZustandPruefungsblock.BEWERTUNGEN_EINGETRAGEN
import sigma.domain.ZustandPruefungsblock.OHNE_BEWERTUNGEN
import sigma.execute
import sigma.kennung
import sigma.matrikelnummer
import sigma.pruefungsblockId
import sigma.recalculateDerivedTables
import sigma.studiengangId
import sigma.studiengangIds
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime

private val VORGANG = Aenderungsvorgang(kennung("amt"), BenutzerRolle.Pruefungsamt, "Test")
private val A = matrikelnummer("1111")
private val B = matrikelnummer("2222")
private val WS_2026 = Semester.of("2026-WS")!!
private val SS_2027 = Semester.of("2027-SS")!!

/** The message about a Bewertung that the Art of its Pruefungsblock does not allow. */
private const val OTHER_ART = "The Art der Bewertung does not allow the value"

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

        val list = list(all, WS_2026)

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

        assertThat(list(all, SS_2027).single().stammdaten).isEqualTo(OTHER_STAMMDATEN)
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
        assertThat(list(neu, SS_2027).single().stammdaten).isEqualTo(moved)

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

        val list = list(all, WS_2026)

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
            .isThrownBy { list(all, WS_2026) }
            .withMessageStartingWith("Pruefungsblock ${pruefungsblockId(1)} in the derived tables")
            .satisfies({
                assertThat(it.stackTraceToString())
                    .doesNotContain("Informatik", "pmeier", "PMEIER", "P Meier", "AI-B")
            })
    }

    @Test
    fun `a summary shows only its ID as text`() {
        create(1, STAMMDATEN)

        assertThat(list(all, WS_2026).single())
            .hasToString("PruefungsblockSummary(${pruefungsblockId(1)})")
    }

    // ---------- Filters and search (user story U14) ----------

    @Test
    fun `without a Semester the list contains every Datum, sorted like before`() {
        fun stammdaten(
            datum: String,
            beginn: Int,
            name: String,
        ) = STAMMDATEN.copy(
            datum = LocalDate.parse(datum),
            beginn = LocalTime.of(beginn, 0),
            namen = listOf(name),
        )
        // The first and the last Datum that somebody can enter.
        create(5, stammdaten("1000-01-01", 8, "Zoologie"))
        create(3, stammdaten("2019-01-15", 13, "Analysis"))
        create(4, stammdaten("2027-02-01", 8, "Zoologie"))
        create(1, stammdaten("2027-02-01", 10, "Mathematik"))
        create(6, stammdaten("2027-02-01", 10, "Ökologie"))
        create(2, stammdaten("9999-12-31", 8, "Analysis"))

        assertThat(ids(all, PruefungsblockFilter(semester = null)))
            .containsExactly(5, 3, 4, 1, 6, 2)
    }

    @Test
    fun `filters by one of the Studiengaenge`() {
        create(1, STAMMDATEN.copy(namen = listOf("A"), studiengaenge = studiengangIds("AI-B")))
        create(2, STAMMDATEN.copy(namen = listOf("B"), studiengaenge = studiengangIds("AI-BX")))
        val several = studiengangIds("WIN-B", "AI-B")
        create(3, STAMMDATEN.copy(namen = listOf("C"), studiengaenge = several))
        create(4, STAMMDATEN.copy(namen = listOf("D"), studiengaenge = emptySet()))

        fun found(studiengang: String) =
            ids(all, PruefungsblockFilter(WS_2026, studiengang = studiengangId(studiengang)))

        // One ID can be the beginning of another.
        assertThat(found("AI-B")).containsExactly(1, 3)
        assertThat(found("AI-BX")).containsExactly(2)
        assertThat(found("WIN-B")).containsExactly(3)
        assertThat(found("AI")).isEmpty()
        assertThat(found("ai-b")).isEmpty()
    }

    @Test
    fun `filters by missing Pruefer`() {
        create(1, STAMMDATEN.copy(namen = listOf("A"), pruefer = emptySet()))
        create(2, STAMMDATEN.copy(namen = listOf("B"), pruefer = setOf(kennung("pmeier"))))
        create(3, STAMMDATEN)
        // Nobody asks the Benutzerverzeichnis, so somebody who has left counts, too.
        create(4, STAMMDATEN.copy(namen = listOf("D"), pruefer = setOf(kennung("nobody"))))

        val filter = PruefungsblockFilter(WS_2026, onlyWithoutPruefer = true)

        assertThat(ids(all, filter)).containsExactly(1)
        // Whoever only sees the own ones never gets one without Pruefer.
        assertThat(ids(scope("pmeier", BenutzerRolle.Pruefer), filter)).isEmpty()
    }

    /** The words are separated by a space here, the names by a semicolon. */
    @ParameterizedTest
    @CsvSource(
        "daten, 'Datenbanksysteme 1;Datenbanken', true",
        "BANKSYS, 'Datenbanksysteme 1', true",
        "datenbanken, 'Datenbanksysteme 1;Datenbanken', true",
        "'1 daten', 'Datenbanksysteme 1', true",
        "'2 daten', 'Datenbanksysteme 1', false",
        // Each word in another name.
        "'system bank', 'Betriebssysteme;Datenbanken', true",
        "ökologie, ÖKOLOGIE, true",
        "ÜBUNG, 'Einführung mit übung', true",
        "okologie, Ökologie, false",
        // Not across the end of a name.
        "analysisalgebra, 'Analysis;Algebra', false",
        // Characters that mean something to the database.
        "100%, '100% Informatik', true",
        "100%, '100 Informatik', false",
        "%, Informatik, false",
        "_, Informatik, false",
        "a_b, 'Modul A_B', true",
        "a_b, 'Modul AxB', false",
        "\\, 'Modul A\\B', true",
        "\\, 'Modul AB', false",
        "!, 'Los geht es!', true",
        "!, Informatik, false",
        "n's, 'Newton''s Physik', true",
        "chemie, Informatik, false",
    )
    fun `every word must occur in the names`(
        words: String,
        namen: String,
        isFound: Boolean,
    ) {
        create(1, STAMMDATEN.copy(namen = namen.split(";")))

        val filter = PruefungsblockFilter(WS_2026, words = words.split(" "))

        assertThat(ids(all, filter)).hasSize(if (isFound) 1 else 0)
    }

    @Test
    fun `searches in nothing but the names`() {
        create(1, STAMMDATEN)

        listOf("pmeier", "2027", "08", "AI-B", "benotet", "ohne").forEach {
            assertThat(ids(all, PruefungsblockFilter(null, words = listOf(it)))).isEmpty()
        }
    }

    @Test
    fun `all filters and the scope apply together`() {
        val base =
            STAMMDATEN.copy(
                namen = listOf("Algebra"),
                pruefer = emptySet(),
                studiengaenge = studiengangIds("AI-B"),
            )
        create(1, base)
        create(2, base.copy(datum = LocalDate.of(2027, 7, 8)))
        create(3, base.copy(studiengaenge = studiengangIds("WIN-B")))
        create(4, base.copy(pruefer = setOf(kennung("pmeier"))))
        create(5, base.copy(namen = listOf("Analysis")))
        create(6, base.copy(pruefer = setOf(kennung("pmeier"), kennung("neu"))))

        fun filter(onlyWithoutPruefer: Boolean) =
            PruefungsblockFilter(
                WS_2026,
                studiengangId("AI-B"),
                onlyWithoutPruefer,
                listOf("alg"),
            )

        assertThat(ids(all, filter(onlyWithoutPruefer = true))).containsExactly(1)
        assertThat(ids(all, filter(onlyWithoutPruefer = false))).containsExactly(1, 4, 6)
        // Also a filter never leaves the scope.
        val neu = scope("neu", BenutzerRolle.Pruefer)
        assertThat(ids(neu, filter(onlyWithoutPruefer = false))).containsExactly(6)
        assertThat(ids(neu, filter(onlyWithoutPruefer = true))).isEmpty()
        assertThat(ids(neu, PruefungsblockFilter(semester = null))).containsExactly(6)
    }

    @Test
    fun `no filter finds a removed Pruefungsblock`() {
        val stammdaten = STAMMDATEN.copy(namen = listOf("Algebra"), pruefer = emptySet())
        create(1, stammdaten)
        val filters =
            listOf(
                PruefungsblockFilter(semester = null),
                PruefungsblockFilter(null, studiengang = studiengangId("AI-B")),
                PruefungsblockFilter(null, onlyWithoutPruefer = true),
                PruefungsblockFilter(null, words = listOf("algebra")),
            )
        assertThat(filters).allSatisfy { assertThat(ids(all, it)).containsExactly(1) }

        change(1, PruefungsblockEntfernt(stammdaten))

        assertThat(filters).allSatisfy { assertThat(ids(all, it)).isEmpty() }
    }

    // ---------- The own Bewertungen of a student (user story U11) ----------

    @Test
    fun `a student gets the own Bewertung after the Abschluss and nothing before`() {
        create(1, STAMMDATEN, BewertungEingetragen(A, NOTE_1_3), BewertungEingetragen(B, KRANK))
        assertThat(eigene(A)).isEmpty()
        assertThat(eigene(B)).isEmpty()

        change(1, PruefungsblockAbgeschlossen(2))

        // All names, in the order of the input.
        val namen = listOf("Einführung in die Informatik", "Informatik 1")
        val datum = LocalDate.of(2027, 2, 1)
        assertThat(eigene(A)).containsExactly(EigeneBewertung(namen, datum, NOTE_1_3))
        assertThat(eigene(B)).containsExactly(EigeneBewertung(namen, datum, KRANK))
        // Nobody else, also not with a similar Matrikelnummer.
        listOf("111", "11111", "3333").forEach {
            assertThat(eigene(matrikelnummer(it))).describedAs(it).isEmpty()
        }
        // The other Pruefungsbloecke of the same student do not become visible.
        create(2, OTHER_STAMMDATEN, BewertungEingetragen(A, Bewertung.BESTANDEN))
        assertThat(eigene(A)).hasSize(1)
    }

    @Test
    fun `the own Bewertungen follow every later event`() {
        create(1, STAMMDATEN, BewertungEingetragen(A, NOTE_1_3), BewertungEingetragen(B, KRANK))
        change(1, PruefungsblockAbgeschlossen(2))

        fun assertSeen(
            ofA: Bewertung?,
            ofB: Bewertung?,
        ) {
            repeat(2) {
                assertThat(eigene(A).map { it.bewertung }).isEqualTo(listOfNotNull(ofA))
                assertThat(eigene(B).map { it.bewertung }).isEqualTo(listOfNotNull(ofB))
                // The second time from tables that were calculated again.
                database.recalculateDerivedTables()
            }
        }
        assertSeen(NOTE_1_3, KRANK)

        change(1, BewertungGeaendert(A, NOTE_1_3, NOTE_2_7))
        assertSeen(NOTE_2_7, KRANK)

        change(1, BewertungGeloescht(A, NOTE_2_7))
        assertSeen(null, KRANK)

        change(1, PruefungsblockAbschlussAufgehoben)
        assertSeen(null, null)

        change(1, BewertungEingetragen(A, NOTE_5_0), BewertungGeaendert(B, KRANK, NOTE_1_3))
        assertSeen(null, null)

        change(1, PruefungsblockAbgeschlossen(2))
        assertSeen(NOTE_5_0, NOTE_1_3)
    }

    @Test
    fun `sorts the own Bewertungen by Datum, Beginn and names, over all Semester`() {
        fun stammdaten(
            datum: String,
            beginn: Int,
            vararg namen: String,
        ) = STAMMDATEN.copy(
            datum = LocalDate.parse(datum),
            beginn = LocalTime.of(beginn, 0),
            namen = namen.toList(),
        )
        val sorted =
            listOf(
                // The first and the last Datum that somebody can enter.
                stammdaten("1000-01-01", 8, "Zoologie"),
                stammdaten("2026-02-02", 8, "Zoologie"),
                stammdaten("2027-02-01", 8, "Zoologie"),
                stammdaten("2027-02-01", 10, "Mathematik"),
                stammdaten("2027-02-01", 10, "Mathematik", "Algebra"),
                stammdaten("2027-02-01", 10, "Ökologie"),
                stammdaten("2027-02-01", 10, "Physik"),
                stammdaten("2027-07-08", 8, "Analysis"),
                stammdaten("9999-12-31", 8, "Analysis"),
            )
        listOf(4, 9, 2, 7, 1, 8, 3, 6, 5).forEach { number ->
            val events = arrayOf(BewertungEingetragen(A, KRANK), PruefungsblockAbgeschlossen(1))
            create(number, sorted[number - 1], *events)
        }

        assertThat(eigene(A))
            .isEqualTo(sorted.map { EigeneBewertung(it.namen, it.datum, KRANK) })
    }

    @Test
    fun `reads every Bewertung`() {
        Bewertung.entries.forEachIndexed { index, bewertung ->
            create(
                index + 1,
                STAMMDATEN.copy(namen = listOf("Name $index"), art = bewertung.arten.first()),
                BewertungEingetragen(A, bewertung),
                PruefungsblockAbgeschlossen(1),
            )
        }

        assertThat(eigene(A).associate { it.namen.single() to it.bewertung })
            .isEqualTo(Bewertung.entries.associateBy { "Name ${it.ordinal}" })
    }

    @ParameterizedTest
    @CsvSource(
        "UPDATE bewertung SET bewertung = '1,4' | Invalid Bewertung",
        "UPDATE bewertung SET bewertung = 'Krank' | Invalid Bewertung",
        // The Pruefungsblock is benotet (requirements, section 5).
        "UPDATE bewertung SET bewertung = 'bestanden' | $OTHER_ART",
        "UPDATE bewertung SET bewertung = '1,3'; " +
            "UPDATE pruefungsblock SET art = 'unbenotet' | $OTHER_ART",
        "UPDATE pruefungsblock SET namen = '{}' | There is no name",
        "UPDATE pruefungsblock SET namen = '{Informatik 1,NULL}' | Required value was null.",
        "UPDATE pruefungsblock SET namen = ARRAY[''] | A name is empty",
        "UPDATE pruefungsblock SET namen = ARRAY['Informatik 1', ' '] | A name is empty",
        "UPDATE pruefungsblock SET namen = ARRAY['Informatik 1', 'Informatik 1'] | " +
            "A name occurs twice",
        delimiter = '|',
        quoteCharacter = '"',
    )
    fun `an invalid value of an own Bewertung is an error that reveals nothing`(
        sql: String,
        problem: String,
    ) {
        create(1, STAMMDATEN, BewertungEingetragen(A, KRANK), PruefungsblockAbgeschlossen(1))
        execute(database.asApplication(), sql)

        assertThatIllegalStateException()
            .isThrownBy { eigene(A) }
            .withMessage(
                "Pruefungsblock ${pruefungsblockId(1)} in the derived tables: $problem",
            ).satisfies({
                assertThat(it.stackTraceToString())
                    .doesNotContain("Informatik", "1111", "1,4", "1,3", "Krank", "krank")
                    .doesNotContain("bestanden")
            })
    }

    @Test
    fun `an own Bewertung shows none of its data as text`() {
        create(1, STAMMDATEN, BewertungEingetragen(A, KRANK), PruefungsblockAbgeschlossen(1))

        assertThat("${eigene(A)}").isEqualTo("[EigeneBewertung]")
    }

    // ---------- All Bewertungen of one student (user story U17) ----------

    @Test
    fun `the Pruefungsamt gets the Bewertungen of a student before and after the Abschluss`() {
        create(1, STAMMDATEN, BewertungEingetragen(A, NOTE_1_3), BewertungEingetragen(B, KRANK))
        create(2, OTHER_STAMMDATEN, BewertungEingetragen(A, Bewertung.BESTANDEN))
        create(3, OTHER_STAMMDATEN.copy(namen = listOf("Ohne Bewertungen")))
        change(1, PruefungsblockAbgeschlossen(2))

        fun expected(
            number: Int,
            stammdaten: PruefungsblockStammdaten,
            zustand: ZustandPruefungsblock,
            bewertung: Bewertung,
        ) = StudentBewertung(
            pruefungsblockId(number),
            stammdaten.namen,
            stammdaten.datum,
            zustand,
            bewertung,
        )
        val first = expected(1, STAMMDATEN, ABGESCHLOSSEN, NOTE_1_3)
        val second =
            expected(2, OTHER_STAMMDATEN, BEWERTUNGEN_EINGETRAGEN, Bewertung.BESTANDEN)
        assertThat(ofStudent(A)).containsExactly(first, second)
        assertThat(ofStudent(B)).containsExactly(first.copy(bewertung = KRANK))
        // Nobody else, also not with a similar Matrikelnummer.
        listOf("111", "11111", "3333").forEach {
            assertThat(ofStudent(matrikelnummer(it))).describedAs(it).isEmpty()
        }
        // The student still gets nothing before the Abschluss.
        assertThat(eigene(A).map { it.bewertung }).containsExactly(NOTE_1_3)
    }

    @Test
    fun `the Bewertungen of a student follow every later event`() {
        create(1, STAMMDATEN, BewertungEingetragen(A, NOTE_1_3), BewertungEingetragen(B, KRANK))

        fun assertFound(vararg expected: Pair<ZustandPruefungsblock, Bewertung>) =
            repeat(2) {
                assertThat(ofStudent(A).map { it.zustand to it.bewertung })
                    .containsExactly(*expected)
                // The second time from tables that were calculated again.
                database.recalculateDerivedTables()
            }
        assertFound(BEWERTUNGEN_EINGETRAGEN to NOTE_1_3)

        change(1, PruefungsblockAbgeschlossen(2))
        assertFound(ABGESCHLOSSEN to NOTE_1_3)

        change(1, BewertungGeaendert(A, NOTE_1_3, NOTE_2_7))
        assertFound(ABGESCHLOSSEN to NOTE_2_7)

        change(1, BewertungGeloescht(A, NOTE_2_7))
        assertFound()

        change(1, BewertungEingetragen(A, NOTE_5_0))
        assertFound(ABGESCHLOSSEN to NOTE_5_0)

        change(1, PruefungsblockAbschlussAufgehoben)
        assertFound(BEWERTUNGEN_EINGETRAGEN to NOTE_5_0)
    }

    @Test
    fun `sorts the Bewertungen of a student by Datum, Beginn and names`() {
        val early = LocalTime.of(8, 0)
        val late = LocalTime.of(10, 0)
        val sorted =
            listOf(
                STAMMDATEN.copy(datum = LocalDate.of(1000, 1, 1), beginn = late),
                STAMMDATEN.copy(beginn = early, namen = listOf("Zoologie")),
                STAMMDATEN.copy(beginn = late, namen = listOf("Mathematik")),
                STAMMDATEN.copy(beginn = late, namen = listOf("Ökologie")),
                STAMMDATEN.copy(beginn = late, namen = listOf("Physik")),
                STAMMDATEN.copy(datum = LocalDate.of(2027, 7, 8), beginn = early),
            )
        listOf(4, 2, 6, 1, 5, 3).forEach { number ->
            // The Abschluss does not matter for the order.
            val closed = listOf(PruefungsblockAbgeschlossen(1)).filter { number % 2 == 0 }
            val events = listOf(BewertungEingetragen(A, KRANK)) + closed
            create(number, sorted[number - 1], *events.toTypedArray())
        }

        assertThat(ofStudent(A).map { number(it.id) }).containsExactly(1, 2, 3, 4, 5, 6)
    }

    @ParameterizedTest
    @CsvSource(
        "UPDATE bewertung SET bewertung = '1,4' | Invalid Bewertung",
        "UPDATE bewertung SET bewertung = 'bestanden' | $OTHER_ART",
        "UPDATE pruefungsblock SET namen = '{}' | There is no name",
        "UPDATE pruefungsblock SET namen = ARRAY['Informatik 1', ' '] | A name is empty",
        delimiter = '|',
        quoteCharacter = '"',
    )
    fun `an invalid value of a Bewertung of a student is an error that reveals nothing`(
        sql: String,
        problem: String,
    ) {
        create(1, STAMMDATEN, BewertungEingetragen(A, KRANK))
        execute(database.asApplication(), sql)

        assertThatIllegalStateException()
            .isThrownBy { ofStudent(A) }
            .withMessage(
                "Pruefungsblock ${pruefungsblockId(1)} in the derived tables: $problem",
            ).satisfies({
                assertThat(it.stackTraceToString())
                    .doesNotContain("Informatik", "1111", "1,4", "krank", "bestanden")
            })
    }

    @Test
    fun `a Bewertung of a student shows only the ID of its Pruefungsblock as text`() {
        create(1, STAMMDATEN, BewertungEingetragen(A, KRANK))

        assertThat("${ofStudent(A)}").isEqualTo("[StudentBewertung(${pruefungsblockId(1)})]")
    }

    /** With the scope that [Rechte] gives the Pruefungsamt for the search for students. */
    private fun ofStudent(matrikelnummer: Matrikelnummer): List<StudentBewertung> {
        val scope = scope("amt", BenutzerRolle.Pruefungsamt, Aktion.STUDENTEN_SUCHEN)
        return queries.studentBewertungen(scope as PruefungsblockScope.All, matrikelnummer)
    }

    /** Asks [Rechte] like the application does, as the student with this [matrikelnummer]. */
    private fun eigene(matrikelnummer: Matrikelnummer): List<EigeneBewertung> {
        val rolle = BenutzerRolle.Student(matrikelnummer, null)
        val student = AngemeldeterBenutzer(kennung("student"), "Vera", "Beispiel", rolle)
        return queries.eigeneBewertungen(Rechte.eigeneBewertungen(student)!!)
    }

    private fun scope(
        kennung: String,
        rolle: BenutzerRolle,
        aktion: Aktion = Aktion.PRUEFUNGSBLOECKE_SEHEN,
    ): PruefungsblockScope {
        val benutzer = AngemeldeterBenutzer(kennung(kennung), "Vera", "Beispiel", rolle)
        return Rechte.scope(benutzer, aktion)!!
    }

    /** The numbers of [create] in the order of the list. */
    private fun ids(
        scope: PruefungsblockScope,
        semester: Semester,
    ): List<Int> = ids(scope, PruefungsblockFilter(semester))

    private fun ids(
        scope: PruefungsblockScope,
        filter: PruefungsblockFilter,
    ): List<Int> = queries.list(scope, filter).map { number(it.id) }

    private fun list(
        scope: PruefungsblockScope,
        semester: Semester,
    ) = queries.list(scope, PruefungsblockFilter(semester))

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
