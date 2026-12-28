package sigma.adapter.web

import sigma.application.ImportNumbers
import sigma.application.ImportPreview
import sigma.application.InputError
import sigma.application.PreviewRow
import sigma.application.RowOutcome
import sigma.application.RowReason
import sigma.application.RowReasonKind
import sigma.domain.ImportColumn
import sigma.domain.ImportFileError

/** A longer text of a cell is cut off on the page. */
private const val MAX_SHOWN = 200

/** Why a file is no list of Pruefungsbloecke. */
val ImportFileError.text: String
    get() =
        when (this) {
            ImportFileError.NotXlsx -> "Die Datei ist keine lesbare .xlsx-Datei."
            ImportFileError.UnpackedTooLarge -> "Die Datei ist entpackt größer als 4 MB."
            is ImportFileError.MissingColumns ->
                if (columns.size == 1) {
                    "In der ersten Zeile fehlt die Spalte ${names(columns)}."
                } else {
                    "In der ersten Zeile fehlen die Spalten ${names(columns)}."
                }
            is ImportFileError.DuplicateColumns ->
                if (columns.size == 1) {
                    "Die Spalte ${names(columns)} kommt in der ersten Zeile mehrfach vor."
                } else {
                    "Die Spalten ${names(columns)} kommen in der ersten Zeile mehrfach vor."
                }
            is ImportFileError.FormulaWithoutValue ->
                "In Zeile $row steht in der Spalte ${column.header} eine Formel ohne berechneten " +
                    "Wert. Bitte öffnen Sie die Datei in Excel, speichern Sie sie und laden Sie " +
                    "sie noch einmal hoch."
            ImportFileError.NoRows -> "Die Datei enthält keine Zeilen mit Prüfungsblöcken."
            ImportFileError.TooManyRows ->
                "Die Datei enthält mehr als 2000 Zeilen mit Prüfungsblöcken."
            ImportFileError.TooMuchText ->
                "Die Liste enthält zu viel Text. Bitte teilen Sie sie auf mehrere Dateien auf."
        }

private fun names(columns: List<ImportColumn>): String = enumeration(columns.map { it.header })

/** What the preview says before the import. The rows below it show their own outcome. */
val ImportNumbers.previewText: String
    get() =
        "${pruefungsbloeckeText(created)} ${if (created == 1) "wird" else "werden"} erstellt " +
            "und $changed ${if (changed == 1) "wird" else "werden"} geändert, " +
            "${zeilenText(rejected)} ${if (rejected == 1) "wird" else "werden"} abgelehnt."

/** The line below the table of the preview: all existing Pruefungsbloecke that stay. */
val ImportNumbers.unchangedText: String
    get() =
        if (unchanged == 1) {
            "1 existierender Prüfungsblock bleibt unverändert."
        } else {
            "$unchanged existierende Prüfungsblöcke bleiben unverändert."
        }

/** What the list of Pruefungsbloecke says after the import. */
val ImportNumbers.importedText: String
    get() =
        "Der Import ist gespeichert: " +
            "${pruefungsbloeckeText(created)} ${if (created == 1) "wurde" else "wurden"} " +
            "erstellt und $changed ${if (changed == 1) "wurde" else "wurden"} geändert. " +
            "${zeilenText(rejected)} ${if (rejected == 1) "wurde" else "wurden"} abgelehnt. " +
            unchangedText

/** For example "1 Zeile". */
fun zeilenText(count: Int): String = if (count == 1) "1 Zeile" else "$count Zeilen"

/** Why a row is rejected. The reason names the value that it is about. */
val RowReason.message: String
    get() {
        val value = "„${shortened(text)}“"
        return when (kind) {
            RowReasonKind.ID_INVALID -> "ID: $value ist keine gültige ID."
            RowReasonKind.ID_TWICE -> "ID: Sie steht schon in Zeile $row."
            RowReasonKind.REMOVED -> "ID: Dieser Prüfungsblock wurde entfernt."
            RowReasonKind.DATUM ->
                if (text.isEmpty()) "Datum fehlt." else "Datum: $value ist kein gültiges Datum."
            RowReasonKind.BEGINN ->
                if (text.isEmpty()) {
                    "Beginn fehlt."
                } else {
                    "Beginn: $value ist keine gültige Uhrzeit mit Stunde und Minute."
                }
            RowReasonKind.NAMEN ->
                "Namen: Die Zelle braucht mindestens einen und höchstens 20 Namen, getrennt " +
                    "durch senkrechte Striche. Ein Name hat höchstens 200 Zeichen und keine " +
                    "unsichtbaren Zeichen."
            RowReasonKind.ART ->
                if (text.isEmpty()) {
                    "Art fehlt."
                } else {
                    "Art: $value ist weder benotet noch unbenotet."
                }
            RowReasonKind.PRUEFER_UNKNOWN -> "Prüfer*innen: Die Kennung $value ist nicht bekannt."
            RowReasonKind.PRUEFER_WITHOUT_ROLLE ->
                "Prüfer*innen: $value hat nicht die Rolle Prüfer*in."
            RowReasonKind.STUDIENGANG_UNKNOWN ->
                "Studiengänge: $value steht nicht in der Liste der Studiengänge."
            RowReasonKind.EXISTS ->
                "Es gibt schon einen Prüfungsblock mit demselben Datum, demselben Beginn und " +
                    "denselben Namen" + if (row == null) "." else ", siehe Zeile $row."
            // The same sentence as in the form that changes a Pruefungsblock.
            RowReasonKind.LOCKED -> FieldError(InputError.LOCKED).text
        }
    }

