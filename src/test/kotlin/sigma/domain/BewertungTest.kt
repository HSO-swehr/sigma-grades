package sigma.domain

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import sigma.domain.Bewertung.BESTANDEN
import sigma.domain.Bewertung.FEHLT
import sigma.domain.Bewertung.KRANK
import sigma.domain.Bewertung.NICHT_BESTANDEN
import sigma.domain.Bewertung.TAEUSCHUNG

class BewertungTest {
    /** Requirements, section 5. */
    @Test
    fun `the Art der Bewertung defines the allowed values`() {
        val both = setOf(KRANK, FEHLT, TAEUSCHUNG)
        val noten = Bewertung.entries.filter { it.name.startsWith("NOTE_") }

        assertThat(noten).hasSize(13)
        assertThat(allowed(BewertungArt.BENOTET)).isEqualTo(noten.toSet() + both)
        assertThat(allowed(BewertungArt.UNBENOTET))
            .isEqualTo(setOf(BESTANDEN, NICHT_BESTANDEN) + both)
    }

    private fun allowed(art: BewertungArt) = Bewertung.entries.filter { art in it.arten }.toSet()
}
