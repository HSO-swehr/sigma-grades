package sigma.adapter.web

import sigma.application.MAX_MATRIKELNUMMER_DIGITS
import sigma.application.UploadCheck
import sigma.application.UploadErrorKind
import sigma.application.UploadRowError
import sigma.application.UploadTarget
import sigma.domain.Bewertung
import sigma.domain.BewertungArt
import sigma.domain.MAX_NAME_LENGTH
import sigma.domain.MAX_UPLOAD_ROWS
import sigma.domain.PersonName
import sigma.domain.PruefungsblockStammdaten
import sigma.domain.UploadColumn
import sigma.domain.UploadFileError

/** The empty template for a file with Bewertungen. It is the same for both Arten der Bewertung. */
const val VORLAGE = "/assets/bewertungen-vorlage.xlsx"

private const val SOME_UNKNOWN =
    "Unbekannte Matrikelnummern: Bitte lassen Sie diese Zeilen weg und laden Sie die Datei noch " +
        "einmal hoch. Das Prüfungsamt ergänzt die Bewertungen nach dem Abschluss, sobald die " +
        "Personen im Benutzerverzeichnis stehen."
private const val NONE_KNOWN =
    "Keine Matrikelnummer der Datei ist bekannt. Bitte warten Sie, bis die Personen im " +
        "Benutzerverzeichnis stehen, und laden Sie die Datei dann hoch."

/** What the page says if the form came without a file. */
val NO_UPLOAD_FILE = FileErrorView(NO_FILE, rejected = false)

/** What the page says if the form of a preview was not readable, or belongs to another page. */
val INVALID_UPLOAD_PREVIEW = FileErrorView(INVALID_PREVIEW, rejected = false)

/** What the page says if somebody confirms a preview after the Abschluss. */
const val ABGESCHLOSSEN_MEANWHILE =
    "Es wurde nichts gespeichert, weil der Prüfungsblock inzwischen abgeschlossen wurde."

/** What the page says if the rows of a preview have errors now. */
const val REJECTED_MEANWHILE =
    "Es wurde nichts gespeichert, weil sich seit der Vorschau etwas geändert hat."

/** The name of a column in messages: its first header, which the template has as well. */
val UploadColumn.title: String get() = headers.first()

/**
 * What the page for the upload of Bewertungen shows (user story U8). At most one of [error] and
 * [rejected] is there, and none before a file was sent.
 */
class BewertungUploadView(
    target: UploadTarget,
    val error: FileErrorView? = null,
    val rejected: RejectedUploadView? = null,
    /** Why a preview that somebody has confirmed was not saved. */
    val notSaved: String? = null,
) {
    /** The address of the form. */
    val url: String = target.id.uploadUrl

    val back: BackLink = backToPruefungsblock(target.id, target.stammdaten)
    val stammdaten: PruefungsblockStammdaten = target.stammdaten

    /** After the Abschluss the page has no form (requirements, section 4.4). */
    val abgeschlossen: Boolean = target.abgeschlossen

    /** The four columns with all headers that are allowed. */
    val columns: List<UploadColumnView> = UploadColumn.entries.map(::UploadColumnView)

    /** The columns for the short hint at the field. */
    val columnTitles: String =
        columns.dropLast(1).joinToString { it.title } + " und " + columns.last().title

    /** The Bewertungen that the Art der Bewertung allows, in the notation of the requirements. */
    val erlaubt: String =
        Bewertung.entries.filter { stammdaten.art in it.arten }.joinToString("; ") { it.notation }

    /** Only a Note is a number, which people write with a comma or with a dot. */
    val benotet: Boolean = stammdaten.art == BewertungArt.BENOTET

    val maxRows: Int = MAX_UPLOAD_ROWS

    /** Says that a file replaces the stored Bewertungen, or `null` if there are none. */
    val replaces: String? =
        when (val count = target.anzahlBewertungen) {
            0 -> null
            1 -> "Für diesen Prüfungsblock ist 1 Bewertung gespeichert. Die Datei ersetzt sie."
            else ->
                "Für diesen Prüfungsblock sind $count Bewertungen gespeichert. Die Datei " +
                    "ersetzt sie alle."
        }
}

