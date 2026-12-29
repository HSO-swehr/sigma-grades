package sigma.adapter.web

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import sigma.TestClock
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.Path
import java.time.Duration
import kotlin.io.path.createDirectory
import kotlin.io.path.deleteExisting
import kotlin.io.path.deleteIfExists
import kotlin.io.path.fileSize
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.readText
import kotlin.io.path.writeText

/** The rotation of the access log (user story U34). The clock starts on 23 December. */
class AccessLogFilesTest {
    @TempDir
    private lateinit var directory: Path
    private val clock = TestClock()

    @Test
    fun `the first file exists from the start`() {
        accessLog()

        assertThat(content()).isEqualTo(mapOf("access.2026-12-23.1.log" to ""))
    }

    @Test
    fun `a full file is followed by the next one, and a day has at most two`() {
        val log = accessLog(maxBytes = 10)

        // With the line break, two of them fill a file exactly.
        listOf("aaaa", "bbbb").forEach(log::write)
        assertThat(content()).isEqualTo(mapOf("access.2026-12-23.1.log" to "aaaa\nbbbb\n"))

        listOf("cccc", "dddd").forEach(log::write)
        assertThat(content()).isEqualTo(
            mapOf(
                "access.2026-12-23.1.log" to "aaaa\nbbbb\n",
                "access.2026-12-23.2.log" to "cccc\ndddd\n",
            ),
        )

        log.write("eeee")
        assertThat(content()).isEqualTo(
            mapOf(
                "access.2026-12-23.2.log" to "cccc\ndddd\n",
                "access.2026-12-23.3.log" to "eeee\n",
            ),
        )
    }

    @Test
    fun `a file has at most 100 MB`() {
        val first = directory.resolve("access.2026-12-23.1.log")
        RandomAccessFile(first.toFile(), "rw").use { it.setLength(99_999_995) }
        val log = accessLog()

        log.write("aaaa")
        assertThat(first.fileSize()).isEqualTo(100_000_000)
        log.write("bbbb")

        assertThat(first.fileSize()).isEqualTo(100_000_000)
        assertThat(directory.resolve("access.2026-12-23.2.log").readText()).isEqualTo("bbbb\n")
    }

    @Test
    fun `a new day starts a new file with the number 1`() {
        val log = accessLog(maxBytes = 10)
        listOf("aaaa", "bbbb", "cccc").forEach(log::write)
        // One second before midnight.
        clock.advance(Duration.ofHours(16) - Duration.ofSeconds(1))
        log.write("dddd")

        clock.advance(Duration.ofSeconds(1))
        log.write("eeee")

        assertThat(content()).isEqualTo(
            mapOf(
                "access.2026-12-23.1.log" to "aaaa\nbbbb\n",
                "access.2026-12-23.2.log" to "cccc\ndddd\n",
                "access.2026-12-24.1.log" to "eeee\n",
            ),
        )
    }

    @Test
    fun `without requests, files change and disappear as well`() {
        val log = accessLog()
        log.write("aaaa")

        log.rotate()
        assertThat(content()).isEqualTo(mapOf("access.2026-12-23.1.log" to "aaaa\n"))

        repeat(7) {
            clock.advance(Duration.ofDays(1))
            log.rotate()
        }
        assertThat(content().keys).containsExactly(
            "access.2026-12-23.1.log",
            "access.2026-12-24.1.log",
            "access.2026-12-25.1.log",
            "access.2026-12-26.1.log",
            "access.2026-12-27.1.log",
            "access.2026-12-28.1.log",
            "access.2026-12-29.1.log",
            "access.2026-12-30.1.log",
        )

        clock.advance(Duration.ofDays(1))
        log.rotate()
        assertThat(content().keys)
            .hasSize(8)
            .doesNotContain("access.2026-12-23.1.log")
            .contains("access.2026-12-24.1.log", "access.2026-12-31.1.log")
    }

    @Test
    fun `the start deletes everything that is older than a week, but no other files`() {
        val old =
            listOf(
                "access.2025-12-23.1.log",
                "access.2026-11-30.1.log",
                "access.2026-12-15.1.log",
                "access.2026-12-15.2.log",
            )
        val kept =
            listOf(
                "access.2026-12-16.1.log",
                "access.2026-12-16.2.log",
                "access.2026-12-15.1.log.copy",
                "access.log",
                "other.2026-12-15.1.log",
            )
        (old + kept).forEach { directory.resolve(it).writeText("") }

        accessLog()

        assertThat(content().keys).containsExactlyInAnyOrderElementsOf(
            kept + "access.2026-12-23.1.log",
        )
    }

