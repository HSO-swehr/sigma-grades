package sigma.deploy

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import java.sql.SQLException
import kotlin.io.path.readText
import kotlin.io.path.writeText

/** Uses a Postgres of its own, because the users are shared by all databases of a server. */
class PasswordsTest {
    private val parent = Files.createTempDirectory(Path.of("/tmp"), "sigma-passwords-")
    private val postgres = parent.resolve("postgres")
    private val port get() = postgres.resolve("port").readText().trim()

    @BeforeEach
    fun start() {
        run("tools/temp-postgres", "start", postgres.toString())
        // As in the container: the superuser of the script needs no password, the others do.
        postgres.resolve("data/pg_hba.conf").writeText(
            """
            host all postgres 127.0.0.1/32 trust
            host all all      127.0.0.1/32 scram-sha-256
            """.trimIndent() + "\n",
        )
        run("pg_ctl", "reload", "--silent", "--pgdata", postgres.resolve("data").toString())
    }

    @AfterEach
    fun stop() {
        run("tools/temp-postgres", "stop", postgres.toString())
        Files.delete(parent)
    }

    @Test
    fun `replaces the passwords of an existing database`() {
        setPasswords(migration = "m1", app = "a1")
        assertThat(canLogIn("sigma_migration", "m1")).isTrue()
        assertThat(canLogIn("sigma_app", "a1")).isTrue()

        setPasswords(migration = "m2", app = "a1")

        assertThat(canLogIn("sigma_migration", "m2")).isTrue()
        assertThat(canLogIn("sigma_migration", "m1")).isFalse()
        assertThat(canLogIn("sigma_app", "a1")).isTrue()
    }

    private fun setPasswords(
        migration: String,
        app: String,
    ) = run(
        "psql",
        "--quiet",
        "--no-psqlrc",
        "--set",
        "ON_ERROR_STOP=1",
        "--host=127.0.0.1",
        "--port=$port",
        "--username=postgres",
        "--file=deploy/passwords.sql",
        environment =
            mapOf(
                "POSTGRES_PASSWORD" to "admin",
                "SIGMA_DB_MIGRATION_PASSWORD" to migration,
                "SIGMA_DB_APP_PASSWORD" to app,
            ),
    )

    private fun canLogIn(
        user: String,
        password: String,
    ): Boolean =
        try {
            DriverManager
                .getConnection("jdbc:postgresql://127.0.0.1:$port/sigma", user, password)
                .close()
            true
        } catch (e: SQLException) {
            if (e.sqlState == "28P01") false else throw e // invalid_password
        }

    private fun run(
        vararg command: String,
        environment: Map<String, String> = emptyMap(),
    ) {
        val process = ProcessBuilder(*command).inheritIO()
        process.environment() += environment
        check(process.start().waitFor() == 0) { "${command.first()} failed" }
    }
}
