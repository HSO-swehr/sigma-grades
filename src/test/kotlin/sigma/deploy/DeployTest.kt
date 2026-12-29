package sigma.deploy

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.attribute.PosixFilePermission.OWNER_READ
import java.nio.file.attribute.PosixFilePermission.OWNER_WRITE
import kotlin.io.path.appendText
import kotlin.io.path.getPosixFilePermissions
import kotlin.io.path.readLines
import kotlin.io.path.readText
import kotlin.io.path.writeText

private const val IMAGE = "skogsbaer/sigma"
private const val PASSWORDS =
    "compose exec -T db psql --quiet --no-psqlrc --set ON_ERROR_STOP=1 --username postgres"
private const val STOP = "compose stop app"
private const val MIGRATE = "compose run --rm --no-deps -T wartung migrate"
private const val MARK = "compose run --rm --no-deps -T wartung mark-database"
private const val RESET = "compose run --rm --no-deps -T wartung reset-test-data"
private const val START = "compose up --detach --no-deps app"

class DeployTest {
    private val sigma = TestInstallation()

    @AfterEach
    fun close() = sigma.close()

    // ---------- update ----------

    @Test
    fun `deploys a new version in the right order`() {
        sigma.setUp()
        sigma.calls()
        sigma.newest = SECOND

        assertThat(sigma.run("update")).isZero()

        assertThat(sigma.calls().filterNot { it.startsWith("image") || "wget" in it })
            .containsExactly(
                "pull --quiet $IMAGE:latest",
                "tag $IMAGE:latest $IMAGE:$SECOND",
                "compose pull --quiet --policy missing web db",
                STOP,
                "compose up --detach --no-deps --force-recreate web",
                "compose up --detach --no-deps --wait --wait-timeout 180 db",
                PASSWORDS,
                MIGRATE,
                START,
            )
        assertThat(sigma.state("current")).isEqualTo(SECOND)
        assertThat(sigma.page.readText())
            .contains("Deployment erfolgreich", SECOND.take(7), "Uhr (CET)")
    }

    @Test
    fun `deploys the running version again, for example after a change of the settings`() {
        sigma.setUp()
        sigma.calls()

        assertThat(sigma.run("update")).isZero()

        assertThat(sigma.calls()).contains(STOP, MIGRATE, START)
    }

    @ParameterizedTest
    @CsvSource(
        "'compose stop app', Stopping the application",
        "'force-recreate web', Starting the web server",
        "'wait-timeout 180 db', Starting the database",
        "'exec -T db', Setting the passwords of the database users",
        "'wartung migrate', Running the migrations",
        "'no-deps app', Starting the application",
        "'wget', Starting the application",
    )
    fun `a failure after stopping the application is visible and the next run tries again`(
        call: String,
        step: String,
    ) {
        sigma.setUp()
        sigma.newest = SECOND
        sigma.failAt(call)
        sigma.calls()

        assertThat(sigma.run("update")).isNotZero()

        assertThat(sigma.output).contains("Failed: $step\n")
        assertThat(sigma.page.readText()).contains("Deployment fehlgeschlagen", SECOND.take(7))
        assertThat(sigma.state("current")).isEqualTo(FIRST)
        val calls = sigma.calls()
        if (step == "Starting the application") {
            assertThat(calls.last()).isEqualTo(STOP)
        } else {
            assertThat(calls).doesNotContain(START)
        }

        sigma.failAt(null)
        assertThat(sigma.run("update")).isZero()
        assertThat(sigma.state("current")).isEqualTo(SECOND)
        assertThat(sigma.page.readText()).contains("Deployment erfolgreich")
    }