    @Test
    fun `a restart continues the last file of the day`() {
        // As texts, these numbers would have a different order.
        listOf(8, 9, 10).forEach { directory.resolve("access.2026-12-23.$it.log").writeText("a\n") }

        accessLog().write("b")

        assertThat(content()).isEqualTo(
            mapOf("access.2026-12-23.9.log" to "a\n", "access.2026-12-23.10.log" to "a\nb\n"),
        )
    }

    @Test
    @ExtendWith(OutputCaptureExtension::class)
    fun `the third file of a day waits until the first is deleted`(output: CapturedOutput) {
        val log = accessLog(maxBytes = 5)
        listOf("aaaa", "bbbb").forEach(log::write)
        val obstacle = undeletable("access.2026-12-23.1.log")

        repeat(2) { log.write("cccc") }

        assertThat(names()).containsExactly("access.2026-12-23.1.log", "access.2026-12-23.2.log")
        assertThat(output.all).contains("Cannot delete", "access.2026-12-23.1.log")

        obstacle.deleteExisting()
        log.write("dddd")
        assertThat(content()).isEqualTo(
            mapOf("access.2026-12-23.2.log" to "bbbb\n", "access.2026-12-23.3.log" to "dddd\n"),
        )
    }

    @Test
    fun `the deletion after a week is repeated until it succeeds`() {
        val log = accessLog()
        val obstacle = undeletable("access.2026-12-16.1.log")
        directory.resolve("access.2026-12-16.2.log").writeText("")
        clock.advance(Duration.ofDays(1))

        log.rotate()
        // The other files do not have to wait for the one with the problem.
        assertThat(names()).containsExactly("access.2026-12-16.1.log", "access.2026-12-23.1.log")

        obstacle.deleteExisting()
        log.rotate()
        assertThat(names()).containsExactly("access.2026-12-23.1.log", "access.2026-12-24.1.log")
    }

    @Test
    fun `an old file that cannot be deleted prevents the start`() {
        undeletable("access.2026-12-15.1.log")

        assertThatThrownBy { accessLog() }
            .isInstanceOf(IOException::class.java)
            .hasMessageContaining("access.2026-12-15.1.log")
    }

    @Test
    fun `a missing directory prevents the start`() {
        directory.deleteExisting()

        assertThatThrownBy { accessLog() }.isInstanceOf(IOException::class.java)

        // For the clean-up of the test.
        directory.createDirectory()
    }

    @Test
    @ExtendWith(OutputCaptureExtension::class)
    fun `later errors are reported once an hour, and nothing else fails`(output: CapturedOutput) {
        fun errors() = output.all.lines().filter { "The access log is incomplete" in it }
        val log = accessLog()
        directory.resolve("access.2026-12-23.1.log").deleteExisting()
        directory.deleteExisting()

        repeat(3) { log.write("lost") }
        clock.advance(Duration.ofMinutes(59))
        log.write("lost")
        assertThat(errors()).hasSize(1)
        clock.advance(Duration.ofMinutes(1))
        log.write("lost")
        assertThat(errors()).hasSize(2)
        clock.advance(Duration.ofDays(1))
        log.rotate()
        assertThat(errors()).hasSize(3)
        assertThat(output.all).doesNotContain("lost")

        // Works again as soon as the cause is corrected.
        directory.createDirectory()
        log.write("aaaa")
        assertThat(content()).isEqualTo(mapOf("access.2026-12-24.1.log" to "aaaa\n"))
    }

    private fun accessLog(maxBytes: Long? = null) =
        if (maxBytes == null) {
            AccessLogFiles(directory, clock)
        } else {
            AccessLogFiles(directory, clock, maxBytes)
        }

    /** Puts a directory in the place of the file. It can be deleted after the returned path. */
    private fun undeletable(name: String): Path {
        val file = directory.resolve(name)
        file.deleteIfExists()
        return file.createDirectory().resolve("obstacle").apply { writeText("") }
    }

    private fun names() = directory.listDirectoryEntries().map { it.name }.sorted()

    private fun content(): Map<String, String> =
        directory.listDirectoryEntries().sorted().associate { it.name to it.readText() }
}
