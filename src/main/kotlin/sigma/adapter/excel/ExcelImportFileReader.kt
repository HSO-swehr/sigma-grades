package sigma.adapter.excel

import org.apache.poi.ss.usermodel.DateUtil
import org.apache.poi.ss.util.NumberToTextConverter
import sigma.domain.ImportColumn
import sigma.domain.ImportFile
import sigma.domain.ImportFileError
import sigma.domain.ImportRow
import sigma.domain.MAX_IMPORT_ROWS
import sigma.domain.MAX_IMPORT_TEXT
import sigma.ports.ImportFileReader
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToLong

private const val SECONDS_PER_DAY = 86_400L

private val HEADERS = ImportColumn.entries.associateBy { it.header }

private val DATUM = DateTimeFormatter.ofPattern("dd.MM.uuuu")
private val UHRZEIT = DateTimeFormatter.ofPattern("HH:mm")
private val UHRZEIT_WITH_SECONDS = DateTimeFormatter.ofPattern("HH:mm:ss")

/**
 * Reads the first sheet of an `.xlsx` file as a list of Pruefungsbloecke (user story U20). It
 * only turns cells into texts and does not interpret them.
 */
class ExcelImportFileReader : ImportFileReader {
    override fun read(file: ByteArray): ImportFile =
        when (val opened = readWorkbook(file) { ImportSheet(it).read() }) {
            is OpenedWorkbook.Read -> opened.value
            OpenedWorkbook.NotXlsx -> ImportFile.Unreadable(ImportFileError.NotXlsx)
            OpenedWorkbook.TooLarge -> ImportFile.Unreadable(ImportFileError.UnpackedTooLarge)
        }
}

/** Reads the sheet of one file. */
private class ImportSheet(
    private val workbook: Workbook,
) {
    private val texts = SheetTexts(workbook, MAX_IMPORT_TEXT)

    fun read(): ImportFile {
        val sheet = workbook.rows.iterator()
        val headers = if (sheet.hasNext()) sheet.next().takeIf { it.number == 1 } else null
        val found =
            texts.columns(headers, HEADERS) ?: return unreadable(ImportFileError.TooMuchText)
        val missing = ImportColumn.entries.filter { it !in found }
        if (missing.isNotEmpty()) return unreadable(ImportFileError.MissingColumns(missing))
        val twice = ImportColumn.entries.filter { found.getValue(it).size > 1 }
        if (twice.isNotEmpty()) return unreadable(ImportFileError.DuplicateColumns(twice))
        val columns = found.mapValues { it.value.single() }

        val formulas = Formulas(columns.values)
        headers?.let(formulas::see)
        val rows = mutableListOf<ImportRow>()
        for (row in sheet) {
            formulas.see(row)
            columns.forEach { (column, index) ->
                if (formulas.lacksValue(row, index)) {
                    return unreadable(ImportFileError.FormulaWithoutValue(row.number, column))
                }
            }
            val cells =
                columns.mapValues { (column, index) ->
                    texts.text(row.cell(index)) { number(it, column) }
                        ?: return unreadable(ImportFileError.TooMuchText)
                }
            // A row without any of the seven values is skipped.
            if (cells.values.all { it.isEmpty() }) continue
            if (rows.size == MAX_IMPORT_ROWS) return unreadable(ImportFileError.TooManyRows)
            rows += importRow(row.number, cells)
        }
        return if (rows.isEmpty()) unreadable(ImportFileError.NoRows) else ImportFile.Rows(rows)
    }

    private fun importRow(
        number: Int,
        texts: Map<ImportColumn, String>,
    ) = ImportRow(
        number = number,
        id = texts.getValue(ImportColumn.ID),
        datum = texts.getValue(ImportColumn.DATUM),
        beginn = texts.getValue(ImportColumn.BEGINN),
        namen = texts.getValue(ImportColumn.NAMEN),
        pruefer = texts.getValue(ImportColumn.PRUEFER),
        art = texts.getValue(ImportColumn.ART),
        studiengaenge = texts.getValue(ImportColumn.STUDIENGAENGE),
    )

    /**
     * A date in the column for the Datum reads like `26.01.2027`, its time does not count. A time
     * in the column for the Beginn reads like `08:00`, or like `08:00:30` if it has seconds.
     * Every other number is written plainly, like `46413` or `0.5`, whatever its format is.
     */
    private fun number(
        number: CellContent.Number,
        column: ImportColumn,
    ): String {
        val value = number.value
        if (column == ImportColumn.DATUM && value >= 1 && workbook.isDate(number)) {
            return DateUtil.getLocalDateTime(value, workbook.date1904).format(DATUM)
        }
        // A time is the part of a day that has passed. Excel does not store it exactly.
        val seconds = (value * SECONDS_PER_DAY).roundToLong()
        val isTime = value >= 0 && seconds < SECONDS_PER_DAY
        if (column == ImportColumn.BEGINN && isTime && workbook.isDate(number)) {
            val time = LocalTime.ofSecondOfDay(seconds)
            return time.format(if (time.second == 0) UHRZEIT else UHRZEIT_WITH_SECONDS)
        }
        return NumberToTextConverter.toText(value)
    }

    private fun unreadable(error: ImportFileError) = ImportFile.Unreadable(error)
}
