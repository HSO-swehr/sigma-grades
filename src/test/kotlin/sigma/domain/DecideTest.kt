package sigma.domain

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import sigma.STAMMDATEN
import sigma.matrikelnummer

class DecideTest {
    private val command = PruefungsblockAnlegen(STAMMDATEN)

    @Test
    fun `a new Pruefungsblock has no Bewertungen`() {
        val outcome = decide(null, command)

        val event = PruefungsblockAngelegt(STAMMDATEN)
        assertThat(outcome).isEqualTo(ActionOutcome.Accepted(listOf(event)))
        assertThat(evolve(null, event, EventNr(1)).zustand)
            .isEqualTo(ZustandPruefungsblock.OHNE_BEWERTUNGEN)
    }

    @Test
    fun `an existing Pruefungsblock cannot be created again`() {
        val existing = PruefungsblockBewertungen(STAMMDATEN, version = EventNr(1))

        assertThat(decide(existing, command))
            .isEqualTo(ActionOutcome.Rejected(CommandRejection.PRUEFUNGSBLOCK_EXISTS))
    }

    @Test
    fun `a removed Pruefungsblock cannot be created again`() {
        val removed = PruefungsblockBewertungen(STAMMDATEN, version = EventNr(2), entfernt = true)

        assertThat(decide(removed, command))
            .isEqualTo(ActionOutcome.Rejected(CommandRejection.PRUEFUNGSBLOCK_EXISTS))
    }

    @Test
    fun `the Zustand follows from Bewertungen and Abschluss`() {
        val bewertungen =
            mapOf(
                matrikelnummer("1") to GueltigeBewertung(Bewertung.KRANK, EventNr(2)),
            )
        val pruefungsblock =
            PruefungsblockBewertungen(
                STAMMDATEN,
                EventNr(2),
                bewertungen,
                hatteBewertungen = true,
            )

        assertThat(pruefungsblock.zustand).isEqualTo(ZustandPruefungsblock.BEWERTUNGEN_EINGETRAGEN)
        assertThat(pruefungsblock.copy(abgeschlossen = true).zustand)
            .isEqualTo(ZustandPruefungsblock.ABGESCHLOSSEN)
        // After the last one has been deleted.
        assertThat(pruefungsblock.copy(bewertungen = emptyMap()).zustand)
            .isEqualTo(ZustandPruefungsblock.OHNE_BEWERTUNGEN)
    }

    @Test
    fun `the text of a command for logs contains no names`() {
        assertThat("$command").isEqualTo("PruefungsblockAnlegen")
    }
}
