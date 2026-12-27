package sigma.adapter.excel

import org.apache.poi.ss.util.NumberToTextConverter
import java.text.Normalizer

/**
 * The texts that a reader takes from the cells of one sheet. It counts their characters as the
 * file has them: thousands of cells can point to one long text, so the limit has to hold before
 * anything is done with a text.
 */
internal class SheetTexts(
    private val workbook: Workbook,
    /** All texts together have at most this many characters. */
    private val maxCharacters: Int,
) {
    private var characters = 0

    /** The [text] itself, or `null` if the file has too much text with it. */
    fun counted(text: String): String? {
        characters += text.length
        return text.takeIf { characters <= maxCharacters }
    }

    /**
     * The content of a cell without spaces at the edges, or `null` if the file has too much text.
     * The spaces count as well: removing them is work, too. [number] writes a number, by default
     * plainly like `46413` or `0.5`, whatever its format is.
     */
    fun text(
        cell: SheetCell?,
        number: (CellContent.Number) -> String = { NumberToTextConverter.toText(it.value) },
    ): String? {
        if (cell == null) return ""
        val text =
            when (val content = workbook.content(cell)) {
                CellContent.Empty -> ""
                is CellContent.Text -> content.text
                is CellContent.Number -> number(content)
                is CellContent.Bool -> if (content.value) "WAHR" else "FALSCH"
                // For example "#REF!", which no rule accepts.
                is CellContent.Error -> content.code
            }
        return counted(text)?.trim()
    }

    /**
     * Where the columns with these [headers] are in the first row, or `null` if the file has too
     * much text. Upper and lower case and spaces at the edges do not count, and other columns
     * are skipped. A column can have several headers, and a header can occur several times.
     */
    fun <C> columns(
        firstRow: SheetRow?,
        headers: Map<String, C>,
    ): Map<C, List<Int>>? {
        // A longer text is no header, also not one whose letters are written with separate
        // accents. It is not normalized: for a prepared text that takes much longer than the
        // text is long.
        val maxLength = 2 * headers.keys.maxOf { it.length }
        val found = mutableMapOf<C, MutableList<Int>>()
        firstRow?.forEach { cell ->
            val text = text(cell) ?: return null
            if (text.length > maxLength) return@forEach
            val header = Normalizer.normalize(text, Normalizer.Form.NFC)
            headers.entries
                .find { it.key.equals(header, ignoreCase = true) }
                ?.let { found.getOrPut(it.value) { mutableListOf() } += cell.column }
        }
        return found
    }
}
