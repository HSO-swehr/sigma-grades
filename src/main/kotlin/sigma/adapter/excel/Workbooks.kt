package sigma.adapter.excel

import org.slf4j.LoggerFactory
import java.io.ByteArrayInputStream
import java.util.Locale
import java.util.zip.ZipInputStream

/** Unpacked, an Excel file has at most this many bytes (user stories U8 and U20). */
internal const val MAX_UNPACKED_BYTES = 4 * 1024 * 1024

/** A workbook of Excel has a few dozen parts. */
private const val MAX_ENTRIES = 1000

private val log = LoggerFactory.getLogger("sigma.adapter.excel.Workbooks")

/** What opening an uploaded file has led to. */
internal sealed interface OpenedWorkbook<out T> {
    data class Read<T>(
        val value: T,
    ) : OpenedWorkbook<T>

    /** No `.xlsx` file, or one that cannot be read. */
    data object NotXlsx : OpenedWorkbook<Nothing>

    /** Unpacked, it has more than [MAX_UNPACKED_BYTES]. */
    data object TooLarge : OpenedWorkbook<Nothing>
}

/**
 * Opens an uploaded Excel file and passes the workbook to [read]. Every Excel file is opened here,
 * so that a prepared file does no harm (architecture, section 8.6, and ADR 16):
 *
 * - **Zip bomb:** the archive is unpacked here, and never beyond the limit, whatever it claims
 *   about itself.
 * - **Cost of reading:** no library builds the workbook. Each part that is needed is read once
 *   from the front to the back (see [XmlCursor]), and the sheet row by row. So time and memory
 *   grow with the unpacked size and not with what the parts say: how often a workbook names a
 *   sheet, which ranges its columns have or how many cells point to the same text.
 * - **Macros:** only the content type of an `.xlsx` workbook is accepted, not that of a file with
 *   macros enabled. Nothing in a file is ever executed.
 * - **External content:** nothing is fetched. Only parts of the archive are read, and a part with
 *   a document type is invalid, so there are no entities.
 *
 * Whatever goes wrong while reading makes the file unreadable. The log only names the class of the
 * exception, because its message can quote the content of the file.
 */
internal fun <T> readWorkbook(
    file: ByteArray,
    read: (Workbook) -> T,
): OpenedWorkbook<T> =
    try {
        when (val unpacked = unpack(file)) {
            is Unpacked.Parts ->
                workbook(unpacked)?.let { OpenedWorkbook.Read(read(it)) } ?: OpenedWorkbook.NotXlsx
            Unpacked.NoArchive -> OpenedWorkbook.NotXlsx
            Unpacked.TooLarge -> OpenedWorkbook.TooLarge
        }
    } catch (e: Exception) {
        log.info("An Excel file could not be read: {}", e.javaClass.name)
        OpenedWorkbook.NotXlsx
    }

internal sealed interface Unpacked {
    /** The entries of the archive by their names in lower case: names of parts ignore the case. */
    class Parts(
        private val entries: Map<String, ByteArray>,
    ) : Unpacked {
        fun find(name: String): ByteArray? = entries[name.lowercase(Locale.ROOT)]

        fun get(name: String): ByteArray = find(name) ?: throw InvalidWorkbook()
    }

    data object NoArchive : Unpacked

    data object TooLarge : Unpacked
}

/** Counts the names and the unpacked content of all entries, and stops at the limit. */
private fun unpack(file: ByteArray): Unpacked {
    val entries = HashMap<String, ByteArray>()
    var count = 0
    var remaining = MAX_UNPACKED_BYTES
    ZipInputStream(ByteArrayInputStream(file)).use { zip ->
        while (true) {
            val entry = zip.nextEntry ?: break
            count++
            remaining -= entry.name.toByteArray().size
            if (count > MAX_ENTRIES || remaining < 0) return Unpacked.TooLarge
            // One byte more than allowed shows that there is more.
            val content = zip.readNBytes(remaining + 1)
            remaining -= content.size
            if (remaining < 0) return Unpacked.TooLarge
            if (entry.isDirectory) continue
            // Two entries with the same name: nobody can tell which one counts.
            val twice = entries.put(entry.name.lowercase(Locale.ROOT), content) != null
            if (twice) throw InvalidWorkbook()
        }
    }
    // Something that is no ZIP archive has no entries.
    return if (count == 0) Unpacked.NoArchive else Unpacked.Parts(entries)
}

