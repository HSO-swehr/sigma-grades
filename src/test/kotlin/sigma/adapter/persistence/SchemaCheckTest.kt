package sigma.adapter.persistence

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.postgresql.util.PSQLException
import sigma.TestDatabase
import sigma.execute
import sigma.startServer

private const val V1 = "V1__zugriff_auf_schema_historie.sql"

class SchemaCheckTest {
    @Test
    fun `reads the applied migrations as user of the application`() {
        val database = TestDatabase().migrated()

        val check = SchemaCheck(database.asApplication())

        assertThat(check.appliedMigrations()).contains(V1)
        assertThatCode { check.requireAllMigrations() }.doesNotThrowAnyException()
    }

    @Test
    fun `accepts migrations of a newer version`() {
        val database = TestDatabase().migrated()
        execute(
            database.asMigration(),
            """
            INSERT INTO flyway_schema_history
                (installed_rank, version, description, type, script, installed_by, execution_time,
                 success)
            VALUES (9999, '9999', 'newer', 'SQL', 'V9999__newer.sql', 'test', 0, true)
            """,
        )

        val check = SchemaCheck(database.asApplication())

        assertThatCode { check.requireAllMigrations() }.doesNotThrowAnyException()
    }

    @Test
    fun `the server does not start if a migration is missing`() {
        val database = TestDatabase().migrated()
        execute(database.asMigration(), "DELETE FROM flyway_schema_history WHERE script = '$V1'")

        assertThatThrownBy { startServer(database).close() }.hasStackTraceContaining(V1)
    }

    @Test
    fun `the server does not start and does not migrate if the database is empty`() {
        val database = TestDatabase()

        assertThatThrownBy { startServer(database).close() }
            .hasStackTraceContaining("Migrations are missing in the database")

        assertThat(SchemaCheck(database.asMigration()).appliedMigrations()).isEmpty()
    }

    @Test
    fun `the user of the application cannot change the schema`() {
        val application = TestDatabase().migrated().asApplication()

        listOf(
            "CREATE TABLE extra (id int)",
            "CREATE SCHEMA extra",
            "ALTER TABLE flyway_schema_history ADD COLUMN extra int",
            "DROP TABLE flyway_schema_history",
            "DELETE FROM flyway_schema_history",
        ).forEach { sql ->
            assertThatThrownBy { execute(application, sql) }
                .describedAs(sql)
                .isInstanceOfSatisfying(PSQLException::class.java) {
                    assertThat(it.sqlState).isEqualTo("42501") // insufficient_privilege
                }
        }
    }
}
