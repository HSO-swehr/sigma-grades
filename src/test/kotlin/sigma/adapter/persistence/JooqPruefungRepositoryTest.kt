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
import sigma.PRUEFUNG_ID
import sigma.STAMMDATEN
import sigma.TestDatabase
import sigma.domain.AbweichenderNameBestaetigt
import sigma.domain.ActionOutcome
import sigma.domain.ActionOutcome.Accepted
import sigma.domain.ActionOutcome.Rejected
import sigma.domain.BenutzerRolle
import sigma.domain.Bewertung.BESTANDEN
import sigma.domain.Bewertung.KRANK
import sigma.domain.Bewertung.NOTE_1_3
import sigma.domain.Bewertung.NOTE_2_0
import sigma.domain.BewertungEingetragen
import sigma.domain.BewertungGeaendert
import sigma.domain.BewertungGeloescht
import sigma.domain.EventNr
import sigma.domain.GueltigeBewertung
import sigma.domain.PruefungAbgeschlossen
import sigma.domain.PruefungAbschlussAufgehoben
import sigma.domain.PruefungAngelegt
import sigma.domain.PruefungBewertungen
import sigma.domain.PruefungEntfernt
import sigma.domain.PruefungEvent
import sigma.domain.PruefungId
import sigma.domain.PruefungStammdatenGeaendert
import sigma.domain.RejectionReason
import sigma.domain.Semester
import sigma.domain.Vorgang
import sigma.execute
import sigma.kennung
import sigma.matrikelnummer
import sigma.pruefungId
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private val NOW = Instant.parse("2027-02-03T10:15:30.123456Z")
private val VORGANG = Vorgang(kennung("amt"), BenutzerRolle.Pruefungsamt, "Prüfung angelegt")
private val A = matrikelnummer("1111")
private val B = matrikelnummer("2222")
private val ANGELEGT = PruefungAngelegt(STAMMDATEN)
private val TABLES =
    listOf("events", "pruefung", "pruefung_pruefer", "pruefung_studiengang", "bewertung")

private data object NotAllowed : RejectionReason

class JooqPruefungRepositoryTest {
    private val database = TestDatabase().migrated()

    // The nanoseconds are more precise than the database.
    private val repository =
        JooqPruefungRepository(
            database.asApplication(),
            Clock.fixed(NOW.plusNanos(789), ZoneOffset.UTC),
        )

    @Test
    fun `saves every type of event with all details`() {
        val first = listOf(ANGELEGT, PruefungEntfernt(STAMMDATEN))
        val second =
            listOf(
                ANGELEGT,
                PruefungStammdatenGeaendert(STAMMDATEN, STAMMDATEN.copy(name = "Neu")),
                BewertungEingetragen(A, NOTE_1_3),
                AbweichenderNameBestaetigt(A, "Vera", "Beispiel"),
                BewertungGeaendert(A, NOTE_1_3, NOTE_2_0),
                PruefungAbgeschlossen(1),
                BewertungGeloescht(A, NOTE_2_0),
                PruefungAbschlussAufgehoben,
            )
        assertThat((first + second).map { it::class }.toSet())
            .isEqualTo(PruefungEvent::class.sealedSubclasses.toSet())
        val upload = Vorgang(kennung("pmeier"), BenutzerRolle.Pruefer, "Datei hochgeladen")

        change(*first.toTypedArray())
        change(*second.toTypedArray(), vorgang = upload)

        val stored = events()
        assertThat(stored.map { it.event }).isEqualTo(first + second)
        assertThat(stored.map { it.nr.value }).isEqualTo((1..10).toList())
        assertThat(stored.map { it.id }).doesNotHaveDuplicates().isSorted()
        assertThat(stored).allSatisfy {
            assertThat(it.pruefung).isEqualTo(PRUEFUNG_ID)
            assertThat(it.zeitpunkt).isEqualTo(NOW)
        }
        assertThat(stored.map { it.vorgang }).isEqualTo(List(2) { VORGANG } + List(8) { upload })
        assertThat(stored.take(2).map { it.vorgangId }.toSet()).hasSize(1)
        assertThat(stored.drop(2).map { it.vorgangId }.toSet()).hasSize(1)
        assertThat(stored.map { it.vorgangId }.toSet()).hasSize(2)
    }

