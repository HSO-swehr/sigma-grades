package sigma.main

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import sigma.adapter.persistence.benutzerdatenbank.BenutzerSourceResult
import sigma.domain.Rolle

/** Later tests and the test system rely on these cases (user story U3). */
class TestdatenTest {
    private val benutzer = (testdaten().read() as BenutzerSourceResult.Valid).benutzer
    private val names = benutzer.flatMap { listOf(it.vorname, it.nachname) }

    @Test
    fun `contain every Rolle and a Benutzer without one`() {
        assertThat(benutzer.map { it.rolle })
            .hasAtLeastOneElementOfType(Rolle.Student::class.java)
            .contains(Rolle.Pruefer, Rolle.Pruefungsamt, null)
    }

    @Test
    fun `contain two Pruefer with the same Nachname`() {
        val nachnamen = benutzer.filter { it.rolle == Rolle.Pruefer }.map { it.nachname }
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
        val students = benutzer.mapNotNull { it.rolle as? Rolle.Student }
        assertThat(students).anyMatch { it.studiengang == null }
        assertThat(students).anyMatch { it.studiengang != null && it.fachsemester == null }
        assertThat(students).anyMatch { it.studiengang != null && it.fachsemester != null }
    }
}
