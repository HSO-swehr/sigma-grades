package sigma.adapter.directory

import org.apache.commons.csv.CSVFormat
import org.apache.commons.csv.CSVParser
import sigma.domain.Benutzerkennung
import sigma.domain.Matrikelnummer
import sigma.domain.Person
import sigma.domain.PersonSourceResult
import sigma.domain.PersonSourceResult.Invalid
import sigma.domain.PersonSourceResult.Valid
import sigma.domain.Rolle
import sigma.ports.PersonSource
import java.io.InputStream
import java.io.UncheckedIOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException

private const val KENNUNG = "kennung"
private const val VORNAME = "vorname"
private const val NACHNAME = "nachname"
private const val ROLLEN = "rollen"
private const val MATRIKELNUMMER = "matrikelnummer"
private const val STUDIENGANG = "studiengang"

private val REQUIRED_COLUMNS = listOf(KENNUNG, VORNAME, NACHNAME, ROLLEN, MATRIKELNUMMER)
private val COLUMNS = REQUIRED_COLUMNS + STUDIENGANG

private val ROLLEN_BY_NAME =
    mapOf(
        "student" to Rolle.STUDENT,
        "pruefer" to Rolle.PRUEFER,
        "pruefungsamt" to Rolle.PRUEFUNGSAMT,
    )

private val FORMAT =
    CSVFormat.DEFAULT
        .builder()
        .setDelimiter(';')
        .setIgnoreEmptyLines(true)
        .get()

/**
 * Reads people from a CSV file, whose format is described in user story U3. The errors never quote
 * the file, because they end up in logs, which must not contain names or Matrikelnummern.
 */
class CsvPersonSource(
    private val open: () -> InputStream,
) : PersonSource {
    override fun read(): PersonSourceResult {
        val bytes = open().use { it.readBytes() }
        val text = decode(bytes) ?: return Invalid(listOf("The file is not encoded in UTF-8"))
        return CsvPeople(text).read()
    }

    private fun decode(bytes: ByteArray): String? =
        try {
            Charsets.UTF_8
                .newDecoder() // Reports errors, unlike String(bytes).
                .decode(ByteBuffer.wrap(bytes))
                .toString()
                .removePrefix("\uFEFF")
        } catch (_: CharacterCodingException) {
            null
        }
}

private class Line(
    val number: Long,
    val fields: List<String>,
)

/** Reads a single file and collects all its errors. */
private class CsvPeople(
    private val text: String,
) {
    private val errors = mutableListOf<String>()
    private val linesByKennung = mutableMapOf<Benutzerkennung, Long>()
    private val linesByMatrikelnummer = mutableMapOf<Matrikelnummer, Long>()

    fun read(): PersonSourceResult {
        val (lines, quoteError) = parse()
        val columns = lines.firstOrNull()?.let(::columns)
        val people =
            if (columns != null && errors.isEmpty()) {
                lines.drop(1).mapNotNull { person(it, columns) }
            } else {
                emptyList()
            }
        when {
            quoteError != null -> errors += quoteError
            lines.isEmpty() -> errors += "The file is empty"
            lines.size == 1 -> errors += "The file contains no people"
        }
        return if (errors.isEmpty()) Valid(people) else Invalid(errors)
    }

    /** Returns all lines up to the first one with invalid quotes, and the error for that one. */
    private fun parse(): Pair<List<Line>, String?> {
        val lines = mutableListOf<Line>()
        CSVParser.parse(text, FORMAT).use { parser ->
            val records = parser.iterator()
            try {
                // hasNext() already reads the record, so the parser is at its end.
                while (records.hasNext()) {
                    lines += Line(parser.currentLineNumber, records.next().toList())
                }
            } catch (_: UncheckedIOException) {
                val previous = lines.lastOrNull()?.number ?: 0
                return lines to "Invalid quotes after line $previous, the rest was not checked"
            }
        }
        return lines to null
    }

    private fun columns(header: Line): List<String> {
        val names = header.fields.map { it.trim() }
        // A file without a header has personal data here, so the name is not part of the message.
        names.forEachIndexed { index, name ->
            if (name !in COLUMNS) errors += "The name of column ${index + 1} is unknown"
        }
        COLUMNS.filter { column -> names.count { it == column } > 1 }.forEach {
            errors += "The column $it exists more than once"
        }
        (REQUIRED_COLUMNS - names.toSet()).forEach { errors += "The column $it is missing" }
        return names
    }

    private fun person(
        line: Line,
        columns: List<String>,
    ): Person? {
        if (line.fields.size != columns.size) {
            errors += "Line ${line.number}: ${line.fields.size} instead of ${columns.size} fields"
            return null
        }
        val values = columns.zip(line.fields.map { it.trim() }).toMap()
        val errorsBefore = errors.size

        fun error(
            column: String,
            message: String,
        ) {
            errors += "Line ${line.number}, $column: $message"
        }

        fun text(column: String): String? {
            val value = values[column].orEmpty()
            if (value.any { it.isISOControl() }) error(column, "contains control characters")
            return value.ifEmpty { null }
        }

        fun required(column: String): String? =
            text(column).also { if (it == null) error(column, "is empty") }

        fun <T> unique(
            column: String,
            value: T,
            lines: MutableMap<T, Long>,
        ) {
            val first = lines.putIfAbsent(value, line.number)
            if (first != null) error(column, "is the same as in line $first")
        }

        val kennungText = values.getValue(KENNUNG)
        val kennung = Benutzerkennung.of(kennungText)
        if (kennung == null) {
            error(KENNUNG, if (kennungText.isEmpty()) "is empty" else "is invalid")
        }
        kennung?.let { unique(KENNUNG, it, linesByKennung) }
        val vorname = required(VORNAME)
        val nachname = required(NACHNAME)
        val rollen =
            values
                .getValue(ROLLEN)
                .takeIf { it.isNotEmpty() }
                ?.split(",")
                .orEmpty()
                .map { ROLLEN_BY_NAME[it.trim()] }
        if (null in rollen) error(ROLLEN, "contains an unknown Rolle")
        val nummer = values.getValue(MATRIKELNUMMER)
        val matrikelnummer = Matrikelnummer.of(nummer)
        when {
            nummer.isEmpty() ->
                if (Rolle.STUDENT in rollen) error(MATRIKELNUMMER, "is missing for a student")
            matrikelnummer == null ->
                error(MATRIKELNUMMER, "must consist of digits without a leading zero")
            else -> unique(MATRIKELNUMMER, matrikelnummer, linesByMatrikelnummer)
        }
        // With an unknown Rolle it is not clear whether the person is a student.
        if (nummer.isNotEmpty() && Rolle.STUDENT !in rollen && null !in rollen) {
            error(MATRIKELNUMMER, "is only allowed for a student")
        }
        val studiengang = text(STUDIENGANG)

        if (errors.size > errorsBefore) return null
        return Person(
            kennung = checkNotNull(kennung),
            vorname = checkNotNull(vorname),
            nachname = checkNotNull(nachname),
            rollen = rollen.filterNotNull().toSet(),
            matrikelnummer = matrikelnummer,
            studiengang = studiengang,
        )
    }
}
