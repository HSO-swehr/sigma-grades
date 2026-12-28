package sigma.application

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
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
import sigma.domain.BewertungGeloescht
import sigma.domain.CommandRejection
import sigma.domain.EventNummer
import sigma.domain.PersonName
import sigma.domain.PruefungsblockAbgeschlossen
import sigma.domain.PruefungsblockAbschlussAufgehoben
import sigma.domain.PruefungsblockAngelegt
import sigma.domain.PruefungsblockEntfernt
import sigma.domain.PruefungsblockEvent
import sigma.domain.PruefungsblockId
import sigma.domain.PruefungsblockStammdatenGeaendert
import sigma.domain.Semester
import sigma.domain.ZustandPruefungsblock
import sigma.execute
import sigma.kennung
import sigma.main.studiengaenge
import sigma.matrikelnummer
import sigma.ports.PruefungsblockRepository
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
private val ANOTHER = BewertungEingetragen(matrikelnummer("100003"), Bewertung.FEHLT)

/** With two Bewertungen, see [AbschlussTest.restore]. */
private val VERSION = EventNummer(3)

/** After the Abschluss of these two, see [AbschlussTest.closeByHand]. */
private val CLOSED_VERSION = EventNummer(4)
private const val WHY = "Falsche Datei"

/**
 * Closing a Pruefungsblock (user story U10) and revoking the Abschluss (user story U16), without
 * the server.
 */
