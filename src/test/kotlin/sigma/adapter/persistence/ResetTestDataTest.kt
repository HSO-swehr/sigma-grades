package sigma.adapter.persistence

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.postgresql.util.PSQLException
import sigma.TestDatabase
import sigma.execute
import sigma.startServer
import javax.sql.DataSource

class ResetTestDataTest {
    @Test
    fun `deletes tables and data and runs all migrations again`() {
        val database = TestDatabase().migrated()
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

    private fun tables(dataSource: DataSource): List<String> =
        dataSource.connection.use { connection ->
            connection.metaData.getTables(null, "public", null, arrayOf("TABLE")).use {
                generateSequence { if (it.next()) it.getString("TABLE_NAME") else null }.toList()
            }
        }
}
