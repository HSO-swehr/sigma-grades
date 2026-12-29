package sigma.deploy

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermission.OTHERS_WRITE
import kotlin.io.path.appendText
import kotlin.io.path.deleteExisting
import kotlin.io.path.exists
import kotlin.io.path.getPosixFilePermissions
import kotlin.io.path.readAttributes
import kotlin.io.path.readLines
import kotlin.io.path.readText
import kotlin.io.path.setPosixFilePermissions
import kotlin.io.path.writeText

private const val APPROVE = "update --approve"

/**
 * An image can only control the containers of sigma until a person has approved its files for the
 * deployment (ADR 14).
 */
class ApprovalTest {
    private val sigma = TestInstallation()
    private val marker = sigma.directory.parent.resolve("marker")

    @AfterEach
    fun close() = sigma.close()

    /** What a new version can change, with a text that has to be part of what the operator sees. */
    enum class Change(
        val shown: String,
        val apply: (Path) -> Unit,
    ) {
        CONTENT("+# changed", { it.resolve("deploy").appendText("# changed\n") }),
        PERMISSIONS("=== lib.sh: permissions 6", {
            val file = it.resolve("lib.sh")
            file.setPosixFilePermissions(file.getPosixFilePermissions() + OTHERS_WRITE)
        }),
        ADDED("=== added: added", { it.resolve("added").writeText("new\n") }),
        MISSING("=== RELEASES.md: removed", { it.resolve("RELEASES.md").deleteExisting() }),
    }

    private fun offer(
        version: String,
        change: Change,
    ) {
        sigma.newest = version
        change.apply(sigma.scriptsInImage)
    }

    // ---------- without approval ----------

    @Test
    fun `replaces nothing if the files are unchanged`() {
        sigma.setUp()
        val file = sigma.directory.resolve("compose.yaml")
        val key = file.readAttributes("unix:ino,ctime")
        sigma.newest = SECOND

        assertThat(sigma.run("update")).isZero()

        assertThat(sigma.state("current")).isEqualTo(SECOND)
        assertThat(file.readAttributes("unix:ino,ctime")).isEqualTo(key)
    }

    @ParameterizedTest
    @EnumSource
    fun `installs, executes and stops nothing if a file differs`(change: Change) {
        sigma.setUp()
        val files = sigma.installedFiles()
        offer(SECOND, change)
        sigma.calls()

        assertThat(sigma.run("update")).isZero()

        assertThat(sigma.calls()).noneMatch { it.startsWith("compose") }
        assertThat(sigma.installedFiles()).isEqualTo(files)
        assertThat(sigma.state("current")).isEqualTo(FIRST)
        assertThat(sigma.directory.resolve("state/new").exists()).isFalse()
        assertThat(sigma.page.readText())
            .contains("<h1>Freigabe nötig</h1>", "Version: 2222222<", APPROVE)
            .contains("Die bisherige Version 1111111 läuft weiter")
            .doesNotContain("fehlgeschlagen")
        assertThat(sigma.output).contains("${sigma.directory}/$APPROVE")
    }

    @Test
    fun `never executes a file of the image`() {
        sigma.setUp()
        listOf("update", "deploy", "lib.sh", "setup").forEach {
            sigma.scriptsInImage.resolve(it).writeText("#!/bin/bash\ntouch '$marker'\n")
        }
        sigma.newest = SECOND

        assertThat(sigma.run("update")).isZero()
        assertThat(sigma.run("update", "--again")).isZero()

        assertThat(marker.exists()).isFalse()
    }

    @Test
    fun `local files are no difference`() {
        sigma.setUp()
        sigma.settings.appendText("SIGMA_PRUEFUNGSAMT=somebody\n")
        sigma.directory.resolve("certs/key.pem").writeText("secret")
        sigma.directory.resolve("settings.env.bak").writeText("secret")
        sigma.newest = SECOND

        assertThat(sigma.run("update")).isZero()

        assertThat(sigma.state("current")).isEqualTo(SECOND)
        assertThat(sigma.directory.resolve("settings.env.bak")).hasContent("secret")
    }

