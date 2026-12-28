package sigma.adapter.persistence

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatIllegalStateException
import org.jooq.SQLDialect
import org.jooq.impl.DSL
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import sigma.OTHER_STAMMDATEN
import sigma.STAMMDATEN
import sigma.TestDatabase
import sigma.application.Aktion
import sigma.application.AngemeldeterBenutzer
import sigma.application.Rechte
import sigma.domain.ActionOutcome.Accepted
import sigma.domain.Aenderungsvorgang
import sigma.domain.BenutzerRolle
import sigma.domain.Bewertung.BESTANDEN
import sigma.domain.BewertungEingetragen
import sigma.domain.EventNummer
import sigma.domain.PruefungsblockAngelegt
import sigma.domain.PruefungsblockBewertungen
import sigma.domain.PruefungsblockEntfernt
import sigma.domain.PruefungsblockEvent
import sigma.domain.PruefungsblockId
import sigma.domain.PruefungsblockKey
import sigma.domain.PruefungsblockScope
import sigma.domain.PruefungsblockStammdatenGeaendert
import sigma.domain.key
import sigma.kennung
import sigma.matrikelnummer
import sigma.ports.KatalogReader
import sigma.pruefungsblockId
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

private val START = Instant.parse("2027-02-03T10:15:30Z")
private val BY_HAND =
    Aenderungsvorgang(kennung("amt"), BenutzerRolle.Pruefungsamt, "Prüfungsblock angelegt")
private val IMPORT =
    Aenderungsvorgang(kennung("uhoffmann"), BenutzerRolle.Pruefungsamt, "Prüfungsblöcke importiert")
private val A = pruefungsblockId(1)
private val B = pruefungsblockId(2)
private val C = pruefungsblockId(3)
private val RENAMED = STAMMDATEN.copy(namen = listOf("Neu"))
private val TABLES =
    listOf(
        "pruefungsblock_events",
        "pruefungsblock",
        "pruefungsblock_pruefer",
        "pruefungsblock_studiengang",
    ) +
        "bewertung"

/** One Aenderungsvorgang over many Pruefungsbloecke, as the import of a list needs it (user story U20). */
class JooqPruefungsblockRepositoryImportTest {
    private val database = TestDatabase().migrated()

    /** Every question for the time gets a later answer. */
    private val clock =
        object : Clock() {
            private val asked = AtomicInteger()

            override fun instant(): Instant = START.plusSeconds(asked.incrementAndGet().toLong())

            override fun getZone(): ZoneOffset = ZoneOffset.UTC

            override fun withZone(zone: ZoneId) = throw UnsupportedOperationException()
        }
    private val repository = JooqPruefungsblockRepository(database.asApplication(), clock)
    private val all =
        Rechte.scope(
            AngemeldeterBenutzer(
                kennung("uhoffmann"),
                "Ute",
                "Hoffmann",
                BenutzerRolle.Pruefungsamt,
            ),
            Aktion.KATALOG_BEARBEITEN,
        ) as PruefungsblockScope.All

    // ---------- Writing ----------

    @Test
    fun `writes the events of new and existing Pruefungsbloecke as one Aenderungsvorgang`() {
        change(A, PruefungsblockAngelegt(STAMMDATEN))
        change(
            B,
            PruefungsblockAngelegt(OTHER_STAMMDATEN),
            BewertungEingetragen(matrikelnummer("1"), BESTANDEN),
        )
        val reassigned = OTHER_STAMMDATEN.copy(pruefer = setOf(kennung("pmeier")))

        changeMany(setOf(A, B, C)) {
            mapOf(
                A to listOf(PruefungsblockStammdatenGeaendert(STAMMDATEN, RENAMED)),
                B to listOf(PruefungsblockStammdatenGeaendert(OTHER_STAMMDATEN, reassigned)),
                C to listOf(PruefungsblockAngelegt(STAMMDATEN)),
            )
        }

        // The numbers continue for every Pruefungsblock.
        assertThat(events(A).map { it.nummer.value to it.event }).containsExactly(
            1 to PruefungsblockAngelegt(STAMMDATEN),
            2 to PruefungsblockStammdatenGeaendert(STAMMDATEN, RENAMED),
        )
        assertThat(events(B).map { it.nummer.value }).containsExactly(1, 2, 3)
        assertThat(events(B).last().event)
            .isEqualTo(PruefungsblockStammdatenGeaendert(OTHER_STAMMDATEN, reassigned))
        assertThat(events(C).map { it.nummer.value to it.event })
            .containsExactly(1 to PruefungsblockAngelegt(STAMMDATEN))
        // One time, one Vorgangs-ID and one Aenderungsvorgang for all of them, other ones than before.
        val imported = listOf(events(A).last(), events(B).last(), events(C).last())
        assertThat(imported.map { it.aenderungsvorgang }.toSet()).containsExactly(IMPORT)
        assertThat(imported.map { it.zeitpunkt }.toSet()).hasSize(1)
        assertThat(imported.map { it.vorgangId }.toSet()).hasSize(1)
        val byHand = events(A).take(1) + events(B).take(2)
        assertThat(byHand.map { it.zeitpunkt }).doesNotContain(imported.first().zeitpunkt)
        assertThat(byHand.map { it.vorgangId }).doesNotContain(imported.first().vorgangId)
        assertThat((byHand.map { it.vorgangId } + imported.first().vorgangId).toSet()).hasSize(3)
        assertThat(byHand.map { it.aenderungsvorgang }.toSet()).containsExactly(BY_HAND)
    }

