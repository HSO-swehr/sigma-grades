package sigma.adapter.persistence

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatIllegalStateException
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.jooq.SQLDialect
import org.jooq.impl.DSL
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.postgresql.util.PSQLException
import sigma.OTHER_STAMMDATEN
import sigma.PRUEFUNGSBLOCK_ID
import sigma.STAMMDATEN
import sigma.TestDatabase
import sigma.domain.AbweichenderNameBestaetigt
import sigma.domain.ActionOutcome
import sigma.domain.ActionOutcome.Accepted
import sigma.domain.ActionOutcome.Rejected
import sigma.domain.Aenderungsvorgang
import sigma.domain.BenutzerRolle
import sigma.domain.Bewertung.KRANK
import sigma.domain.Bewertung.NOTE_1_3
import sigma.domain.Bewertung.NOTE_2_0
import sigma.domain.BewertungArt
import sigma.domain.BewertungEingetragen
import sigma.domain.BewertungGeaendert
import sigma.domain.BewertungGeloescht
import sigma.domain.EventNummer
import sigma.domain.GueltigeBewertung
import sigma.domain.PruefungsblockAbgeschlossen
import sigma.domain.PruefungsblockAbschlussAufgehoben
import sigma.domain.PruefungsblockAngelegt
import sigma.domain.PruefungsblockBewertungen
import sigma.domain.PruefungsblockEntfernt
import sigma.domain.PruefungsblockEvent
import sigma.domain.PruefungsblockId
import sigma.domain.PruefungsblockStammdatenGeaendert
import sigma.domain.RejectionReason
import sigma.execute
import sigma.kennung
import sigma.matrikelnummer
import sigma.pruefungsblockId
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private val NOW = Instant.parse("2027-02-03T10:15:30.123456Z")
private val VORGANG =
    Aenderungsvorgang(kennung("amt"), BenutzerRolle.Pruefungsamt, "Prüfungsblock angelegt")
private val A = matrikelnummer("1111")
private val B = matrikelnummer("2222")
private val ANGELEGT = PruefungsblockAngelegt(STAMMDATEN)
private val OTHER_ID = pruefungsblockId(2)
private val RENAMED = STAMMDATEN.copy(namen = listOf("Neu"))

/** Pruefer can change while there are Bewertungen, names cannot (requirements, section 4.1). */
private val REASSIGNED = STAMMDATEN.copy(pruefer = setOf(kennung("pmeier"), kennung("tfischer")))
private val NAMEN = STAMMDATEN.namen.toSet()
private val DERIVED_TABLES =
    listOf("pruefungsblock", "pruefungsblock_pruefer", "pruefungsblock_studiengang", "bewertung")
private val TABLES = listOf("pruefungsblock_events") + DERIVED_TABLES

/** The beginning of every row that belongs to [PRUEFUNGSBLOCK_ID]. */
private const val ID = "00000000-0000-0000-0000-000000000001"

private data object NotAllowed : RejectionReason

class JooqPruefungsblockRepositoryTest {
    private val database = TestDatabase().migrated()

    // The nanoseconds are more precise than the database.
    private val repository =
        JooqPruefungsblockRepository(
            database.asApplication(),
            Clock.fixed(NOW.plusNanos(789), ZoneOffset.UTC),
        )