    @Test
    fun `computes the state from the events and returns it after a change`() {
        assertThat(repository.find(PRUEFUNG_ID)).isNull()

        val changed =
            change(ANGELEGT, BewertungEingetragen(A, NOTE_1_3), BewertungEingetragen(B, KRANK))

        val expected =
            PruefungBewertungen(
                STAMMDATEN,
                version = EventNr(3),
                bewertungen =
                    mapOf(
                        A to GueltigeBewertung(NOTE_1_3, EventNr(2)),
                        B to GueltigeBewertung(KRANK, EventNr(3)),
                    ),
                hatteBewertungen = true,
            )
        assertThat(changed).isEqualTo(expected)
        assertThat(repository.find(PRUEFUNG_ID)).isEqualTo(expected)
        repository.change(PRUEFUNG_ID, VORGANG) {
            assertThat(it).isEqualTo(expected)
            Accepted(emptyList())
        }
    }

    @Test
    fun `decisions are based on the events and not on the derived tables`() {
        change(ANGELEGT, BewertungEingetragen(A, NOTE_1_3))
        execute(database.asApplication(), "UPDATE bewertung SET bewertung = '5,0'")
        execute(database.asApplication(), "UPDATE pruefung SET name = 'Falsch', version = 7")

        val pruefung = repository.find(PRUEFUNG_ID)!!

        assertThat(pruefung.stammdaten).isEqualTo(STAMMDATEN)
        assertThat(pruefung.bewertungen[A]?.bewertung).isEqualTo(NOTE_1_3)
        assertThat(pruefung.version).isEqualTo(EventNr(2))
    }

    @Test
    fun `Pruefungen with the same ID in different Semester are independent`() {
        val other = pruefungId("INF 007a", Semester.of("2027-SS")!!)
        change(ANGELEGT)
        change(PruefungAngelegt(OTHER_STAMMDATEN.copy(id = other)), id = other)

        change(BewertungEingetragen(A, BESTANDEN), id = other)

        assertThat(repository.find(PRUEFUNG_ID))
            .isEqualTo(PruefungBewertungen(STAMMDATEN, EventNr(1)))
        assertThat(repository.find(other)?.version).isEqualTo(EventNr(2))
        assertThat(rows("pruefung")).hasSize(2)
        assertThat(rows("pruefung_pruefer")).hasSize(2)
    }

    @Test
    fun `the derived tables contain the current state`() {
        change(ANGELEGT)
        assertThat(rows("pruefung")).containsExactly(
            """(2026-WS,"INF 007a",2027-02-01,"Einführung in die Informatik",benotet,f,1)""",
        )
        assertThat(rows("pruefung_pruefer")).containsExactly(
            """(2026-WS,"INF 007a",amüller)""",
            """(2026-WS,"INF 007a",pmeier)""",
        )
        assertThat(rows("pruefung_studiengang")).containsExactly(
            """(2026-WS,"INF 007a",Informatik)""",
            """(2026-WS,"INF 007a",Medientechnik)""",
        )
        assertThat(rows("bewertung")).isEmpty()

        change(PruefungStammdatenGeaendert(STAMMDATEN, OTHER_STAMMDATEN))
        assertThat(rows("pruefung"))
            .containsExactly("""(2026-WS,"INF 007a",2027-02-08,Projektarbeit,unbenotet,f,2)""")
        assertThat(rows("pruefung_pruefer")).isEmpty()
        assertThat(rows("pruefung_studiengang")).isEmpty()

        change(PruefungEntfernt(OTHER_STAMMDATEN))
        TABLES.drop(1).forEach { assertThat(rows(it)).describedAs(it).isEmpty() }

        change(ANGELEGT)
        assertThat(rows("pruefung").single()).endsWith("benotet,f,4)")
        assertThat(rows("pruefung_pruefer")).hasSize(2)
    }

    @Test
    fun `the derived tables contain valid and deleted Bewertungen`() {
        change(ANGELEGT, BewertungEingetragen(A, NOTE_1_3), BewertungEingetragen(B, KRANK))
        assertBewertungen("1111,\"1,3\",f,2", "2222,krank,f,3")

        change(BewertungGeaendert(A, NOTE_1_3, NOTE_2_0))
        assertBewertungen("1111,\"2,0\",f,4", "2222,krank,f,3")

        change(AbweichenderNameBestaetigt(A, "Vera", "Beispiel"))
        assertBewertungen("1111,\"2,0\",f,4", "2222,krank,f,3")

        change(PruefungAbgeschlossen(2))
        assertThat(rows("pruefung").single()).endsWith("benotet,t,6)")

        change(BewertungGeloescht(A, NOTE_2_0))
        assertBewertungen("1111,\"2,0\",t,7", "2222,krank,f,3")

        change(BewertungEingetragen(A, NOTE_1_3))
        assertBewertungen("1111,\"1,3\",f,8", "2222,krank,f,3")

        change(PruefungAbschlussAufgehoben)
        assertThat(rows("pruefung").single()).endsWith("benotet,f,9)")

        // Several events for the same Bewertung in one Vorgang.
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

        val rejected = repository.change(PRUEFUNG_ID, VORGANG) { Rejected(NotAllowed) }
        val unchanged = repository.change(PRUEFUNG_ID, VORGANG) { Accepted(emptyList()) }

        assertThat(rejected).isEqualTo(Rejected(NotAllowed))
        assertThat(unchanged).isEqualTo(Accepted(repository.find(PRUEFUNG_ID)))
        assertThat(snapshot()).isEqualTo(before)
    }