class AbschlussTest {
    private val repository =
        JooqPruefungsblockRepository(database.asApplication(), Clock.systemUTC())
    private val interfering = InterferingRepository(repository)
    private val abschluss = abschluss(interfering)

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
            BewertungEingetragen(matrikelnummer("999999"), Bewertung.KRANK),
            BewertungEingetragen(matrikelnummer("100001"), Bewertung.NOTE_1_3),
        )
    }

    @Test
    fun `the assigned Pruefer and the Pruefungsamt see all Bewertungen and close`() {
        listOf(PRUEFER, PRUEFUNGSAMT).forEach {
            restore()
            val details = abschluss.find(it, ID)!!
            assertThat(details.version).isEqualTo(VERSION)
            assertThat(details.pruefungsblock.id).isEqualTo(ID)
            assertThat(details.pruefungsblock.stammdaten).isEqualTo(KLAUSUR)
            assertThat(details.pruefungsblock.zustand)
                .isEqualTo(ZustandPruefungsblock.BEWERTUNGEN_EINGETRAGEN)
            assertThat(details.bewertungen).containsExactly(
                BewertungAnsicht(
                    matrikelnummer("100001"),
                    PersonName("Anna", "Müller"),
                    Bewertung.NOTE_1_3,
                ),
                BewertungAnsicht(matrikelnummer("999999"), null, Bewertung.KRANK),
            )

            assertThat(abschluss.close(it, ID, VERSION)).isEqualTo(AbschlussResult.Closed)

            assertThat(repository.find(ID)!!.abgeschlossen).isTrue()
            assertThat(abschluss.find(it, ID)!!.pruefungsblock.zustand)
                .isEqualTo(ZustandPruefungsblock.ABGESCHLOSSEN)
        }
    }

    @Test
    fun `a student and another Pruefer find nothing and close nothing`() {
        listOf(STUDENT, OTHER_PRUEFER).forEach {
            assertThat(abschluss.find(it, ID)).isNull()
            listOf(VERSION, EventNummer(2), null).forEach { version ->
                assertThat(abschluss.close(it, ID, version)).isEqualTo(AbschlussResult.NotFound)
            }
        }
        assertOpen()
        // They do not even get as far as the lock.
        assertThat(interfering.outcomes).isEmpty()
    }

    @Test
    fun `an unknown and a removed Pruefungsblock look like a missing permission`() {
        val removed = pruefungsblockId(2)
        store(removed, PruefungsblockAngelegt(KLAUSUR), PruefungsblockEntfernt(KLAUSUR))

        listOf(removed, pruefungsblockId(99)).forEach {
            assertThat(abschluss.find(PRUEFUNGSAMT, it)).isNull()
            assertThat(abschluss.close(PRUEFUNGSAMT, it, EventNummer(2)))
                .isEqualTo(AbschlussResult.NotFound)
        }
    }

    @Test
    fun `a missing and another version are outdated`() {
        listOf(null, EventNummer(2), EventNummer(4)).forEach {
            assertThat(abschluss.close(PRUEFER, ID, it)).isEqualTo(AbschlussResult.Outdated)
        }
        assertOpen()
    }

    @Test
    fun `without Bewertungen and after the Abschluss there is nothing to close`() {
        val empty = pruefungsblockId(2)
        store(empty, PruefungsblockAngelegt(KLAUSUR))
        assertThat(abschluss.find(PRUEFER, empty)!!.bewertungen).isEmpty()
        assertThat(abschluss.close(PRUEFER, empty, EventNummer(1)))
            .isEqualTo(AbschlussResult.NotClosable)
        assertThat(repository.find(empty)!!.letzteEventNummer).isEqualTo(EventNummer(1))

        store(ID, PruefungsblockAbgeschlossen(2))
        assertThat(
            abschluss.close(PRUEFER, ID, EventNummer(4)),
        ).isEqualTo(AbschlussResult.NotClosable)
        assertThat(repository.find(ID)!!.letzteEventNummer).isEqualTo(EventNummer(4))
    }

    /** Otherwise somebody could close the version of Bewertungen that he has not seen. */
    @Test
    fun `the version belongs to the Bewertungen that are shown`() {
        val uploading =
            object : PruefungsblockRepository by repository {
                /** Somebody uploads after every time that the state was loaded. */
                override fun find(id: PruefungsblockId) =
                    repository.find(id).also { store(ID, ANOTHER) }
            }

        val details = abschluss(uploading).find(PRUEFER, ID)!!

        assertThat(details.version).isEqualTo(VERSION)
        assertThat(details.bewertungen).hasSize(2)
        assertThat(abschluss.close(PRUEFER, ID, details.version))
            .isEqualTo(AbschlussResult.Outdated)
        assertOpen()
    }

    // ---------- Somebody else is faster than the lock ----------

    @Test
    fun `a Pruefer who loses the assignment right before the lock closes nothing`() {
        interfering.before = {
            store(ID, PruefungsblockStammdatenGeaendert(KLAUSUR, WITHOUT_PRUEFER))
        }

        assertThat(abschluss.close(PRUEFER, ID, VERSION)).isEqualTo(AbschlussResult.NotFound)

        assertOpen()
    }

    @Test
    fun `the permission is checked again with the state under the lock`() {
        // With the same version, so that only the permission can reject it.
        interfering.underLock = { it.copy(stammdaten = WITHOUT_PRUEFER) }

        assertThat(abschluss.close(PRUEFER, ID, VERSION)).isEqualTo(AbschlussResult.NotFound)

        assertThat(interfering.outcomes)
            .containsExactly(ActionOutcome.Rejected(CommandRejection.PRUEFUNGSBLOCK_MISSING))
        assertOpen()
    }

    @Test
    fun `an event right before the lock makes the seen state outdated`() {
        interfering.before = { store(ID, ANOTHER) }
        assertThat(abschluss.close(PRUEFER, ID, VERSION)).isEqualTo(AbschlussResult.Outdated)
        assertOpen()

        // Somebody else has closed it. There is no second event.
        interfering.before = { store(ID, PruefungsblockAbgeschlossen(3)) }
        assertThat(abschluss.close(PRUEFER, ID, EventNummer(4))).isEqualTo(AbschlussResult.Outdated)
        assertThat(repository.find(ID)!!.letzteEventNummer).isEqualTo(EventNummer(5))
    }

    // ---------- Revoking ----------

    @Test
    fun `only the Pruefungsamt revokes an Abschluss`() {
        closeByHand()
        listOf(STUDENT, PRUEFER, OTHER_PRUEFER).forEach {
            assertThat(abschluss.findToRevoke(it, ID)).isNull()
            listOf(CLOSED_VERSION, VERSION, null).forEach { version ->
                assertThat(abschluss.revoke(it, ID, version, WHY))
                    .isEqualTo(RevocationResult.NotFound)
            }
        }
        // They do not even get as far as the lock.
        assertThat(interfering.outcomes).isEmpty()
        val before = abschluss.findToRevoke(PRUEFUNGSAMT, ID)!!
        assertThat(before.id).isEqualTo(ID)
        assertThat(before.version).isEqualTo(CLOSED_VERSION)
        assertThat(before.stammdaten).isEqualTo(KLAUSUR)
        assertThat(before.zustand).isEqualTo(ZustandPruefungsblock.ABGESCHLOSSEN)
        assertThat(before.anzahl).isEqualTo(2)

        assertThat(abschluss.revoke(PRUEFUNGSAMT, ID, CLOSED_VERSION, WHY))
            .isEqualTo(RevocationResult.Revoked)

        val after = abschluss.findToRevoke(PRUEFUNGSAMT, ID)!!
        assertThat(after.version).isEqualTo(EventNummer(5))
        assertThat(after.zustand).isEqualTo(ZustandPruefungsblock.BEWERTUNGEN_EINGETRAGEN)
        assertThat(after.anzahl).isEqualTo(2)
    }

    @Test
    fun `an unknown and a removed Pruefungsblock have no Abschluss to revoke`() {
        val removed = pruefungsblockId(2)
        store(removed, PruefungsblockAngelegt(KLAUSUR), PruefungsblockEntfernt(KLAUSUR))

        listOf(removed, pruefungsblockId(99)).forEach {
            assertThat(abschluss.findToRevoke(PRUEFUNGSAMT, it)).isNull()
            assertThat(abschluss.revoke(PRUEFUNGSAMT, it, EventNummer(2), WHY))
                .isEqualTo(RevocationResult.NotFound)
        }
    }

    @Test
    fun `without an Abschluss there is nothing to revoke`() {
        // Also with a wrong Begruendung: correcting it would not help.
        listOf(WHY, "").forEach {
            assertThat(abschluss.revoke(PRUEFUNGSAMT, ID, VERSION, it))
                .isEqualTo(RevocationResult.NotRevocable)
        }
        assertThat(repository.find(ID)!!.letzteEventNummer).isEqualTo(VERSION)
    }

    @Test
    fun `an outdated state comes before a wrong Begruendung`() {
        closeByHand()

        listOf(null, VERSION, EventNummer(5)).forEach { version ->
            listOf(WHY, "").forEach {
                assertThat(abschluss.revoke(PRUEFUNGSAMT, ID, version, it))
                    .isEqualTo(RevocationResult.Outdated)
            }
        }
        mapOf(
            " \n" to BegruendungError.MISSING,
            "x\u200By" to BegruendungError.INVISIBLE_CHARACTERS,
            "x".repeat(501) to BegruendungError.TOO_LONG,
        ).forEach { (begruendung, error) ->
            val result = abschluss.revoke(PRUEFUNGSAMT, ID, CLOSED_VERSION, begruendung)
            result as RevocationResult.InvalidBegruendung
            assertThat(result.error).isEqualTo(error)
            assertThat(result.checked.version).isEqualTo(CLOSED_VERSION)
        }
        assertThat(interfering.outcomes).isEmpty()
        assertThat(repository.find(ID)!!.letzteEventNummer).isEqualTo(CLOSED_VERSION)
    }

    @Test
    fun `whoever is faster than the lock prevents the revocation`() {
        val note = BewertungGeloescht(matrikelnummer("100001"), Bewertung.NOTE_1_3)
        val krank = BewertungGeloescht(matrikelnummer("999999"), Bewertung.KRANK)
        val changes =
            listOf(
                listOf(PruefungsblockAbschlussAufgehoben),
                listOf(ANOTHER),
                // Another one deletes the last Bewertung, and that has revoked it already.
                listOf(note, krank, PruefungsblockAbschlussAufgehoben),
            )
        changes.forEach { events ->
            restore()
            closeByHand()
            interfering.before = { store(ID, *events.toTypedArray()) }

            assertThat(abschluss.revoke(PRUEFUNGSAMT, ID, CLOSED_VERSION, WHY))
                .isEqualTo(RevocationResult.Outdated)

            // There is no second event.
            assertThat(repository.find(ID)!!.letzteEventNummer).isEqualTo(
                EventNummer(
                    4 + events.size,
                ),
            )
        }
    }

    @Test
    fun `the rules for revoking are checked again with the state under the lock`() {
        closeByHand()
        // With the same version, so that only this rule can reject it.
        interfering.underLock = { it.copy(abgeschlossen = false) }

        assertThat(abschluss.revoke(PRUEFUNGSAMT, ID, CLOSED_VERSION, WHY))
            .isEqualTo(RevocationResult.NotRevocable)

        interfering.underLock = { it.copy(entfernt = true) }
        assertThat(abschluss.revoke(PRUEFUNGSAMT, ID, CLOSED_VERSION, WHY))
            .isEqualTo(RevocationResult.NotFound)
        assertThat(interfering.outcomes).containsExactly(
            ActionOutcome.Rejected(CommandRejection.NOT_ABGESCHLOSSEN),
            ActionOutcome.Rejected(CommandRejection.PRUEFUNGSBLOCK_MISSING),
        )
        assertThat(repository.find(ID)!!.letzteEventNummer).isEqualTo(CLOSED_VERSION)
    }

    /** The two Bewertungen of [restore] are abgeschlossen then. */
    private fun closeByHand() = store(ID, PruefungsblockAbgeschlossen(2))

    private fun assertOpen() = assertThat(repository.find(ID)!!.abgeschlossen).isFalse()

    private fun abschluss(repository: PruefungsblockRepository) =
        Abschluss(
            repository,
            Pruefungsbloecke(
                repository,
                JooqPruefungsblockQueries(database.asApplication()),
                JooqBenutzerDirectory(database.asApplication()),
                studiengaenge(),
                Semester.of("2026-WS")!!,
            ),
        )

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
