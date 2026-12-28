package sigma.application

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import sigma.STAMMDATEN
import sigma.TestDatabase
import sigma.adapter.persistence.JooqPruefungsblockRepository
import sigma.domain.ActionOutcome
import sigma.domain.Aenderungsvorgang
import sigma.domain.BenutzerRolle
import sigma.domain.Bewertung
import sigma.domain.BewertungEingetragen
import sigma.domain.CommandRejection
import sigma.domain.EventNummer
import sigma.domain.PruefungsblockAbgeschlossen
import sigma.domain.PruefungsblockAngelegt
import sigma.domain.PruefungsblockEntfernt
import sigma.domain.PruefungsblockEvent
import sigma.domain.PruefungsblockId
import sigma.domain.PruefungsblockStammdatenGeaendert
import sigma.domain.ZustandPruefungsblock
import sigma.execute
import sigma.kennung
import sigma.matrikelnummer
import sigma.pruefungsblockId
import java.time.Clock

private val PRUEFUNGSAMT =
    AngemeldeterBenutzer(kennung("uhoffmann"), "Ute", "Hoffmann", BenutzerRolle.Pruefungsamt)
private val PRUEFER =
    AngemeldeterBenutzer(kennung("tfischer"), "Thomas", "Fischer", BenutzerRolle.Pruefer)
private val OTHER_PRUEFER =
    AngemeldeterBenutzer(kennung("sfischer"), "Sabine", "Fischer", BenutzerRolle.Pruefer)
private val STUDENT =
    AngemeldeterBenutzer(
        kennung("amueller"),
        "Anna",
        "Müller",
        BenutzerRolle.Student(matrikelnummer("100001"), null),
    )
private val BY_HAND = Aenderungsvorgang(kennung("irichter"), BenutzerRolle.Pruefungsamt, "Test")
private val ID = pruefungsblockId(1)
private val KLAUSUR = STAMMDATEN.copy(pruefer = setOf(kennung("tfischer")))
private val WITHOUT_PRUEFER = KLAUSUR.copy(pruefer = emptySet())

/** With two Bewertungen, see [BewertungenTest.restore]. */
private val VERSION = EventNummer(3)

/** Deleting all Bewertungen of a Pruefungsblock (user story U32), without the server. */
class BewertungenTest {
    private val repository =
        JooqPruefungsblockRepository(database.asApplication(), Clock.systemUTC())
    private val interfering = InterferingRepository(repository)
    private val bewertungen = Bewertungen(interfering)

    @BeforeEach
    fun restore() {
        execute(
            database.asMigration(),
            "TRUNCATE pruefungsblock_events, pruefungsblock, pruefungsblock_pruefer, " +
                "pruefungsblock_studiengang, bewertung",
        )
        store(
            ID,
            PruefungsblockAngelegt(KLAUSUR),
            BewertungEingetragen(matrikelnummer("100001"), Bewertung.NOTE_1_3),
            BewertungEingetragen(matrikelnummer("100002"), Bewertung.KRANK),
        )
    }

    @Test
    fun `the assigned Pruefer and the Pruefungsamt delete all Bewertungen`() {
        listOf(PRUEFER, PRUEFUNGSAMT).forEach {
            restore()
            val summary = bewertungen.find(it, ID)!!
            assertThat(summary.id).isEqualTo(ID)
            assertThat(summary.version).isEqualTo(VERSION)
            assertThat(summary.stammdaten).isEqualTo(KLAUSUR)
            assertThat(summary.anzahl).isEqualTo(2)
            assertThat(summary.zustand).isEqualTo(ZustandPruefungsblock.BEWERTUNGEN_EINGETRAGEN)

            assertThat(bewertungen.deleteAll(it, ID, VERSION)).isEqualTo(DeletionResult.Deleted(2))

            assertThat(repository.find(ID)!!.bewertungen).isEmpty()
            assertThat(bewertungen.find(it, ID)!!.anzahl).isZero()
        }
    }

