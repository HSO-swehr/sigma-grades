package sigma

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import sigma.domain.BenutzerRolle

/** Other tests rely on these cases (user story U3). */
class TestBenutzerTest {
    private val benutzer = testBenutzer()
    private val names = benutzer.flatMap { listOf(it.vorname, it.nachname) }

    @Test
    fun `contain every Rolle and a Benutzer without one`() {
        assertThat(benutzer.map { it.rolle })
            .hasAtLeastOneElementOfType(BenutzerRolle.Student::class.java)
            .contains(BenutzerRolle.Pruefer, BenutzerRolle.Pruefungsamt, null)
    }

    @Test
    fun `contain two Pruefer with the same Nachname`() {
        val nachnamen = benutzer.filter { it.rolle == BenutzerRolle.Pruefer }.map { it.nachname }
        assertThat(nachnamen.groupBy { it }.values.map { it.size }).contains(2)
    }

    @Test
    fun `contain special names`() {
        assertThat(names).anyMatch { it.contains(Regex("[äöüÄÖÜ]")) }
        assertThat(names).anyMatch { it.contains(Regex("[éèêç]")) }
        assertThat(names).anyMatch { "-" in it }
        assertThat(benutzer.map { it.vorname }).anyMatch { " " in it }
    }

    @Test
    fun `contain students with and without Studiengang and Fachsemester`() {
        val students = benutzer.mapNotNull { it.rolle as? BenutzerRolle.Student }
        assertThat(students).anyMatch { it.studium == null }
        assertThat(students).anyMatch { it.studium != null && it.studium.fachsemester == null }
        assertThat(students).anyMatch { it.studium?.fachsemester != null }
    }
}
