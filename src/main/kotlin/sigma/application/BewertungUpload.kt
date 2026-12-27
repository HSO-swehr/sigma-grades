package sigma.application

import sigma.application.UploadErrorKind.BEWERTUNG_DECIMALS
import sigma.application.UploadErrorKind.BEWERTUNG_INVALID
import sigma.application.UploadErrorKind.BEWERTUNG_OTHER_ART
import sigma.application.UploadErrorKind.DATE_FORMAT
import sigma.application.UploadErrorKind.ERROR_VALUE
import sigma.application.UploadErrorKind.FORMULA_WITHOUT_VALUE
import sigma.application.UploadErrorKind.MATRIKELNUMMER_DECIMALS
import sigma.application.UploadErrorKind.MATRIKELNUMMER_INVALID
import sigma.application.UploadErrorKind.MATRIKELNUMMER_TWICE
import sigma.application.UploadErrorKind.MATRIKELNUMMER_UNKNOWN
import sigma.application.UploadErrorKind.MISSING
import sigma.application.UploadErrorKind.NAME_INVISIBLE
import sigma.application.UploadErrorKind.NAME_TOO_LONG
import sigma.domain.Benutzer
import sigma.domain.Bewertung
import sigma.domain.BewertungArt
import sigma.domain.MAX_NAME_LENGTH
import sigma.domain.Matrikelnummer
import sigma.domain.PersonName
import sigma.domain.PruefungsblockId
import sigma.domain.PruefungsblockStammdaten
import sigma.domain.UploadCell
import sigma.domain.UploadColumn
import sigma.domain.UploadFile
import sigma.domain.UploadFileError
import sigma.domain.UploadRow
import sigma.domain.hasInvisibleCharacters
import sigma.domain.namesMatch
import sigma.ports.BenutzerDirectory
import sigma.ports.PruefungsblockRepository
import sigma.ports.UploadFileReader

/**
 * Excel keeps 15 digits of a number. A longer Matrikelnummer in a number cell has lost its last
 * digits, and nobody can tell that from the file.
 */
const val MAX_MATRIKELNUMMER_DIGITS = 15

/** A number with decimal places, with a comma or a dot. Excel writes 100001.5 like this. */
private val DECIMAL_NUMBER = Regex("[0-9]+[.,]([0-9]+)")

/**
 * Checks an Excel file with the Bewertungen of a Pruefungsblock (user story U8). Only allowed with
 * [Aktion.HOCHLADEN_UND_ABSCHLIESSEN] and until the Abschluss (requirements, section 4.4).
 * Otherwise no file is read. Nothing is saved here: preview and saving follow with user story U9.
 */