/** The parts of a workbook that reading needs. */
internal class Workbook(
    /** Whether its dates count from 1904 instead of 1900, as in old versions of Excel for Mac. */
    val date1904: Boolean,
    /** The rows of the first sheet from top to bottom, read while they are asked for. */
    val rows: Sequence<SheetRow>,
    private val strings: List<String>,
    private val styles: Styles,
) {
    /**
     * What a cell contains. A cell with a formula has the value that was calculated last, nothing
     * is calculated here. A text is not copied: many cells can point to the same one, so whoever
     * works on texts has to limit their total length.
     */
    fun content(cell: SheetCell): CellContent {
        val value = cell.value
        return when (cell.type ?: "n") {
            "s" -> CellContent.Text(if (value.isNullOrEmpty()) "" else strings[value.toInt()])
            "str" -> CellContent.Text(unescaped(value.orEmpty()))
            "inlineStr" -> CellContent.Text(cell.inline ?: unescaped(value.orEmpty()))
            "n" ->
                if (value.isNullOrEmpty()) {
                    CellContent.Empty
                } else {
                    CellContent.Number(value.toDouble(), cell.style?.toInt() ?: 0)
                }
            "b" -> CellContent.Bool(value == "1")
            "e" -> CellContent.Error(value.orEmpty())
            else -> throw InvalidWorkbook()
        }
    }

    /** Whether the number has a format for dates or times. */
    fun isDate(number: CellContent.Number): Boolean = styles.isDate(number.style)
}

internal sealed interface CellContent {
    data object Empty : CellContent

    data class Text(
        val text: String,
    ) : CellContent

    data class Number(
        val value: Double,
        /** Says how the number is shown, see [Workbook.isDate]. */
        val style: Int,
    ) : CellContent

    data class Bool(
        val value: Boolean,
    ) : CellContent

    /** For example `#REF!`. */
    data class Error(
        val code: String,
    ) : CellContent
}

/** A row of a sheet with the cells that the file contains, from left to right. */
internal class SheetRow(
    /** Counted from 1, as Excel shows it. */
    val number: Int,
    private val cells: List<SheetCell>,
    /** The array formulas that stand in this row. [Formulas] knows what they mean for cells. */
    val arrayFormulas: List<ArrayFormula>,
) : Iterable<SheetCell> by cells {
    /** The cell in the column with this index, counted from 0. */
    fun cell(column: Int): SheetCell? = cells.getOrNull(cells.binarySearchBy(column) { it.column })
}

/** A cell as the file has it. [Workbook.content] says what it contains. */
internal class SheetCell(
    /** Counted from 0. */
    val column: Int,
    val type: String?,
    val style: String?,
    /** Whether the cell contains a formula itself. For array formulas see [Formulas]. */
    val hasFormula: Boolean,
    val value: String?,
    val inline: String?,
) {
    /** The value is there, and it is empty only if it is a text: only a text can be empty. */
    val hasValue: Boolean
        get() = value != null && (value.isNotEmpty() || type in TEXT_TYPES)
}

/**
 * The cells that an array formula fills, from the row of the formula downwards. The formula and
 * its range stand in the first cell only, the other cells have nothing but their values.
 */
internal class ArrayFormula(
    /** Counted from 0. */
    val columns: IntRange,
    val lastRow: Int,
)

/**
 * Finds the formulas that nobody has calculated, in the [columns] that a reader uses. Such a cell
 * would read as empty, so a cell for the Pruefer would remove them all.
 *
 * A cell has a formula if it contains one or if an array formula fills it. Then it needs a value,
 * even if the file has no cell at that place.
 */
internal class Formulas(
    private val columns: Collection<Int>,
) {
    /** For each column the last row that an array formula fills, as far as the sheet was read. */
    private val filledUntil = HashMap<Int, Int>()

    /** Takes note of the array formulas of a row. Every row goes here, in the order of the sheet. */
    fun see(row: SheetRow) {
        for (formula in row.arrayFormulas) {
            columns
                .filter { it in formula.columns }
                .forEach { filledUntil.merge(it, formula.lastRow, ::maxOf) }
        }
    }

    /** Whether the row has a formula without a value in this column. [see] comes first. */
    fun lacksValue(
        row: SheetRow,
        column: Int,
    ): Boolean {
        val cell = row.cell(column)
        val hasFormula = cell?.hasFormula == true || (filledUntil[column] ?: 0) >= row.number
        return hasFormula && cell?.hasValue != true
    }
}

private val TEXT_TYPES = setOf("s", "str", "inlineStr")

private val ESCAPED = Regex("_x([0-9A-Fa-f]{4})_")

/** Excel writes a character that XML does not allow as `_x000D_`. */
internal fun unescaped(text: String): String =
    if ("_x" !in text) {
        text
    } else {
        ESCAPED.replace(text) { "${it.groupValues[1].toInt(16).toChar()}" }
    }
