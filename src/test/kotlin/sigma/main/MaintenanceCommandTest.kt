package sigma.main

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import sigma.TestDatabase
import sigma.benutzer
import sigma.execute
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.writeText

private const val HEADER = "kennung;vorname;nachname;rolle;matrikelnummer;studiengang"

private const val PRUEFUNGSBLOECKE =
    """
    SELECT concat_ws('|', datum, beginn, array_to_string(namen, ' + '), art,
        (SELECT string_agg(kennung, ',' ORDER BY kennung) FROM pruefungsblock_pruefer
            WHERE pruefungsblock_id = p.id),
        (SELECT string_agg(studiengang, ',' ORDER BY studiengang)
            FROM pruefungsblock_studiengang WHERE pruefungsblock_id = p.id))
    FROM pruefungsblock p ORDER BY datum, beginn, namen
    """

private const val EVENTS =
    """
    SELECT concat_ws('|', typ, daten_version, kennung, rolle, begruendung, count(*))
    FROM pruefungsblock_events GROUP BY typ, daten_version, kennung, rolle, begruendung
    """

/** Runs the commands like the container `wartung`, with the jar that Gradle has just built. */
class MaintenanceCommandTest {
    private val database = TestDatabase()

    @TempDir
    lateinit var directory: Path

    private val file get() = directory.resolve("personen.csv")

    @Test
    fun `the reset restores exactly the test data`() {
        assertThat(run("migrate").code).isZero()
        assertThat(run("mark-database").code).isZero()
        assertThat(run("reset-test-data").code).isZero()
        val initial = database.benutzer()
        val pruefungsbloecke = rows(PRUEFUNGSBLOECKE)
        val ids = rows("SELECT id FROM pruefungsblock ORDER BY id")
        assertThat(initial).hasSize(22)
        assertThat(pruefungsbloecke)
            .hasSize(14)
            .contains(
                "2027-02-05|10:30:00|Anwendungsentwicklung|unbenotet|sfink,sfink2|" +
                    "AI-B,AKI-B,WIN-B",
                "2027-01-29|10:30:00|Datenbanksysteme 1 + Datenbanken|benotet|sfink|" +
                    "AI-B,AKI-B,WIN-B",
            )
        assertThat(ids).hasSize(14)
        assertThat(rows(EVENTS)).containsExactly(
            "PruefungsblockAngelegt|1|bbutterblume|pruefungsamt|Prüfungsblock angelegt|14",
        )
        file.writeText("$HEADER\nAAhorn;Neu;Name;;;\nextra;Eva;Extra;student;4711;\n")
        assertThat(run("update-benutzerdatenbank").code).isZero()
        assertThat(database.benutzer())
            .hasSize(initial.size + 1)
            .contains("aahorn|Neu|Name|null|null|null", "extra|Eva|Extra|student|4711|null")

        execute(database.asMigration(), "UPDATE pruefungsblock SET namen = '{Anders}'")

        assertThat(run("reset-test-data").code).isZero()

        assertThat(database.benutzer()).isEqualTo(initial)
        assertThat(rows(PRUEFUNGSBLOECKE)).isEqualTo(pruefungsbloecke)
        // The IDs are random, so every reset creates new ones.
        assertThat(rows("SELECT id FROM pruefungsblock ORDER BY id"))
            .hasSize(14)
            .doesNotContainAnyElementsOf(ids)
        assertThat(rows(EVENTS)).singleElement().asString().endsWith("|14")
    }

    @Test
    fun `the reset refuses and changes nothing unless switch and marking say test`() {
        database.migrated()
        file.writeText("$HEADER\nerste;Eva;Erste;;;\n")
        assertThat(run("update-benutzerdatenbank").code).isZero()

        assertThat(run("reset-test-data").code).describedAs("no marking").isNotZero()
        assertThat(run("mark-database", mode = "production").code).isZero()
        assertThat(run("reset-test-data").code).describedAs("production").isNotZero()
        assertThat(run("mark-database").code).describedAs("other marking").isNotZero()
        execute(database.asMigration(), "UPDATE umgebung SET umgebung = 'test'")
        assertThat(run("reset-test-data", mode = "production").code)
            .describedAs("other mode")
            .isNotZero()
        assertThat(run("reset-test-data", mode = null).code).describedAs("no switch").isNotZero()

        assertThat(database.benutzer()).containsExactly("erste|Eva|Erste|null|null|null")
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

    private fun rows(sql: String): List<String> =
        database.asApplication().connection.use { connection ->
            connection.createStatement().executeQuery(sql).use {
                generateSequence { if (it.next()) it.getString(1) else null }.toList()
            }
        }

    private class Result(
        val code: Int,
        val output: String,
    )

    private fun run(
        command: String,
        mode: String? = "test",
    ): Result {
        val process =
            ProcessBuilder("java", "-jar", System.getProperty("sigma.jar"), command)
                .redirectErrorStream(true)
                .apply {
                    environment()["SIGMA_DB_URL"] = database.url
                    environment()["SIGMA_DB_USER"] = TestDatabase.MIGRATION
                    environment()["SIGMA_DB_PASSWORD"] = ""
                    environment()["SIGMA_BENUTZERDATENBANK_FILE"] = file.toString()
                    mode?.let { environment()["SIGMA_MODE"] = it }
                }.start()
        val output = process.inputReader().use { it.readText() }
        println(output)
        return Result(process.waitFor(), output)
    }
}