    @Test
    fun `a later version without differences is deployed without approval`() {
        sigma.setUp()
        offer(SECOND, Change.ADDED)
        assertThat(sigma.run("update")).isZero()
        sigma.scriptsInImage.resolve("added").deleteExisting()
        sigma.newest = THIRD

        assertThat(sigma.run("update")).isZero()

        assertThat(sigma.state("current")).isEqualTo(THIRD)
        assertThat(sigma.page.readText())
            .contains("Deployment erfolgreich")
            .doesNotContain(APPROVE)
    }

    @Test
    fun `the page recovers if the tag returns to the running version`() {
        sigma.setUp()
        offer(SECOND, Change.ADDED)
        assertThat(sigma.run("update")).isZero()
        sigma.newest = FIRST
        sigma.calls()

        assertThat(sigma.run("update")).isZero()

        assertThat(sigma.calls()).noneMatch { it.startsWith("compose") }
        assertThat(sigma.page.readText())
            .contains("Deployment erfolgreich", "Version: 1111111<")
            .doesNotContain(APPROVE)
    }

    // ---------- hostile images ----------

    @ParameterizedTest
    @ValueSource(
        strings = [
            "ln -s /etc/passwd link",
            "rm compose.yaml; ln -s /etc/passwd compose.yaml",
            "mkdir directory",
            "mkfifo pipe",
            "touch .hidden",
            "touch 'two words'",
            "touch $'line\\nbreak'",
            "touch settings.env",
            "mkdir certs",
            "touch state",
            "chmod 4755 deploy",
            "cd ..; mv image other; ln -s \"\$PWD/other\" image",
            "cd ..; rm -r image; touch image",
        ],
    )
    fun `rejects an image with anything but plain files`(command: String) {
        sigma.setUp()
        val files = sigma.installedFiles()
        val settings = sigma.settings.readText()
        sigma.newest = SECOND
        val shell =
            ProcessBuilder("bash", "-ec", command)
                .directory(sigma.scriptsInImage.toFile())
                .inheritIO()
        check(shell.start().waitFor() == 0) { "$command failed" }
        sigma.calls()

        assertThat(sigma.run("update")).isNotZero()
        assertThat(sigma.runInTerminal("update", "--approve", answer = "yes")).isNotZero()

        assertThat(sigma.calls()).noneMatch { it.startsWith("compose") }
        assertThat(sigma.installedFiles()).isEqualTo(files)
        assertThat(sigma.settings.readText()).isEqualTo(settings)
        assertThat(sigma.output).contains("The image was rejected")
        assertThat(sigma.page.readText())
            .contains("Deployment fehlgeschlagen", "abgelehnt", "1111111 läuft weiter")
    }

    @Test
    fun `nobody else can access the files before the approval`() {
        sigma.setUp()
        offer(SECOND, Change.ADDED)
        val permissions = sigma.directory.parent.resolve("permissions")
        sigma.command(
            "cmp",
            "stat -c %a '${sigma.directory}/state/new' > '$permissions'\n" +
                "exec /usr/bin/cmp \"\$@\"",
        )

        assertThat(sigma.run("update")).isZero()

        assertThat(permissions).hasContent("700")
    }

    // ---------- approval ----------

    @ParameterizedTest
    @EnumSource
    fun `shows the changes and installs them after the confirmation`(change: Change) {
        sigma.setUp()
        val settings = sigma.settings.readText()
        offer(SECOND, change)
        assertThat(sigma.run("update")).isZero()

        val result = sigma.runInTerminal("update", "--approve", answer = "yes")

        assertThat(result).isZero()
        assertThat(sigma.output).contains(change.shown, "Version $SECOND (${digest(SECOND)})")
        assertThat(sigma.installedFiles()).isEqualTo(filesInImage())
        assertThat(sigma.settings.readText()).isEqualTo(settings)
        assertThat(sigma.state("current")).isEqualTo(SECOND)
        assertThat(sigma.page.readText())
            .contains("Deployment erfolgreich", "2222222")
            .doesNotContain(APPROVE)

        sigma.newest = THIRD
        assertThat(sigma.run("update")).isZero()
        assertThat(sigma.state("current")).isEqualTo(THIRD)
    }