    @ParameterizedTest
    @CsvSource(
        "'^pull ', Downloading the latest version, unbekannt",
        "'compose pull', Downloading web server and database, 2222222",
    )
    fun `the old version keeps running if the download fails`(
        call: String,
        step: String,
        version: String,
    ) {
        sigma.setUp()
        sigma.newest = SECOND
        sigma.failAt(call)
        sigma.calls()

        assertThat(sigma.run("update")).isNotZero()

        assertThat(sigma.calls()).doesNotContain(STOP)
        assertThat(sigma.output).contains("Failed: $step")
        assertThat(sigma.page.readText())
            .contains("Deployment fehlgeschlagen", "Version: $version<")
    }

    @Test
    fun `the application must show the expected commit`() {
        sigma.setUp()
        sigma.newest = SECOND
        sigma.docker.writeText(sigma.docker.readText().replace("\$SIGMA_COMMIT", THIRD))

        assertThat(sigma.run("update")).isNotZero()

        assertThat(sigma.state("current")).isEqualTo(FIRST)
        assertThat(sigma.output).contains("The application does not show the commit $SECOND")
        assertThat(sigma.page.readText()).contains("Deployment fehlgeschlagen")
    }

    @Test
    fun `a missing setting is reported before the application is stopped`() {
        sigma.setUp()
        val remaining = sigma.settings.readLines().filterNot { "MIGRATION" in it }
        sigma.settings.writeText(remaining.joinToString("\n", postfix = "\n"))
        sigma.newest = SECOND
        sigma.calls()

        assertThat(sigma.run("update")).isNotZero()

        assertThat(sigma.calls()).noneMatch { it.startsWith("compose") }
        assertThat(sigma.output).contains("SIGMA_DB_MIGRATION_PASSWORD is missing, run")
        assertThat(sigma.page.readText()).contains("Deployment fehlgeschlagen")

        assertThat(sigma.run("setup")).isZero()
        assertThat(sigma.state("current")).isEqualTo(SECOND)
        assertThat(sigma.settings.readLines()).containsAll(remaining)
    }

