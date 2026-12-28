package sigma.adapter.web

import sigma.application.ShownUpload
import sigma.application.UploadPreview
import sigma.domain.EventNummer
import sigma.domain.Matrikelnummer
import sigma.domain.PersonName
import sigma.domain.PruefungsblockId
import sigma.domain.UploadCell
import sigma.domain.UploadRow

/** The preview in the field `vorschau`. The names are part of the format of the form. */
private data class FormUpload(
    val pruefungsblock: String,
    val version: Int,
    val zeilen: List<FormUploadRow>,
    /** Everybody whom the page names, as the Benutzerverzeichnis had them. */
    val namen: List<FormName>,
)

/** A row of the file, with the name that the file has. */
private data class FormUploadRow(
    val zeile: Int,
    val matrikelnummer: String,
    val vorname: String,
    val nachname: String,
    val bewertung: String,
)

private data class FormName(
    val matrikelnummer: String,
    val vorname: String,
    val nachname: String,
)

/**
 * The preview of an upload as one hidden field of its form (ADR 11): the Pruefungsblock with its
 * version, every row of the file, and the names that the page shows. So the confirmation needs
 * neither the file again nor anything that the server has kept.
 */
object BewertungUploadForm {
    /** Returns `null` if the preview is too large for a form. Then it must not be shown. */
    fun write(preview: UploadPreview): String? =
        FormJson.write(
            FormUpload(
                pruefungsblock = "${preview.target.id}",
                version = preview.target.version.value,
                zeilen =
                    preview.rows.map {
                        FormUploadRow(
                            zeile = it.number,
                            matrikelnummer = it.eintrag.matrikelnummer.value,
                            vorname = it.eintrag.nameInDatei.vorname,
                            nachname = it.eintrag.nameInDatei.nachname,
                            bewertung = it.eintrag.bewertung.notation,
                        )
                    },
                namen =
                    preview.names.map { (matrikelnummer, name) ->
                        FormName(matrikelnummer.value, name.vorname, name.nachname)
                    },
            ),
        )

    /**
     * Reads what [write] has written, or returns `null`. What the rows contain is not checked: the
     * confirmation does that, with the rules for a file.
     */
    fun read(
        json: String?,
        namesConfirmed: Boolean,
        droppedConfirmed: Boolean,
    ): ShownUpload? =
        FormJson.read(json, FormUpload::class.java) { form ->
            ShownUpload(
                pruefungsblock = checkNotNull(PruefungsblockId.of(form.pruefungsblock)),
                version = EventNummer(form.version),
                rows = form.zeilen.map(::uploadRow),
                names =
                    form.namen.map {
                        val matrikelnummer = checkNotNull(Matrikelnummer.of(it.matrikelnummer))
                        matrikelnummer to PersonName(it.vorname, it.nachname)
                    },
                namesConfirmed = namesConfirmed,
                droppedConfirmed = droppedConfirmed,
            )
        }

    private fun uploadRow(row: FormUploadRow) =
        UploadRow(
            number = row.zeile,
            matrikelnummer = cell(row.matrikelnummer),
            vorname = cell(row.vorname),
            nachname = cell(row.nachname),
            bewertung = cell(row.bewertung),
        )

    /** Without spaces at the edges, like a cell of a file. */
    private fun cell(text: String) = UploadCell.Text(text.trim())
}
