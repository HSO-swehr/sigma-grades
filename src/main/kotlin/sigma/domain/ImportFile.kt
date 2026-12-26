package sigma.domain

/** A list of Pruefungsbloecke has at most this many rows (user story U20). */
const val MAX_IMPORT_ROWS = 2000

/**
 * All cells that are read have at most this many characters together: those of the first row, and
 * those of the seven columns in every other row. Spaces at the edges count.
 */
const val MAX_IMPORT_TEXT = 1_000_000

/** The columns of a list of Pruefungsbloecke with their headers, in the order of the story. */
enum class ImportColumn(
    val header: String,
) {
    ID("ID"),
    DATUM("Datum"),
    BEGINN("Beginn"),
    NAMEN("Namen"),
    PRUEFER("Prüfer*innen"),
    ART("Art"),
    STUDIENGAENGE("Studiengänge"),
}

/**
 * One row of a list of Pruefungsbloecke, as the texts of its cells without spaces at the edges.
 * Nothing is checked yet. A date cell in the column for the Datum reads like `26.01.2027`, a time
 * cell in the column for the Beginn like `08:00`.
 */
data class ImportRow(
    /** The number of the row in the file, as Excel shows it. The headers are row 1. */
    val number: Int,
    val id: String,
    val datum: String,
    val beginn: String,
    val namen: String,
    val pruefer: String,
    val art: String,
    val studiengaenge: String,
) {
    /** The characters of its seven cells, which count against [MAX_IMPORT_TEXT]. */
    val textLength: Int
        get() =
            id.length + datum.length + beginn.length + namen.length + pruefer.length +
                art.length + studiengaenge.length

    /** Only the number, because logs must not contain names. */
    override fun toString() = "ImportRow($number)"
}

/** What reading a list of Pruefungsbloecke has found. */
sealed interface ImportFile {
    /** Between one and [MAX_IMPORT_ROWS] rows, in the order of the file. */
    data class Rows(
        val rows: List<ImportRow>,
    ) : ImportFile {
        override fun toString() = "Rows(${rows.size})"
    }

    data class Unreadable(
        val error: ImportFileError,
    ) : ImportFile
}

/** Why a file is no list of Pruefungsbloecke. */
sealed interface ImportFileError {
    /** No `.xlsx` file, or one that cannot be read. */
    data object NotXlsx : ImportFileError

    /** Unpacked, it is larger than allowed. */
    data object UnpackedTooLarge : ImportFileError

    data class MissingColumns(
        val columns: List<ImportColumn>,
    ) : ImportFileError

    /** Their headers occur more than once. */
    data class DuplicateColumns(
        val columns: List<ImportColumn>,
    ) : ImportFileError

    /**
     * A cell of the seven columns has a formula without a value. Excel stores the value that it
     * has calculated last, a program that writes a file may leave it out.
     */
    data class FormulaWithoutValue(
        /** The number of the row in the file, as Excel shows it. */
        val row: Int,
        val column: ImportColumn,
    ) : ImportFileError

    data object NoRows : ImportFileError

    /** More than [MAX_IMPORT_ROWS]. */
    data object TooManyRows : ImportFileError

    /** More than [MAX_IMPORT_TEXT] characters, or too much for the form of the confirmation. */
    data object TooMuchText : ImportFileError
}
