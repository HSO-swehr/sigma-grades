package sigma.adapter.persistence.benutzerdatenbank

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.postgresql.util.PSQLException
import sigma.TestDatabase
import sigma.adapter.persistence.maintenanceDataSource
import sigma.benutzer
import sigma.domain.Benutzer
import sigma.domain.BenutzerRolle
import sigma.domain.Benutzerkennung
import sigma.domain.Kohorte
import sigma.domain.Matrikelnummer
import sigma.execute
import sigma.studiengangId

class JooqBenutzerRepositoryTest {
    private val database = TestDatabase().migrated()
    private val repository =
        JooqBenutzerRepository(maintenanceDataSource(database.url, TestDatabase.MIGRATION, ""))

    @Test
    fun `adds people with all their data`() {
        val taken =
            repository.addOrUpdate(
                listOf(
                    student("vb", "123"),
                    Benutzer(kennung("pm"), "Paul", "Müster", BenutzerRolle.Pruefer),
                    Benutzer(kennung("amt"), "Anton", "Amtmann", BenutzerRolle.Pruefungsamt),
                    Benutzer(kennung("nora"), "Nora", "Niemand", null),
                ),
            )

        assertThat(taken).isEmpty()
        assertThat(rows()).containsExactly(
            "amt|Anton|Amtmann|pruefungsamt|null|null",
            "nora|Nora|Niemand|null|null|null",
            "pm|Paul|Müster|pruefer|null|null",
            "vb|Vera|Beispiel|student|123|AI3",
        )
    }

    @Test
    fun `updates known people and leaves the others unchanged`() {
        repository.addOrUpdate(listOf(student("a", "1"), student("b", "2")))

        repository.addOrUpdate(
            listOf(
                Benutzer(kennung("a"), "Neu", "Name", BenutzerRolle.Pruefer),
                student("c", "3"),
            ),
        )

        assertThat(rows()).containsExactly(
            "a|Neu|Name|pruefer|null|null",
            "b|Vera|Beispiel|student|2|AI3",
            "c|Vera|Beispiel|student|3|AI3",
        )
    }

    @Test
    fun `finds known people by their Kennung in any case`() {
        repository.addOrUpdate(listOf(student("ΟΣ", "1")))

        repository.addOrUpdate(listOf(student("οσ", "2")))

        assertThat(rows()).containsExactly("οσ|Vera|Beispiel|student|2|AI3")
    }

    @Test
    fun `people in the file can swap their Matrikelnummern`() {
        repository.addOrUpdate(listOf(student("a", "1"), student("b", "2")))

        val taken = repository.addOrUpdate(listOf(student("a", "2"), student("b", "1")))

        assertThat(taken).isEmpty()
        assertThat(rows()).containsExactly(
            "a|Vera|Beispiel|student|2|AI3",
            "b|Vera|Beispiel|student|1|AI3",
        )
    }

    @Test
    fun `changes nothing if a Matrikelnummer belongs to somebody else`() {
        repository.addOrUpdate(listOf(student("a", "1"), student("b", "2")))
        val before = rows()

        val taken = repository.addOrUpdate(listOf(student("c", "3"), student("d", "2")))

        assertThat(taken).containsExactly(MatrikelnummerTaken(kennung("d"), kennung("b")))
        assertThat(rows()).isEqualTo(before)
    }

    @Test
    fun `a failure in the middle changes nothing and does not reveal personal data`() {
        repository.addOrUpdate(listOf(student("a", "1")))
        val before = rows()
        execute(
            database.asMigration(),
            "ALTER TABLE benutzer ADD CONSTRAINT failure CHECK (kennung <> 'broken')",
        )
        val broken = student("broken", "987654").copy(nachname = "Geheim")

        assertThatThrownBy {
            repository.addOrUpdate(
                listOf(student("a", "5"), student("b", "2"), broken, student("c", "3")),
            )
        }.hasStackTraceContaining("\"failure\"").satisfies({
            assertThat(it.stackTraceToString()).doesNotContain("Geheim", "987654")
        })

        assertThat(rows()).isEqualTo(before)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "INSERT INTO benutzer VALUES ('x', 'X', 'Y', 'pruefungsamt', NULL, NULL)",
            "UPDATE benutzer SET rolle = 'pruefungsamt'",
            "UPDATE benutzer SET vorname = 'Z' WHERE kennung = 'a'",
            "DELETE FROM benutzer",
            "TRUNCATE benutzer",
            "ALTER TABLE benutzer ADD COLUMN extra int",
        ],
    )
    fun `the application may only read people`(sql: String) {
        repository.addOrUpdate(listOf(student("a", "1")))
        val before = rows()

        assertThatThrownBy { execute(database.asApplication(), sql) }
            .isInstanceOfSatisfying(PSQLException::class.java) {
                assertThat(it.sqlState).isEqualTo("42501") // insufficient_privilege
            }

        // Read as the application.
        assertThat(rows()).isEqualTo(before).hasSize(1)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "'Upper', 'X', 'Y', NULL, NULL, NULL",
            "'', 'X', 'Y', NULL, NULL, NULL",
            "'x', '', 'Y', NULL, NULL, NULL",
            "'x', 'X', '', NULL, NULL, NULL",
            "'x', 'X', 'Y', 'admin', NULL, NULL",
            "'x', 'X', 'Y', '', NULL, NULL",
            "'x', 'X', 'Y', 'student', NULL, NULL",
            "'x', 'X', 'Y', 'pruefer', '1', NULL",
            "'x', 'X', 'Y', NULL, '1', NULL",
            "'x', 'X', 'Y', 'student', '01', NULL",
            "'x', 'X', 'Y', 'student', '1', ''",
            "'x', 'X', 'Y', 'pruefungsamt', NULL, 'AI'",
            "'x', 'X', 'Y', NULL, NULL, 'AI'",
            "'x', 'X', 'Y', 'student', '1', NULL, true, 3",
            "'x', 'X', 'Y', 'student', '1', 'AI', true, 0",
        ],
    )
    fun `the database rejects invalid people`(values: String) {
        assertSqlState("23514", "INSERT INTO benutzer VALUES ($values)") // check_violation
    }

    @Test
    fun `the database rejects a Matrikelnummer that is used twice`() {
        execute(
            database.asMigration(),
            "INSERT INTO benutzer VALUES ('a', 'X', 'Y', 'student', '1', NULL)",
        )
        assertSqlState(
            "23505", // unique_violation
            "INSERT INTO benutzer VALUES ('b', 'X', 'Y', 'student', '1', NULL)",
        )
    }

    private fun assertSqlState(
        state: String,
        sql: String,
    ) {
        assertThatThrownBy { execute(database.asMigration(), sql) }
            .isInstanceOfSatisfying(PSQLException::class.java) {
                assertThat(it.sqlState).isEqualTo(state)
            }
    }

    private fun rows() = database.benutzer()

    private fun kennung(text: String) = Benutzerkennung.of(text)!!

    private fun student(
        kennung: String,
        nummer: String,
    ) = Benutzer(
        kennung(kennung),
        "Vera",
        "Beispiel",
        BenutzerRolle.Student(Matrikelnummer.of(nummer)!!, Kohorte(studiengangId("AI"), 3)),
    )
}
