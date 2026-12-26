package sigma.adapter.persistence.benutzerdatenbank

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.postgresql.util.PSQLException
import sigma.TestDatabase
import sigma.application.AccessResult
import sigma.application.DenialReason
import sigma.application.Pruefungsamt
import sigma.application.Zugang
import sigma.domain.Authentication
import sigma.domain.Benutzer
import sigma.domain.BenutzerRolle
import sigma.domain.Studium
import sigma.execute
import sigma.kennung
import sigma.matrikelnummer
import sigma.studiengangId

class JooqBenutzerDirectoryTest {
    private val database = TestDatabase().migrated()
    private val repository = JooqBenutzerRepository(database.asMigration())
    private val directory = JooqBenutzerDirectory(database.asApplication())

    private val people =
        listOf(
            BenutzerRolle.Student(matrikelnummer("123"), Studium(studiengangId("AI"), 3)),
            BenutzerRolle.Student(matrikelnummer("125"), Studium(studiengangId("WIN"))),
            BenutzerRolle.Student(matrikelnummer("124"), null),
            BenutzerRolle.Pruefer,
            BenutzerRolle.Pruefungsamt,
            null,
        ).mapIndexed { i, rolle -> Benutzer(kennung("benutzer$i"), "Vera", "Müster", rolle) }

    @Test
    fun `finds people with all their data`() {
        repository.addOrUpdate(people)

        people.forEach { assertThat(directory.find(it.kennung)).isEqualTo(it) }
        assertThat(directory.find(kennung("unknown"))).isNull()
    }

    @Test
    fun `finds many students by their Matrikelnummern`() {
        repository.addOrUpdate(people)
        deactivate(people[0])

        val found =
            directory.findStudenten(
                setOf("125", "999", "123").map(::matrikelnummer).toSet(),
            )

        assertThat(found)
            .isEqualTo(
                mapOf(matrikelnummer("123") to people[0], matrikelnummer("125") to people[1]),
            )
        assertThat(directory.findStudenten(emptySet())).isEmpty()
        val many = (1..5000).map { matrikelnummer("$it") }.toSet()
        assertThat(directory.findStudenten(many).values).containsExactlyInAnyOrder(
            people[0],
            people[1],
            people[2],
        )
    }

    @Test
    fun `finds many people by their Kennungen, each like a single one`() {
        repository.addOrUpdate(people)
        val student = people[0]
        val pruefer = people[3]
        val withoutRolle = people[5]
        listOf(student, withoutRolle).forEach(::deactivate)
        // Somebody who was a Pruefer and has left the university.
        execute(
            database.asMigration(),
            "UPDATE benutzer SET aktiv = false, rolle = NULL " +
                "WHERE kennung = '${pruefer.kennung.value}'",
        )
        val kennungen = (people.map { it.kennung } + kennung("unknown")).toSet()

        val found = directory.findMany(kennungen)

        // The inactive student, but neither the former Pruefer nor the one without a Rolle.
        assertThat(found.keys).containsExactlyInAnyOrder(
            people[0].kennung,
            people[1].kennung,
            people[2].kennung,
            people[4].kennung,
        )
        kennungen.forEach { assertThat(found[it]).isEqualTo(directory.find(it)) }
        assertThat(found[student.kennung]).isEqualTo(student)
        assertThat(directory.findMany(emptySet())).isEmpty()
        assertThat(directory.findMany(setOf(kennung("unknown")))).isEmpty()
        val many = (1..5000).map { kennung("k$it") }.toSet() + people[4].kennung
        assertThat(directory.findMany(many)).isEqualTo(mapOf(people[4].kennung to people[4]))
    }

    @Test
    fun `finds an inactive student, but nobody else who is inactive`() {
        repository.addOrUpdate(people)
        val student = people.first()
        val withoutRolle = people.last()
        listOf(student, withoutRolle).forEach(::deactivate)

        assertThat(directory.find(student.kennung)).isEqualTo(student)
        assertThat(directory.find(withoutRolle.kennung)).isNull()

        repository.addOrUpdate(listOf(withoutRolle))
        assertThat(directory.find(withoutRolle.kennung)).isEqualTo(withoutRolle)
    }

    @Test
    fun `the configuration does not make an inactive person a member of the Pruefungsamt`() {
        repository.addOrUpdate(people)
        val kennung = people.last().kennung
        val success = Authentication.Successful(kennung, null)
        val zugang = Zugang({ _, _ -> success }, directory, Pruefungsamt(setOf(kennung)))
        assertThat(zugang.login("", "")).isInstanceOf(AccessResult.Granted::class.java)

        deactivate(people.last())

        val denied = AccessResult.Denied(kennung, DenialReason.UNKNOWN)
        assertThat(zugang.login("", "")).isEqualTo(denied)
        assertThat(zugang.check(kennung, null)).isEqualTo(denied)
    }

    @ParameterizedTest
    @ValueSource(strings = ["pruefer", "pruefungsamt"])
    fun `inactive people have no other Rolle than Student`(rolle: String) {
        assertThatThrownBy {
            execute(
                database.asMigration(),
                "INSERT INTO benutzer VALUES ('x', 'X', 'Y', '$rolle', NULL, NULL, false)",
            )
        }.isInstanceOfSatisfying(PSQLException::class.java) {
            assertThat(it.sqlState).isEqualTo("23514") // check_violation
        }
    }

    private fun deactivate(benutzer: Benutzer) =
        execute(
            database.asMigration(),
            "UPDATE benutzer SET aktiv = false WHERE kennung = '${benutzer.kennung.value}'",
        )
}