    @ParameterizedTest
    @ValueSource(
        strings = ["events", "pruefung", "pruefung_pruefer", "pruefung_studiengang", "bewertung"],
    )
    fun `saves nothing if writing one of the tables fails`(table: String) {
        change(ANGELEGT, BewertungEingetragen(A, NOTE_1_3))
        val before = snapshot()
        execute(
            database.asMigration(),
            "ALTER TABLE $table ADD CONSTRAINT failure CHECK (false) NOT VALID",
        )

        assertThatThrownBy {
            change(
                PruefungStammdatenGeaendert(STAMMDATEN, STAMMDATEN.copy(name = "Neu")),
                BewertungEingetragen(B, NOTE_2_0),
            )
        }.hasStackTraceContaining("\"failure\"")

        assertThat(snapshot()).isEqualTo(before)
    }

    @Test
    fun `saves nothing if an event does not fit or the change fails`() {
        change(ANGELEGT)
        val before = snapshot()
        val otherPruefung = pruefungId("other")

        assertThatIllegalStateException()
            .isThrownBy { change(BewertungEingetragen(A, NOTE_1_3), PruefungAbgeschlossen(2)) }
            .withMessageContaining("Pruefung 2026-WS/INF 007a, event 3")
        assertThatIllegalStateException()
            .isThrownBy { change(ANGELEGT, id = otherPruefung) }
            .withMessageContaining("another Pruefung")
        // The stored format does not contain the ID, so the difference would get lost.
        val foreign = STAMMDATEN.copy(id = otherPruefung)
        listOf(
            PruefungEntfernt(foreign),
            PruefungStammdatenGeaendert(foreign, foreign.copy(name = "Neu")),
        ).forEach {
            assertThatIllegalStateException()
                .isThrownBy { change(it) }
                .withMessageContaining("Stammdaten differ")
        }
        assertThatIllegalStateException()
            .isThrownBy {
                val student = Vorgang(kennung("vb"), BenutzerRolle.Student(A, null), "Test")
                change(BewertungEingetragen(A, NOTE_1_3), vorgang = student)
            }.withMessage("Students cannot change a Pruefung")
        assertThatIllegalStateException()
            .isThrownBy { repository.change(PRUEFUNG_ID, VORGANG) { error("broken") } }
            .withMessage("broken")

        assertThat(snapshot()).isEqualTo(before)
    }

    @Test
    @Timeout(60)
    fun `a second change of the same Pruefung waits and sees the result of the first`() {
        change(ANGELEGT)
        val firstDecides = CountDownLatch(1)
        val firstMayContinue = CountDownLatch(1)
        var secondSaw: PruefungBewertungen? = null

        val first =
            CompletableFuture.supplyAsync {
                repository.change(PRUEFUNG_ID, VORGANG) {
                    firstDecides.countDown()
                    check(firstMayContinue.await(30, TimeUnit.SECONDS))
                    Accepted(listOf(BewertungEingetragen(A, NOTE_1_3)))
                }
            }
        try {
            assertThat(firstDecides.await(30, TimeUnit.SECONDS)).isTrue()
            val second =
                CompletableFuture.supplyAsync {
                    repository.change(PRUEFUNG_ID, VORGANG) {
                        secondSaw = it
                        Accepted(listOf(BewertungGeaendert(A, NOTE_1_3, NOTE_2_0)))
                    }
                }
            while (waitingForLock() == 0) {
                assertThat(second).isNotDone()
                Thread.sleep(10)
            }
            assertThat(secondSaw).isNull()
            // Another Pruefung is not affected.
            val other = pruefungId("other")
            change(PruefungAngelegt(STAMMDATEN.copy(id = other)), id = other)

            firstMayContinue.countDown()
            first.get(30, TimeUnit.SECONDS)
            second.get(30, TimeUnit.SECONDS)
        } finally {
            firstMayContinue.countDown()
        }

        assertThat(secondSaw?.bewertungen).isEqualTo(
            mapOf(
                A to GueltigeBewertung(NOTE_1_3, EventNr(2)),
            ),
        )
        assertThat(events().map { it.nr.value }).containsExactly(1, 2, 3)
    }

