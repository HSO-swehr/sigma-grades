package sigma.domain

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import sigma.PRUEFUNG_ID
import sigma.STAMMDATEN
import sigma.matrikelnummer

class DecideTest {
    private val command = PruefungAnlegen(PRUEFUNG_ID, STAMMDATEN)

    @Test
    fun `a new Pruefung has no Bewertungen`() {
        val outcome = decide(null, command)

        val event = PruefungAngelegt(PRUEFUNG_ID, STAMMDATEN)
        assertThat(outcome).isEqualTo(ActionOutcome.Accepted(listOf(event)))
        assertThat(
            evolve(null, event, EventNr(1))?.zustand,
        ).isEqualTo(ZustandPruefung.OHNE_BEWERTUNGEN)
    }

    @Test
    fun `an existing Pruefung cannot be created again`() {
        val existing = PruefungBewertungen(PRUEFUNG_ID, STAMMDATEN, version = EventNr(1))
        assertThat(decide(existing, command))
            .isEqualTo(ActionOutcome.Rejected(CommandRejection.PRUEFUNG_EXISTS))
    }

    @Test
    fun `the Zustand follows from Bewertungen and Abschluss`() {
        val bewertungen =
            mapOf(
                matrikelnummer("1") to GueltigeBewertung(Bewertung.KRANK, EventNr(2)),
            )
        val pruefung =
            PruefungBewertungen(
                PRUEFUNG_ID,
                STAMMDATEN,
                EventNr(2),
                bewertungen,
                hatteBewertungen = true,
            )

        assertThat(pruefung.zustand).isEqualTo(ZustandPruefung.BEWERTUNGEN_EINGETRAGEN)
        assertThat(pruefung.copy(abgeschlossen = true).zustand)
            .isEqualTo(ZustandPruefung.ABGESCHLOSSEN)
        // After the last one has been deleted.
        assertThat(pruefung.copy(bewertungen = emptyMap()).zustand)
            .isEqualTo(ZustandPruefung.OHNE_BEWERTUNGEN)
    }
}
