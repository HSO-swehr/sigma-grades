package sigma.adapter.persistence

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatIllegalStateException
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.postgresql.util.PSQLException
import sigma.TestDatabase
import sigma.benutzer
import sigma.domain.Umgebung
import sigma.execute
import sigma.startServer
import javax.sql.DataSource

class ResetTestDataTest {
    @Test
    fun `deletes tables and data and runs all migrations again`() {
        val database = TestDatabase().ready()
        execute(database.asMigration(), "CREATE TABLE extra (id int)")
        execute(database.asMigration(), "INSERT INTO extra VALUES (1)")
        assertThat(tables(database.asMigration())).contains("extra")

        resetTestData(database.url, TestDatabase.MIGRATION, "")

        assertThat(tables(database.asMigration()))
            .isEqualTo(tables(TestDatabase().migrated().asMigration()))
        startServer(database).close()
        assertThatThrownBy { execute(database.asApplication(), "CREATE TABLE extra (id int)") }
            .isInstanceOfSatisfying(PSQLException::class.java) {
                assertThat(it.sqlState).isEqualTo("42501") // insufficient_privilege
            }
    }

    @Test
    fun `refuses if the database is not marked as test`() {
        val unmarked = TestDatabase().migrated()
        val production = TestDatabase().migrated()
        UmgebungMarking(production.asMigration()).mark(Umgebung.PRODUKTION)

        listOf(unmarked, production).forEach { database ->
            execute(
                database.asMigration(),
                "INSERT INTO benutzer VALUES ('x', 'X', 'Y', NULL, NULL, NULL)",
            )

            assertThatIllegalStateException().isThrownBy {
                resetTestData(database.url, TestDatabase.MIGRATION, "")
            }

            assertThat(database.benutzer()).hasSize(1)
        }
    }

    private fun tables(dataSource: DataSource): List<String> =
        dataSource.connection.use { connection ->
            connection.metaData.getTables(null, "public", null, arrayOf("TABLE")).use {
                generateSequence { if (it.next()) it.getString("TABLE_NAME") else null }.toList()
            }
        }
}