class UploadColumnView(
    column: UploadColumn,
) {
    val title: String = column.title

    /** For example "Matrikelnr. oder Matr.-Nr.", or `null` if the column has one header. */
    val others: String? =
        column.headers
            .drop(1)
            .takeIf { it.isNotEmpty() }
            ?.joinToString(" oder ")
}

/** Why a file was not checked row by row. The [text] leads to the field for the file. */
class FileErrorView(
    val text: String,
    /** The end of the sentence that begins with "Die Vorlage", if the error refers to it. */
    val vorlage: String? = null,
    /** `false` if there was no file. */
    val rejected: Boolean = true,
)

val UploadFileError.view: FileErrorView
    get() =
        when (this) {
            UploadFileError.NotXlsx ->
                FileErrorView(
                    "Die Datei ist keine lesbare .xlsx-Datei. Eine Datei in einem anderen " +
                        "Format, zum Beispiel .csv, speichern Sie bitte in Excel als " +
                        "Excel-Arbeitsmappe (.xlsx).",
                )
            UploadFileError.OldExcel ->
                FileErrorView(
                    "Die Datei hat das alte Excel-Format (.xls). Bitte speichern Sie sie in " +
                        "Excel als Excel-Arbeitsmappe (.xlsx).",
                )
            UploadFileError.Encrypted ->
                FileErrorView(
                    "Die Datei ist mit einem Passwort geschützt. Bitte speichern Sie sie ohne " +
                        "Passwort.",
                )
            UploadFileError.UnpackedTooLarge ->
                FileErrorView("Die Datei ist entpackt größer als 4 MB.")
            is UploadFileError.MissingColumns ->
                FileErrorView(
                    if (columns.size == 1) {
                        "In der ersten Zeile fehlt die Spalte ${names(columns)}."
                    } else {
                        "In der ersten Zeile fehlen die Spalten ${names(columns)}."
                    },
                    vorlage = " enthält alle Spalten.",
                )
            is UploadFileError.DuplicateColumns ->
                FileErrorView(duplicateText(columns), vorlage = " enthält jede Spalte einmal.")
            UploadFileError.NoRows -> FileErrorView("Die Datei enthält keine einzige Bewertung.")
            UploadFileError.TooManyRows ->
                FileErrorView("Die Datei enthält mehr als $MAX_UPLOAD_ROWS Bewertungen.")
            UploadFileError.TooMuchText -> FileErrorView("Die Datei enthält zu viel Text.")
        }

/** Names the headers that count for the columns, if there is more than one for a column. */
private fun duplicateText(columns: List<UploadColumn>): String {
    val occurs =
        if (columns.size == 1) {
            "Die Spalte ${names(columns)} kommt in der ersten Zeile mehrfach vor."
        } else {
            "Die Spalten ${names(columns)} kommen in der ersten Zeile mehrfach vor."
        }
    val headers = columns.flatMap { it.headers }
    return if (headers.size == columns.size) {
        occurs
    } else {
        "$occurs Für sie zählen die Überschriften ${enumeration(headers)}."
    }
}

private fun names(columns: List<UploadColumn>): String = enumeration(columns.map { it.title })

/** For example "25 Bewertungen". */
fun bewertungenText(count: Int): String = if (count == 1) "1 Bewertung" else "$count Bewertungen"

/** The errors of a rejected file and the names that do not fit their Matrikelnummer. */
class RejectedUploadView(
    result: UploadCheck.Rejected,
) {
    val summary: String =
        "Die Datei wurde nicht angenommen: " +
            if (result.rows.size == 1) {
                "1 Zeile enthält Fehler."
            } else {
                "${result.rows.size} Zeilen enthalten Fehler."
            }

    /**
     * The way out for Matrikelnummern that the Benutzerverzeichnis does not know: leave the rows
     * out, or wait if no row would be left.
     */
    val unknownHint: String? =
        when {
            result.rows.none { row -> row.errors.any { it.kind == UNKNOWN } } -> null
            result.noKnownMatrikelnummer -> NONE_KNOWN
            else -> SOME_UNKNOWN
        }

    val caption: String = "Fehler in der Datei: ${zeilenText(result.rows.size)}"

    val rows: List<RejectedUploadRowView> =
        result.rows.map { row ->
            RejectedUploadRowView(
                number = row.number,
                matrikelnummer = shortened(row.matrikelnummer),
                vorname = shortened(row.vorname),
                nachname = shortened(row.nachname),
                bewertung = shortened(row.bewertung),
                errors = row.errors.map { it.message(result.target.stammdaten.art) },
            )
        }

    val deviations: List<NameDeviationView> =
        result.deviations.map {
            NameDeviationView(
                number = it.row,
                matrikelnummer = it.matrikelnummer.value,
                inFile = PersonName(it.vorname, it.nachname).text,
                inDirectory = it.student.name.text,
            )
        }
}

