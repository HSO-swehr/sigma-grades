package sigma

import org.postgresql.ds.PGSimpleDataSource
import sigma.adapter.persistence.UmgebungMarking
import sigma.adapter.persistence.benutzerdatenbank.BenutzerSourceResult
import sigma.adapter.persistence.benutzerdatenbank.CsvBenutzerSource
import sigma.adapter.persistence.benutzerdatenbank.JooqBenutzerRepository
import sigma.adapter.persistence.migrate
import sigma.domain.Benutzer
import sigma.domain.Umgebung
import sigma.main.studiengaenge
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.readText

/** An empty database of its own on a temporary Postgres, which all tests of a run share. */
class TestDatabase {
    private val name = "test_${counter.incrementAndGet()}"
    val url = url(name)

    init {
        execute(dataSource(url("postgres"), "postgres"), "CREATE DATABASE $name OWNER $MIGRATION")
    }

    fun migrated() = apply { migrate(url, MIGRATION, "") }

    /** With all migrations and marked as test, so that the server starts. */
    fun ready() = migrated().apply { UmgebungMarking(asMigration()).mark(Umgebung.TEST) }

    /** Also with the [testBenutzer]. */
    fun withBenutzer() =
        ready().apply { JooqBenutzerRepository(asMigration()).addOrUpdate(testBenutzer()) }

    /** With the rights of the running server. It only reads the Benutzerdatenbank (ADR 13). */
    fun asApplication() = dataSource(url, APPLICATION)

    /** With the rights of the maintenance commands. Tests prepare people with it. */
    fun asMigration() = dataSource(url, MIGRATION)

    companion object {
        const val MIGRATION = "sigma_migration"
        const val APPLICATION = "sigma_app"

        private val counter = AtomicInteger()

        private val port: String by lazy {
            val parent = Files.createTempDirectory(Path.of("/tmp"), "sigma-test-")
            val directory = parent.resolve("postgres")
            Runtime.getRuntime().addShutdownHook(
                Thread {
                    tempPostgres("stop", directory)
                    Files.delete(parent)
                },
            )
            tempPostgres("start", directory)
            directory.resolve("port").readText().trim()
        }

        private fun url(name: String) = "jdbc:postgresql://127.0.0.1:$port/$name"

        private fun tempPostgres(
            command: String,
            directory: Path,
        ) {
            val process =
                ProcessBuilder("tools/temp-postgres", command, directory.toString())
                    .inheritIO()
                    .start()
            check(process.waitFor() == 0) { "tools/temp-postgres $command failed" }
        }

        private fun dataSource(
            url: String,
            user: String,
        ) = PGSimpleDataSource().apply {
            setUrl(url)
            this.user = user
        }
    }
}

/**
 * The invented people of the automated tests. They cover more special cases than the test data of
 * the test system, which can change without breaking the tests.
 */
fun testBenutzer(): List<Benutzer> {
    val source =
        CsvBenutzerSource(studiengaenge()) {
            checkNotNull(TestDatabase::class.java.getResourceAsStream("/benutzer.csv"))
        }
    return (source.read() as BenutzerSourceResult.Valid).benutzer
}

fun execute(
    dataSource: javax.sql.DataSource,
    sql: String,
) {
    dataSource.connection.use { connection -> connection.createStatement().use { it.execute(sql) } }
}

private const val BENUTZER =
    """
    SELECT kennung, vorname, nachname, rolle, matrikelnummer,
        studiengang || coalesce(fachsemester::text, '')
    FROM benutzer ORDER BY kennung
    """

/** The rows of the Benutzerdatenbank, separated by "|". The Studiengang looks like `AI3`. */
fun TestDatabase.benutzer(): List<String> =
    asApplication().connection.use { connection ->
        connection.createStatement().executeQuery(BENUTZER).use {
            generateSequence {
                if (it.next()) (1..6).joinToString("|") { i -> "${it.getString(i)}" } else null
            }.toList()
        }
    }
