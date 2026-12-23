package sigma.deploy

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermission.OTHERS_READ
import java.nio.file.attribute.PosixFilePermission.OWNER_READ
import java.nio.file.attribute.PosixFilePermission.OWNER_WRITE
import kotlin.io.path.appendText
import kotlin.io.path.createDirectory
import kotlin.io.path.createSymbolicLinkPointingTo
import kotlin.io.path.exists
import kotlin.io.path.getPosixFilePermissions
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.setPosixFilePermissions
import kotlin.io.path.writeText

private const val SCRIPT = "update-benutzerdatenbank"
private const val CONTENT = "invented people"

class UpdateBenutzerdatenbankTest {
    private val sigma = TestInstallation()
    private val file: Path = sigma.directory.parent.resolve("people of today.csv")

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
    fun `deletes copies of an interrupted run`() {
        setUp()
        val old = sigma.directory.resolve("state/benutzerdatenbank.old").createDirectory()
        old.resolve("personen.csv").writeText("old")

        assertThat(sigma.run(SCRIPT)).isZero()

        assertThat(sigma.imported).hasContent(CONTENT)
        assertNoCopy()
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

    @Test
    fun `keeps a file that was replaced during the update`() {
        setUp()
        // The script compares the files after the update.
        sigma.command("cmp", "echo new > '$file'; exec /usr/bin/cmp \"\$@\"")

        assertThat(sigma.run(SCRIPT)).isNotZero()

        assertThat(file).hasContent("new")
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
        assertThat(sigma.directory.resolve("state").listDirectoryEntries("benutzerdatenbank.*"))
            .isEmpty()
    }
}