    @Test
    fun `the database rejects a second event with the same number in a stream`() {
        change(ANGELEGT)

        assertSqlState("23505", copyOfEvent()) // unique_violation
        execute(database.asApplication(), copyOfEvent(nr = "2"))
    }

    @Test
    fun `the application can read and add events but not change or delete them`() {
        change(ANGELEGT)
        val before = snapshot()

        listOf(
            "UPDATE events SET begruendung = 'x'",
            "DELETE FROM events",
            "TRUNCATE events",
            "ALTER TABLE events DROP CONSTRAINT events_stream_key",
            "DROP TABLE events",
        ).forEach { assertSqlState("42501", it) } // insufficient_privilege

        assertThat(snapshot()).isEqualTo(before)
    }

    @Test
    fun `fails if an event is unknown, invalid, missing or does not fit`() {
        fun assertFailure(
            nummer: String,
            message: String,
            sql: String,
        ) {
            val id = pruefungId(nummer)
            change(
                PruefungAngelegt(STAMMDATEN.copy(id = id)),
                BewertungEingetragen(matrikelnummer("987654"), NOTE_1_3),
                id = id,
            )
            // Only possible with the user for migrations.
            execute(
                database.asMigration(),
                "$sql WHERE pruefungsnummer = '$nummer' AND nr = 2",
            )
            val before = snapshot()
            listOf<() -> Unit>(
                { repository.find(id) },
                { repository.change(id, VORGANG) { Accepted(emptyList()) } },
            ).forEach { action ->
                assertThatIllegalStateException()
                    .isThrownBy { action() }
                    .withMessageStartingWith("Pruefung 2026-WS/$nummer, event 2: $message")
                    .satisfies({
                        assertThat(it.stackTraceToString()).doesNotContain("987654", "1,3", "1,5")
                    })
            }
            assertThat(snapshot()).isEqualTo(before)
        }

        assertFailure("typ", "Unknown event Neu version 1", "UPDATE events SET typ = 'Neu'")
        assertFailure(
            "version",
            "Unknown event BewertungEingetragen version 2",
            "UPDATE events SET version = 2",
        )
        assertFailure(
            "daten",
            "Invalid data in event BewertungEingetragen version 1",
            """UPDATE events SET daten = daten || '{"bewertung": "1,5"}'""",
        )
        assertFailure(
            "fit",
            "Event 2 (BewertungEingetragen) does not fit",
            """UPDATE events SET daten = daten || '{"bewertung": "bestanden"}'""",
        )
        assertFailure("case", "Different notation", "UPDATE events SET kennung = 'AMT'")
        assertFailure("spaces", "Different notation", "UPDATE events SET kennung = ' amt '")
        assertFailure("kennung", "Invalid value", "UPDATE events SET kennung = 'a b'")
        assertFailure("begruendung", "The Begründung", "UPDATE events SET begruendung = ' '")
    }

    @Test
    fun `fails if an event is missing`() {
        change(ANGELEGT, BewertungEingetragen(A, NOTE_1_3), BewertungEingetragen(B, NOTE_1_3))
        execute(database.asMigration(), "DELETE FROM events WHERE nr = 2")

        assertThatIllegalStateException()
            .isThrownBy { repository.find(PRUEFUNG_ID) }
            .withMessage("Pruefung 2026-WS/INF 007a: event 2 is missing")
    }

    private fun change(
        vararg events: PruefungEvent,
        id: PruefungId = PRUEFUNG_ID,
        vorgang: Vorgang = VORGANG,
    ): PruefungBewertungen? {
        val outcome: ActionOutcome<PruefungBewertungen?> =
            repository.change(id, vorgang) { Accepted(events.toList()) }
        return (outcome as Accepted).value
    }

    private fun events() =
        EventLog(DSL.using(database.asApplication(), SQLDialect.POSTGRES)).load(PRUEFUNG_ID)

    private fun assertBewertungen(vararg rows: String) {
        assertThat(rows("bewertung"))
            .containsExactlyElementsOf(rows.map { """(2026-WS,"INF 007a",$it)""" })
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

    private fun copyOfEvent(nr: String = "nr"): String {
        val columns =
            "typ, version, zeitpunkt, kennung, rolle, begruendung, vorgang_id, daten, semester, " +
                "pruefungsnummer"
        return "INSERT INTO events (nr, $columns) SELECT $nr, $columns FROM events"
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