    @Test
    fun `the states and the derived tables follow`() {
        change(A, PruefungsblockAngelegt(STAMMDATEN))

        changeMany(setOf(A, C)) {
            mapOf(
                A to listOf(PruefungsblockStammdatenGeaendert(STAMMDATEN, RENAMED)),
                C to listOf(PruefungsblockAngelegt(OTHER_STAMMDATEN)),
            )
        }

        assertThat(repository.find(A)).isEqualTo(PruefungsblockBewertungen(RENAMED, EventNummer(2)))
        assertThat(repository.find(C))
            .isEqualTo(PruefungsblockBewertungen(OTHER_STAMMDATEN, EventNummer(1)))
        assertThat(
            query(
                "SELECT id || ' ' || array_to_string(namen, '+') || ' ' || letzte_event_nummer " +
                    "FROM pruefungsblock ORDER BY 1",
            ),
        ).containsExactly("$A Neu 2", "$C Projektarbeit 1")
        assertThat(
            query(
                "SELECT pruefungsblock_id || ' ' || kennung FROM pruefungsblock_pruefer ORDER BY 1",
            ),
        ).containsExactly("$A amüller", "$A pmeier")
        assertThat(repository.findSame(RENAMED.datum, RENAMED.beginn, setOf("Neu"))).isEqualTo(A)
    }

    @Test
    fun `several events for one Pruefungsblock are numbered in their order`() {
        changeMany(setOf(A)) {
            mapOf(
                A to
                    listOf(
                        PruefungsblockAngelegt(STAMMDATEN),
                        PruefungsblockStammdatenGeaendert(STAMMDATEN, RENAMED),
                    ),
            )
        }

        assertThat(events(A).map { it.nummer.value }).containsExactly(1, 2)
        assertThat(repository.find(A)?.stammdaten).isEqualTo(RENAMED)
    }

    @Test
    fun `saves as many Pruefungsbloecke as a list can contain`() {
        val ids = (1..2000).map(::pruefungsblockId)

        changeMany(ids) {
            ids.associateWith { id ->
                listOf(PruefungsblockAngelegt(STAMMDATEN.copy(namen = listOf("Prüfung $id"))))
            }
        }

        assertThat(
            query(
                "SELECT count(*) || ' ' || count(DISTINCT vorgang_id) FROM pruefungsblock_events",
            ),
        ).containsExactly("2000 1")
        assertThat(query("SELECT count(*) FROM pruefungsblock")).containsExactly("2000")
        assertThat(repository.reader(all).load(ids.toSet())).hasSize(2000)
    }

    @Test
    fun `no events and an empty result write nothing`() {
        change(A, PruefungsblockAngelegt(STAMMDATEN))
        val before = snapshot()

        changeMany(setOf(A, B)) { emptyMap() }
        changeMany(setOf(A, B)) { mapOf(A to emptyList(), B to emptyList()) }
        changeMany(emptySet()) { emptyMap() }

        assertThat(snapshot()).isEqualTo(before)
        assertThat(repository.find(B)).isNull()
    }

    @Test
    fun `saves nothing at all if one event does not fit or deciding fails`() {
        change(A, PruefungsblockAngelegt(STAMMDATEN))
        change(B, PruefungsblockAngelegt(STAMMDATEN), PruefungsblockEntfernt(STAMMDATEN))
        val before = snapshot()
        val valid = PruefungsblockStammdatenGeaendert(STAMMDATEN, RENAMED)
        val failing =
            listOf<Map<PruefungsblockId, List<PruefungsblockEvent>>>(
                // The Pruefungsblock exists already.
                mapOf(A to listOf(valid), C to listOf(valid)),
                mapOf(
                    C to listOf(PruefungsblockAngelegt(STAMMDATEN)),
                    A to listOf(PruefungsblockAngelegt(STAMMDATEN)),
                ),
                // The old Stammdaten differ.
                mapOf(A to listOf(valid, valid)),
                // It has been removed.
                mapOf(A to listOf(valid), B to listOf(PruefungsblockAngelegt(STAMMDATEN))),
            )

        failing.forEach { events ->
            assertThatIllegalStateException().isThrownBy { changeMany(setOf(A, B, C)) { events } }
        }
        assertThatIllegalStateException()
            .isThrownBy { changeMany(setOf(A)) { error("broken") } }
            .withMessage("broken")

        assertThat(snapshot()).isEqualTo(before)
    }

