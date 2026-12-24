package sigma.adapter.directory

import org.apache.commons.csv.CSVFormat
import org.apache.commons.csv.CSVParser
import org.apache.commons.csv.CSVRecord
import sigma.domain.Studiengang
import sigma.domain.StudiengangId
import sigma.ports.StudiengangDirectory
import java.io.InputStream
import java.io.InputStreamReader

private val FORMAT =
    CSVFormat.DEFAULT
        .builder()
        .setDelimiter(';')
        .setHeader() // Takes the names of the columns from the first line.
        .setSkipHeaderRecord(true)
        .get()

/**
 * Reads the Studiengaenge once from a CSV file in UTF-8 with the columns `id` and `name`. The file
 * belongs to the release, so an error in it is an exception and prevents the start.
 */
class CsvStudiengangDirectory(
    open: () -> InputStream,
) : StudiengangDirectory {
    private val studiengaenge: List<Studiengang> =
        // Unlike a charset, its decoder does not replace invalid bytes but reports them.
        InputStreamReader(open(), Charsets.UTF_8.newDecoder()).use { reader ->
            CSVParser.parse(reader, FORMAT).map(::studiengang)
        }

    init {
        check(studiengaenge.isNotEmpty()) { "The list of Studiengaenge is empty" }
        val twice = studiengaenge.groupBy { it.id }.filterValues { it.size > 1 }.keys
        check(twice.isEmpty()) { "Studiengaenge exist more than once: ${twice.map { it.value }}" }
    }

    override fun all(): List<Studiengang> = studiengaenge

    override fun find(id: StudiengangId): Studiengang? = studiengaenge.find { it.id == id }
}

private fun studiengang(record: CSVRecord): Studiengang {
    check(record.isConsistent) { "Studiengang ${record.recordNumber}: wrong number of fields" }
    val id = StudiengangId.of(record["id"])
    return Studiengang(
        id = checkNotNull(id) { "Studiengang ${record.recordNumber}: the ID is invalid" },
        name = record["name"].trim(),
    )
}