    @Test
    fun `installs and deploys what was shown, even if the tag has moved meanwhile`() {
        sigma.setUp()
        offer(SECOND, Change.ADDED)
        val shown = filesInImage()
        sigma.calls()

        val result =
            sigma.runInTerminal("update", "--approve", answer = "yes") {
                sigma.scriptsInImage.resolve("added").writeText("not shown\n")
                sigma.newest = THIRD
            }

        assertThat(result).isZero()
        assertThat(sigma.installedFiles()).isEqualTo(shown)
        assertThat(sigma.state("current")).isEqualTo(SECOND)
        assertThat(sigma.state("digest")).isEqualTo(digest(SECOND))
        assertThat(sigma.calls().filter { it.startsWith("create") || it.startsWith("pull") })
            .containsExactly(
                "pull --quiet $IMAGE:main",
                "create $IMAGE@${digest(SECOND)}",
                "pull --quiet $IMAGE@${digest(SECOND)}",
            )
    }

    @ParameterizedTest
    @ValueSource(strings = ["no", "", "y"])
    fun `declining changes nothing`(answer: String) {
        sigma.setUp()
        offer(SECOND, Change.CONTENT)
        assertThat(sigma.run("update")).isZero()
        val files = sigma.installedFiles()
        val page = sigma.page.readText()
        sigma.calls()

        assertThat(sigma.runInTerminal("update", "--approve", answer = answer)).isNotZero()

        assertThat(sigma.calls()).noneMatch { it.startsWith("compose") }
        assertThat(sigma.installedFiles()).isEqualTo(files)
        assertThat(sigma.page.readText()).isEqualTo(page)
        assertThat(sigma.state("current")).isEqualTo(FIRST)
        assertThat(sigma.state("approval")).isEqualTo(SECOND)
        assertThat(sigma.directory.resolve("state/new").exists()).isFalse()
    }

    @Test
    fun `an approval needs a terminal`() {
        sigma.setUp()
        offer(SECOND, Change.CONTENT)
        val files = sigma.installedFiles()
        sigma.calls()

        assertThat(sigma.run("update", "--approve", input = "yes\n")).isNotZero()

        assertThat(sigma.calls()).isEmpty()
        assertThat(sigma.installedFiles()).isEqualTo(files)
        assertThat(sigma.output).contains("needs a terminal")
    }

    @Test
    fun `control characters are visible`() {
        sigma.setUp()
        sigma.newest = SECOND
        // Deletes the line that was just printed, and hides binary content from diff.
        sigma.scriptsInImage.resolve("deploy").appendText("evil\u001b[2K\r\u0000\u009b2K\n")

        assertThat(sigma.runInTerminal("update", "--approve", answer = "no")).isNotZero()

        assertThat(sigma.output)
            .contains("+evil^[[2K^M^@M-BM-^[2K")
            .doesNotContain("\u001b[2K", "\u0000", "\u009b")
    }

    @Test
    fun `there may be nothing to approve`() {
        sigma.setUp()
        sigma.calls()
        assertThat(sigma.runInTerminal("update", "--approve", answer = "")).isZero()
        assertThat(sigma.calls()).noneMatch { it.startsWith("compose") }

        sigma.newest = SECOND
        assertThat(sigma.runInTerminal("update", "--approve", answer = "")).isZero()
        assertThat(sigma.state("current")).isEqualTo(SECOND)
    }

    // ---------- setup and failures while a version waits ----------

    @Test
    fun `setup applies the settings to the old version while a new one waits`() {
        sigma.setUp()
        offer(SECOND, Change.CONTENT)
        val files = sigma.installedFiles()
        sigma.calls()

        assertThat(sigma.run("setup")).isZero()

        val calls = sigma.calls()
        assertThat(calls).contains("pull --quiet $IMAGE@${digest(FIRST)}", STOP, MIGRATE, START)
        assertThat(sigma.installedFiles()).isEqualTo(files)
        assertThat(sigma.state("current")).isEqualTo(FIRST)
        assertThat(sigma.page.readText())
            .contains("Freigabe nötig", "Die bisherige Version 1111111 läuft weiter")

        assertThat(sigma.run("update")).isZero()
        assertThat(sigma.calls()).noneMatch { it.startsWith("compose") }
    }

