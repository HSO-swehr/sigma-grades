package sigma

import sigma.domain.ImportRow
import sigma.main.MaintenanceDatabase
import sigma.main.resetToTestdaten
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

private const val M1 = "7d2b5c1e-0001-4a6f-9c3d-5e8a1b2c3d01"
private const val M2 = "7d2b5c1e-0002-4a6f-9c3d-5e8a1b2c3d02"
private const val WEB = "7d2b5c1e-0003-4a6f-9c3d-5e8a1b2c3d03"
private const val ITS = "7d2b5c1e-0004-4a6f-9c3d-5e8a1b2c3d04"
private const val COMPILERBAU = "7d2b5c1e-0006-4a6f-9c3d-5e8a1b2c3d06"

/**
 * The source of the two example lists of user story U20: a first list, and a changed version of it
 * that shows all four outcomes of a row. They name only people of the test data
 * (`test_users.csv`), and their days differ from those of the Pruefungsbloecke of the test data.
 *
 * The files are in `src/test/resources/sigma/import`, for trying the import by hand. To write them
 * again after a change here, run:
 *
 *     SIGMA_WRITE_IMPORT_EXAMPLES=1 ./gradlew test --tests 'sigma.ImportExamplesTest'
 */
object ImportExamples {
    const val FIRST = "pruefungsbloecke.xlsx"
    const val CHANGED = "pruefungsbloecke-geaendert.xlsx"
    val directory: Path = Path.of("src/test/resources/sigma/import")

    /**
     * The first list creates five Pruefungsbloecke. Datum and Beginn are date and time cells in
     * some rows and texts in others. A further column and an empty row are skipped.
     */
    val first: List<List<Any?>> =
        listOf(
            IMPORT_HEADERS + "Bemerkung",
            listOf(
                M1,
                date(15),
                time(8, 0),
                "Mathematik 1|Analysis",
                "gadler",
                "benotet",
                "AI-B,AKI-B",
            ),
            listOf(M2, "15.02.2027", "13:00", "Mathematik 2", "gadler,mmeise", "benotet", "AI-B"),
            listOf(WEB, date(16), "08:00", "Webtechnologien", "sfink", "unbenotet", "AI-B,WIN-B"),
            emptyList(),
            listOf(
                ITS,
                "17.2.2027",
                time(10, 30),
                "IT-Sicherheit",
                null,
                "benotet",
                null,
                "Raum fehlt",
            ),
            listOf(
                null,
                date(18),
                time(8, 0),
                "Projektmanagement",
                "bbussard",
                "unbenotet",
                "WIN-B",
            ),
        )

    /**
     * The changed version, with the columns in another order: Art, Namen, Datum, Beginn,
     * Prüfer*innen, Studiengänge, ID.
     */
    val changed: List<List<Any?>> =
        listOf(
            listOf("Art", "Namen", "Datum", "Beginn", "Prüfer*innen", "Studiengänge", "ID"),
            // Unchanged.
            listOf(
                "benotet",
                "Mathematik 1|Analysis",
                date(15),
                time(8, 0),
                "gadler",
                "AI-B,AKI-B",
                M1,
            ),
            // Changed: another Beginn, one more name, a Pruefer goes and one comes.
            listOf(
                "benotet",
                "Mathematik 2|Lineare Algebra",
                date(15),
                time(14, 0),
                "mmeise,wzeisig",
                "AI-B,AKI-B",
                M2,
            ),
            // Rejected with two reasons: nobody has the first Kennung, the second is a student.
            listOf(
                "unbenotet",
                "Webtechnologien",
                date(16),
                "08:00",
                "xmuster,aahorn",
                "AI-B,WIN-B",
                WEB,
            ),
            // Changed: a Pruefer and another Art der Bewertung.
            listOf("unbenotet", "IT-Sicherheit", "17.02.2027", time(10, 30), "ckranich", null, ITS),
            // Rejected: without an ID it would create the Pruefungsblock a second time.
            listOf(
                "unbenotet",
                "Projektmanagement",
                date(18),
                time(8, 0),
                "bbussard",
                "WIN-B",
                null,
            ),
            // Created.
            listOf("benotet", "Compilerbau", date(19), "8:00", "hhabicht", "AI-B", COMPILERBAU),
        )

    /** The rows that reading the file with these [rows] must give. */
    fun expected(rows: List<List<Any?>>): List<ImportRow> {
        val headers = rows.first().map { "$it" }

        fun text(
            row: List<Any?>,
            header: String,
        ): String =
            when (val value = row.getOrNull(headers.indexOf(header))) {
                null -> ""
                is LocalDate -> value.format(DateTimeFormatter.ofPattern("dd.MM.yyyy"))
                is LocalTime -> value.format(DateTimeFormatter.ofPattern("HH:mm"))
                else -> "$value"
            }
        return rows.withIndex().drop(1).filter { it.value.isNotEmpty() }.map { (index, row) ->
            ImportRow(
                number = index + 1,
                id = text(row, "ID"),
                datum = text(row, "Datum"),
                beginn = text(row, "Beginn"),
                namen = text(row, "Namen"),
                pruefer = text(row, "Prüfer*innen"),
                art = text(row, "Art"),
                studiengaenge = text(row, "Studiengänge"),
            )
        }
    }

    /** The file as it is stored in the repository. */
    fun file(name: String): ByteArray = Files.readAllBytes(directory.resolve(name))

    fun write() {
        Files.createDirectories(directory)
        Files.write(directory.resolve(FIRST), xlsx(first))
        Files.write(directory.resolve(CHANGED), xlsx(changed))
    }

    private fun date(day: Int) = LocalDate.of(2027, 2, day)

    private fun time(
        hour: Int,
        minute: Int,
    ) = LocalTime.of(hour, minute)
}

/** A database with the test data of the test system, to which the example lists refer. */
fun TestDatabase.withTestdaten() =
    ready().apply { resetToTestdaten(MaintenanceDatabase(url, TestDatabase.MIGRATION, "")) }