    @Test
    fun `saves every type of event with all details`() {
        val first = listOf(ANGELEGT, PruefungsblockEntfernt(STAMMDATEN))
        val second =
            listOf(
                ANGELEGT,
                PruefungsblockStammdatenGeaendert(STAMMDATEN, RENAMED),
                BewertungEingetragen(A, NOTE_1_3),
                AbweichenderNameBestaetigt(A, "Vera", "Beispiel"),
                BewertungGeaendert(A, NOTE_1_3, NOTE_2_0),
                PruefungsblockAbgeschlossen(1),
                BewertungGeloescht(A, NOTE_2_0),
                PruefungsblockAbschlussAufgehoben,
            )
        assertThat((first + second).map { it::class }.toSet())
            .isEqualTo(PruefungsblockEvent::class.sealedSubclasses.toSet())
        val upload =
            Aenderungsvorgang(kennung("pmeier"), BenutzerRolle.Pruefer, "Datei hochgeladen")

        change(*first.toTypedArray())
        change(*second.toTypedArray(), id = OTHER_ID, aenderungsvorgang = upload)

        val stored = events()
        assertThat(stored.map { it.event }).isEqualTo(first)
        assertThat(stored.map { it.nummer.value }).isEqualTo(listOf(1, 2))
        assertThat(stored.map { it.aenderungsvorgang }).isEqualTo(List(2) { VORGANG })
        val storedOther = events(OTHER_ID)
        assertThat(storedOther.map { it.event }).isEqualTo(second)
        assertThat(storedOther.map { it.nummer.value }).isEqualTo((1..8).toList())
        assertThat(storedOther.map { it.aenderungsvorgang }).isEqualTo(List(8) { upload })
        assertThat((stored + storedOther).map { it.id }).doesNotHaveDuplicates().isSorted()
        assertThat(stored).allSatisfy { assertThat(it.pruefungsblock).isEqualTo(PRUEFUNGSBLOCK_ID) }
        assertThat(storedOther).allSatisfy { assertThat(it.pruefungsblock).isEqualTo(OTHER_ID) }
        assertThat(stored + storedOther).allSatisfy { assertThat(it.zeitpunkt).isEqualTo(NOW) }
        assertThat(stored.map { it.vorgangId }.toSet()).hasSize(1)
        assertThat(storedOther.map { it.vorgangId }.toSet()).hasSize(1)
        assertThat((stored + storedOther).map { it.vorgangId }.toSet()).hasSize(2)
    }

    @Test
    fun `computes the state from the events and returns it after a change`() {
        assertThat(repository.find(PRUEFUNGSBLOCK_ID)).isNull()

        val changed =
            change(ANGELEGT, BewertungEingetragen(A, NOTE_1_3), BewertungEingetragen(B, KRANK))

        val expected =
            PruefungsblockBewertungen(
                STAMMDATEN,
                letzteEventNummer = EventNummer(3),
                bewertungen =
                    mapOf(
                        A to GueltigeBewertung(NOTE_1_3, EventNummer(2)),
                        B to GueltigeBewertung(KRANK, EventNummer(3)),
                    ),
                hatteBewertungen = true,
            )
        assertThat(changed).isEqualTo(expected)
        assertThat(repository.find(PRUEFUNGSBLOCK_ID)).isEqualTo(expected)
        repository.change(PRUEFUNGSBLOCK_ID, VORGANG) {
            assertThat(it).isEqualTo(expected)
            Accepted(emptyList())
        }
    }

    @Test
    fun `decisions are based on the events and not on the derived tables`() {
        change(ANGELEGT, BewertungEingetragen(A, NOTE_1_3))
        execute(database.asApplication(), "UPDATE bewertung SET bewertung = '5,0'")
        execute(
            database.asApplication(),
            "UPDATE pruefungsblock SET namen = '{Falsch}', letzte_event_nummer = 7",
        )

        val pruefungsblock = repository.find(PRUEFUNGSBLOCK_ID)!!

        assertThat(pruefungsblock.stammdaten).isEqualTo(STAMMDATEN)
        assertThat(pruefungsblock.bewertungen[A]?.bewertung).isEqualTo(NOTE_1_3)
        assertThat(pruefungsblock.letzteEventNummer).isEqualTo(EventNummer(2))
    }

    /** Nothing in the database prevents two equal ones (ADR 5). */
    @Test
    fun `Pruefungsbloecke with the same Stammdaten are independent`() {
        change(ANGELEGT)
        change(ANGELEGT, id = OTHER_ID)

        change(BewertungEingetragen(A, NOTE_1_3), id = OTHER_ID)

        assertThat(repository.find(PRUEFUNGSBLOCK_ID))
            .isEqualTo(PruefungsblockBewertungen(STAMMDATEN, EventNummer(1)))
        assertThat(repository.find(OTHER_ID)?.letzteEventNummer).isEqualTo(EventNummer(2))
        assertThat(rows("pruefungsblock")).hasSize(2)
        assertThat(rows("pruefungsblock_pruefer")).hasSize(4)
        assertThat(rows("bewertung")).hasSize(1)
    }