    @Test
    fun `a student and another Pruefer find nothing and delete nothing`() {
        listOf(STUDENT, OTHER_PRUEFER).forEach {
            assertThat(bewertungen.find(it, ID)).isNull()
            listOf(VERSION, EventNummer(2), null).forEach { version ->
                assertThat(bewertungen.deleteAll(it, ID, version))
                    .isEqualTo(DeletionResult.NotFound)
            }
        }
        assertUnchanged()
        // They do not even get as far as the lock.
        assertThat(interfering.outcomes).isEmpty()
    }

    @Test
    fun `an unknown and a removed Pruefungsblock look like a missing permission`() {
        val removed = pruefungsblockId(2)
        store(removed, PruefungsblockAngelegt(KLAUSUR), PruefungsblockEntfernt(KLAUSUR))

        listOf(removed, pruefungsblockId(99)).forEach {
            assertThat(bewertungen.find(PRUEFUNGSAMT, it)).isNull()
            assertThat(bewertungen.deleteAll(PRUEFUNGSAMT, it, EventNummer(2)))
                .isEqualTo(DeletionResult.NotFound)
        }
    }

    @Test
    fun `without Bewertungen and after the Abschluss nothing can be deleted`() {
        store(ID, PruefungsblockAbgeschlossen(2))
        assertThat(bewertungen.find(PRUEFER, ID)!!.zustand)
            .isEqualTo(ZustandPruefungsblock.ABGESCHLOSSEN)
        assertThat(bewertungen.deleteAll(PRUEFER, ID, EventNummer(4)))
            .isEqualTo(DeletionResult.NotDeletable)
        assertUnchanged()

        val empty = pruefungsblockId(2)
        store(empty, PruefungsblockAngelegt(KLAUSUR))
        assertThat(bewertungen.find(PRUEFER, empty)!!.zustand)
            .isEqualTo(ZustandPruefungsblock.OHNE_BEWERTUNGEN)
        assertThat(bewertungen.deleteAll(PRUEFER, empty, EventNummer(1)))
            .isEqualTo(DeletionResult.NotDeletable)
        assertThat(repository.find(empty)!!.letzteEventNummer).isEqualTo(EventNummer(1))
    }

    // ---------- Somebody else is faster than the lock ----------

    @Test
    fun `a Pruefer who loses the assignment right before the lock deletes nothing`() {
        interfering.before = {
            store(ID, PruefungsblockStammdatenGeaendert(KLAUSUR, WITHOUT_PRUEFER))
        }

        assertThat(bewertungen.deleteAll(PRUEFER, ID, VERSION)).isEqualTo(DeletionResult.NotFound)

        assertUnchanged()
    }

    @Test
    fun `the permission is checked again with the state under the lock`() {
        // With the same version, so that only the permission can reject it.
        interfering.underLock = { it.copy(stammdaten = WITHOUT_PRUEFER) }

        assertThat(bewertungen.deleteAll(PRUEFER, ID, VERSION)).isEqualTo(DeletionResult.NotFound)

        assertThat(interfering.outcomes)
            .containsExactly(ActionOutcome.Rejected(CommandRejection.PRUEFUNGSBLOCK_MISSING))
        assertUnchanged()
    }

    @Test
    fun `an event right before the lock makes the seen state outdated`() {
        val another = BewertungEingetragen(matrikelnummer("100003"), Bewertung.FEHLT)
        interfering.before = { store(ID, another) }
        assertThat(bewertungen.deleteAll(PRUEFER, ID, VERSION)).isEqualTo(DeletionResult.Outdated)

        interfering.before = { store(ID, PruefungsblockAbgeschlossen(3)) }
        assertThat(bewertungen.deleteAll(PRUEFER, ID, EventNummer(4)))
            .isEqualTo(DeletionResult.Outdated)

        assertThat(repository.find(ID)!!.bewertungen).hasSize(3)
    }

    private fun assertUnchanged() = assertThat(repository.find(ID)!!.bewertungen).hasSize(2)

    private fun store(
        id: PruefungsblockId,
        vararg events: PruefungsblockEvent,
    ) {
        val outcome = repository.change(id, BY_HAND) { ActionOutcome.Accepted(events.toList()) }
        check(outcome is ActionOutcome.Accepted)
    }

    private companion object {
        val database = TestDatabase().withBenutzer()
    }
}
