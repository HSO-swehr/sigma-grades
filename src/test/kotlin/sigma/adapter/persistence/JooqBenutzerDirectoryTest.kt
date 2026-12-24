package sigma.adapter.persistence

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.postgresql.util.PSQLException
import sigma.TestDatabase
import sigma.domain.Benutzer
import sigma.domain.Benutzerkennung
import sigma.domain.Matrikelnummer
import sigma.domain.Rolle
import sigma.execute
import sigma.studiengangId

class JooqBenutzerDirectoryTest {
    private val database = TestDatabase().migrated()
    private val repository = JooqBenutzerRepository(database.asApplication())
    private val directory = JooqBenutzerDirectory(database.asApplication())

    private val people =
        listOf(
            Rolle.Student(Matrikelnummer.of("123")!!, studiengangId("AI"), 3),
            Rolle.Student(Matrikelnummer.of("125")!!, studiengangId("WIN")),
            Rolle.Student(Matrikelnummer.of("124")!!, null),
            Rolle.Pruefer,
            Rolle.Pruefungsamt,
            null,
        ).mapIndexed { i, rolle -> Benutzer(kennung("benutzer$i"), "Vera", "Müster", rolle) }

    @Test
    fun `finds people with all their data`() {
        repository.addOrUpdate(people)

        people.forEach { assertThat(directory.find(it.kennung)).isEqualTo(it) }
        assertThat(directory.find(kennung("unknown"))).isNull()
    }

    @Test
    fun `finds inactive people, and the next import makes them active again`() {
        repository.addOrUpdate(people)
        val inactive = listOf(people.first(), people.last())
        inactive.forEach {
            execute(
                database.asApplication(),
                "UPDATE benutzer SET aktiv = false WHERE kennung = '${it.kennung.value}'",
            )
            assertThat(directory.find(it.kennung)).isEqualTo(it.copy(aktiv = false))
        }

        repository.addOrUpdate(inactive)

        inactive.forEach { assertThat(directory.find(it.kennung)).isEqualTo(it) }
    }

    @ParameterizedTest
    @ValueSource(strings = ["pruefer", "pruefungsamt"])
    fun `inactive people have no other Rolle than Student`(rolle: String) {
        assertThatThrownBy {
            execute(
                database.asApplication(),
                "INSERT INTO benutzer VALUES ('x', 'X', 'Y', '$rolle', NULL, NULL, false)",
            )
        }.isInstanceOfSatisfying(PSQLException::class.java) {
            assertThat(it.sqlState).isEqualTo("23514") // check_violation
        }
    }

    private fun kennung(text: String) = Benutzerkennung.of(text)!!
}
