package sigma.adapter.excel

import org.apache.poi.ss.usermodel.CellType
import org.apache.poi.ss.usermodel.DateUtil
import org.apache.poi.ss.util.NumberToTextConverter
import org.apache.poi.xssf.usermodel.XSSFCell
import org.apache.poi.xssf.usermodel.XSSFRow
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import sigma.domain.ImportColumn
import sigma.domain.ImportFile
import sigma.domain.ImportFileError
import sigma.domain.ImportRow
import sigma.domain.MAX_IMPORT_ROWS
import sigma.domain.MAX_IMPORT_TEXT
import sigma.ports.ImportFileReader
import java.text.Normalizer
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToLong

/**
 * Excel allows 255 characters for a number format. A longer one comes from a prepared file and is
 * never interpreted, because that could take very long.
 */
private const val MAX_FORMAT_LENGTH = 255
private const val SECONDS_PER_DAY = 86_400L

private val DATUM = DateTimeFormatter.ofPattern("dd.MM.uuuu")
private val UHRZEIT = DateTimeFormatter.ofPattern("HH:mm")
private val UHRZEIT_WITH_SECONDS = DateTimeFormatter.ofPattern("HH:mm:ss")

/**
 * Reads the first sheet of an `.xlsx` file as a list of Pruefungsbloecke (user story U20). It
 * only turns cells into texts and does not interpret them.
 */
class ExcelImportFileReader : ImportFileReader {
    override fun read(file: ByteArray): ImportFile =
        when (val opened = readWorkbook(file, ::rows)) {
            is OpenedWorkbook.Read -> opened.value
            OpenedWorkbook.NotXlsx -> ImportFile.Unreadable(ImportFileError.NotXlsx)
            OpenedWorkbook.TooLarge -> ImportFile.Unreadable(ImportFileError.UnpackedTooLarge)
        }

    /** The first sheet in the order of the workbook, also if it is hidden. */
    private fun rows(workbook: XSSFWorkbook): ImportFile {
        val sheet = workbook.getSheetAt(0)
        val found = columns(sheet.getRow(0))
        val missing = ImportColumn.entries.filter { it !in found }
        if (missing.isNotEmpty()) return unreadable(ImportFileError.MissingColumns(missing))
        val twice = ImportColumn.entries.filter { found.getValue(it).size > 1 }
        if (twice.isNotEmpty()) return unreadable(ImportFileError.DuplicateColumns(twice))
        val columns = found.mapValues { it.value.single() }

        val rows = mutableListOf<ImportRow>()
        var characters = 0
        for (row in sheet) {
            if (row.rowNum == 0) continue
            val cells = row as XSSFRow
            columns.forEach { (column, index) ->
                if (isFormulaWithoutValue(cells.getCell(index))) {
                    return unreadable(ImportFileError.FormulaWithoutValue(row.rowNum + 1, column))
                }
            }
            val texts = columns.mapValues { (column, index) -> text(cells.getCell(index), column) }
            // A row without any of the seven values is skipped.
            if (texts.values.all { it.isEmpty() }) continue
            if (rows.size == MAX_IMPORT_ROWS) return unreadable(ImportFileError.TooManyRows)
            characters += texts.values.sumOf { it.length }
            if (characters > MAX_IMPORT_TEXT) return unreadable(ImportFileError.TooMuchText)
            rows += importRow(row.rowNum + 1, texts)
        }
        return if (rows.isEmpty()) unreadable(ImportFileError.NoRows) else ImportFile.Rows(rows)
    }

    /**
     * Where the headers of the first row are. Upper and lower case and spaces at the edges do not
     * count, and other columns are skipped.
     */
    private fun columns(headers: XSSFRow?): Map<ImportColumn, List<Int>> {
        val found = mutableMapOf<ImportColumn, MutableList<Int>>()
        headers?.forEach { cell ->
            val header = Normalizer.normalize(text(cell as XSSFCell), Normalizer.Form.NFC)
            ImportColumn.entries
                .find { it.header.equals(header, ignoreCase = true) }
                ?.let { found.getOrPut(it) { mutableListOf() } += cell.columnIndex }
        }
        return found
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
     * Whether nobody has calculated the formula of the cell. POI would read such a cell as 0 or as
     * an empty text, so a Beginn would become 00:00 and a cell for the Pruefer would remove them
     * all. The value is missing, or it is empty although it is no text: only a text can be empty.
     */
    private fun isFormulaWithoutValue(cell: XSSFCell?): Boolean {
        if (cell == null || cell.cellType != CellType.FORMULA) return false
        val value: String? = cell.rawValue
        return value == null || (value.isEmpty() && cell.cachedFormulaResultType != CellType.STRING)
    }

    /**
     * The content of a cell without spaces at the edges. A formula gives the value that Excel has
     * calculated last, nothing is calculated here.
     */
    private fun text(
        cell: XSSFCell?,
        column: ImportColumn? = null,
    ): String {
        if (cell == null) return ""
        val formula = cell.cellType == CellType.FORMULA
        val text =
            when (if (formula) cell.cachedFormulaResultType else cell.cellType) {
                CellType.STRING -> cell.stringCellValue
                CellType.NUMERIC -> number(cell, column)
                CellType.BOOLEAN -> if (cell.booleanCellValue) "WAHR" else "FALSCH"
                // For example "#REF!", which no rule accepts.
                CellType.ERROR -> cell.errorCellString
                else -> ""
            }
        return text.trim()
    }

    /**
     * A date in the column for the Datum reads like `26.01.2027`, its time does not count. A time
     * in the column for the Beginn reads like `08:00`, or like `08:00:30` if it has seconds.
     * Every other number is written plainly, like `46413` or `0.5`, whatever its format is.
     */
    private fun number(
        cell: XSSFCell,
        column: ImportColumn?,
    ): String {
        val value = cell.numericCellValue
        if (column == ImportColumn.DATUM && value >= 1 && isDate(cell)) {
            return cell.localDateTimeCellValue.format(DATUM)
        }
        // A time is the part of a day that has passed. Excel does not store it exactly.
        val seconds = (value * SECONDS_PER_DAY).roundToLong()
        val isTime = value >= 0 && seconds < SECONDS_PER_DAY
        if (column == ImportColumn.BEGINN && isTime && isDate(cell)) {
            val time = LocalTime.ofSecondOfDay(seconds)
            return time.format(if (time.second == 0) UHRZEIT else UHRZEIT_WITH_SECONDS)
        }
        return NumberToTextConverter.toText(value)
    }

    /** Whether the cell has a format for dates or times. */
    private fun isDate(cell: XSSFCell): Boolean {
        val format: String? = cell.cellStyle?.dataFormatString
        val short = format == null || format.length <= MAX_FORMAT_LENGTH
        return short && DateUtil.isCellDateFormatted(cell)
    }

    private fun unreadable(error: ImportFileError) = ImportFile.Unreadable(error)
}