    @Test
    fun `the derived tables contain the current state`() {
        change(ANGELEGT)
        assertThat(rows("pruefungsblock")).containsExactly(
            "($ID,2027-02-01,08:00:00," +
                """"{""Einführung in die Informatik"",""Informatik 1""}",benotet,f,1)""",
        )
        assertThat(rows("pruefungsblock_pruefer")).containsExactly("($ID,amüller)", "($ID,pmeier)")
        assertThat(rows("pruefungsblock_studiengang"))
            .containsExactly("($ID,AI-B)", "($ID,WIN-B)")
        assertThat(rows("bewertung")).isEmpty()

        change(PruefungsblockStammdatenGeaendert(STAMMDATEN, OTHER_STAMMDATEN))
        assertThat(rows("pruefungsblock"))
            .containsExactly("($ID,2027-07-08,13:30:00,{Projektarbeit},unbenotet,f,2)")
        assertThat(rows("pruefungsblock_pruefer")).isEmpty()
        assertThat(rows("pruefungsblock_studiengang")).isEmpty()

        change(PruefungsblockEntfernt(OTHER_STAMMDATEN))
        DERIVED_TABLES.forEach { assertThat(rows(it)).describedAs(it).isEmpty() }
    }

    @Test
    fun `the names keep their order`() {
        val namen = listOf("Zoologie", "Algebra", "Mathematik 1")
        val stammdaten = STAMMDATEN.copy(namen = namen)

        change(PruefungsblockAngelegt(stammdaten))

        assertThat(repository.find(PRUEFUNGSBLOCK_ID)?.stammdaten?.namen).isEqualTo(namen)
        assertThat(query("SELECT unnest(namen) FROM pruefungsblock")).isEqualTo(namen)
    }

    @Test
    fun `a removed Pruefungsblock stays removed`() {
        change(ANGELEGT, PruefungsblockEntfernt(STAMMDATEN))
        val before = snapshot()
        val removed =
            PruefungsblockBewertungen(
                STAMMDATEN,
                letzteEventNummer = EventNummer(2),
                entfernt = true,
            )

        assertThat(repository.find(PRUEFUNGSBLOCK_ID)).isNull()
        val unchanged =
            repository.change(PRUEFUNGSBLOCK_ID, VORGANG) {
                assertThat(it).isEqualTo(removed)
                Accepted(emptyList())
            }
        assertThat(unchanged).isEqualTo(Accepted(removed))
        listOf(ANGELEGT, PruefungsblockAngelegt(OTHER_STAMMDATEN)).forEach {
            assertThatIllegalStateException()
                .isThrownBy { change(it) }
                .withMessageContaining("has been removed")
        }

        assertThat(snapshot()).isEqualTo(before)
        assertThat(before.getValue("pruefungsblock_events")).hasSize(2)
        DERIVED_TABLES.forEach { assertThat(before.getValue(it)).describedAs(it).isEmpty() }
    }

    @Test
    fun `the derived tables contain valid and deleted Bewertungen`() {
        change(ANGELEGT, BewertungEingetragen(A, NOTE_1_3), BewertungEingetragen(B, KRANK))
        assertBewertungen("1111,\"1,3\",f,2", "2222,krank,f,3")

        change(BewertungGeaendert(A, NOTE_1_3, NOTE_2_0))
        assertBewertungen("1111,\"2,0\",f,4", "2222,krank,f,3")

        change(AbweichenderNameBestaetigt(A, "Vera", "Beispiel"))
        assertBewertungen("1111,\"2,0\",f,4", "2222,krank,f,3")

        change(PruefungsblockAbgeschlossen(2))
        assertThat(rows("pruefungsblock").single()).endsWith("benotet,t,6)")

        change(BewertungGeloescht(A, NOTE_2_0))
        assertBewertungen("1111,\"2,0\",t,7", "2222,krank,f,3")

        change(BewertungEingetragen(A, NOTE_1_3))
        assertBewertungen("1111,\"1,3\",f,8", "2222,krank,f,3")

        change(PruefungsblockAbschlussAufgehoben)
        assertThat(rows("pruefungsblock").single()).endsWith("benotet,f,9)")

        // Several events for the same Bewertung in one Aenderungsvorgang.
        change(BewertungGeloescht(B, KRANK), BewertungEingetragen(B, NOTE_2_0))
        assertBewertungen("1111,\"1,3\",f,8", "2222,\"2,0\",f,11")
    }

    @Test
    fun `saves as many Bewertungen as a file can contain`() {
        val bewertungen = List(2000) { BewertungEingetragen(matrikelnummer("${it + 1}"), KRANK) }

        change(ANGELEGT, *bewertungen.toTypedArray())

        assertThat(events().map { it.event }).isEqualTo(listOf(ANGELEGT) + bewertungen)
        assertThat(rows("bewertung")).hasSize(2000)
    }

