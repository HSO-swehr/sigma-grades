package sigma

import org.apache.poi.hssf.record.crypto.Biff8EncryptionKey
import org.apache.poi.hssf.usermodel.HSSFWorkbook
import org.apache.poi.poifs.crypt.EncryptionInfo
import org.apache.poi.poifs.crypt.EncryptionMode
import org.apache.poi.poifs.filesystem.POIFSFileSystem
import org.apache.poi.xssf.usermodel.XSSFCell
import org.apache.poi.xssf.usermodel.XSSFCellStyle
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

/** The headers of a file with Bewertungen, as the template has them (user story U8). */
val UPLOAD_HEADERS = listOf("Matrikelnummer", "Vorname", "Nachname", "Bewertung")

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

/** A file with Bewertungen with the usual headers and these [rows] below them. */
fun bewertungen(vararg rows: List<Any?>): ByteArray = xlsx(listOf(UPLOAD_HEADERS) + rows)

/**
 * A style with a number [format] that the file defines itself. Excel does this for every format
 * that it does not bring along and numbers them from 164 on.
 */
fun XSSFWorkbook.styleWithOwnFormat(format: String): XSSFCellStyle =
    createCellStyle().apply { dataFormat = stylesSource.putNumberFormat(format).toShort() }

/**
 * A file in the format of Excel before 2007 (`.xls`) whose first sheet has these [rows] of texts,
 * with a [password] for opening if there is one.
 */
fun xls(
    rows: List<List<String>>,
    password: String? = null,
): ByteArray =
    HSSFWorkbook().use { workbook ->
        val sheet = workbook.createSheet("Tabelle1")
        rows.forEachIndexed { rowIndex, values ->
            val row = sheet.createRow(rowIndex)
            values.forEachIndexed { column, value -> row.createCell(column).setCellValue(value) }
        }
        Biff8EncryptionKey.setCurrentUserPassword(password)
        try {
            ByteArrayOutputStream().also(workbook::write).toByteArray()
        } finally {
            Biff8EncryptionKey.setCurrentUserPassword(null)
        }
    }

/** The [file] as Excel saves it with a password for opening. */
fun withPassword(
    file: ByteArray,
    mode: EncryptionMode = EncryptionMode.agile,
): ByteArray =
    POIFSFileSystem().use { fileSystem ->
        val encryptor = EncryptionInfo(mode).encryptor
        encryptor.confirmPassword("geheim")
        encryptor.getDataStream(fileSystem).use { it.write(file) }
        ByteArrayOutputStream().also(fileSystem::writeFilesystem).toByteArray()
    }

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

private const val MAIN = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
private const val PACKAGE = "http://schemas.openxmlformats.org/package/2006"
private const val OFFICE = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
private const val SPREADSHEET = "application/vnd.openxmlformats-officedocument.spreadsheetml"

/** The numbers below are the formats that Excel brings along. */
private const val FIRST_FORMAT = 164

/** A cell that contains its text itself, as XML. The text must not contain `<` or `&`. */
fun inlineCell(text: String): String = "<c t=\"inlineStr\"><is><t>$text</t></is></c>"

/**
 * A workbook whose parts are written here as text, for shapes that no library writes. The cells
 * of [sheetData] need no references: they follow each other. The [styles] are the formats of
 * numbers, style `n` has the n-th of them.
 */
fun rawXlsx(
    sheetData: String,
    strings: String = "",
    sheets: String = "<sheet name=\"T\" sheetId=\"1\" r:id=\"rId1\"/>",
    beforeData: String = "",
    styles: List<String> = emptyList(),
): ByteArray {
    // The parts of the workbook with the kind of their content, which is also the kind of the
    // link from the workbook to them.
    val parts =
        mapOf(
            "xl/workbook.xml" to "sheet.main",
            "xl/worksheets/sheet1.xml" to "worksheet",
            "xl/sharedStrings.xml" to "sharedStrings",
            "xl/styles.xml" to "styles",
        )
    val types =
        "<Types xmlns=\"$PACKAGE/content-types\">" +
            "<Default Extension=\"rels\" " +
            "ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
            parts.entries.joinToString("") { (name, type) ->
                "<Override PartName=\"/$name\" ContentType=\"$SPREADSHEET.$type+xml\"/>"
            } + "</Types>"
    val rels =
        "<Relationships xmlns=\"$PACKAGE/relationships\"><Relationship Id=\"rId1\" " +
            "Type=\"$OFFICE/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>"
    val workbook =
        "<workbook xmlns=\"$MAIN\" xmlns:r=\"$OFFICE\"><sheets>$sheets</sheets></workbook>"
    val workbookRels =
        "<Relationships xmlns=\"$PACKAGE/relationships\">" +
            parts.entries.drop(1).withIndex().joinToString("") { (i, part) ->
                "<Relationship Id=\"rId${i + 1}\" Type=\"$OFFICE/${part.value}\" " +
                    "Target=\"${part.key.removePrefix("xl/")}\"/>"
            } + "</Relationships>"
    val sheet =
        "<worksheet xmlns=\"$MAIN\">$beforeData<sheetData>$sheetData</sheetData></worksheet>"
    val formats =
        styles.withIndex().joinToString("") { (i, format) ->
            "<numFmt numFmtId=\"${FIRST_FORMAT + i}\" formatCode=\"$format\"/>"
        }
    val cellFormats = styles.indices.joinToString("") { "<xf numFmtId=\"${FIRST_FORMAT + it}\"/>" }
    val styleSheet =
        "<styleSheet xmlns=\"$MAIN\"><numFmts>$formats</numFmts>" +
            "<cellXfs>$cellFormats</cellXfs></styleSheet>"
    return zip(
        mapOf(
            "[Content_Types].xml" to types,
            "_rels/.rels" to rels,
            "xl/workbook.xml" to workbook,
            "xl/_rels/workbook.xml.rels" to workbookRels,
            "xl/worksheets/sheet1.xml" to sheet,
            "xl/sharedStrings.xml" to "<sst xmlns=\"$MAIN\">$strings</sst>",
            "xl/styles.xml" to styleSheet,
        ).mapValues { it.value.toByteArray() },
    )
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
