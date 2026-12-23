package sigma.main

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import sigma.TestDatabase
import sigma.benutzer
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.writeText

private const val HEADER = "kennung;vorname;nachname;rollen;matrikelnummer;studiengang"

/** Runs the commands like the container `wartung`, with the jar that Gradle has just built. */
class MaintenanceCommandTest {
    private val database = TestDatabase()

    @TempDir
    lateinit var directory: Path

    private val file get() = directory.resolve("personen.csv")

    @Test
    fun `the reset restores exactly the test data`() {
        assertThat(run("reset-test-data").code).isZero()
        val initial = database.benutzer()
        assertThat(initial).hasSizeGreaterThan(20)
        file.writeText("$HEADER\nAMueller;Neu;Name;;;\nextra;Eva;Extra;student;4711;\n")
        assertThat(run("update-benutzerdatenbank").code).isZero()
        assertThat(database.benutzer())
            .hasSize(initial.size + 1)
            .contains("amueller|Neu|Name|{}|null|null", "extra|Eva|Extra|{student}|4711|null")

        assertThat(run("reset-test-data").code).isZero()

        assertThat(database.benutzer()).isEqualTo(initial)
    }

    @Test
    fun `a rejected file changes nothing and its data does not appear in the output`() {
        database.migrated()
        file.writeText("$HEADER\nerste;Eva;Erste;student;4711;\n")
        assertThat(run("update-benutzerdatenbank").code).isZero()
        val before = database.benutzer()

        file.writeText("$HEADER\nzweite;Geheim;Name;;;\ndritte;Geheim;;student;0815;\n")
        val invalid = run("update-benutzerdatenbank")
        file.writeText("$HEADER\nzweite;Geheim;Name;;;\ndritte;Geheim;Name;student;4711;\n")
        val taken = run("update-benutzerdatenbank")

        assertThat(invalid.code).isEqualTo(1)
        assertThat(invalid.output).contains("Line 3, nachname", "Line 3, matrikelnummer")
        assertThat(taken.code).isEqualTo(1)
        assertThat(taken.output).contains("Kennung dritte", "Kennung erste")
        assertThat(invalid.output + taken.output).doesNotContain("Geheim", "0815", "4711")
        assertThat(database.benutzer()).isEqualTo(before)
        assertThat(file.exists()).isTrue()
    }

    @Test
    fun `fails if the file is missing`() {
        database.migrated()

        val result = run("update-benutzerdatenbank")

        assertThat(result.code).isNotZero()
        assertThat(result.output).contains(file.toString())
    }

    private class Result(
        val code: Int,
        val output: String,
    )

    private fun run(command: String): Result {
        val process =
            ProcessBuilder("java", "-jar", System.getProperty("sigma.jar"), command)
                .redirectErrorStream(true)
                .apply {
                    environment()["SIGMA_DB_URL"] = database.url
                    environment()["SIGMA_DB_USER"] = TestDatabase.MIGRATION
                    environment()["SIGMA_DB_PASSWORD"] = ""
                    environment()["SIGMA_BENUTZERDATENBANK_FILE"] = file.toString()
                }.start()
        val output = process.inputReader().use { it.readText() }
        println(output)
        return Result(process.waitFor(), output)
    }
}