class BewertungUpload(
    private val files: UploadFileReader,
    private val repository: PruefungsblockRepository,
    private val directory: BenutzerDirectory,
) {
    /**
     * The Pruefungsblock as the page for the upload shows it. Returns `null` if it does not exist
     * or the Benutzer must not upload. Nobody can tell the difference (architecture, section 8.5).
     */
    fun find(
        benutzer: AngemeldeterBenutzer,
        id: PruefungsblockId,
    ): UploadTarget? {
        val pruefungsblock = repository.find(id) ?: return null
        val stammdaten = pruefungsblock.stammdaten
        val allowed = Rechte.darf(benutzer, Aktion.HOCHLADEN_UND_ABSCHLIESSEN, stammdaten.pruefer)
        return if (allowed) UploadTarget(id, stammdaten, pruefungsblock.abgeschlossen) else null
    }

    /** Reads the [file] and checks it. Saves nothing. */
    fun check(
        benutzer: AngemeldeterBenutzer,
        id: PruefungsblockId,
        file: ByteArray,
    ): UploadCheck {
        val target = find(benutzer, id) ?: return UploadCheck.NotFound
        if (target.abgeschlossen) return UploadCheck.Abgeschlossen(target)
        return when (val read = files.read(file)) {
            is UploadFile.Unreadable -> UploadCheck.Unreadable(target, read.error)
            is UploadFile.Rows -> check(target, read.rows)
        }
    }

    /**
     * Checks all rows, so that all errors of a file appear at once (requirements, section 4.3).
     * The Benutzerverzeichnis is asked once for all of them.
     */
    private fun check(
        target: UploadTarget,
        rows: List<UploadRow>,
    ): UploadCheck {
        val read = rows.map { ReadRow(it, target.stammdaten.art) }
        // The first row with a Matrikelnummer. Every later one with the same is an error.
        val firstRows = HashMap<Matrikelnummer, Int>()
        read.forEach { row ->
            val matrikelnummer = row.matrikelnummer ?: return@forEach
            val earlier = firstRows.putIfAbsent(matrikelnummer, row.number)
            if (earlier != null) row.add(MATRIKELNUMMER_TWICE, UploadColumn.MATRIKELNUMMER, earlier)
        }
        val studenten =
            if (firstRows.isEmpty()) emptyMap() else directory.findStudenten(firstRows.keys)
        read.forEach { row ->
            if (row.matrikelnummer != null && row.matrikelnummer !in studenten) {
                row.add(MATRIKELNUMMER_UNKNOWN, UploadColumn.MATRIKELNUMMER)
            }
        }
        val checked = read.map { it.checked(studenten) }
        return if (read.all { it.errors.isEmpty() }) {
            UploadCheck.Accepted(target, checked.filterNotNull())
        } else {
            UploadCheck.Rejected(
                target = target,
                rows = read.filter { it.errors.isNotEmpty() }.map { it.rejected() },
                deviations = read.mapNotNull { it.deviation(studenten) },
                noKnownMatrikelnummer = read.none { it.matrikelnummer in studenten },
            )
        }
    }
}

/**
 * A row while it is checked: what its cells say, as far as they are valid, and what is wrong with
 * them. A cell with an error has no value.
 */