    /** Otherwise it would use up the memory of the VM. */
    @Test
    fun `an endless page of the application is a failure`() {
        sigma.setUp()
        sigma.newest = SECOND
        sigma.docker.writeText(
            sigma.docker.readText().replace(
                "case \"\$*\" in",
                "case \"\$*\" in\n    *wget*) echo 'Version: 2222222<'; exec yes ;;",
            ),
        )

        assertThat(sigma.run("update")).isNotZero()

        assertThat(sigma.output).contains("Failed: Starting the application")
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "main", "--force"])
    fun `rejects an image that names no commit`(label: String) {
        sigma.setUp()
        sigma.newest = label
        sigma.calls()

        assertThat(sigma.run("update")).isNotZero()

        assertThat(sigma.calls()).noneMatch { it.startsWith("compose") }
    }

    @Test
    fun `keeps only the image of the current version`() {
        sigma.setUp()
        sigma.calls()
        sigma.newest = SECOND

        assertThat(sigma.run("update")).isZero()

        assertThat(sigma.calls().filter { it.startsWith("image rm") })
            .containsExactly("image rm $IMAGE:$FIRST", "image rm $IMAGE:$THIRD")
    }

    @Test
    fun `an interrupted deployment is shown as failed`() {
        sigma.setUp()
        sigma.newest = SECOND
        sigma.docker.writeText(
            sigma.docker.readText().replace(
                "case \"\$*\" in",
                "case \"\$*\" in\n    *migrate) kill \$PPID; sleep 0.2 ;;",
            ),
        )

        assertThat(sigma.run("update")).isNotZero()

        assertThat(sigma.output).contains("Failed: Running the migrations")
        assertThat(sigma.page.readText()).contains("Deployment fehlgeschlagen")
    }

    @Test
    fun `rejects wrong arguments`() {
        assertThat(sigma.run("update", FIRST)).isEqualTo(2)
        assertThat(sigma.run("update", "--reset-test-data", "now")).isEqualTo(2)
        assertThat(sigma.run("setup", "now")).isEqualTo(2)
        assertThat(sigma.run("update-benutzerdatenbank", "file")).isEqualTo(2)
        assertThat(sigma.calls()).isEmpty()
    }

    // ---------- update --reset-test-data ----------

    @Test
    fun `resets the test data with the new version while the application is stopped`() {
        sigma.setUp()
        sigma.newest = SECOND
        sigma.calls()

        assertThat(sigma.run("update", "--reset-test-data")).isZero()

        assertThat(sigma.calls().filter { it in listOf(STOP, MIGRATE, RESET, START) })
            .containsExactly(STOP, MIGRATE, RESET, START)
        assertThat(sigma.page.readText()).contains("Deployment erfolgreich", SECOND.take(7))
    }

    @Test
    fun `resets nothing without the switch`() {
        sigma.setUp()
        sigma.newest = SECOND

        assertThat(sigma.run("update")).isZero()

        assertThat(sigma.calls()).doesNotContain(RESET)
    }

    @Test
    fun `a failed reset is visible and prevents the start`() {
        sigma.setUp()
        sigma.failAt("reset-test-data")
        sigma.calls()

        assertThat(sigma.run("update", "--reset-test-data")).isNotZero()

        assertThat(sigma.calls()).doesNotContain(START)
        assertThat(sigma.output).contains("Failed: Resetting the test data")
        assertThat(sigma.page.readText()).contains("Deployment fehlgeschlagen")
    }

    @ParameterizedTest
    @ValueSource(strings = ["SIGMA_MODE=production", "SIGMA_MODE=other", "SIGMA_MODE="])
    fun `resets and stops nothing without test users`(setting: String) {
        sigma.setUp()
        sigma.settings.appendText("$setting\n")
        sigma.calls()

        assertThat(sigma.run("update", "--reset-test-data")).isNotZero()

        assertThat(sigma.calls()).noneMatch { it.startsWith("compose") }
        assertThat(sigma.page.readText()).contains("Deployment fehlgeschlagen")
    }

    // ---------- marking the database ----------

    @Test
    fun `only setup marks the database, after the migration`() {
        sigma.setUp()
        assertThat(sigma.calls().filter { it in listOf(MIGRATE, MARK, START) })
            .containsExactly(MIGRATE, MARK, START)

        sigma.newest = SECOND
        assertThat(sigma.run("update")).isZero()

        assertThat(sigma.calls()).contains(MIGRATE).doesNotContain(MARK)
    }

    @Test
    fun `a failed marking prevents the start and is repeated`() {
        sigma.failAt("mark-database")
        assertThat(sigma.run("setup", input = SETUP_INPUT)).isNotZero()
        assertThat(sigma.calls()).doesNotContain(START)
        assertThat(sigma.output).contains("Failed: Marking the database")
        assertThat(sigma.page.readText()).contains("Deployment fehlgeschlagen")

        sigma.failAt(null)
        assertThat(sigma.run("update")).isZero()

        assertThat(sigma.calls()).contains(MARK, START)
    }

    // ---------- setup ----------

    @Test
    fun `the web server uses port 443 by default`() {
        val compose = sigma.directory.resolve("compose.yaml").readText()
        assertThat(compose).contains("- \"\${SIGMA_PORT:-443}:443\"")
    }

    @Test
    fun `needs no password for test users in production`() {
        assertThat(sigma.run("setup", input = "sigma.example.org\nproduction\n2026-WS\n")).isZero()

        assertThat(sigma.settings.readText())
            .contains("SIGMA_MODE=production")
            .doesNotContain("SIGMA_TEST_PASSWORD")
    }

    @Test
    fun `rejects an unknown mode`() {
        assertThat(sigma.run("setup", input = "sigma.example.org\nother\n")).isNotZero()
        assertThat(sigma.settings.readText()).doesNotContain("SIGMA_MODE")
        assertThat(sigma.calls()).noneMatch { it.startsWith("compose up") }
    }

    @ParameterizedTest
    @CsvSource(
        "SIGMA_MODE=, SIGMA_MODE is missing",
        "SIGMA_MODE=other, SIGMA_MODE must be test or production",
        "SIGMA_TEST_PASSWORD=, SIGMA_TEST_PASSWORD is missing",
        "SIGMA_SEMESTER=, SIGMA_SEMESTER is missing",
        "SIGMA_SEMESTER=WS 2026, SIGMA_SEMESTER must look like",
        "SIGMA_SEMESTER=1000-SS, SIGMA_SEMESTER must look like",
        "SIGMA_SEMESTER=1999-WS, SIGMA_SEMESTER must look like",
        "SIGMA_SEMESTER=2100-SS, SIGMA_SEMESTER must look like",
        "SIGMA_SEMESTER=9999-WS, SIGMA_SEMESTER must look like",
    )
    fun `an invalid setting is reported before the application is stopped`(
        setting: String,
        message: String,
    ) {
        sigma.setUp()
        sigma.settings.appendText("$setting\n")
        sigma.newest = SECOND
        sigma.calls()

        assertThat(sigma.run("update")).isNotZero()

        assertThat(sigma.calls()).noneMatch { it.startsWith("compose") }
        assertThat(sigma.output).contains(message)
        assertThat(sigma.page.readText()).contains("Deployment fehlgeschlagen")
    }

    @ParameterizedTest
    @ValueSource(strings = ["WS 2026", "1999-WS", "2100-SS"])
    fun `rejects an invalid Semester and asks for it again`(semester: String) {
        assertThat(sigma.run("setup", input = "sigma.example.org\ntest\n$semester\n")).isNotZero()
        assertThat(sigma.settings.readText()).doesNotContain("SIGMA_SEMESTER")
        assertThat(sigma.calls()).noneMatch { it.startsWith("compose up") }

        assertThat(sigma.run("setup", input = "2027-SS\n")).isZero()
        assertThat(sigma.settings.readText()).contains("SIGMA_SEMESTER=2027-SS")
    }

    @ParameterizedTest
    @ValueSource(strings = ["2000-SS", "2099-WS"])
    fun `accepts the first and the last possible Semester`(semester: String) {
        assertThat(sigma.run("setup", input = "sigma.example.org\ntest\n$semester\n")).isZero()
        assertThat(sigma.settings.readText()).contains("SIGMA_SEMESTER=$semester")
    }

    @Test
    fun `creates settings with different passwords, readable only by the owner`() {
        sigma.setUp()

        val settings = sigma.settings.readLines().filterNot { it.startsWith("#") }
        assertThat(settings)
            .hasSize(7)
            .contains(
                "SIGMA_HOST=sigma.example.org",
                "SIGMA_MODE=test",
                "SIGMA_SEMESTER=2026-WS",
            ).anyMatch { it.matches(Regex("SIGMA_TEST_PASSWORD=[0-9a-f]{10}")) }
        val passwords = settings.filter { "SIGMA_DB" in it }.map { it.substringAfter("=") }
        assertThat(passwords).hasSize(3).doesNotHaveDuplicates().allMatch {
            it.matches(Regex("[0-9a-f]{48}"))
        }
        assertThat(sigma.settings.getPosixFilePermissions())
            .containsExactlyInAnyOrder(OWNER_READ, OWNER_WRITE)
        assertThat(sigma.state("current")).isEqualTo(FIRST)
    }

    @Test
    fun `keeps the settings when repeated and deploys them`() {
        sigma.setUp()
        sigma.settings.appendText("SIGMA_TLS=/certs/a.pem /certs/b.pem") // no line break
        val settings = sigma.settings.readText()
        sigma.calls()

        assertThat(sigma.run("setup")).isZero()

        assertThat(sigma.settings.readText()).isEqualTo(settings)
        assertThat(sigma.calls()).contains(MIGRATE, START)
    }

    @Test
    fun `rejects an invalid host name`() {
        assertThat(sigma.run("setup", input = "two words\n")).isNotZero()
        assertThat(sigma.settings.readText()).doesNotContain("SIGMA_HOST")
        assertThat(sigma.calls()).noneMatch { it.startsWith("compose up") }
    }
}