    @Test
    fun `events for a Pruefungsblock that is not locked are an error`() {
        change(A, PruefungsblockAngelegt(STAMMDATEN))
        val before = snapshot()
        val events =
            mapOf(
                A to listOf(PruefungsblockStammdatenGeaendert(STAMMDATEN, RENAMED)),
                B to listOf(PruefungsblockAngelegt(STAMMDATEN)),
            )

        assertThatIllegalStateException()
            .isThrownBy { changeMany(setOf(A)) { events } }
            .withMessage("Pruefungsblock $B is not locked")
        assertThatIllegalStateException()
            .isThrownBy {
                changeMany(setOf(A)) {
                    it.load(setOf(A, B))
                    emptyMap()
                }
            }.withMessage("A Pruefungsblock is not locked")

        assertThat(snapshot()).isEqualTo(before)
    }

    // ---------- Reading ----------

    @Test
    fun `loads the states of the Pruefungsbloecke with events, also of removed ones`() {
        change(A, PruefungsblockAngelegt(STAMMDATEN))
        change(
            B,
            PruefungsblockAngelegt(OTHER_STAMMDATEN),
            PruefungsblockEntfernt(OTHER_STAMMDATEN),
        )
        change(pruefungsblockId(4), PruefungsblockAngelegt(STAMMDATEN))
        val expected =
            mapOf(
                A to PruefungsblockBewertungen(STAMMDATEN, EventNummer(1)),
                B to PruefungsblockBewertungen(OTHER_STAMMDATEN, EventNummer(2), entfernt = true),
            )

        assertThat(repository.reader(all).load(setOf(A, B, C))).isEqualTo(expected)
        assertThat(repository.reader(all).load(emptySet())).isEmpty()
        // Under the locks an import sees the same.
        changeMany(setOf(A, B, C)) {
            assertThat(it.load(setOf(A, B, C))).isEqualTo(expected)
            assertThat(it.load(setOf(B))).isEqualTo(expected - A)
            emptyMap()
        }
    }

    @Test
    fun `finds the Pruefungsbloecke of some days without removed ones`() {
        val nextDay =
            STAMMDATEN.copy(
                datum = STAMMDATEN.datum.plusDays(1),
                namen = listOf("B", "A"),
            )
        change(A, PruefungsblockAngelegt(STAMMDATEN))
        change(B, PruefungsblockAngelegt(nextDay))
        change(C, PruefungsblockAngelegt(OTHER_STAMMDATEN))
        change(
            pruefungsblockId(4),
            PruefungsblockAngelegt(STAMMDATEN),
            PruefungsblockEntfernt(STAMMDATEN),
        )
        // Equal ones are both found.
        change(pruefungsblockId(5), PruefungsblockAngelegt(STAMMDATEN.copy(pruefer = emptySet())))
        val days = setOf(STAMMDATEN.datum, nextDay.datum, STAMMDATEN.datum.plusYears(1))
        val expected =
            mapOf(
                A to STAMMDATEN.key,
                B to PruefungsblockKey(nextDay.datum, nextDay.beginn, setOf("A", "B")),
                pruefungsblockId(5) to STAMMDATEN.key,
            )

        assertThat(repository.reader(all).withDatum(days)).isEqualTo(expected)
        assertThat(repository.reader(all).withDatum(emptySet())).isEmpty()
        changeMany(
            emptySet(),
        ) { assertThat(it.withDatum(days)).isEqualTo(expected).let { emptyMap() } }
    }

    @Test
    fun `a key shows no names as text`() {
        assertThat(STAMMDATEN.key).hasToString("PruefungsblockKey(2027-02-01, 08:00)")
    }

    // ---------- Locks ----------

    @Test
    @Timeout(60)
    fun `a second import waits for the first and sees what it has written`() {
        val secondSaw = mutableListOf<Set<PruefungsblockId>>()

        // The lists name different Pruefungsbloecke, and still the second one waits.
        whileFirstDecides(
            first = A,
            then = {
                changeMany(setOf(B)) {
                    secondSaw += it.withDatum(setOf(STAMMDATEN.datum)).keys
                    emptyMap()
                }
            },
            waits = true,
        )

        assertThat(secondSaw).containsExactly(setOf(A))
    }