private class ReadRow(
    private val row: UploadRow,
    art: BewertungArt,
) {
    private val errorsOf = UploadColumn.entries.associateWith { mutableListOf<UploadRowError>() }

    val number: Int get() = row.number
    val matrikelnummer: Matrikelnummer? =
        text(UploadColumn.MATRIKELNUMMER)?.let(::matrikelnummer)
    val vorname: String? = text(UploadColumn.VORNAME)?.let { name(UploadColumn.VORNAME, it) }
    val nachname: String? = text(UploadColumn.NACHNAME)?.let { name(UploadColumn.NACHNAME, it) }
    val bewertung: Bewertung? = text(UploadColumn.BEWERTUNG)?.let { bewertung(it, art) }

    /** In the order of the columns. */
    val errors: List<UploadRowError> get() = errorsOf.values.flatten()

    /** [earlier] is the row that an error refers to. */
    fun add(
        kind: UploadErrorKind,
        column: UploadColumn,
        earlier: Int? = null,
    ) {
        errorsOf.getValue(column) += UploadRowError(kind, column, shown(column), earlier)
    }

    /** The row if nothing is wrong with it. */
    fun checked(studenten: Map<Matrikelnummer, Benutzer>): CheckedRow? {
        val student = studenten[matrikelnummer]
        if (errors.isNotEmpty() || student == null) return null
        val vorname = checkNotNull(vorname)
        val nachname = checkNotNull(nachname)
        return CheckedRow(
            number = number,
            matrikelnummer = checkNotNull(matrikelnummer),
            bewertung = checkNotNull(bewertung),
            vorname = vorname,
            nachname = nachname,
            student = student,
            nameDeviates = !namesMatch(PersonName(vorname, nachname), student.name),
        )
    }

    fun rejected() =
        RejectedRow(
            number = number,
            matrikelnummer = shown(UploadColumn.MATRIKELNUMMER),
            vorname = shown(UploadColumn.VORNAME),
            nachname = shown(UploadColumn.NACHNAME),
            bewertung = shown(UploadColumn.BEWERTUNG),
            errors = errors,
        )

    /**
     * Says that the name does not fit the Matrikelnummer, if both are there. Other errors of the
     * row do not matter: a wrong Matrikelnummer is corrected in the same pass as they are.
     */
    fun deviation(studenten: Map<Matrikelnummer, Benutzer>): NameDeviation? {
        val student = studenten[matrikelnummer]
        if (matrikelnummer == null || student == null || vorname == null || nachname == null) {
            return null
        }
        if (namesMatch(PersonName(vorname, nachname), student.name)) return null
        return NameDeviation(number, matrikelnummer, vorname, nachname, student)
    }

    /** What the page shows for a cell: its text, or the code of its error value. */
    private fun shown(column: UploadColumn): String =
        when (val cell = row.cell(column)) {
            is UploadCell.Text -> cell.text
            is UploadCell.ErrorValue -> cell.code
            UploadCell.Date, UploadCell.FormulaWithoutValue -> ""
        }

    /** The text of a cell that has one. Every other cell is an error, also an empty one. */
    private fun text(column: UploadColumn): String? {
        val cell = row.cell(column)
        val error =
            when (cell) {
                is UploadCell.Text -> MISSING.takeIf { cell.text.isEmpty() }
                UploadCell.Date -> DATE_FORMAT
                UploadCell.FormulaWithoutValue -> FORMULA_WITHOUT_VALUE
                is UploadCell.ErrorValue -> ERROR_VALUE
            }
        error?.let { add(it, column) }
        return (cell as? UploadCell.Text)?.text?.takeIf { error == null }
    }

    private fun matrikelnummer(text: String): Matrikelnummer? {
        val matrikelnummer =
            Matrikelnummer.of(text)?.takeIf { it.value.length <= MAX_MATRIKELNUMMER_DIGITS }
        if (matrikelnummer == null) {
            val decimals = DECIMAL_NUMBER.matches(text)
            add(
                if (decimals) MATRIKELNUMMER_DECIMALS else MATRIKELNUMMER_INVALID,
                UploadColumn.MATRIKELNUMMER,
            )
        }
        return matrikelnummer
    }

    /**
     * A name that is too long is never normalized: for a prepared text that takes much longer
     * than the text is long. The same limits hold for the names in an event (user story U9).
     */
    private fun name(
        column: UploadColumn,
        text: String,
    ): String? {
        val error =
            when {
                text.codePointCount(0, text.length) > MAX_NAME_LENGTH -> NAME_TOO_LONG
                text.hasInvisibleCharacters() -> NAME_INVISIBLE
                else -> null
            }
        error?.let { add(it, column) }
        return text.takeIf { error == null }
    }

    private fun bewertung(
        text: String,
        art: BewertungArt,
    ): Bewertung? {
        val bewertung = Bewertung.of(text)
        val error =
            when {
                bewertung == null && hasFurtherDecimals(text) -> BEWERTUNG_DECIMALS
                bewertung == null -> BEWERTUNG_INVALID
                art !in bewertung.arten -> BEWERTUNG_OTHER_ART
                else -> null
            }
        error?.let { add(it, UploadColumn.BEWERTUNG) }
        return bewertung.takeIf { error == null }
    }

    /** A Note has one decimal place. Whoever writes more wants a value that nobody rounds. */
    private fun hasFurtherDecimals(text: String): Boolean {
        val decimals = DECIMAL_NUMBER.matchEntire(text)?.groupValues?.get(1) ?: return false
        return decimals.drop(1).any { it != '0' }
    }
}

/** The Pruefungsblock of an upload, as its page shows it. */
class UploadTarget(
    val id: PruefungsblockId,
    val stammdaten: PruefungsblockStammdaten,
    /** After the Abschluss nobody can upload (requirements, section 4.4). */
    val abgeschlossen: Boolean,
)

