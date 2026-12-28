package sigma.application

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import sigma.PRUEFUNGSBLOCK_ID
import sigma.STAMMDATEN
import sigma.TestBenutzerDirectory
import sigma.TestDatabase
import sigma.adapter.persistence.JooqPruefungsblockRepository
import sigma.domain.ActionOutcome
import sigma.domain.Aenderungsvorgang
import sigma.domain.BenutzerRolle
import sigma.domain.EventNummer
import sigma.domain.PruefungsblockAngelegt
import sigma.domain.PruefungsblockBewertungen
import sigma.domain.PruefungsblockEvent
import sigma.domain.PruefungsblockId
import sigma.domain.PruefungsblockStammdaten
import sigma.domain.PruefungsblockStammdatenGeaendert
import sigma.execute
import sigma.kennung
import sigma.main.studiengaenge
import sigma.ports.PruefungsblockRepository
import sigma.pruefungsblockId
import sigma.studiengangIds
import sigma.testBenutzer
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime

private val STORED =
    STAMMDATEN.copy(
        pruefer = setOf(kennung("tfischer")),
        studiengaenge = studiengangIds("AI-B"),
    )
private val PRUEFUNGSAMT =
    AngemeldeterBenutzer(kennung("uhoffmann"), "Ute", "Hoffmann", BenutzerRolle.Pruefungsamt)
private val SOMEBODY_ELSE =
    Aenderungsvorgang(kennung("irichter"), BenutzerRolle.Pruefungsamt, "Test")
private val OTHER_ID = pruefungsblockId(2)

/**
 * What [Katalog] answers if somebody else saves between two of its steps. Requests to the complete
 * server meet such a moment only by chance, so the repository of this test saves exactly then.
 */
class KatalogTest {
    private val repository =
        SavingAfterFind(JooqPruefungsblockRepository(database.asApplication(), Clock.systemUTC()))
    private val directory = TestBenutzerDirectory(*testBenutzer().toTypedArray())
    private val katalog =
        Katalog(repository, directory, studiengaenge(), StammdatenRules(directory, studiengaenge()))

    @BeforeEach
    fun empty() {
        execute(
            database.asMigration(),
            "TRUNCATE pruefungsblock_events, pruefungsblock, pruefungsblock_pruefer, " +
                "pruefungsblock_studiengang, bewertung",
        )
    }

    /**
     * Two people send the same change for the same version, and the other one is saved after this
     * one has loaded the state. The saved change is no other Pruefungsblock that exists already,
     * also not with the names in another order.
     */
    @ParameterizedTest
    @CsvSource(
        "2027-02-02, 08:00, Einführung in die Informatik|Informatik 1, false",
        "2027-02-01, 09:00, Einführung in die Informatik|Informatik 1, false",
        "2027-02-01, 08:00, Algebra|Analysis, false",
        "2027-02-01, 08:00, Algebra|Analysis, true",
        "2027-07-08, 13:30, Projektarbeit, false",
    )
    fun `a change that somebody else has saved meanwhile is outdated and no duplicate`(
        datum: LocalDate,
        beginn: LocalTime,
        namen: String,
        otherOrder: Boolean,
    ) {
        write(PruefungsblockAngelegt(STORED))
        val saved = STORED.copy(datum = datum, beginn = beginn, namen = namen.split("|"))
        repository.afterFind = { write(PruefungsblockStammdatenGeaendert(STORED, saved)) }
        val entered = if (otherOrder) saved.copy(namen = saved.namen.reversed()) else saved

        val result = katalog.change(PRUEFUNGSAMT, PRUEFUNGSBLOCK_ID, EventNummer(1), input(entered))

        assertThat(result).isEqualTo(ChangeResult.Outdated)
        val pruefungsblock = repository.find(PRUEFUNGSBLOCK_ID)
        assertThat(pruefungsblock?.letzteEventNummer).isEqualTo(EventNummer(2))
        assertThat(pruefungsblock?.stammdaten).isEqualTo(saved)
    }

    /**
     * The input equals another Pruefungsblock, and somebody else changes this one after it was
     * loaded. An error about the other one would hide the newer state (ADR 7).
     */
    @Test
    fun `an outdated change is outdated, also if its input exists already`() {
        write(PruefungsblockAngelegt(STORED))
        val other = STORED.copy(datum = LocalDate.of(2027, 2, 2))
        write(PruefungsblockAngelegt(other), id = OTHER_ID)
        val newer = STORED.copy(beginn = LocalTime.of(9, 0))
        repository.afterFind = { write(PruefungsblockStammdatenGeaendert(STORED, newer)) }

        val result = katalog.change(PRUEFUNGSAMT, PRUEFUNGSBLOCK_ID, EventNummer(1), input(other))

        assertThat(result).isEqualTo(ChangeResult.Outdated)
        assertThat(repository.find(PRUEFUNGSBLOCK_ID)?.stammdaten).isEqualTo(newer)
        assertThat(repository.find(OTHER_ID)?.letzteEventNummer).isEqualTo(EventNummer(1))
    }

    /** Nobody saves meanwhile: the error names the other Pruefungsblock, and nothing changes. */
    @Test
    fun `a change of the seen state that exists already is rejected with the other one`() {
        write(PruefungsblockAngelegt(STORED))
        val other = STORED.copy(datum = LocalDate.of(2027, 2, 2))
        write(PruefungsblockAngelegt(other), id = OTHER_ID)

        val result = katalog.change(PRUEFUNGSAMT, PRUEFUNGSBLOCK_ID, EventNummer(1), input(other))

        assertThat(result).isEqualTo(ChangeResult.Rejected(setOf(InputError.EXISTS), OTHER_ID))
        assertThat(repository.find(PRUEFUNGSBLOCK_ID))
            .isEqualTo(PruefungsblockBewertungen(STORED, EventNummer(1)))
    }

    private fun write(
        vararg events: PruefungsblockEvent,
        id: PruefungsblockId = PRUEFUNGSBLOCK_ID,
    ) {
        val saved = ActionOutcome.Accepted(events.toList())
        val outcome = repository.change(id, SOMEBODY_ELSE) { saved }
        check(outcome is ActionOutcome.Accepted)
    }

    private fun input(stammdaten: PruefungsblockStammdaten) =
        PruefungsblockInput(
            datum = stammdaten.datum,
            beginn = stammdaten.beginn,
            namen = stammdaten.namen,
            art = stammdaten.art,
            pruefer = stammdaten.pruefer.map { it.value }.toSet(),
            studiengaenge = stammdaten.studiengaenge.map { it.value }.toSet(),
        )

    private companion object {
        val database = TestDatabase().ready()
    }
}

/** Runs [afterFind] once, right after a state was loaded: the moment when somebody else saves. */
private class SavingAfterFind(
    private val repository: PruefungsblockRepository,
) : PruefungsblockRepository by repository {
    var afterFind: () -> Unit = {}

    override fun find(id: PruefungsblockId): PruefungsblockBewertungen? {
        val state = repository.find(id)
        val save = afterFind
        afterFind = {}
        save()
        return state
    }
}
