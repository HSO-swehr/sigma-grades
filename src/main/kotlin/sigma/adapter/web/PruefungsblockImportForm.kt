package sigma.adapter.web

import sigma.application.ImportPreview
import sigma.application.ShownRow
import sigma.application.shown
import sigma.domain.ImportRow
import sigma.domain.MAX_IMPORT_ROWS

/** One row of a preview in the field `zeilen`. The names are part of the format of the form. */
private data class FormRow(
    val zeile: Int,
    val id: String,
    val datum: String,
    val beginn: String,
    val namen: String,
    val pruefer: String,
    val art: String,
    val studiengaenge: String,
    /** What the preview has said about the row. */
    val gezeigt: List<String>,
)

/**
 * The preview of an import as one hidden field of its form: every row of the file with what the
 * page says about it (ADR 11). So the confirmation needs neither the file again nor anything that
 * the server has kept.
 */
object PruefungsblockImportForm {
    /** Returns `null` if the preview is too large for a form. Then it must not be shown. */
    fun write(preview: ImportPreview): String? =
        FormJson.write(
            preview.rows.map {
                FormRow(
                    zeile = it.row.number,
                    id = it.row.id,
                    datum = it.row.datum,
                    beginn = it.row.beginn,
                    namen = it.row.namen,
                    pruefer = it.row.pruefer,
                    art = it.row.art,
                    studiengaenge = it.row.studiengaenge,
                    gezeigt = it.outcome.shown,
                )
            },
        )

    /** Reads what [write] has written. Returns `null` for everything else. */
    fun read(json: String?): List<ShownRow>? =
        FormJson.read(json, Array<FormRow>::class.java) { rows ->
            check(rows.size <= MAX_IMPORT_ROWS) { "There are too many rows" }
            rows.map(::shownRow)
        }

    private fun shownRow(row: FormRow): ShownRow {
        // Jackson accepts `null` inside a list, although the type excludes it.
        val shown: List<String?> = row.gezeigt
        return ShownRow(
            ImportRow(
                number = row.zeile,
                id = row.id,
                datum = row.datum,
                beginn = row.beginn,
                namen = row.namen,
                pruefer = row.pruefer,
                art = row.art,
                studiengaenge = row.studiengaenge,
            ),
            shown.map { checkNotNull(it) { "A text is missing" } },
        )
    }
}
