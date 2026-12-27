package sigma.adapter.excel

import sigma.domain.MAX_UPLOAD_ROWS
import sigma.domain.MAX_UPLOAD_TEXT
import sigma.domain.UploadCell
import sigma.domain.UploadColumn
import sigma.domain.UploadFile
import sigma.domain.UploadFileError
import sigma.domain.UploadRow
import sigma.ports.UploadFileReader

/** Every file in a format of Office before 2007 begins like this, and so does an encrypted one. */
private val OLD_OFFICE =
    listOf(0xD0, 0xCF, 0x11, 0xE0, 0xA1, 0xB1, 0x1A, 0xE1).map { it.toByte() }.toByteArray()

/** The name of the part that an `.xlsx` file with a password consists of, as such a file has it. */
private val ENCRYPTED_PACKAGE = "EncryptedPackage".toByteArray(Charsets.UTF_16LE)

private val HEADERS: Map<String, UploadColumn> =
    UploadColumn.entries.flatMap { column -> column.headers.map { it to column } }.toMap()

private val EMPTY = UploadCell.Text("")

/**
 * Reads the first sheet of an `.xlsx` file as Bewertungen (user story U8). It only says what the
 * cells contain and does not interpret them: whether `1.34` is a Bewertung, others decide.
 */
class ExcelUploadFileReader : UploadFileReader {
    override fun read(file: ByteArray): UploadFile =
        when (val opened = readWorkbook(file) { UploadSheet(it).read() }) {
            is OpenedWorkbook.Read -> opened.value
            OpenedWorkbook.NotXlsx -> UploadFile.Unreadable(otherFormat(file))
            OpenedWorkbook.TooLarge -> UploadFile.Unreadable(UploadFileError.UnpackedTooLarge)
        }

    /**
     * Why a file is no `.xlsx` file, as far as its bytes show that. Nothing opens it: a file with
     * a password is recognized by the name of its only part, which every other old file lacks.
     */
    private fun otherFormat(file: ByteArray): UploadFileError =
        when {
            !file.startsWith(OLD_OFFICE) -> UploadFileError.NotXlsx
            file.contains(ENCRYPTED_PACKAGE) -> UploadFileError.Encrypted
            else -> UploadFileError.OldExcel
        }
}

private fun ByteArray.startsWith(bytes: ByteArray): Boolean =
    size >= bytes.size && bytes.indices.all { this[it] == bytes[it] }

private fun ByteArray.contains(bytes: ByteArray): Boolean {
    for (start in 0..size - bytes.size) {
        var same = 0
        while (same < bytes.size && this[start + same] == bytes[same]) same++
        if (same == bytes.size) return true
    }
    return false
}

/** Reads the sheet of one file. */
private class UploadSheet(
    private val workbook: Workbook,
) {
    private val texts = SheetTexts(workbook, MAX_UPLOAD_TEXT)

    fun read(): UploadFile {
        val sheet = workbook.rows.iterator()
        val headers = if (sheet.hasNext()) sheet.next().takeIf { it.number == 1 } else null
        val found =
            texts.columns(headers, HEADERS) ?: return unreadable(UploadFileError.TooMuchText)
        val missing = UploadColumn.entries.filter { it !in found }
        if (missing.isNotEmpty()) return unreadable(UploadFileError.MissingColumns(missing))
        val twice = UploadColumn.entries.filter { found.getValue(it).size > 1 }
        if (twice.isNotEmpty()) return unreadable(UploadFileError.DuplicateColumns(twice))
        val columns = found.mapValues { it.value.single() }

        val formulas = Formulas(columns.values)
        headers?.let(formulas::see)
        val rows = mutableListOf<UploadRow>()
        for (row in sheet) {
            formulas.see(row)
            val cells =
                columns.mapValues { (_, index) ->
                    cell(row, index, formulas) ?: return unreadable(UploadFileError.TooMuchText)
                }
            // A row without any of the four values is skipped.
            if (cells.values.all { it == EMPTY }) continue
            if (rows.size == MAX_UPLOAD_ROWS) return unreadable(UploadFileError.TooManyRows)
            rows +=
                UploadRow(
                    number = row.number,
                    matrikelnummer = cells.getValue(UploadColumn.MATRIKELNUMMER),
                    vorname = cells.getValue(UploadColumn.VORNAME),
                    nachname = cells.getValue(UploadColumn.NACHNAME),
                    bewertung = cells.getValue(UploadColumn.BEWERTUNG),
                )
        }
        return if (rows.isEmpty()) unreadable(UploadFileError.NoRows) else UploadFile.Rows(rows)
    }

    /**
     * What the cell of the [row] in this column contains, or `null` if the file has too much
     * text. A formula gives the value that was stored for it. A number in a format for dates or
     * times is no value at all: nobody can tell which input Excel has turned into it.
     */
    private fun cell(
        row: SheetRow,
        column: Int,
        formulas: Formulas,
    ): UploadCell? {
        if (formulas.lacksValue(row, column)) return UploadCell.FormulaWithoutValue
        val cell = row.cell(column) ?: return EMPTY
        val content = workbook.content(cell)
        return when {
            content is CellContent.Number && workbook.isDate(content) -> UploadCell.Date
            content is CellContent.Error -> texts.counted(content.code)?.let(UploadCell::ErrorValue)
            else -> texts.text(cell)?.let(UploadCell::Text)
        }
    }

    private fun unreadable(error: UploadFileError) = UploadFile.Unreadable(error)
}
