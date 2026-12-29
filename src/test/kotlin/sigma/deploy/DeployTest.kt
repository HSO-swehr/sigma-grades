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
import kotlin.io.path.exists
import kotlin.io.path.getPosixFilePermissions
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readLines
import kotlin.io.path.readText
import kotlin.io.path.writeText

const val IMAGE = "ghcr.io/hso-swehr/sigma"
private const val PASSWORDS =
    "compose exec -T db psql --quiet --no-psqlrc --set ON_ERROR_STOP=1 --username postgres"
const val STOP = "compose stop app"
const val MIGRATE = "compose run --rm --no-deps -T wartung migrate"
private const val MARK = "compose run --rm --no-deps -T wartung mark-database"
private const val RESET = "compose run --rm --no-deps -T wartung reset-test-data"
const val START = "compose up --detach --no-deps app"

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
                "pull --quiet $IMAGE:main",
                "tag $IMAGE@${digest(SECOND)} $IMAGE:$SECOND",
                "create $IMAGE@${digest(SECOND)}",
                "cp container:/app/deploy ${sigma.directory}/state/new/deploy",
                "rm --volumes container",
                "pull --quiet $IMAGE@${digest(SECOND)}",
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
    fun `does nothing if the newest version is already running`() {
        sigma.setUp()
        sigma.calls()

        assertThat(sigma.run("update")).isZero()

        assertThat(sigma.calls()).noneMatch { it.startsWith("compose") }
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
        "'^pull .*:main', Neue Version suchen, unbekannt",
        "'^cp ', Dateien für das Deployment prüfen, 2222222",
        "'^pull .*sha256:2222', Neue Version herunterladen, 2222222",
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
    fun `the page recovers if only the search for a new version has failed`() {
        sigma.setUp()
        sigma.failAt("^pull")
        assertThat(sigma.run("update")).isNotZero()
        sigma.failAt(null)
        sigma.calls()

        assertThat(sigma.run("update")).isZero()

        assertThat(sigma.calls()).doesNotContain(STOP)
        assertThat(sigma.page.readText()).contains("Deployment erfolgreich", FIRST.take(7))
    }

    @ParameterizedTest
    @ValueSource(strings = ["^pull .*:main", "^pull .*sha256:1111", "compose pull"])
    fun `a failed redeployment of the same version is repeated by the next run`(call: String) {
        sigma.setUp()
        sigma.failAt(call)
        assertThat(sigma.run("setup")).isNotZero()
        assertThat(sigma.run("update")).isNotZero()
        assertThat(sigma.page.readText()).contains("Deployment fehlgeschlagen")
        sigma.failAt(null)
        sigma.calls()

        assertThat(sigma.run("update")).isZero()

        assertThat(sigma.calls()).contains(STOP, MIGRATE, START)
        sigma.run("update")
        assertThat(sigma.calls()).doesNotContain(STOP)
    }

    @Test
    fun `the application must show the expected commit`() {
        sigma.setUp()
        sigma.newest = SECOND
        val docker = sigma.directory.parent.resolve("bin/docker")
        docker.writeText(docker.readText().replace("\$SIGMA_DIGEST", digest(THIRD)))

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
        val docker = sigma.directory.parent.resolve("bin/docker")
        docker.writeText(
            docker.readText().replace(
                "case \"\$*\" in",
                "case \"\$*\" in\n    *wget*) echo 'Version: 2222222<'; exec yes ;;",
            ),
        )

        assertThat(sigma.run("update")).isNotZero()

        assertThat(sigma.page.readText()).contains("Schritt: Neue Version starten<")
    }

    @Test
    fun `deploy without a digest pins the image of the commit`() {
        sigma.setUp()
        sigma.calls()

        assertThat(sigma.run("deploy", SECOND)).isZero()

        assertThat(sigma.calls()).contains("pull --quiet $IMAGE:$SECOND")
        assertThat(sigma.state("current")).isEqualTo(SECOND)
        assertThat(sigma.state("digest")).isEqualTo(digest(SECOND))
    }

    @Test
    fun `rejects an image whose tag and label name different commits`() {
        sigma.setUp()
        val docker = sigma.directory.parent.resolve("bin/docker")
        docker.writeText(docker.readText().replace("*) echo \"\${1##*:}\"", "*) echo $THIRD"))
        sigma.calls()

        assertThat(sigma.run("deploy", SECOND)).isNotZero()

        assertThat(sigma.calls()).noneMatch { it.startsWith("compose") }
        assertThat(sigma.output).contains("contains the commit $THIRD")
    }

    @Test
    fun `simultaneous runs deploy only once`() {
        sigma.setUp()
        sigma.newest = SECOND
        sigma.calls()

        val runs = List(3) { sigma.start("update") }

        assertThat(runs.map { it.waitFor() }).containsOnly(0)
        assertThat(sigma.calls().filter { it == MIGRATE }).hasSize(1)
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
        val docker = sigma.directory.parent.resolve("bin/docker")
        docker.writeText(
            docker.readText().replace(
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
        assertThat(sigma.run("deploy", FIRST, "sha256:1")).isEqualTo(2)
        assertThat(sigma.run("deploy", FIRST, digest(FIRST), "more")).isEqualTo(2)
        assertThat(sigma.run("update", FIRST)).isEqualTo(2)
        assertThat(sigma.run("setup", "--timer")).isEqualTo(2)
        assertThat(sigma.run("reset-test-data", "now")).isEqualTo(2)
        assertThat(sigma.run("update-benutzerdatenbank", "file")).isEqualTo(2)
        assertThat(sigma.calls()).isEmpty()
    }

    // ---------- reset-test-data ----------

    @Test
    fun `resets the test data while the application is stopped`() {
        sigma.setUp()
        sigma.calls()

        assertThat(sigma.run("reset-test-data")).isZero()

        assertThat(sigma.calls().filterNot { "wget" in it }).containsExactly(STOP, RESET, START)
        assertThat(sigma.page.readText()).contains("Deployment erfolgreich", FIRST.take(7))
    }

    @Test
    fun `a failed reset is visible and repaired by the next update`() {
        sigma.setUp()
        sigma.failAt("reset-test-data")

        assertThat(sigma.run("reset-test-data")).isNotZero()

        assertThat(sigma.page.readText()).contains("Schritt: Testdaten zurücksetzen<")
        sigma.calls()
        assertThat(sigma.run("update")).isZero()
        assertThat(sigma.calls()).contains(MIGRATE, START)
    }

    @Test
    fun `there is nothing to reset before the first deployment`() {
        assertThat(sigma.run("reset-test-data")).isNotZero()
        assertThat(sigma.calls()).isEmpty()
    }

    @ParameterizedTest
    @ValueSource(strings = ["SIGMA_LOGIN=ldap", "SIGMA_LOGIN=other", "SIGMA_LOGIN="])
    fun `resets nothing without test users`(setting: String) {
        sigma.setUp()
        sigma.calls()
        val page = sigma.page.readText()
        sigma.settings.appendText("$setting\n")

        assertThat(sigma.run("reset-test-data")).isNotZero()

        assertThat(sigma.calls()).isEmpty()
        assertThat(sigma.page.readText()).isEqualTo(page)
    }

    /** The version that is still running may be too old to check the marking of the database. */
    @Test
    fun `resets nothing after a failed upgrade from a version without the login setting`() {
        sigma.setUp()
        val old = sigma.settings.readLines().filterNot { "LOGIN" in it || "TEST" in it }
        sigma.settings.writeText(old.joinToString("\n", postfix = "\n"))
        sigma.newest = SECOND
        sigma.failAt("^pull .*:2222")
        assertThat(sigma.run("setup", input = "test\n")).isNotZero()
        assertThat(sigma.settings.readText()).contains("SIGMA_LOGIN=test")
        assertThat(sigma.state("current")).isEqualTo(FIRST)
        sigma.failAt(null)
        sigma.calls()

        assertThat(sigma.run("reset-test-data")).isNotZero()

        assertThat(sigma.calls()).isEmpty()
        assertThat(sigma.page.readText()).contains("Deployment fehlgeschlagen")
        assertThat(sigma.run("update")).isZero()
        assertThat(sigma.run("reset-test-data")).isZero()
        assertThat(sigma.calls()).contains(RESET)
    }

    @ParameterizedTest
    @ValueSource(strings = ["pending", "incomplete", "mark"])
    fun `resets nothing while a deployment is unfinished`(state: String) {
        sigma.setUp()
        sigma.calls()
        sigma.directory.resolve("state/$state").writeText("")

        assertThat(sigma.run("reset-test-data")).isNotZero()

        assertThat(sigma.calls()).isEmpty()
        assertThat(sigma.output).contains("setup")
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

    /** The smoke test uses other ports, because 443 is taken on the GitHub runners. */
    @Test
    fun `the web server uses port 443 by default`() {
        val compose = sigma.scriptsInImage.resolve("compose.yaml").readText()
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

    @Test
    fun `installs the timer if systemd is available`() {
        sigma.command("systemctl", "echo \"\$*\" >> \"\$root/systemctl\"")

        sigma.setUp()

        assertThat(sigma.units.resolve("sigma-update.timer").readText())
            .contains("OnCalendar=*:0/15")
        assertThat(sigma.units.resolve("sigma-update.service").readText())
            .contains("ExecStart=${sigma.directory}/update")
        assertThat(
            sigma.directory.parent
                .resolve("systemctl")
                .readLines(),
        ).contains("daemon-reload", "enable --now sigma-update.timer")
    }

    @Test
    fun `installs no timer without systemd or if it is not wanted`() {
        sigma.setUp()
        assertThat(sigma.units.listDirectoryEntries()).isEmpty()

        sigma.command("systemctl", "echo \"\$*\" >> \"\$root/systemctl\"")
        assertThat(sigma.run("setup", "--no-timer")).isZero()

        assertThat(sigma.units.listDirectoryEntries()).isEmpty()
        assertThat(
            sigma.directory.parent
                .resolve("systemctl")
                .exists(),
        ).isFalse()
    }
}
