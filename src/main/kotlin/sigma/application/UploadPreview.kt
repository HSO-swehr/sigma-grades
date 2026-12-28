package sigma.application

import sigma.domain.BewertungChange
import sigma.domain.EventNummer
import sigma.domain.HochgeladeneBewertung
import sigma.domain.Matrikelnummer
import sigma.domain.PersonName
import sigma.domain.PruefungsblockId
import sigma.domain.UploadRow

/** What saving a file would change. */
class UploadPreview(
    val target: UploadTarget,
    /** Every row of the file, in its order. */
    val rows: List<PreviewedRow>,
    /** The Bewertungen that are missing in the file, by name. */
    val dropped: List<BewertungAnsicht>,
) {
    val numbers =
        UploadNumbers(
            new = rows.count { it.change == BewertungChange.New },
            changed = rows.count { it.change is BewertungChange.Changed },
            unchanged = rows.count { it.change == BewertungChange.Unchanged },
            dropped = dropped.size,
        )

    /** The rows whose name does not fit their Matrikelnummer. */
    val deviations: List<PreviewedRow> = rows.filter { it.eintrag.nameDeviates }

    /** Without it, saving would give no event. */
    val savable: Boolean =
        numbers.new + numbers.changed + numbers.dropped + deviations.size > 0

    /**
     * Everybody whom the preview names, with the name of the Benutzerverzeichnis. The form carries
     * them, so that a name that has changed meanwhile leads to a new preview (ADR 11).
     */
    val names: Map<Matrikelnummer, PersonName> =
        rows.associate { it.eintrag.matrikelnummer to it.eintrag.nameImVerzeichnis } +
            dropped.mapNotNull { row -> row.name?.let { row.matrikelnummer to it } }
}

/** A row without errors, and what saving it does. */
data class PreviewedRow(
    /** The number of the row in the file, as Excel shows it. */
    val number: Int,
    val eintrag: HochgeladeneBewertung,
    val change: BewertungChange,
) {
    /** Only the number, because logs must not contain Bewertungen, names or Matrikelnummern. */
    override fun toString() = "PreviewedRow($number)"
}

/** How many Bewertungen an upload enters, changes, leaves as they are and deletes. */
data class UploadNumbers(
    val new: Int,
    val changed: Int,
    val unchanged: Int,
    val dropped: Int,
)

/** What the form of a preview has sent. Nothing of it is trusted. */
class ShownUpload(
    val pruefungsblock: PruefungsblockId,
    /** The state of the Pruefungsblock that the preview has shown (ADR 7). */
    val version: EventNummer,
    val rows: List<UploadRow>,
    /** See [UploadPreview.names]. A list, so that a duplicate Matrikelnummer is not lost. */
    val names: List<Pair<Matrikelnummer, PersonName>>,
    /** The Benutzer has confirmed the abweichende Namen. */
    val namesConfirmed: Boolean,
    /** The Benutzer has confirmed that wegfallende Bewertungen are deleted. */
    val droppedConfirmed: Boolean,
)

/** What became of a confirmed preview. Only [Saved] has changed something. */
sealed interface UploadConfirmation {
    /** There is no such Pruefungsblock, or the Benutzer must not upload, or not any more. */
    data object NotFound : UploadConfirmation

    class Abgeschlossen(
        val target: UploadTarget,
    ) : UploadConfirmation

    /** No preview has sent this form. */
    class Invalid(
        val target: UploadTarget,
    ) : UploadConfirmation

    /** The rows have errors now, for example because a student is not known any more. */
    class Rejected(
        val check: UploadCheck.Rejected,
    ) : UploadConfirmation

    /** The [preview] is the one of now. */
    class NotSaved(
        val preview: UploadPreview,
        val reason: NotSavedReason,
    ) : UploadConfirmation

    class Saved(
        val numbers: UploadNumbers,
    ) : UploadConfirmation
}

sealed interface NotSavedReason {
    /** The Pruefungsblock or a name is not what the preview has shown. */
    data object Differs : NotSavedReason

    /** At least one of the two confirmations is missing. */
    data class Unconfirmed(
        val names: Boolean,
        val dropped: Boolean,
    ) : NotSavedReason

    data object NothingToSave : NotSavedReason
}
