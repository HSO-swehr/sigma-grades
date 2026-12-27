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
import sigma.domain.BenutzerRolle
import sigma.domain.Bewertung
import sigma.domain.BewertungEingetragen
import sigma.domain.Matrikelnummer
import sigma.domain.PruefungsblockAngelegt
import sigma.domain.PruefungsblockEvent
import sigma.domain.Semester
import sigma.domain.Vorgang
import sigma.kennung
import sigma.main.studiengaenge
import sigma.matrikelnummer
import sigma.ports.BenutzerDirectory
import java.time.Clock

private val PRUEFUNGSAMT =
    AngemeldeterBenutzer(kennung("uhoffmann"), "Ute", "Hoffmann", BenutzerRolle.Pruefungsamt)
private val BY_HAND = Vorgang(kennung("irichter"), BenutzerRolle.Pruefungsamt, "Test")

/** What the pages of the Pruefungsbloecke ask the Benutzerverzeichnis for. */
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
            Semester.of("2026-WS")!!,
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
        val list = pruefungsbloecke.list(PRUEFUNGSAMT, null)!!
        assertThat(list.pruefungsbloecke).hasSize(1)
        assertThat(directory.requests).isEmpty()
    }

    private fun store(vararg events: PruefungsblockEvent) {
        val outcome =
            repository.change(PRUEFUNGSBLOCK_ID, BY_HAND) {
                ActionOutcome.Accepted(events.toList())
            }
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