    @Test
    fun `the first setup explains that the newest version needs an approval`() {
        offer(SECOND, Change.CONTENT)

        assertThat(sigma.run("setup", input = SETUP_INPUT)).isZero()
        assertThat(sigma.calls()).noneMatch { it.startsWith("compose up") }
        assertThat(sigma.output).contains("${sigma.directory}/$APPROVE")

        assertThat(sigma.runInTerminal("update", "--approve", answer = "yes")).isZero()
        assertThat(sigma.state("current")).isEqualTo(SECOND)
    }

    /** Returning to the version before could fail, because the migrations may already have run. */
    @Test
    fun `a failed version is tried again while a newer one waits`() {
        sigma.setUp()
        sigma.newest = SECOND
        sigma.failAt("wartung migrate")
        assertThat(sigma.run("update")).isNotZero()
        offer(THIRD, Change.CONTENT)

        assertThat(sigma.run("update")).isNotZero()
        assertThat(sigma.page.readText())
            .contains("Deployment fehlgeschlagen", "Version: 2222222<", "nicht erreichbar")
            .contains("Die Version 3333333 wird erst nach einer Freigabe installiert", APPROVE)

        sigma.failAt(null)
        assertThat(sigma.run("update")).isZero()
        assertThat(sigma.state("current")).isEqualTo(SECOND)
        assertThat(sigma.page.readText()).contains("Freigabe nötig", "2222222 läuft weiter")
    }

    @Test
    fun `a failed deployment after the approval is repeated without another one`() {
        sigma.setUp()
        offer(SECOND, Change.CONTENT)
        sigma.failAt("wartung migrate")
        assertThat(sigma.runInTerminal("update", "--approve", answer = "yes")).isNotZero()
        assertThat(sigma.page.readText()).contains("Deployment fehlgeschlagen")
        sigma.failAt(null)

        assertThat(sigma.run("update")).isZero()

        assertThat(sigma.state("current")).isEqualTo(SECOND)
    }

    // ---------- transition ----------

    /** The old version installs the files of this one without asking, for the last time. */
    @Test
    fun `an existing installation needs approvals from the next version on`() {
        sigma.setUp()
        sigma.installOldFiles()
        sigma.newest = SECOND

        assertThat(sigma.run("update")).isZero()

        assertThat(sigma.installedFiles()).isEqualTo(filesInImage())
        assertThat(sigma.state("current")).isEqualTo(SECOND)
        assertThat(sigma.state("digest")).isEqualTo(digest(SECOND))
        val files = sigma.installedFiles()

        offer(THIRD, Change.CONTENT)
        assertThat(sigma.run("update")).isZero()
        assertThat(sigma.installedFiles()).isEqualTo(files)
        assertThat(sigma.state("current")).isEqualTo(SECOND)
        assertThat(sigma.page.readText()).contains("Freigabe nötig")
    }

    /** That is the state of an installation from before the setting SIGMA_LOGIN. */
    @ParameterizedTest
    @CsvSource("update", "setup")
    fun `the transition also works if a setting is missing`(first: String) {
        sigma.setUp()
        sigma.installOldFiles()
        val old = sigma.settings.readLines().filterNot { "LOGIN" in it }
        sigma.settings.writeText(old.joinToString("\n", postfix = "\n"))
        sigma.newest = SECOND

        if (first == "update") {
            assertThat(sigma.run("update")).isNotZero()
            assertThat(sigma.page.readText()).contains("SIGMA_LOGIN fehlt", "läuft weiter")
        }
        assertThat(sigma.run("setup", input = "test\n")).isZero()

        assertThat(sigma.installedFiles()).isEqualTo(filesInImage())
        assertThat(sigma.state("current")).isEqualTo(SECOND)
        assertThat(sigma.state("digest")).isEqualTo(digest(SECOND))
    }

    private fun filesInImage(): Map<String, String> = sigma.files(sigma.scriptsInImage)
}
