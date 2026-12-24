package sigma.main

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import sigma.domain.Benutzer
import sigma.domain.BenutzerRolle
import sigma.domain.BewertungArt
import java.text.Normalizer

/** The initial data of the test system and of local instances (user stories U3 and U6). */
class TestdatenTest {
    private val benutzer = testusers()
    private val pruefungsbloecke = testpruefungsbloecke()

    @Test
    fun `contain students of three Studiengaenge and people of every Rolle`() {
        val studiengaenge =
            benutzer.mapNotNull { (it.rolle as? BenutzerRolle.Student)?.studium?.studiengang }
        assertThat(studiengaenge).hasSize(10)
        assertThat(studiengaenge.map { it.value }.toSet())
            .containsExactlyInAnyOrder("AI-B", "AKI-B", "WIN-B")
        assertThat(benutzer.filter { it.rolle == BenutzerRolle.Pruefungsamt }).hasSize(3)
        assertThat(benutzer.filter { it.rolle == BenutzerRolle.Pruefer }).hasSize(9)
        assertThat(benutzer).hasSize(22)
    }

    @Test
    fun `a Kennung is the first letter and the Nachname, with a digit if it is taken`() {
        benutzer.groupBy(::expectedKennung).forEach { (expected, same) ->
            assertThat(same.map { it.kennung.value })
                .isEqualTo(same.indices.map { if (it == 0) expected else "$expected${it + 1}" })
        }
        assertThat(benutzer.map { it.kennung.value }).contains("sfink", "sfink2", "jsuesskirsche")
    }

    @Test
    fun `contain ten Pruefungsbloecke, at least one for each Pruefer`() {
        assertThat(pruefungsbloecke).hasSize(10)
        assertThat(pruefungsbloecke.flatMap { it.pruefer }.toSet())
            .isEqualTo(
                benutzer
                    .filter { it.rolle == BenutzerRolle.Pruefer }
                    .map { it.kennung.value }
                    .toSet(),
            )
        assertThat(pruefungsbloecke.flatMap { it.studiengaenge }.toSet())
            .containsExactlyInAnyOrder("AI-B", "AKI-B", "WIN-B")
        assertThat(pruefungsbloecke.map { it.art }).contains(*BewertungArt.entries.toTypedArray())
    }

    @Test
    fun `contain Pruefungsbloecke with one and with several names`() {
        assertThat(pruefungsbloecke.map { it.namen.size }).contains(1, 2, 3)
        assertThat(pruefungsbloecke.flatMap { it.namen })
            .doesNotHaveDuplicates()
            .allSatisfy { assertThat(it).isNotBlank().isEqualTo(it.trim()) }
    }

    /** No two are the same in the sense of the requirements, section 4.1. */
    @Test
    fun `contain two Pruefungsbloecke at the same time with different Pruefer`() {
        val keys = pruefungsbloecke.map { listOf(it.semester, it.datum, it.beginn, it.pruefer) }
        assertThat(keys).doesNotHaveDuplicates()
        assertThat(pruefungsbloecke.map { Triple(it.semester, it.datum, it.beginn) })
            .hasSizeGreaterThan(keys.map { it.take(3) }.toSet().size)
    }

    private fun expectedKennung(benutzer: Benutzer): String {
        val name =
            (benutzer.vorname.take(1) + benutzer.nachname)
                .lowercase()
                .replace("ä", "ae")
                .replace("ö", "oe")
                .replace("ü", "ue")
                .replace("ß", "ss")
        return Normalizer.normalize(name, Normalizer.Form.NFD).filter { it in 'a'..'z' }
    }
}
