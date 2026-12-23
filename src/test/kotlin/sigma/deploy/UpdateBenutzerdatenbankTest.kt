package sigma.deploy

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermission.OTHERS_READ
import java.nio.file.attribute.PosixFilePermission.OWNER_READ
import java.nio.file.attribute.PosixFilePermission.OWNER_WRITE
import kotlin.io.path.appendText
import kotlin.io.path.createDirectory
import kotlin.io.path.createParentDirectories
import kotlin.io.path.createSymbolicLinkPointingTo
import kotlin.io.path.deleteExisting
import kotlin.io.path.exists
import kotlin.io.path.getPosixFilePermissions
import kotlin.io.path.moveTo
import kotlin.io.path.readLines
import kotlin.io.path.setPosixFilePermissions
import kotlin.io.path.writeText

private const val SCRIPT = "update-benutzerdatenbank"
private const val CONTENT = "invented people"

class UpdateBenutzerdatenbankTest {
    private val sigma = TestInstallation()
    private val file: Path = sigma.directory.parent.resolve("people of today.csv")
    private val claimed = Path.of("$file.importing")
    private val listing = sigma.directory.parent.resolve("listing")

    @AfterEach
    fun close() = sigma.close()

    @Test
    fun `passes a copy to the container and deletes the file after success`() {
        setUp()

        assertThat(sigma.run(SCRIPT)).isZero()

        assertThat(sigma.calls().single())
            .startsWith("compose run --rm --no-deps -T --volume ${sigma.directory}/state/")
            .endsWith(
                ":/personen.csv:ro --env SIGMA_BENUTZERDATENBANK_FILE=/personen.csv " +
                    "wartung update-benutzerdatenbank",
            )
        // The user in the container can read the copy although only the owner can read the file.
        assertThat(sigma.imported).hasContent(CONTENT)
        assertThat(sigma.imported.getPosixFilePermissions()).contains(OTHERS_READ)
        assertThat(file.exists()).isFalse()
        assertNoCopy()
    }

    @Test
    fun `keeps a rejected file`() {
        setUp()
        sigma.failAt(SCRIPT)

        assertThat(sigma.run(SCRIPT)).isNotZero()

        assertThat(file).hasContent(CONTENT)
        assertNoCopy()
    }

    @Test
    fun `an interrupted run is repeated with the same file`() {
        setUp()
        file.moveTo(claimed)
        val old = sigma.directory.resolve("state/import").createDirectory()
        old.resolve("personen.csv").writeText("old")

        assertThat(sigma.run(SCRIPT)).isZero()

        assertThat(sigma.imported).hasContent(CONTENT)
        assertThat(claimed.exists()).isFalse()
        assertNoCopy()
    }

