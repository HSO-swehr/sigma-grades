package sigma.adapter.persistence.benutzerdatenbank

import org.apache.commons.csv.CSVFormat
import org.apache.commons.csv.CSVParser
import sigma.adapter.persistence.benutzerdatenbank.BenutzerSourceResult.Invalid
import sigma.adapter.persistence.benutzerdatenbank.BenutzerSourceResult.Valid
import sigma.domain.Benutzer
import sigma.domain.BenutzerRolle
import sigma.domain.Benutzerkennung
import sigma.domain.Kohorte
import sigma.domain.Matrikelnummer
import sigma.domain.StudiengangId
import sigma.ports.StudiengangDirectory
import java.io.InputStream
import java.io.UncheckedIOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException

private const val KENNUNG = "kennung"
private const val VORNAME = "vorname"
private const val NACHNAME = "nachname"
private const val ROLLE = "rolle"
private const val MATRIKELNUMMER = "matrikelnummer"
private const val STUDIENGANG = "studiengang"

private val REQUIRED_COLUMNS = listOf(KENNUNG, VORNAME, NACHNAME, ROLLE, MATRIKELNUMMER)
private val COLUMNS = REQUIRED_COLUMNS + STUDIENGANG

private val FORMAT =
    CSVFormat.DEFAULT
        .builder()
        .setDelimiter(';')
        .setIgnoreEmptyLines(true)
        .get()

sealed interface BenutzerSourceResult {
    /** All Kennungen and all Matrikelnummern are different. */
    data class Valid(
        val benutzer: List<Benutzer>,
    ) : BenutzerSourceResult

    /** The errors contain no personal data. */
    data class Invalid(
        val errors: List<String>,
    ) : BenutzerSourceResult
}

/**
 * Reads Benutzer from a CSV file, whose format is described in user story U3. The errors never
 * quote the file, because they end up in logs, which must not contain names or Matrikelnummern.
 */
class CsvBenutzerSource(
    private val studiengaenge: StudiengangDirectory,
    private val open: () -> InputStream,
) {
    fun read(): BenutzerSourceResult {
        val bytes = open().use { it.readBytes() }
        val text = decode(bytes) ?: return Invalid(listOf("The file is not encoded in UTF-8"))
        return CsvContent(text, studiengaenge).read()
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

/** The ID of a Studiengang, which may be followed by the Fachsemester: `AI-B` or `AI-B3`. */
private val STUDIENGANG_FORMAT = Regex("(.*?)([1-9][0-9]?)?")

private class Line(
    val number: Long,
    val fields: List<String>,
)

/** Reads a single file and collects all its errors. */
private class CsvContent(
    private val text: String,
    private val studiengaenge: StudiengangDirectory,
) {
    private val errors = mutableListOf<String>()
    private val linesByKennung = mutableMapOf<Benutzerkennung, Long>()
    private val linesByMatrikelnummer = mutableMapOf<Matrikelnummer, Long>()

    fun read(): BenutzerSourceResult {
        val (lines, quoteError) = parse()
        val columns = lines.firstOrNull()?.let(::columns)
        val benutzer =
            if (columns != null && errors.isEmpty()) {
                lines.drop(1).mapNotNull { benutzer(it, columns) }
            } else {
                emptyList()
            }
        when {
            quoteError != null -> errors += quoteError
            lines.isEmpty() -> errors += "The file is empty"
            lines.size == 1 -> errors += "The file contains no people"
        }
        return if (errors.isEmpty()) Valid(benutzer) else Invalid(errors)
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

    private fun benutzer(
        line: Line,
        columns: List<String>,
    ): Benutzer? {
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
        val nummer = values.getValue(MATRIKELNUMMER)
        val matrikelnummer = Matrikelnummer.of(nummer)
        if (matrikelnummer != null) {
            unique(MATRIKELNUMMER, matrikelnummer, linesByMatrikelnummer)
        } else if (nummer.isNotEmpty()) {
            error(MATRIKELNUMMER, "must consist of digits without a leading zero")
        }
        val studiengangText = values[STUDIENGANG].orEmpty()
        val match = STUDIENGANG_FORMAT.matchEntire(studiengangText)
        val studiengang =
            match?.let { StudiengangId.of(it.groupValues[1]) }?.let(studiengaenge::find)?.id
        val kohorte = studiengang?.let { Kohorte(it, match.groupValues[2].toIntOrNull()) }
        if (kohorte == null && studiengangText.isNotEmpty()) {
            error(STUDIENGANG, "must be a known ID, optionally with a Fachsemester")
        }

        fun student(): BenutzerRolle? {
            if (nummer.isEmpty()) error(MATRIKELNUMMER, "is missing for a student")
            return matrikelnummer?.let { BenutzerRolle.Student(it, kohorte) }
        }

        fun notStudent(rolle: BenutzerRolle?): BenutzerRolle? {
            if (nummer.isNotEmpty()) error(MATRIKELNUMMER, "is only allowed for a student")
            if (studiengangText.isNotEmpty()) error(STUDIENGANG, "is only allowed for a student")
            return rolle
        }

        val rolleText = values.getValue(ROLLE)
        val rolle =
            when (rolleText) {
                "" -> notStudent(null)
                "student" -> student()
                "pruefer" -> notStudent(BenutzerRolle.Pruefer)
                "pruefungsamt" -> notStudent(BenutzerRolle.Pruefungsamt)
                else -> {
                    // It is not clear whether this is a student, so nothing else is checked.
                    error(ROLLE, if (',' in rolleText) "contains several Rollen" else "is unknown")
                    null
                }
            }

        if (errors.size > errorsBefore) return null
        return Benutzer(
            kennung = checkNotNull(kennung),
            vorname = checkNotNull(vorname),
            nachname = checkNotNull(nachname),
            rolle = rolle,
        )
    }
}
