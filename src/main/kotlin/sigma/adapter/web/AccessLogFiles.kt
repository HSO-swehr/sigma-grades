package sigma.adapter.web

import org.slf4j.LoggerFactory
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.APPEND
import java.nio.file.StandardOpenOption.CREATE
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/** Besides the files of today. */
private const val DAYS_KEPT = 7L
private const val FILES_PER_DAY = 2
private const val MAX_BYTES = 100_000_000L
private val REPORT_INTERVAL = Duration.ofHours(1)

private val NAME = Regex("access\\.([0-9]{4}-[0-9]{2}-[0-9]{2})\\.([0-9]{1,9})\\.log")

/**
 * The files of the access log in the [directory], with the limits of user story U34. They are
 * named `access.DATE.NUMBER.log`, and the number starts at 1 every day. The zone of the [clock]
 * defines when a day begins.
 *
 * The access log of Tomcat has no limit for the size, and Logback has none for a single day.
 *
 * Creating an object fails if the directory is not writable or an old file cannot be deleted. Later
 * errors only appear in the log of the application, because nobody should lose a request to them.
 */
class AccessLogFiles(
    private val directory: Path,
    private val clock: Clock,
    private val maxBytes: Long = MAX_BYTES,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private var nextReport = Instant.MIN
    private var current = openToday()

    @Synchronized
    fun write(line: String) =
        reportErrors {
            changeDay()
            val bytes = "$line\n".toByteArray()
            // The length is 0 if somebody has deleted the file.
            if (path(current).toFile().length() + bytes.size > maxBytes) {
                current = open(current.day, current.number + 1)
            }
            Files.write(path(current), bytes, CREATE, APPEND)
        }

    /** Starts the file of a new day and deletes old ones, also if nobody sends a request. */
    @Synchronized
    fun rotate() = reportErrors { changeDay() }

    private fun changeDay() {
        if (today() != current.day) current = openToday()
    }

    /** After a restart, the last file of the day continues. */
    private fun openToday(): LogFile {
        val today = today()
        return open(today, files().filter { it.day == today }.maxOfOrNull { it.number } ?: 1)
    }

    /**
     * Only opens the file after all old ones are deleted. Otherwise errors could add up until the
     * disk is full. The next request tries it again.
     */
    private fun open(
        day: String,
        number: Int,
    ): LogFile {
        val firstDay = LocalDate.parse(day).minusDays(DAYS_KEPT).toString()

        fun old() =
            files().filter {
                it.day < firstDay || it.day == day && it.number <= number - FILES_PER_DAY
            }
        old().forEach { path(it).toFile().delete() }
        old().firstOrNull()?.let { throw IOException("Cannot delete ${path(it)}") }
        return LogFile(day, number).also { Files.write(path(it), ByteArray(0), CREATE, APPEND) }
    }

    private fun files(): List<LogFile> {
        val names = directory.toFile().list() ?: throw IOException("Cannot list $directory")
        return names.mapNotNull(NAME::matchEntire).map {
            val (day, number) = it.destructured
            LogFile(day, number.toInt())
        }
    }

    private fun path(file: LogFile) = directory.resolve("access.${file.day}.${file.number}.log")

    private fun today() = LocalDate.now(clock).toString()

    /** Not for every request, because the log of the application has no limit. */
    private fun reportErrors(action: () -> Unit) {
        try {
            action()
        } catch (e: IOException) {
            val now = clock.instant()
            if (now < nextReport) return
            nextReport = now + REPORT_INTERVAL
            log.error("The access log is incomplete", e)
        }
    }

    /** The [day] is written like 2026-12-29, so the order of the texts is the order of the days. */
    private class LogFile(
        val day: String,
        val number: Int,
    )
}