    @Test
    fun `does not choose between an interrupted run and a new file`() {
        setUp()
        claimed.writeText("old")

        assertThat(sigma.run(SCRIPT)).isNotZero()

        assertThat(sigma.calls()).isEmpty()
        assertThat(file).hasContent(CONTENT)
        assertThat(claimed).hasContent("old")
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `deletes the copy of an interrupted run also if there is nothing to import`(
        bothFilesExist: Boolean,
    ) {
        setUp()
        if (bothFilesExist) claimed.writeText("old") else file.deleteExisting()
        val copies = sigma.directory.resolve("state/import").createDirectory()
        copies.resolve("personen.csv").writeText("old")

        assertThat(sigma.run(SCRIPT)).isNotZero()

        assertThat(sigma.calls()).isEmpty()
        assertNoCopy()
    }

    @Test
    fun `deletes the copy before the file, so that an interruption is always noticed`() {
        setUp()
        sigma.command(
            "rm",
            "[[ \"\$*\" != *.importing ]] || ls '${sigma.directory}/state' > '$listing'\n" +
                "exec /usr/bin/rm \"\$@\"",
        )

        assertThat(sigma.run(SCRIPT)).isZero()

        assertThat(listing.readLines()).contains("current").doesNotContain("import")
    }

    @ParameterizedTest
    @ValueSource(strings = ["benutzerdatenbank.csv", "import/personen.csv"])
    fun `rejects and keeps a file in the directory of the scripts`(name: String) {
        setUp()
        val inState = sigma.directory.resolve("state/$name")
        inState.createParentDirectories().writeText(CONTENT)
        sigma.settings.appendText("SIGMA_BENUTZERDATENBANK_FILE=$inState\n")

        assertThat(sigma.run(SCRIPT)).isNotZero()

        assertThat(sigma.calls()).isEmpty()
        assertThat(inState).hasContent(CONTENT)
    }

    @Test
    fun `deletes the file behind a symbolic link`() {
        setUp()
        val link = sigma.directory.parent.resolve("link.csv")
        link.createSymbolicLinkPointingTo(file)
        sigma.settings.appendText("SIGMA_BENUTZERDATENBANK_FILE=$link\n")

        assertThat(sigma.run(SCRIPT)).isZero()

        assertThat(file.exists()).isFalse()
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "echo new > \"\$new\"; exec /usr/bin/cmp \"\$@\"",
            "/usr/bin/cmp \"\$@\" || exit 1; echo new > \"\$new\"",
        ],
    )
    fun `keeps a new file that arrives before or after the comparison`(cmp: String) {
        setUp()
        sigma.command("cmp", "new='$file'; $cmp")

        assertThat(sigma.run(SCRIPT)).isZero()

        assertThat(sigma.imported).hasContent(CONTENT)
        assertThat(file).hasContent("new")
        assertThat(claimed.exists()).isFalse()
        assertNoCopy()
    }

    @Test
    fun `keeps both files if a new one arrives while the old one is rejected`() {
        setUp()
        sigma.failAt(SCRIPT)
        sigma.command("install", "echo new > '$file'; exec /usr/bin/install \"\$@\"")

        assertThat(sigma.run(SCRIPT)).isNotZero()

        assertThat(file).hasContent("new")
        assertThat(claimed).hasContent(CONTENT)
        assertThat(sigma.output).contains("$claimed stays")
    }

    @Test
    fun `keeps a file that is still being written after the import`() {
        setUp()
        sigma.command("cmp", "echo more >> '$claimed'; exec /usr/bin/cmp \"\$@\"")

        assertThat(sigma.run(SCRIPT)).isNotZero()

        assertThat(file).content().startsWith(CONTENT).contains("more")
        assertThat(sigma.output).contains("The people were imported, but")
        assertNoCopy()
    }

    @Test
    fun `reports a missing file, a missing setting and a relative path`() {
        sigma.setUp()
        sigma.calls()
        assertThat(sigma.run(SCRIPT)).isNotZero()
        assertThat(sigma.output).contains("SIGMA_BENUTZERDATENBANK_FILE must be an absolute path")
        sigma.settings.appendText("SIGMA_BENUTZERDATENBANK_FILE=people.csv\n")
        assertThat(sigma.run(SCRIPT)).isNotZero()
        sigma.settings.appendText("SIGMA_BENUTZERDATENBANK_FILE=$file\n")
        assertThat(sigma.run(SCRIPT)).isNotZero()
        assertThat(sigma.output).contains("There is no file $file")

        assertThat(sigma.calls()).isEmpty()
    }

    @Test
    fun `needs a deployed version`() {
        assertThat(sigma.run(SCRIPT)).isNotZero()
        assertThat(sigma.calls()).isEmpty()
    }

    private fun setUp() {
        sigma.setUp()
        sigma.settings.appendText("SIGMA_BENUTZERDATENBANK_FILE=$file\n")
        file.writeText(CONTENT)
        file.setPosixFilePermissions(setOf(OWNER_READ, OWNER_WRITE))
        sigma.calls()
    }

    private fun assertNoCopy() {
        assertThat(sigma.directory.resolve("state/import").exists()).isFalse()
    }
}