    @Test
    @Timeout(60)
    fun `a change of a Pruefungsblock of the list waits for the import`() {
        var changeSaw: PruefungsblockBewertungen? = null

        whileFirstDecides(
            first = A,
            then = {
                repository.change(A, BY_HAND) {
                    changeSaw = it
                    Accepted(emptyList())
                }
            },
            waits = true,
        )

        assertThat(changeSaw).isEqualTo(PruefungsblockBewertungen(STAMMDATEN, EventNummer(1)))
    }

    @Test
    @Timeout(60)
    fun `a change of another Pruefungsblock does not wait for the import`() {
        whileFirstDecides(
            first = A,
            then = { change(B, PruefungsblockAngelegt(OTHER_STAMMDATEN)) },
            waits = false,
        )

        assertThat(repository.find(B)).isNotNull()
    }

    @Test
    @Timeout(60)
    fun `an import waits for a change of a Pruefungsblock of its list`() {
        change(A, PruefungsblockAngelegt(STAMMDATEN))
        val changeDecides = CountDownLatch(1)
        val changeMayContinue = CountDownLatch(1)
        var importSaw: PruefungsblockBewertungen? = null
        val changing =
            CompletableFuture.supplyAsync {
                repository.change(A, BY_HAND) {
                    changeDecides.countDown()
                    check(changeMayContinue.await(30, TimeUnit.SECONDS))
                    Accepted(listOf(PruefungsblockStammdatenGeaendert(STAMMDATEN, RENAMED)))
                }
            }
        try {
            assertThat(changeDecides.await(30, TimeUnit.SECONDS)).isTrue()
            val importing =
                CompletableFuture.runAsync {
                    changeMany(setOf(A, B)) {
                        importSaw = it.load(setOf(A)).getValue(A)
                        emptyMap()
                    }
                }
            while (waitingForLock() == 0) {
                assertThat(importing).isNotDone()
                Thread.sleep(10)
            }
            changeMayContinue.countDown()
            changing.get(30, TimeUnit.SECONDS)
            importing.get(30, TimeUnit.SECONDS)
        } finally {
            changeMayContinue.countDown()
        }

        assertThat(importSaw).isEqualTo(PruefungsblockBewertungen(RENAMED, EventNummer(2)))
    }

    /**
     * An import creates the Pruefungsblock [first] and stays in its transaction until [then] has
     * either waited for a lock or ended, as [waits] says.
     */
    private fun whileFirstDecides(
        first: PruefungsblockId,
        then: () -> Unit,
        waits: Boolean,
    ) {
        val firstDecides = CountDownLatch(1)
        val firstMayContinue = CountDownLatch(1)
        val importing =
            CompletableFuture.runAsync {
                changeMany(setOf(first)) {
                    firstDecides.countDown()
                    check(firstMayContinue.await(30, TimeUnit.SECONDS))
                    mapOf(first to listOf(PruefungsblockAngelegt(STAMMDATEN)))
                }
            }
        try {
            assertThat(firstDecides.await(30, TimeUnit.SECONDS)).isTrue()
            val second = CompletableFuture.runAsync(then)
            if (waits) {
                while (waitingForLock() == 0) {
                    assertThat(second).isNotDone()
                    Thread.sleep(10)
                }
                assertThat(second).isNotDone()
            } else {
                second.get(30, TimeUnit.SECONDS)
                assertThat(importing).isNotDone()
            }
            firstMayContinue.countDown()
            importing.get(30, TimeUnit.SECONDS)
            second.get(30, TimeUnit.SECONDS)
        } finally {
            firstMayContinue.countDown()
        }
    }

    private fun changeMany(
        ids: Collection<PruefungsblockId>,
        decide: (KatalogReader) -> Map<PruefungsblockId, List<PruefungsblockEvent>>,
    ) = repository.changeMany(IMPORT, all, ids.toSet(), decide)

    private fun change(
        id: PruefungsblockId,
        vararg events: PruefungsblockEvent,
    ) {
        check(repository.change(id, BY_HAND) { Accepted(events.toList()) } is Accepted)
    }

    private fun events(id: PruefungsblockId) =
        EventLog(DSL.using(database.asApplication(), SQLDialect.POSTGRES)).load(id)

    private fun snapshot(): Map<String, List<String>> =
        TABLES.associateWith { query("SELECT t::text FROM $it t ORDER BY 1") }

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
}
