package sigma

import org.apache.poi.xssf.usermodel.XSSFCell
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.apache.poi.xssf.usermodel.XSSFWorkbookType
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** The headers of a list of Pruefungsbloecke, in the order of user story U20. */
val IMPORT_HEADERS =
    listOf("ID", "Datum", "Beginn", "Namen", "Prüfer*innen", "Art", "Studiengänge")

/** A cell with a formula and the [value] that Excel has calculated last. */
class Formula(
    val formula: String,
    val value: Any,
)

/**
 * An `.xlsx` file whose first sheet has these [rows]. A value is a text, a number, a
 * [LocalDate], a [LocalTime], a [LocalDateTime] or a [Formula]. `null` stands for no cell, and an
 * empty list for a row that the file does not contain. [prepare] can change the workbook before
 * it is written.
 */
fun xlsx(
    rows: List<List<Any?>>,
    type: XSSFWorkbookType = XSSFWorkbookType.XLSX,
    prepare: (XSSFWorkbook) -> Unit = {},
): ByteArray =
    XSSFWorkbook(type).use { workbook ->
        val sheet = workbook.createSheet("Tabelle1")
        rows.forEachIndexed { rowIndex, values ->
            if (values.isNotEmpty()) {
                val row = sheet.createRow(rowIndex)
                values.forEachIndexed { column, value ->
                    if (value != null) set(row.createCell(column), value)
                }
            }
        }
        prepare(workbook)
        ByteArrayOutputStream().also(workbook::write).toByteArray()
    }

/** A list of Pruefungsbloecke with the usual headers and these [rows] below them. */
fun importList(vararg rows: List<Any?>): ByteArray = xlsx(listOf(IMPORT_HEADERS) + rows)

private fun set(
    cell: XSSFCell,
    value: Any,
) {
    when (value) {
        is String -> cell.setCellValue(value)
        is Number -> cell.setCellValue(value.toDouble())
        is Boolean -> cell.setCellValue(value)
        is LocalDate -> {
            cell.setCellValue(value)
            format(cell, "dd.mm.yyyy")
        }
        is LocalDateTime -> {
            cell.setCellValue(value)
            format(cell, "dd.mm.yyyy hh:mm")
        }
        is LocalTime -> {
            cell.setCellValue(value.toNanoOfDay() / (24 * 3600 * 1e9))
            format(cell, if (value.second == 0 && value.nano == 0) "hh:mm" else "hh:mm:ss")
        }
        is Formula -> {
            cell.cellFormula = value.formula
            set(cell, value.value)
        }
        else -> error("Unknown type of a cell: ${value::class}")
    }
}

private fun format(
    cell: XSSFCell,
    format: String,
) {
    val workbook = cell.sheet.workbook
    val index = workbook.createDataFormat().getFormat(format)
    val style =
        (0 until workbook.numCellStyles)
            .map(workbook::getCellStyleAt)
            .find { it.dataFormat == index }
            ?: workbook.createCellStyle().apply { dataFormat = index }
    cell.cellStyle = style
}

/** The entries of a ZIP archive with their unpacked content, in the order of the archive. */
fun unzip(archive: ByteArray): Map<String, ByteArray> =
    ZipInputStream(ByteArrayInputStream(archive)).use { zip ->
        generateSequence { zip.nextEntry }.associate { it.name to zip.readAllBytes() }
    }

/** A ZIP archive with these entries, compressed as usual. */
fun zip(entries: Map<String, ByteArray>): ByteArray =
    ByteArrayOutputStream()
        .also { output ->
            ZipOutputStream(output).use { zip ->
                entries.forEach { (name, content) ->
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(content)
                    zip.closeEntry()
                }
            }
        }.toByteArray()

/** The same archive with other content for some entries, or with more entries. */
fun ByteArray.withEntries(vararg changed: Pair<String, ByteArray>): ByteArray =
    zip(unzip(this) + changed)

/** The text of an entry of the archive. */
fun ByteArray.entry(name: String): String = unzip(this).getValue(name).decodeToString()