/** What checking a file has found. */
sealed interface UploadCheck {
    /** There is no such Pruefungsblock, or the Benutzer must not upload. The file was not read. */
    data object NotFound : UploadCheck

    /** The file was not read. */
    class Abgeschlossen(
        val target: UploadTarget,
    ) : UploadCheck

    /** The file has no rows that could be checked. */
    class Unreadable(
        val target: UploadTarget,
        val error: UploadFileError,
    ) : UploadCheck

    class Rejected(
        val target: UploadTarget,
        /** The rows with errors, in the order of the file. */
        val rows: List<RejectedRow>,
        /** The rows whose name does not fit their Matrikelnummer. They are hints, not errors. */
        val deviations: List<NameDeviation>,
        /** No row of the file has a Matrikelnummer that the Benutzerverzeichnis knows. */
        val noKnownMatrikelnummer: Boolean,
    ) : UploadCheck

    class Accepted(
        val target: UploadTarget,
        /** Every row of the file, in its order. */
        val rows: List<CheckedRow>,
    ) : UploadCheck
}

/** A row without errors. Its texts are hidden from logs. */
data class CheckedRow(
    /** The number of the row in the file, as Excel shows it. */
    val number: Int,
    val matrikelnummer: Matrikelnummer,
    val bewertung: Bewertung,
    /** As the file has it. */
    val vorname: String,
    val nachname: String,
    /** Whom the Benutzerverzeichnis knows under the Matrikelnummer. */
    val student: Benutzer,
    /** The name of the file does not fit the [student] (requirements, section 4.3). */
    val nameDeviates: Boolean,
) {
    override fun toString() = "CheckedRow($number)"
}

/**
 * A row with errors and what its cells show: their text or the code of an error value. A date
 * cell and a formula without a value show nothing.
 */
data class RejectedRow(
    val number: Int,
    val matrikelnummer: String,
    val vorname: String,
    val nachname: String,
    val bewertung: String,
    /** At least one, in the order of the columns. */
    val errors: List<UploadRowError>,
) {
    override fun toString() = "RejectedRow($number)"
}

/** A name of the file that does not fit the [student] with the Matrikelnummer of its row. */
data class NameDeviation(
    val row: Int,
    val matrikelnummer: Matrikelnummer,
    val vorname: String,
    val nachname: String,
    val student: Benutzer,
) {
    override fun toString() = "NameDeviation($row)"
}

/** What is wrong with a cell. */
data class UploadRowError(
    val kind: UploadErrorKind,
    val column: UploadColumn,
    /** The text of the cell, which the message can quote. Empty if the cell has none. */
    val text: String = "",
    /** The earlier row with the same Matrikelnummer. */
    val row: Int? = null,
) {
    /** Without the text, because logs must not contain Noten, names or Matrikelnummern. */
    override fun toString() = "UploadRowError($kind, $column)"
}

enum class UploadErrorKind {
    /** The cell is empty. All four columns are mandatory (requirements, section 4.3). */
    MISSING,
    FORMULA_WITHOUT_VALUE,

    /** For example `#REF!`. */
    ERROR_VALUE,

    /** A number in a format for dates or times. */
    DATE_FORMAT,
    MATRIKELNUMMER_DECIMALS,

    /** No digits, a zero at the front, or more than [MAX_MATRIKELNUMMER_DIGITS] digits. */
    MATRIKELNUMMER_INVALID,

    /** An earlier row has the same one. */
    MATRIKELNUMMER_TWICE,

    /** The Benutzerverzeichnis has no student with it. */
    MATRIKELNUMMER_UNKNOWN,

    /** More than [MAX_NAME_LENGTH] characters. */
    NAME_TOO_LONG,
    NAME_INVISIBLE,

    /** A number like 1,34. Nothing is rounded. */
    BEWERTUNG_DECIMALS,

    /** A Bewertung that only the other Art der Bewertung allows. */
    BEWERTUNG_OTHER_ART,
    BEWERTUNG_INVALID,
}
