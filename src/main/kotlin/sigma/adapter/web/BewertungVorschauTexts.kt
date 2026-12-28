package sigma.adapter.web

import sigma.application.BewertungAnsicht
import sigma.application.NotSavedReason
import sigma.application.UploadNumbers
import sigma.application.UploadPreview
import sigma.domain.BewertungChange
import sigma.domain.PruefungsblockStammdaten

/** The checkboxes of the preview. Their names are their IDs as well. */
const val NAMEN_BESTAETIGT = "namenBestaetigt"
const val WEGFALL_BESTAETIGT = "wegfallBestaetigt"

/** For example "3 neu, 2 geändert, 20 unverändert". */
private val UploadNumbers.text: String
    get() = "$new neu, $changed geändert, $unchanged unverändert"

/** What the page of the Pruefungsblock says after an upload. */
val UploadNumbers.savedText: String
    get() = "Die Bewertungen sind gespeichert: $text, $dropped gelöscht."

/** What an upload does with a Bewertung of the file. */
private val BewertungChange.text: String
    get() =
        when (this) {
            BewertungChange.New -> "neu"
            is BewertungChange.Changed -> "geändert"
            BewertungChange.Unchanged -> "unverändert"
        }

/**
 * What the page for confirming an upload shows (user story U9). [reason] says why a confirmation
 * has not saved anything, and is `null` before the first one.
 */
class UploadPreviewView(
    preview: UploadPreview,
    reason: NotSavedReason? = null,
) {
    /** The address of the form. */
    val url: String = preview.target.id.uploadUrl
    val back: BackLink = backToPruefungsblock(preview.target.id, preview.target.stammdaten)
    val stammdaten: PruefungsblockStammdaten = preview.target.stammdaten

    /** The Pruefungsblock or a name has changed since the last preview. */
    val differs: Boolean = reason == NotSavedReason.Differs

    /** Which confirmations are missing. Every other one of this page was given and stays. */
    private val unconfirmed = reason as? NotSavedReason.Unconfirmed

    val namen: ConfirmationView? =
        ConfirmationView(
            field = NAMEN_BESTAETIGT,
            error = "Bitte bestätigen Sie die abweichenden Namen.",
            missing = unconfirmed?.names,
        ).takeIf { preview.deviations.isNotEmpty() }

    val wegfall: ConfirmationView? =
        ConfirmationView(
            field = WEGFALL_BESTAETIGT,
            error = "Bitte bestätigen Sie, dass die wegfallenden Bewertungen gelöscht werden.",
            missing = unconfirmed?.dropped,
        ).takeIf { preview.dropped.isNotEmpty() }

    /** The confirmations without which nothing was saved. */
    val missing: List<ConfirmationView> = listOfNotNull(namen, wegfall).filter { it.missing }

    val numbers: String =
        "Die Datei enthält ${bewertungenText(preview.rows.size)}: ${preview.numbers.text}. " +
            "Wegfallende Bewertungen: ${preview.numbers.dropped}. " +
            "Abweichende Namen: ${preview.deviations.size}."

    /** Without anything to save, there is nothing to confirm. */
    val savable: Boolean = preview.savable

    val deviations: List<NameDeviationView> =
        preview.deviations.map {
            NameDeviationView(
                number = it.number,
                matrikelnummer = it.eintrag.matrikelnummer.value,
                inFile = it.eintrag.nameInDatei.text,
                inDirectory = it.eintrag.nameImVerzeichnis.text,
            )
        }

    val dropped: List<BewertungAnsicht> = preview.dropped

    /** Every row of the file, in its order. */
    val rows: List<UploadRowView> =
        preview.rows.map {
            UploadRowView(
                number = it.number,
                nachname = it.eintrag.nameImVerzeichnis.nachname,
                vorname = it.eintrag.nameImVerzeichnis.vorname,
                matrikelnummer = it.eintrag.matrikelnummer.value,
                bewertung = it.eintrag.bewertung.notation,
                bisher = (it.change as? BewertungChange.Changed)?.alt?.notation,
                change = it.change.text,
            )
        }

    /** The rows that replace another Bewertung. */
    val changed: List<UploadRowView> = rows.filter { it.bisher != null }
}

/** A checkbox of the preview. [missing] is `null` if nobody has tried to save yet. */
class ConfirmationView(
    val field: String,
    /** Leads to the checkbox if it is missing. */
    val error: String,
    missing: Boolean?,
) {
    val missing: Boolean = missing == true

    /** Whoever has given one of two confirmations does not need to repeat it. */
    val given: Boolean = missing == false
}

/** A row of the file, with the name of the Benutzerverzeichnis. */
class UploadRowView(
    val number: Int,
    val nachname: String,
    val vorname: String,
    val matrikelnummer: String,
    val bewertung: String,
    /** The stored Bewertung that the row replaces, or `null`. */
    val bisher: String?,
    val change: String,
)