    @Test
    fun `a rejection and a change without events save nothing`() {
        change(ANGELEGT, BewertungEingetragen(A, NOTE_1_3))
        val before = snapshot()

        val rejected = repository.change(PRUEFUNGSBLOCK_ID, VORGANG) { Rejected(NotAllowed) }
        val unchanged = repository.change(PRUEFUNGSBLOCK_ID, VORGANG) { Accepted(emptyList()) }

        assertThat(rejected).isEqualTo(Rejected(NotAllowed))
        assertThat(unchanged).isEqualTo(Accepted(repository.find(PRUEFUNGSBLOCK_ID)))
        assertThat(snapshot()).isEqualTo(before)
    }

    @Test
    fun `an ID without events gets no state from a change without events`() {
        val rejected =
            repository.change(PRUEFUNGSBLOCK_ID, VORGANG) {
                assertThat(it).isNull()
                Rejected(NotAllowed)
            }

        assertThat(rejected).isEqualTo(Rejected(NotAllowed))
        assertThatIllegalStateException()
            .isThrownBy { repository.change(PRUEFUNGSBLOCK_ID, VORGANG) { Accepted(emptyList()) } }
            .withMessage("Pruefungsblock $ID: there is no event")
        TABLES.forEach { assertThat(rows(it)).describedAs(it).isEmpty() }
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "pruefungsblock_events",
            "pruefungsblock",
            "pruefungsblock_pruefer",
            "pruefungsblock_studiengang",
            "bewertung",
        ],
    )
    fun `saves nothing if writing one of the tables fails`(table: String) {
        change(ANGELEGT, BewertungEingetragen(A, NOTE_1_3))
        val before = snapshot()
        execute(
            database.asMigration(),
            "ALTER TABLE $table ADD CONSTRAINT failure CHECK (false) NOT VALID",
        )

        // These two events write all five tables.
        assertThatThrownBy {
            change(
                PruefungsblockStammdatenGeaendert(STAMMDATEN, REASSIGNED),
                BewertungEingetragen(B, NOTE_2_0),
            )
        }.hasStackTraceContaining("\"failure\"")

        assertThat(snapshot()).isEqualTo(before)
    }

    @Test
    fun `saves nothing if an event does not fit or the change fails`() {
        change(ANGELEGT)
        val before = snapshot()

        assertThatIllegalStateException()
            .isThrownBy {
                change(BewertungEingetragen(A, NOTE_1_3), PruefungsblockAbgeschlossen(2))
            }.withMessageContaining("Pruefungsblock $ID, event 3")
        listOf(
            PruefungsblockEntfernt(OTHER_STAMMDATEN),
            PruefungsblockStammdatenGeaendert(OTHER_STAMMDATEN, RENAMED),
        ).forEach {
            assertThatIllegalStateException()
                .isThrownBy { change(it) }
                .withMessageContaining("Stammdaten differ")
        }
        assertThatIllegalStateException()
            .isThrownBy { change(ANGELEGT) }
            .withMessageContaining("already exists")
        assertThatIllegalStateException()
            .isThrownBy {
                val student =
                    Aenderungsvorgang(kennung("vb"), BenutzerRolle.Student(A, null), "Test")
                change(BewertungEingetragen(A, NOTE_1_3), aenderungsvorgang = student)
            }.withMessage("Students cannot change a Pruefungsblock")
        assertThatIllegalStateException()
            .isThrownBy { repository.change(PRUEFUNGSBLOCK_ID, VORGANG) { error("broken") } }
            .withMessage("broken")

        assertThat(snapshot()).isEqualTo(before)
    }

    @Test
    @Timeout(60)
    fun `a second change of the same Pruefungsblock waits and sees the result of the first`() {
        change(ANGELEGT)
        val firstDecides = CountDownLatch(1)
        val firstMayContinue = CountDownLatch(1)
        var secondSaw: PruefungsblockBewertungen? = null

        val first =
            CompletableFuture.supplyAsync {
                repository.change(PRUEFUNGSBLOCK_ID, VORGANG) {
                    firstDecides.countDown()
                    check(firstMayContinue.await(30, TimeUnit.SECONDS))
                    Accepted(listOf(BewertungEingetragen(A, NOTE_1_3)))
                }
            }
        try {
            assertThat(firstDecides.await(30, TimeUnit.SECONDS)).isTrue()
            val second =
                CompletableFuture.supplyAsync {
                    repository.change(PRUEFUNGSBLOCK_ID, VORGANG) {
                        secondSaw = it
                        Accepted(listOf(BewertungGeaendert(A, NOTE_1_3, NOTE_2_0)))
                    }
                }
            while (waitingForLock() == 0) {
                assertThat(second).isNotDone()
                Thread.sleep(10)
            }
            assertThat(secondSaw).isNull()
            // Another Pruefungsblock is not affected, not even one with the same Stammdaten.
            change(ANGELEGT, id = OTHER_ID)

            firstMayContinue.countDown()
            first.get(30, TimeUnit.SECONDS)
            second.get(30, TimeUnit.SECONDS)
        } finally {
            firstMayContinue.countDown()
        }

        assertThat(secondSaw?.bewertungen).isEqualTo(
            mapOf(
                A to GueltigeBewertung(NOTE_1_3, EventNummer(2)),
            ),
        )
        assertThat(events().map { it.nummer.value }).containsExactly(1, 2, 3)
    }

    @Test
    fun `the database rejects a second event with the same number for a Pruefungsblock`() {
        change(ANGELEGT)

        assertSqlState("23505", copyOfEvent()) // unique_violation
        execute(database.asApplication(), copyOfEvent(nummer = "2"))
    }

    /** An unknown typ never reaches the application, because the table rejects it. */
    @Test
    fun `the database rejects an event with an unknown typ`() {
        change(ANGELEGT)

        assertSqlState(
            "23514", // check_violation
            """
            INSERT INTO pruefungsblock_events (nummer, typ, daten_version, zeitpunkt, kennung,
                rolle, begruendung, vorgang_id, daten, pruefungsblock_id)
            SELECT 2, 'Neu', daten_version, zeitpunkt, kennung, rolle, begruendung, vorgang_id,
                daten, pruefungsblock_id FROM pruefungsblock_events
            """,
        )
    }

    @Test
    fun `the application can read and add events but not change or delete them`() {
        change(ANGELEGT)
        val before = snapshot()

        listOf(
            "UPDATE pruefungsblock_events SET begruendung = 'x'",
            "DELETE FROM pruefungsblock_events",
            "TRUNCATE pruefungsblock_events",
            "ALTER TABLE pruefungsblock_events DROP CONSTRAINT pruefungsblock_events_nummer_key",
            "DROP TABLE pruefungsblock_events",
        ).forEach { assertSqlState("42501", it) } // insufficient_privilege

        assertThat(snapshot()).isEqualTo(before)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "pruefungsblock",
            "pruefungsblock_pruefer",
            "pruefungsblock_studiengang",
            "bewertung",
        ],
    )
    fun `the application can write the derived tables but not change their structure`(
        table: String,
    ) {
        change(ANGELEGT, BewertungEingetragen(A, NOTE_1_3))
        val before = snapshot()

        listOf(
            "TRUNCATE $table CASCADE",
            "ALTER TABLE $table ADD COLUMN neu text",
            "DROP TABLE $table CASCADE",
        ).forEach { assertSqlState("42501", it) } // insufficient_privilege
        assertThat(snapshot()).isEqualTo(before)

        // Deleting rows is allowed, in the order of the references.
        DERIVED_TABLES.reversed().forEach { execute(database.asApplication(), "DELETE FROM $it") }
        assertThat(rows(table)).isEmpty()
    }

    @Test
    fun `fails if an event is unknown, invalid, missing or does not fit`() {
        fun assertFailure(
            number: Int,
            message: String,
            sql: String,
        ) {
            val id = pruefungsblockId(number)
            change(ANGELEGT, BewertungEingetragen(matrikelnummer("987654"), NOTE_1_3), id = id)
            // Only possible with the user for migrations.
            execute(database.asMigration(), "$sql WHERE pruefungsblock_id = '$id' AND nummer = 2")
            val before = snapshot()
            listOf<() -> Unit>(
                { repository.find(id) },
                { repository.change(id, VORGANG) { Accepted(emptyList()) } },
            ).forEach { action ->
                assertThatIllegalStateException()
                    .isThrownBy { action() }
                    .withMessageStartingWith("Pruefungsblock $id, event 2: $message")
                    .satisfies({
                        assertThat(it.stackTraceToString())
                            .doesNotContain("987654", "1,3", "1,5", "Informatik")
                    })
            }
            assertThat(snapshot()).isEqualTo(before)
        }

        assertFailure(
            12,
            "Unknown event BewertungEingetragen version 2",
            "UPDATE pruefungsblock_events SET daten_version = 2",
        )
        assertFailure(
            13,
            "Invalid data in event BewertungEingetragen version 1",
            """UPDATE pruefungsblock_events SET daten = daten || '{"bewertung": "1,5"}'""",
        )
        assertFailure(
            14,
            "Event 2 (BewertungEingetragen) does not fit",
            """UPDATE pruefungsblock_events SET daten = daten || '{"bewertung": "bestanden"}'""",
        )
        assertFailure(15, "Different notation", "UPDATE pruefungsblock_events SET kennung = 'AMT'")
        assertFailure(
            16,
            "Different notation",
            "UPDATE pruefungsblock_events SET kennung = ' amt '",
        )
        assertFailure(17, "Invalid value", "UPDATE pruefungsblock_events SET kennung = 'a b'")
        assertFailure(18, "The Begründung", "UPDATE pruefungsblock_events SET begruendung = ' '")
    }

    @Test
    fun `fails if the first event is damaged, without revealing names`() {
        change(ANGELEGT)
        execute(
            database.asMigration(),
            "UPDATE pruefungsblock_events " +
                "SET daten = jsonb_set(daten, '{stammdaten,namen}', '[]')",
        )

        assertThatIllegalStateException()
            .isThrownBy { repository.find(PRUEFUNGSBLOCK_ID) }
            .withMessage(
                "Pruefungsblock $ID, event 1: Invalid data in event PruefungsblockAngelegt " +
                    "version 1",
            ).satisfies({ assertThat(it.stackTraceToString()).doesNotContain("Informatik") })
    }

    @Test
    fun `fails if an event is missing`() {
        change(ANGELEGT, BewertungEingetragen(A, NOTE_1_3), BewertungEingetragen(B, NOTE_1_3))
        execute(database.asMigration(), "DELETE FROM pruefungsblock_events WHERE nummer = 2")

        assertThatIllegalStateException()
            .isThrownBy { repository.find(PRUEFUNGSBLOCK_ID) }
            .withMessage("Pruefungsblock $ID: event 2 is missing")
    }

    @Test
    fun `finds a Pruefungsblock with the same Datum, Beginn and names in any order`() {
        change(ANGELEGT)
        change(PruefungsblockAngelegt(OTHER_STAMMDATEN), id = OTHER_ID)

        assertThat(findSame()).isEqualTo(PRUEFUNGSBLOCK_ID)
        assertThat(findSame(namen = setOf("Informatik 1", "Einführung in die Informatik")))
            .isEqualTo(PRUEFUNGSBLOCK_ID)
        assertThat(
            repository.findSame(
                OTHER_STAMMDATEN.datum,
                OTHER_STAMMDATEN.beginn,
                OTHER_STAMMDATEN.namen.toSet(),
            ),
        ).isEqualTo(OTHER_ID)
    }

    @Test
    fun `another Datum or Beginn is not the same Pruefungsblock`() {
        change(ANGELEGT)

        assertThat(findSame(datum = STAMMDATEN.datum.plusDays(1))).isNull()
        assertThat(findSame(datum = STAMMDATEN.datum.plusYears(1))).isNull()
        assertThat(findSame(beginn = STAMMDATEN.beginn.plusMinutes(1))).isNull()
    }

    @Test
    fun `fewer, more or other names are not the same Pruefungsblock`() {
        change(ANGELEGT)

        assertThat(findSame(namen = NAMEN + "Informatik 2")).isNull()
        assertThat(findSame(namen = setOf("Informatik 1"))).isNull()
        assertThat(findSame(namen = setOf("Informatik 1", "Informatik 2"))).isNull()
        assertThat(findSame(namen = emptySet())).isNull()
    }

    @Test
    fun `a name in other upper and lower case or another encoding is another name`() {
        change(ANGELEGT)

        assertThat(findSame(namen = setOf("Einführung in die informatik", "Informatik 1")))
            .isNull()
        // The umlaut as two characters.
        assertThat(findSame(namen = setOf("Einfu\u0308hrung in die Informatik", "Informatik 1")))
            .isNull()
    }

    @Test
    fun `Pruefer, Art and Studiengaenge do not count`() {
        val other =
            STAMMDATEN.copy(
                pruefer = setOf(kennung("neu")),
                art = BewertungArt.UNBENOTET,
                studiengaenge = emptySet(),
            )
        change(PruefungsblockAngelegt(other))
        assertThat(findSame()).isEqualTo(PRUEFUNGSBLOCK_ID)

        change(PruefungsblockAngelegt(STAMMDATEN.copy(pruefer = emptySet())), id = OTHER_ID)
        change(PruefungsblockEntfernt(other))
        assertThat(findSame()).isEqualTo(OTHER_ID)
    }

    @Test
    fun `finds the current values and no removed Pruefungsblock`() {
        val moved = STAMMDATEN.copy(beginn = LocalTime.of(10, 30))
        change(ANGELEGT, PruefungsblockStammdatenGeaendert(STAMMDATEN, moved))

        assertThat(findSame()).isNull()
        assertThat(findSame(beginn = moved.beginn)).isEqualTo(PRUEFUNGSBLOCK_ID)

        change(PruefungsblockStammdatenGeaendert(moved, moved.copy(namen = listOf("Neu"))))
        assertThat(findSame(beginn = moved.beginn)).isNull()
        assertThat(findSame(beginn = moved.beginn, namen = setOf("Neu")))
            .isEqualTo(PRUEFUNGSBLOCK_ID)

        change(PruefungsblockEntfernt(moved.copy(namen = listOf("Neu"))))
        assertThat(findSame(beginn = moved.beginn, namen = setOf("Neu"))).isNull()
    }

    @Test
    fun `finds always the same one of several equal Pruefungsbloecke`() {
        listOf(7, 3, 5).forEach { change(ANGELEGT, id = pruefungsblockId(it)) }

        repeat(3) { assertThat(findSame()).isEqualTo(pruefungsblockId(3)) }
    }

    private fun findSame(
        datum: LocalDate = STAMMDATEN.datum,
        beginn: LocalTime = STAMMDATEN.beginn,
        namen: Set<String> = NAMEN,
    ): PruefungsblockId? = repository.findSame(datum, beginn, namen)

    private fun change(
        vararg events: PruefungsblockEvent,
        id: PruefungsblockId = PRUEFUNGSBLOCK_ID,
        aenderungsvorgang: Aenderungsvorgang = VORGANG,
    ): PruefungsblockBewertungen {
        val outcome: ActionOutcome<PruefungsblockBewertungen> =
            repository.change(id, aenderungsvorgang) { Accepted(events.toList()) }
        return (outcome as Accepted).value
    }

    private fun events(id: PruefungsblockId = PRUEFUNGSBLOCK_ID) =
        EventLog(DSL.using(database.asApplication(), SQLDialect.POSTGRES)).load(id)

    private fun assertBewertungen(vararg rows: String) {
        assertThat(rows("bewertung")).containsExactlyElementsOf(rows.map { "($ID,$it)" })
    }

    private fun snapshot(): Map<String, List<String>> = TABLES.associateWith(::rows)

    /** All rows in the notation of Postgres for records. */
    private fun rows(table: String): List<String> = query("SELECT t::text FROM $table t ORDER BY 1")

    private fun waitingForLock(): Int =
        query(
            """
            SELECT count(*) FROM pg_locks WHERE locktype = 'advisory' AND NOT granted
                AND database = (SELECT oid FROM pg_database WHERE datname = current_database())
            """,
        ).single().toInt()

    private fun query(sql: String): List<String> =
        database.asApplication().connection.use { connection ->
            connection.createStatement().executeQuery(sql).use {
                generateSequence { if (it.next()) it.getString(1) else null }.toList()
            }
        }

    private fun copyOfEvent(nummer: String = "nummer"): String {
        val columns =
            "typ, daten_version, zeitpunkt, kennung, rolle, begruendung, vorgang_id, daten, " +
                "pruefungsblock_id"
        return "INSERT INTO pruefungsblock_events (nummer, $columns) " +
            "SELECT $nummer, $columns FROM pruefungsblock_events"
    }

    private fun assertSqlState(
        state: String,
        sql: String,
    ) {
        assertThatThrownBy { execute(database.asApplication(), sql) }
            .describedAs(sql)
            .isInstanceOfSatisfying(PSQLException::class.java) {
                assertThat(it.sqlState).isEqualTo(state)
            }
    }
}
