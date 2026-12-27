package sigma.domain

/** A file with Bewertungen has at most this many rows with a Bewertung (user story U8). */
const val MAX_UPLOAD_ROWS = 2000

/**
 * All cells that are read have at most this many characters together: those of the first row, and
 * those of the four columns in every other row. Spaces at the edges count.
 */
const val MAX_UPLOAD_TEXT = 1_000_000

/** The columns of a file with Bewertungen, each with the headers that the story allows. */
enum class UploadColumn(
    val headers: List<String>,
) {
    MATRIKELNUMMER(listOf("Matrikelnummer", "Matrikelnr.", "Matr.-Nr.")),
    VORNAME(listOf("Vorname")),
    NACHNAME(listOf("Nachname", "Name")),
    BEWERTUNG(listOf("Bewertung", "Note")),
}

/**
 * What one of the four cells of a row contains. Nothing is checked yet. The texts are hidden from
 * logs, which must not contain Noten, names or Matrikelnummern.
 */
sealed interface UploadCell {
    /**
     * Without spaces at the edges, and empty if the file has no cell or an empty one. A number
     * reads as Excel shows it without a format, like `1.3` or `100001`.
     */
    data class Text(
        val text: String,
    ) : UploadCell {
        override fun toString() = "Text(${text.length} characters)"
    }

    /** A number in a format for dates or times: Excel makes the 1 March of the input `1.3`. */
    data object Date : UploadCell

    /**
     * A formula without a value. Excel stores the value that it has calculated last, a program
     * that writes a file may leave it out.
     */
    data object FormulaWithoutValue : UploadCell

    /** For example `#REF!`. */
    data class ErrorValue(
        val code: String,
    ) : UploadCell {
        override fun toString() = "ErrorValue"
    }
}

/** One row of a file with Bewertungen. */
data class UploadRow(
    /** The number of the row in the file, as Excel shows it. The headers are row 1. */
    val number: Int,
    val matrikelnummer: UploadCell,
    val vorname: UploadCell,
    val nachname: UploadCell,
    val bewertung: UploadCell,
) {
    fun cell(column: UploadColumn): UploadCell =
        when (column) {
            UploadColumn.MATRIKELNUMMER -> matrikelnummer
            UploadColumn.VORNAME -> vorname
            UploadColumn.NACHNAME -> nachname
            UploadColumn.BEWERTUNG -> bewertung
        }

    /** Only the number, because logs must not contain names. */
    override fun toString() = "UploadRow($number)"
}

/** What reading a file with Bewertungen has found. */
sealed interface UploadFile {
    /** Between one and [MAX_UPLOAD_ROWS] rows, in the order of the file. */
    data class Rows(
        val rows: List<UploadRow>,
    ) : UploadFile {
        override fun toString() = "Rows(${rows.size})"
    }

    data class Unreadable(
        val error: UploadFileError,
    ) : UploadFile
}

/** Why a file has no rows with Bewertungen. */
sealed interface UploadFileError {
    /** No `.xlsx` file, for example a `.csv` file, or one that cannot be read. */
    data object NotXlsx : UploadFileError

    /** A file in the format of Excel before 2007 (`.xls`). */
    data object OldExcel : UploadFileError

    /** A file that only opens with a password. */
    data object Encrypted : UploadFileError

    /** Unpacked, it is larger than allowed. */
    data object UnpackedTooLarge : UploadFileError

    data class MissingColumns(
        val columns: List<UploadColumn>,
    ) : UploadFileError

    /** More than one of their headers occurs, or one of them more than once. */
    data class DuplicateColumns(
        val columns: List<UploadColumn>,
    ) : UploadFileError

    data object NoRows : UploadFileError

    /** More than [MAX_UPLOAD_ROWS]. */
    data object TooManyRows : UploadFileError

    /** More than [MAX_UPLOAD_TEXT] characters. */
    data object TooMuchText : UploadFileError
}
