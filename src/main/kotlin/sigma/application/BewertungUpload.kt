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
import sigma.domain.ActionOutcome
import sigma.domain.Benutzer
import sigma.domain.Bewertung
import sigma.domain.BewertungArt
import sigma.domain.BewertungenHochladen
import sigma.domain.CommandRejection
import sigma.domain.EventNr
import sigma.domain.HochgeladeneBewertung
import sigma.domain.MAX_NAME_LENGTH
import sigma.domain.MAX_UPLOAD_ROWS
import sigma.domain.Matrikelnummer
import sigma.domain.PersonName
import sigma.domain.PruefungsblockBewertungen
import sigma.domain.PruefungsblockId
import sigma.domain.PruefungsblockStammdaten
import sigma.domain.UploadCell
import sigma.domain.UploadColumn
import sigma.domain.UploadFile
import sigma.domain.UploadFileError
import sigma.domain.UploadRow
import sigma.domain.Vorgang
import sigma.domain.compare
import sigma.domain.decide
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

/** The first row of a file has the headers. */
private const val FIRST_ROW = 2

/** A number with decimal places, with a comma or a dot. Excel writes 100001.5 like this. */
private val DECIMAL_NUMBER = Regex("[0-9]+[.,]([0-9]+)")

/**
 * The upload of the Bewertungen of a Pruefungsblock: checking an Excel file (user story U8), and
 * saving it after somebody has confirmed the preview (user story U9). Only allowed with
 * [Aktion.HOCHLADEN_UND_ABSCHLIESSEN] and until the Abschluss (requirements, section 4.4).
 * Otherwise no file is read.
 *
 * The confirmation checks everything again, and saves only what the preview has shown (ADR 11).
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
        return if (mayUpload(benutzer, pruefungsblock)) UploadTarget(id, pruefungsblock) else null
    }

    /** Reads the [file], checks it and says what it would change. Saves nothing. */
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
     * Saves the Bewertungen of a preview that somebody has confirmed, all of them or none. Nothing
     * that the form has [shown] is trusted: its rows are checked like those of a file, and the
     * preview is computed again.
     */
    fun confirm(
        benutzer: AngemeldeterBenutzer,
        id: PruefungsblockId,
        shown: ShownUpload,
    ): UploadConfirmation {
        val target = find(benutzer, id) ?: return UploadConfirmation.NotFound
        if (target.abgeschlossen) return UploadConfirmation.Abgeschlossen(target)
        if (!valid(id, shown)) return UploadConfirmation.Invalid(target)
        val preview =
            when (val checked = check(target, shown.rows)) {
                is UploadCheck.Rejected -> return UploadConfirmation.Rejected(checked)
                is UploadCheck.Accepted -> checked.preview
            }
        val reason = reasonNotToSave(preview, shown)
        if (reason != null) return UploadConfirmation.NotSaved(preview, reason)
        val outcome = save(benutzer, preview, shown)
        return when (outcome) {
            is ActionOutcome.Accepted -> UploadConfirmation.Saved(preview.numbers)
            is ActionOutcome.Rejected ->
                when (outcome.reason) {
                    // Somebody was faster. Now the Pruefungsblock has another version, so the
                    // second attempt ends above with the new state.
                    CommandRejection.PRUEFUNGSBLOCK_MISSING,
                    CommandRejection.VERSION_OUTDATED,
                    -> confirm(benutzer, id, shown)
                    else -> error("Unexpected rejection: ${outcome.reason}")
                }
        }
    }

    /** People are not looked up here: nobody waits for them while the Pruefungsblock is locked. */
    private fun save(
        benutzer: AngemeldeterBenutzer,
        preview: UploadPreview,
        shown: ShownUpload,
    ): ActionOutcome<PruefungsblockBewertungen> {
        val vorgang = Vorgang(benutzer.kennung, benutzer.rolle, "Bewertungen hochgeladen")
        val command =
            BewertungenHochladen(
                version = shown.version,
                eintraege = preview.rows.map { it.eintrag },
                bestaetigteNamen = if (shown.namesConfirmed) shown.names.toMap() else emptyMap(),
                wegfallBestaetigt = shown.droppedConfirmed,
            )
        return repository.change(preview.target.id, vorgang) { state ->
            // Again with the state under the lock (architecture, section 6.1).
            if (state != null && !mayUpload(benutzer, state)) {
                ActionOutcome.Rejected(CommandRejection.PRUEFUNGSBLOCK_MISSING)
            } else {
                decide(state, command)
            }
        }
    }

    private fun mayUpload(
        benutzer: AngemeldeterBenutzer,
        pruefungsblock: PruefungsblockBewertungen,
    ): Boolean {
        val pruefer = pruefungsblock.stammdaten.pruefer
        return Rechte.darf(benutzer, Aktion.HOCHLADEN_UND_ABSCHLIESSEN, pruefer)
    }

    /** What a preview can have sent. The rows themselves are checked like those of a file. */
    private fun valid(
        id: PruefungsblockId,
        shown: ShownUpload,
    ): Boolean {
        val numbers = shown.rows.map { it.number }
        val ascending = numbers.zipWithNext().all { (earlier, later) -> earlier < later }
        val people = shown.names.map { it.first }
        return shown.pruefungsblock == id &&
            numbers.size in 1..MAX_UPLOAD_ROWS &&
            numbers.first() >= FIRST_ROW &&
            ascending &&
            people.toSet().size == people.size
    }

    /** `null` if the [preview] is what the form has [shown] and everything is confirmed. */
    private fun reasonNotToSave(
        preview: UploadPreview,
        shown: ShownUpload,
    ): NotSavedReason? {
        val differs =
            shown.version != preview.target.version || shown.names.toMap() != preview.names
        val names = preview.deviations.isNotEmpty() && !shown.namesConfirmed
        val dropped = preview.dropped.isNotEmpty() && !shown.droppedConfirmed
        return when {
            differs -> NotSavedReason.Differs
            names || dropped -> NotSavedReason.Unconfirmed(names, dropped)
            !preview.savable -> NotSavedReason.NothingToSave
            else -> null
        }
    }

    /**
     * Checks all rows, so that all errors of a file appear at once (requirements, section 4.3).
     * The Benutzerverzeichnis is asked once, for the students of the file and for those whose
     * Bewertungen are stored.
     */
    private fun check(
        target: UploadTarget,
        rows: List<UploadRow>,
    ): CheckedRows {
        val read = rows.map { ReadRow(it, target.stammdaten.art) }
        // The first row with a Matrikelnummer. Every later one with the same is an error.
        val firstRows = HashMap<Matrikelnummer, Int>()
        read.forEach { row ->
            val matrikelnummer = row.matrikelnummer ?: return@forEach
            val earlier = firstRows.putIfAbsent(matrikelnummer, row.number)
            if (earlier != null) row.add(MATRIKELNUMMER_TWICE, UploadColumn.MATRIKELNUMMER, earlier)
        }
        val people = firstRows.keys + target.pruefungsblock.bewertungen.keys
        val studenten = if (people.isEmpty()) emptyMap() else directory.findStudenten(people)
        read.forEach { row ->
            if (row.matrikelnummer != null && row.matrikelnummer !in studenten) {
                row.add(MATRIKELNUMMER_UNKNOWN, UploadColumn.MATRIKELNUMMER)
            }
        }
        val eintraege = read.map { it.eintrag(studenten) }
        return if (read.all { it.errors.isEmpty() }) {
            val numbers = read.map { it.number }
            UploadCheck.Accepted(preview(target, numbers, eintraege.filterNotNull(), studenten))
        } else {
            UploadCheck.Rejected(
                target = target,
                rows = read.filter { it.errors.isNotEmpty() }.map { it.rejected() },
                deviations = read.mapNotNull { it.deviation(studenten) },
                noKnownMatrikelnummer = read.none { it.matrikelnummer in studenten },
            )
        }
    }

    /** The [numbers] are those of the rows with the [eintraege]. */
    private fun preview(
        target: UploadTarget,
        numbers: List<Int>,
        eintraege: List<HochgeladeneBewertung>,
        studenten: Map<Matrikelnummer, Benutzer>,
    ): UploadPreview {
        val comparison = compare(target.pruefungsblock.bewertungen, eintraege)
        return UploadPreview(
            target = target,
            rows =
                eintraege.indices.map {
                    PreviewedRow(numbers[it], eintraege[it], comparison.changes[it])
                },
            dropped = ansichten(comparison.dropped, studenten),
        )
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

    /** What the row says, if nothing is wrong with it. */
    fun eintrag(studenten: Map<Matrikelnummer, Benutzer>): HochgeladeneBewertung? {
        val student = studenten[matrikelnummer]
        if (errors.isNotEmpty() || student == null) return null
        return HochgeladeneBewertung(
            matrikelnummer = checkNotNull(matrikelnummer),
            bewertung = checkNotNull(bewertung),
            nameInDatei = PersonName(checkNotNull(vorname), checkNotNull(nachname)),
            nameImVerzeichnis = student.name,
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
     * than the text is long. The rows of a form are checked here as well, so the same limits
     * hold for every name that gets into an event (user story U9).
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

/** The Pruefungsblock of an upload, in the state in which it was loaded. */
class UploadTarget(
    val id: PruefungsblockId,
    val pruefungsblock: PruefungsblockBewertungen,
) {
    val version: EventNr get() = pruefungsblock.version
    val stammdaten: PruefungsblockStammdaten get() = pruefungsblock.stammdaten

    /** After the Abschluss nobody can upload (requirements, section 4.4). */
    val abgeschlossen: Boolean get() = pruefungsblock.abgeschlossen

    /** How many Bewertungen an upload replaces. */
    val anzahlBewertungen: Int get() = pruefungsblock.bewertungen.size
}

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
    ) : CheckedRows

    class Accepted(
        val preview: UploadPreview,
    ) : CheckedRows
}

/** The results for rows that could be checked. */
sealed interface CheckedRows : UploadCheck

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
