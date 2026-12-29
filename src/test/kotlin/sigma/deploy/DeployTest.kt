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

    // ---------- update and deploy ----------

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
                "git fetch --quiet origin main",
                "git merge-base --is-ancestor $SECOND origin/main",
                "git checkout --quiet --detach $SECOND",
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
        "'compose stop app', Anwendung anhalten",
        "'force-recreate web', Webserver starten",
        "'wait-timeout 180 db', Datenbank starten",
        "'exec -T db', Passwörter der Datenbank setzen",
        "'wartung migrate', Datenbank migrieren",
        "'no-deps app', Neue Version starten",
        "'wget', Neue Version starten",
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

        assertThat(sigma.page.readText())
            .contains("Deployment fehlgeschlagen", "Schritt: $step<", SECOND.take(7))
            .contains("nicht erreichbar")
        assertThat(sigma.state("current")).isEqualTo(FIRST)
        val calls = sigma.calls()
        if (step == "Neue Version starten") {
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
        "'^pull ', Neue Version herunterladen, unbekannt",
        "'^git fetch', Skripte aktualisieren, 2222222",
        "'^git checkout', Skripte aktualisieren, 2222222",
        "'compose pull', Webserver und Datenbank herunterladen, 2222222",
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
        assertThat(sigma.page.readText())
            .contains("Deployment fehlgeschlagen", "Schritt: $step<", "Version: $version<")
            .contains("Die bisherige Version ${FIRST.take(7)} läuft weiter")
    }

    @Test
    fun `the application must show the expected commit`() {
        sigma.setUp()
        sigma.newest = SECOND
        sigma.docker.writeText(sigma.docker.readText().replace("\$SIGMA_COMMIT", THIRD))

        assertThat(sigma.run("update")).isNotZero()

        assertThat(sigma.state("current")).isEqualTo(FIRST)
        assertThat(sigma.page.readText()).contains("Schritt: Neue Version starten<")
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
        assertThat(sigma.page.readText())
            .contains("SIGMA_DB_MIGRATION_PASSWORD fehlt", "setup", "läuft weiter")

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

        assertThat(sigma.page.readText()).contains("Schritt: Neue Version starten<")
    }

    @Test
    fun `deploys with the scripts of the new version`() {
        sigma.setUp()
        sigma.newest = SECOND
        val marker = sigma.directory.resolve("state/marker")
        sigma.scriptsOnGitHub
            .resolve("deploy")
            .writeText("#!/bin/bash\necho \"\$*\" > '$marker'\n")
        val settings = sigma.settings.readText()

        assertThat(sigma.run("update", "--reset-test-data")).isZero()

        assertThat(marker).hasContent("$SECOND --reset-test-data")
        assertThat(sigma.settings.readText()).isEqualTo(settings)
    }

    /** The scripts run as root, and whoever publishes the image chooses the commit. */
    @Test
    fun `accepts only a commit that is on main on GitHub`() {
        sigma.setUp()
        sigma.newest = SECOND
        sigma.unpushed = SECOND
        sigma.calls()

        assertThat(sigma.run("update")).isNotZero()

        assertThat(sigma.calls()).noneMatch { "checkout" in it || it.startsWith("compose") }
        assertThat(sigma.page.readText()).contains("nicht auf GitHub", "läuft weiter")
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "main", "--force"])
    fun `rejects an image that names no commit`(label: String) {
        sigma.setUp()
        sigma.newest = label
        sigma.calls()

        assertThat(sigma.run("update")).isNotZero()

        assertThat(sigma.calls()).noneMatch { it.startsWith("git") || it.startsWith("compose") }
    }

    @Test
    fun `simultaneous runs of deploy wait for each other`() {
        sigma.setUp()
        sigma.calls()

        val runs = listOf(SECOND, SECOND).map { sigma.start("deploy", it) }

        assertThat(runs.map { it.waitFor() }).containsOnly(0)
        assertThat(sigma.calls().filter { it in listOf(STOP, MIGRATE, START) })
            .containsExactly(STOP, MIGRATE, START, STOP, MIGRATE, START)
    }

    @Test
    fun `keeps only the images of the current and the previous version`() {
        sigma.setUp()
        sigma.newest = SECOND
        assertThat(sigma.run("update")).isZero()
        assertThat(sigma.calls()).contains("image rm $IMAGE:$THIRD")
        sigma.newest = THIRD

        assertThat(sigma.run("update")).isZero()

        assertThat(sigma.calls().filter { it.startsWith("image rm") })
            .containsExactly("image rm $IMAGE:$FIRST")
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

        assertThat(sigma.page.readText()).contains("Schritt: Datenbank migrieren<")
    }

    @Test
    fun `rejects wrong arguments`() {
        assertThat(sigma.run("deploy")).isEqualTo(2)
        assertThat(sigma.run("deploy", "main")).isEqualTo(2)
        assertThat(sigma.run("deploy", FIRST, "now")).isEqualTo(2)
        assertThat(sigma.run("deploy", FIRST, "--reset-test-data", "now")).isEqualTo(2)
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
        assertThat(sigma.page.readText()).contains("Schritt: Testdaten zurücksetzen<")
    }

    @ParameterizedTest
    @ValueSource(strings = ["SIGMA_LOGIN=ldap", "SIGMA_LOGIN=other", "SIGMA_LOGIN="])
    fun `resets and stops nothing without test users`(setting: String) {
        sigma.setUp()
        sigma.settings.appendText("$setting\n")
        sigma.calls()

        assertThat(sigma.run("update", "--reset-test-data")).isNotZero()

        assertThat(sigma.calls()).noneMatch { it.startsWith("compose") }
        assertThat(sigma.page.readText()).contains("läuft weiter")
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
        assertThat(sigma.page.readText())
            .contains("Schritt: Datenbank als Test oder Produktion markieren<")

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
    fun `needs no password for test users with LDAP`() {
        assertThat(sigma.run("setup", input = "sigma.example.org\nldap\n2026-WS\n")).isZero()

        assertThat(sigma.settings.readText())
            .contains("SIGMA_LOGIN=ldap")
            .doesNotContain("SIGMA_TEST_PASSWORD")
    }

    @Test
    fun `rejects an unknown kind of login`() {
        assertThat(sigma.run("setup", input = "sigma.example.org\nother\n")).isNotZero()
        assertThat(sigma.settings.readText()).doesNotContain("SIGMA_LOGIN")
        assertThat(sigma.calls()).noneMatch { it.startsWith("compose up") }
    }

    @ParameterizedTest
    @CsvSource(
        "SIGMA_LOGIN=, SIGMA_LOGIN fehlt",
        "SIGMA_LOGIN=other, SIGMA_LOGIN ist ungültig",
        "SIGMA_TEST_PASSWORD=, SIGMA_TEST_PASSWORD fehlt",
        "SIGMA_SEMESTER=, SIGMA_SEMESTER fehlt",
        "SIGMA_SEMESTER=WS 2026, SIGMA_SEMESTER ist ungültig",
        "SIGMA_SEMESTER=1000-SS, SIGMA_SEMESTER ist ungültig",
        "SIGMA_SEMESTER=1999-WS, SIGMA_SEMESTER ist ungültig",
        "SIGMA_SEMESTER=2100-SS, SIGMA_SEMESTER ist ungültig",
        "SIGMA_SEMESTER=9999-WS, SIGMA_SEMESTER ist ungültig",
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
        assertThat(sigma.page.readText()).contains(message, "läuft weiter")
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
                "SIGMA_LOGIN=test",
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
    fun `simultaneous runs of setup create every setting once`() {
        // Enlarges the time between checking and adding a password.
        sigma.command("od", "sleep 0.2; exec /usr/bin/od \"\$@\"")

        val runs = List(2) { sigma.start("setup", input = SETUP_INPUT) }

        assertThat(runs.map { it.waitFor() }).containsOnly(0)
        assertThat(sigma.settings.readLines().filterNot { it.startsWith("#") }).hasSize(7)
    }

    @Test
    fun `rejects an invalid host name`() {
        assertThat(sigma.run("setup", input = "two words\n")).isNotZero()
        assertThat(sigma.settings.readText()).doesNotContain("SIGMA_HOST")
        assertThat(sigma.calls()).noneMatch { it.startsWith("compose up") }
    }
}
