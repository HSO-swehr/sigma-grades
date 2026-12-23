package sigma.main

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import sigma.domain.PersonSourceResult
import sigma.domain.Rolle

/** Later tests and the test system rely on these cases (user story U3). */
class TestdatenTest {
    private val people = (testdaten().read() as PersonSourceResult.Valid).people
    private val names = people.flatMap { listOf(it.vorname, it.nachname) }

    @Test
    fun `contain every Rolle, a person with two and one without`() {
        assertThat(people.map { it.rollen }).contains(
            setOf(Rolle.STUDENT),
            setOf(Rolle.PRUEFER),
            setOf(Rolle.PRUEFUNGSAMT),
            setOf(Rolle.PRUEFER, Rolle.PRUEFUNGSAMT),
            emptySet(),
        )
    }

    @Test
    fun `contain two Pruefer with the same Nachname`() {
        val nachnamen = people.filter { Rolle.PRUEFER in it.rollen }.map { it.nachname }
        assertThat(nachnamen.groupBy { it }.values.map { it.size }).contains(2)
    }

    @Test
    fun `contain special names`() {
        assertThat(names).anyMatch { it.contains(Regex("[äöüÄÖÜ]")) }
        assertThat(names).anyMatch { it.contains(Regex("[éèêç]")) }
        assertThat(names).anyMatch { "-" in it }
        assertThat(people.map { it.vorname }).anyMatch { " " in it }
    }

    @Test
    fun `contain students with and without a Studiengang`() {
        val students = people.filter { Rolle.STUDENT in it.rollen }
        assertThat(students).anyMatch { it.studiengang == null }
        assertThat(students).anyMatch { it.studiengang != null }
    }
}