/** The beginning of a long text, cut between two characters and never inside one. */
fun shortened(text: String): String =
    if (text.codePointCount(0, text.length) <= MAX_SHOWN) {
        text
    } else {
        text.substring(0, text.offsetByCodePoints(0, MAX_SHOWN)) + "…"
    }

/** What the page for the confirmation of an import shows (user story U20). */
class ImportPreviewView(
    preview: ImportPreview,
) {
    val numbers: String = preview.numbers.previewText

    /** Below the table, for all existing Pruefungsbloecke. */
    val unchanged: String = preview.numbers.unchangedText

    /** Without anything to create or change, there is nothing to confirm. */
    val importable: Boolean = preview.numbers.created + preview.numbers.changed > 0

    /** Every row of the file, in its order, with the status that the import gives it. */
    val rows: List<ImportRowView> = preview.rows.map { ImportRowView(it, preview) }
}

/** One row of the preview. The cells are texts, because they can be invalid. */
class ImportRowView(
    row: PreviewRow,
    preview: ImportPreview,
) {
    val number: Int = row.row.number
    val id: String = shortened(row.row.id)
    val datum: String = shortened(row.row.datum)
    val beginn: String = shortened(row.row.beginn)
    val namen: String = shortened(row.row.namen)
    val pruefer: String = shortened(row.row.pruefer)
    val art: String = shortened(row.row.art)
    val studiengaenge: String = shortened(row.row.studiengaenge)

    /** Status as text, so that it does not depend on the colour of the cell. */
    val status: String =
        when (val outcome = row.outcome) {
            RowOutcome.Created -> "Prüfungsblock wird neu angelegt"
            is RowOutcome.Changed -> "Existierender Prüfungsblock wird geändert"
            RowOutcome.Unchanged -> "Existierender Prüfungsblock bleibt unverändert"
            is RowOutcome.Rejected -> "Änderung abgelehnt weil"
        }

    /** The reasons of a rejected row, each with its text. */
    val reasons: List<String> =
        (row.outcome as? RowOutcome.Rejected)?.reasons?.map { it.message }.orEmpty()

    /** The Stammdaten before the change and what the change does. Empty for other rows. */
    private val change: ChangedRowView? =
        (row.outcome as? RowOutcome.Changed)?.let { ChangedRowView(row.row.number, it, preview) }
    val before: List<String> = change?.before.orEmpty()
    val changes: List<String> = change?.changes.orEmpty()
}

/**
 * Every name is an entry of its own, before and after. A name may contain every character that
 * could separate names in one text, so one name `Analysis, Algebra` or `Analysis | Algebra`
 * would look like the two names `Analysis` and `Algebra`.
 */
class ChangedRowView(
    val number: Int,
    change: RowOutcome.Changed,
    preview: ImportPreview,
) {
    /** Datum and Beginn as they are stored, then one entry for every stored name. */
    val before: List<String> =
        listOf("${change.before.datum.text}, ${change.before.beginn.text}") + change.before.namen

    /** One entry for everything that changes. The names are replaced as a whole. */
    val changes: List<String> =
        listOfNotNull(
            change.datum?.let { "Datum: ${it.text}" },
            change.beginn?.let { "Beginn: ${it.text}" },
        ) +
            change.namen.orEmpty().map { "Name: $it" } +
            listOfNotNull(change.art?.let { "Art der Bewertung: ${it.text}" }) +
            change.addedPruefer.map {
                "Prüfer*in kommt hinzu: ${preview.pruefer[it]?.text ?: it.value}"
            } +
            change.removedPruefer.map {
                "Prüfer*in fällt weg: ${preview.pruefer[it]?.text ?: it.value}"
            } +
            change.addedStudiengaenge.map {
                "Studiengang kommt hinzu: ${preview.studiengaenge[it]?.text ?: it.value}"
            } +
            change.removedStudiengaenge.map {
                "Studiengang fällt weg: ${preview.studiengaenge[it]?.text ?: it.value}"
            }
}