private val UNKNOWN = UploadErrorKind.MATRIKELNUMMER_UNKNOWN

/** The cells as the file has them, because they can be invalid. Long ones are cut off. */
class RejectedUploadRowView(
    val number: Int,
    val matrikelnummer: String,
    val vorname: String,
    val nachname: String,
    val bewertung: String,
    val errors: List<String>,
)

class NameDeviationView(
    val number: Int,
    val matrikelnummer: String,
    /** Vorname and Nachname as the file has them. */
    val inFile: String,
    /** Vorname and Nachname of the student with this Matrikelnummer. */
    val inDirectory: String,
)

/** For example "Anna Müller". */
val PersonName.text: String get() = "$vorname $nachname"

/**
 * What is wrong with a cell. The message begins with the name of its column and quotes the
 * value that it is about. [art] is the Art der Bewertung of the Pruefungsblock.
 */
fun UploadRowError.message(art: BewertungArt): String {
    val name = column.title
    val value = "„${shortened(text)}“"
    return when (kind) {
        UploadErrorKind.MISSING -> "$name fehlt."
        UploadErrorKind.FORMULA_WITHOUT_VALUE ->
            "$name: Die Formel hat keinen gespeicherten Wert. Bitte öffnen Sie die Datei in " +
                "Excel und speichern Sie sie neu."
        UploadErrorKind.ERROR_VALUE -> "$name: Die Zelle enthält den Fehlerwert $value."
        UploadErrorKind.DATE_FORMAT ->
            if (column == UploadColumn.BEWERTUNG) {
                "$name: Die Zelle ist als Datum formatiert. Excel macht zum Beispiel aus der " +
                    "Eingabe 1.3 den 1. März. Bitte formatieren Sie die Spalte als Text und " +
                    "tragen Sie die Bewertung neu ein, oder verwenden Sie die Vorlage."
            } else {
                "$name: Die Zelle ist als Datum oder Uhrzeit formatiert."
            }
        UploadErrorKind.MATRIKELNUMMER_DECIMALS -> "$name: $value hat Nachkommastellen."
        UploadErrorKind.MATRIKELNUMMER_INVALID ->
            "$name: $value ist keine Matrikelnummer. Sie besteht aus höchstens " +
                "$MAX_MATRIKELNUMMER_DIGITS Ziffern und beginnt nicht mit 0."
        UploadErrorKind.MATRIKELNUMMER_TWICE -> "$name: Sie steht schon in Zeile $row."
        UploadErrorKind.MATRIKELNUMMER_UNKNOWN -> "$name: $value ist nicht bekannt."
        UploadErrorKind.NAME_TOO_LONG -> "$name: Er hat mehr als $MAX_NAME_LENGTH Zeichen."
        UploadErrorKind.NAME_INVISIBLE -> "$name: Er enthält unsichtbare Zeichen."
        UploadErrorKind.BEWERTUNG_DECIMALS ->
            "$name: $value hat zu viele Nachkommastellen. Gerundet wird nicht."
        UploadErrorKind.BEWERTUNG_OTHER_ART ->
            when (art) {
                BewertungArt.BENOTET -> "$name: $value gibt es nur bei unbenoteten Prüfungsblöcken."
                BewertungArt.UNBENOTET -> "$name: $value gibt es nur bei benoteten Prüfungsblöcken."
            }
        UploadErrorKind.BEWERTUNG_INVALID -> "$name: $value ist keine zulässige Bewertung."
    }
}
