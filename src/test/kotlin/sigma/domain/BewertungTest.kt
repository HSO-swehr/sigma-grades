package sigma.domain

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import sigma.domain.Bewertung.BESTANDEN
import sigma.domain.Bewertung.FEHLT
import sigma.domain.Bewertung.KRANK
import sigma.domain.Bewertung.NICHT_BESTANDEN
import sigma.domain.Bewertung.NOTE_1_0
import sigma.domain.Bewertung.NOTE_1_3
import sigma.domain.Bewertung.NOTE_2_0
import sigma.domain.Bewertung.NOTE_3_0
import sigma.domain.Bewertung.NOTE_4_0
import sigma.domain.Bewertung.NOTE_5_0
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

    /** Requirements, section 5. */
    @Test
    fun `every Bewertung has the notation of the requirements, which reads as itself`() {
        assertThat(Bewertung.entries.map { it.notation }).containsExactly(
            "1,0",
            "1,3",
            "1,7",
            "2,0",
            "2,3",
            "2,7",
            "3,0",
            "3,3",
            "3,7",
            "4,0",
            "4,3",
            "4,7",
            "5,0",
            "bestanden",
            "nicht bestanden",
            "krank",
            "fehlt",
            "taeuschung",
        )
        Bewertung.entries.forEach { assertThat(Bewertung.of(it.notation)).isEqualTo(it) }
    }

    @Test
    fun `a Note is read as a number with a comma or a dot, compared by its value`() {
        val noten = Bewertung.entries.filter { it.name.startsWith("NOTE_") }

        noten.forEach { note ->
            val (whole, tenth) = note.notation.split(",")
            val notations =
                listOf("$whole,$tenth", "$whole.$tenth", "$whole,${tenth}0", "$whole.${tenth}00") +
                    listOf(" $whole,$tenth ", "0$whole,$tenth")
            notations.forEach { assertThat(Bewertung.of(it)).describedAs(it).isEqualTo(note) }
        }
        // A whole number is the Note with a zero after the comma.
        assertThat(listOf("1", "2", "3", "4", "5").map(Bewertung::of))
            .containsExactly(NOTE_1_0, NOTE_2_0, NOTE_3_0, NOTE_4_0, NOTE_5_0)
    }

    @Test
    fun `words are read in any case, with further spaces and with an umlaut`() {
        val notations =
            mapOf(
                "Bestanden" to BESTANDEN,
                "BESTANDEN" to BESTANDEN,
                "Nicht bestanden" to NICHT_BESTANDEN,
                "NICHT  BESTANDEN" to NICHT_BESTANDEN,
                " nicht\tbestanden " to NICHT_BESTANDEN,
                "nicht\u00a0bestanden" to NICHT_BESTANDEN,
                "Krank" to KRANK,
                " krank " to KRANK,
                "FEHLT" to FEHLT,
                "täuschung" to TAEUSCHUNG,
                "Täuschung" to TAEUSCHUNG,
                "TÄUSCHUNG" to TAEUSCHUNG,
                // The umlaut as a letter and a combining mark.
                "ta\u0308uschung" to TAEUSCHUNG,
                "Taeuschung" to TAEUSCHUNG,
                "TAEUSCHUNG" to TAEUSCHUNG,
            )

        notations.forEach { (text, bewertung) ->
            assertThat(Bewertung.of(text)).describedAs(text).isEqualTo(bewertung)
        }
    }

    @Test
    fun `everything else is no Bewertung, and nothing is rounded`() {
        val texts =
            listOf("", " ", "1,5", "1,34", "1,29", "1,2999999999999998", "6", "6,0", "0,7", "0") +
                listOf("5,3", "1,", ",3", "1.3.0", "1,3,0", "-1,3", "+1,3", "1 ,3", "1;3") +
                listOf("1E+20", "1e0", "0x1") +
                listOf("nb", "be", "b", "bestanden!", "nichtbestanden", "nicht-bestanden") +
                listOf("tauschung", "krank 1,3", "1,3 krank", "WAHR", "#REF!", "１,３")

        texts.forEach { assertThat(Bewertung.of(it)).describedAs(it).isNull() }
    }

    @Test
    fun `a text that is longer than every notation is not looked at`() {
        val zeros = "0".repeat(17)

        assertThat(Bewertung.of("1,3$zeros")).isEqualTo(NOTE_1_3)
        assertThat(Bewertung.of("1,3${zeros}0")).isNull()
        assertThat(Bewertung.of("nicht      bestanden")).isEqualTo(NICHT_BESTANDEN)
        assertThat(Bewertung.of("nicht       bestanden")).isNull()
    }

    private fun allowed(art: BewertungArt) = Bewertung.entries.filter { art in it.arten }.toSet()
}
