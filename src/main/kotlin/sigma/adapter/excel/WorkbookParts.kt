package sigma.adapter.excel

import org.apache.poi.ss.usermodel.BuiltinFormats
import org.apache.poi.ss.usermodel.DateUtil
import java.util.Locale

private const val MAIN = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
private const val PACKAGE = "http://schemas.openxmlformats.org/package/2006"
private const val OFFICE = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
private const val XLSX =
    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"

/** The limits of Excel for a sheet. */
private const val MAX_ROW = 1_048_576
private const val MAX_COLUMNS = 16_384
private const val MAX_COLUMN_LETTERS = 3
private const val LETTERS = 26

/**
 * Excel allows 255 characters for a number format. A longer one comes from a prepared file and is
 * never given to POI, because that could take long.
 */
private const val MAX_FORMAT_LENGTH = 255

/** The format of a cell that has none. It is the only word in a format for numbers. */
private const val GENERAL = "General"

/** The signs that stand for the digits of a number. */
private const val DIGITS = "0#?"

/** Hours, minutes and seconds. In brackets, they count the time that has passed: `[h]:mm`. */
private const val TIME_LETTERS = "hms"

/**
 * The formats for dates and times that Excel brings along for Chinese, Japanese and Korean (27 to
 * 36 and 50 to 58) and for Thai (71 to 81). A file names them by their number only, and how they
 * look depends on the language of Excel, but each of them shows a date or a time in every one of
 * these languages (ECMA-376, part 1, section 18.8.30). POI does not know them.
 */
private val DATE_FORMATS_OF_OTHER_LANGUAGES = (27..36) + (50..58) + (71..81)

/**
 * The workbook in the archive, or `null` if its main part is something else than the workbook of
 * an `.xlsx` file: its content type says what a file is, not its name. Reads the first sheet in
 * the order of the workbook, also if it is hidden. A first sheet that is no table has no rows.
 */
internal fun workbook(parts: Unpacked.Parts): Workbook? {
    val types = ContentTypes(parts.get("[Content_Types].xml"))
    val main = relationships(parts, "").filter { it.type == "$OFFICE/officeDocument" }
    val name = main.singleOrNull()?.let { resolve("", it.target) } ?: return null
    if (types.of(name) != XLSX) return null

    val xml = XmlCursor(parts.get(name))
    xml.root(MAIN, "workbook")
    var date1904 = false
    var firstSheet: String? = null
    while (xml.nextChild()) {
        when {
            xml.at(MAIN, "workbookPr") -> {
                date1904 = xml.attribute("date1904") in setOf("1", "true")
                xml.skip()
            }
            xml.at(MAIN, "sheets") ->
                while (xml.nextChild()) {
                    if (firstSheet == null && xml.at(MAIN, "sheet")) {
                        firstSheet = xml.attribute("id", OFFICE) ?: throw InvalidWorkbook()
                    }
                    xml.skip()
                }
            else -> xml.skip()
        }
    }

    val related = relationships(parts, name)

    fun part(type: String): ByteArray? =
        related.find { it.type == "$OFFICE/$type" }?.let { parts.get(resolve(name, it.target)) }
    val sheet = related.find { it.id == firstSheet } ?: throw InvalidWorkbook()
    val isTable = sheet.type == "$OFFICE/worksheet"
    return Workbook(
        date1904 = date1904,
        rows = if (isTable) rows(parts.get(resolve(name, sheet.target))) else emptySequence(),
        strings = part("sharedStrings")?.let(::sharedStrings).orEmpty(),
        styles = part("styles")?.let(::styles) ?: Styles(emptyMap(), emptyList()),
    )
}

/** Which kind of content the parts of the archive have. */
private class ContentTypes(
    part: ByteArray,
) {
    private val byName = HashMap<String, String>()
    private val byExtension = HashMap<String, String>()

    init {
        val namespace = "$PACKAGE/content-types"
        val xml = XmlCursor(part)
        xml.root(namespace, "Types")
        while (xml.nextChild()) {
            val type = xml.attribute("ContentType")
            val name = xml.attribute("PartName")
            val extension = xml.attribute("Extension")
            when {
                type == null -> {}
                xml.at(namespace, "Override") && name != null ->
                    byName[name.removePrefix("/").lowercase(Locale.ROOT)] = type
                xml.at(namespace, "Default") && extension != null ->
                    byExtension[extension.lowercase(Locale.ROOT)] = type
            }
            xml.skip()
        }
    }

    fun of(name: String): String? {
        val key = name.lowercase(Locale.ROOT)
        return byName[key] ?: byExtension[key.substringAfterLast('.', "")]
    }
}

/** A link from one part to another part of the archive. */
private class Relationship(
    val id: String,
    val type: String,
    val target: String,
)

/**
 * The links of the part with this name, or of the archive itself for the empty name. A link that
 * points out of the archive is left out, so nothing can follow it.
 */
private fun relationships(
    parts: Unpacked.Parts,
    name: String,
): List<Relationship> {
    val folder = name.substringBeforeLast('/', "")
    val file = name.substringAfterLast('/')
    val part =
        parts.find(
            listOf(folder, "_rels", "$file.rels").filter { it != "" }.joinToString("/"),
        )
    if (part == null) return emptyList()
    val xml = XmlCursor(part)
    xml.root("$PACKAGE/relationships", "Relationships")
    val found = mutableListOf<Relationship>()
    while (xml.nextChild()) {
        val id = xml.attribute("Id")
        val type = xml.attribute("Type")
        val target = xml.attribute("Target")
        val internal =
            xml.at("$PACKAGE/relationships", "Relationship") &&
                xml.attribute("TargetMode") != "External"
        if (internal && id != null && type != null && target != null) {
            found += Relationship(id, type, target)
        }
        xml.skip()
    }
    return found
}

/** The name of the part that [target] means, seen from the part with the name [source]. */
private fun resolve(
    source: String,
    target: String,
): String {
    val absolute = target.startsWith("/")
    val segments = if (absolute) mutableListOf() else source.split('/').dropLast(1).toMutableList()
    for (segment in target.split('/')) {
        when (segment) {
            "", "." -> {}
            ".." -> segments.removeLastOrNull() ?: throw InvalidWorkbook()
            else -> segments += segment
        }
    }
    return segments.joinToString("/")
}

/** The texts that the cells of all sheets share. */
private fun sharedStrings(part: ByteArray): List<String> {
    val xml = XmlCursor(part)
    xml.root(MAIN, "sst")
    val strings = mutableListOf<String>()
    while (xml.nextChild()) {
        if (xml.at(MAIN, "si")) strings += richText(xml) else xml.skip()
    }
    return strings
}

/**
 * A text with or without formatted sections. Hints for the pronunciation, as Japanese texts have
 * them, are no part of it.
 */
private fun richText(xml: XmlCursor): String {
    val text = StringBuilder()
    while (xml.nextChild()) {
        when {
            xml.at(MAIN, "t") -> text.append(xml.text())
            xml.at(MAIN, "r") ->
                while (xml.nextChild()) {
                    if (xml.at(MAIN, "t")) text.append(xml.text()) else xml.skip()
                }
            else -> xml.skip()
        }
    }
    return unescaped(text.toString())
}

/** The number formats of the cells. Everything else about their looks is skipped. */
internal class Styles(
    /** The formats that the workbook defines itself, by their number. */
    private val formats: Map<Int, String>,
    /** The number of the format for each style that a cell can name. */
    private val cellFormats: List<Int>,
) {
    private val dates = HashMap<Int, Boolean>()

    /**
     * Whether cells with this style show a date or a time. A format that the workbook defines
     * itself counts, whatever its number is. Otherwise the number stands for a format that Excel
     * brings along.
     */
    fun isDate(style: Int): Boolean {
        val id = cellFormats.getOrNull(style) ?: return false
        return dates.getOrPut(id) {
            val own = formats[id]
            when {
                own != null -> hasDateLetters(own) || isDateForPoi(id, own)
                id in DATE_FORMATS_OF_OTHER_LANGUAGES -> true
                else -> DateUtil.isADateFormat(id, BuiltinFormats.getBuiltinFormat(id))
            }
        }
    }

    /** POI knows the letters of the Gregorian calendar. What it takes for a date stays one. */
    private fun isDateForPoi(
        id: Int,
        format: String,
    ): Boolean = format.length <= MAX_FORMAT_LENGTH && DateUtil.isADateFormat(id, format)
}

/**
 * Whether a number format contains a letter that stands for a part of a date or a time (ECMA-376,
 * part 1, section 18.8.31). A format for numbers has letters only in `General`, in the exponent,
 * as in `0.00E+00`, and before Thai digits, as in `t0.00`. Every other letter belongs to a date
 * or a time, also the era and its year in `ge.m.d`, the calendar in `B2d/m/yyyy` and the weekday
 * in `aaaa`, which POI does not know. What a format only shows is no such letter: text in
 * quotation marks, the character after `\`, `_` or `*` and what brackets hold, which is a colour,
 * a condition or a language. Only hours, minutes or seconds in brackets count the time that has
 * passed.
 *
 * All parts of the format are looked at, also those for negative numbers and for zero. Every
 * character is looked at once, so a long format takes no longer than its length.
 */
private fun hasDateLetters(format: String): Boolean {
    var i = 0
    while (i < format.length) {
        val character = format[i]
        when {
            character == '"' -> i = closing(format, '"', i)
            character == '\\' || character == '_' || character == '*' -> i++
            character == '[' -> {
                val end = closing(format, ']', i)
                if (isTimePassed(format.substring(i + 1, end))) return true
                i = end
            }
            format.startsWith(GENERAL, i, ignoreCase = true) -> i += GENERAL.length - 1
            isExponent(format, i) -> i++
            isBeforeThaiDigits(format, i) -> i++
            character.isLetter() -> return true
        }
        i++
    }
    return false
}

/** Where the text or the brackets that start at [from] end. Without an end, it is all the rest. */
private fun closing(
    format: String,
    mark: Char,
    from: Int,
): Int = format.indexOf(mark, from + 1).let { if (it < 0) format.length else it }

/** `[h]`, `[mm]` or `[ss]`, with any number of the same letter. */
private fun isTimePassed(brackets: String): Boolean {
    val letters = brackets.lowercase().toSet()
    return letters.size == 1 && letters.single() in TIME_LETTERS
}

/** `E+` or `E-` before the digits of the exponent. In `e-m-d`, `e` is the year of an era. */
private fun isExponent(
    format: String,
    index: Int,
): Boolean {
    val sign = format.getOrNull(index + 1)
    val digit = format.getOrNull(index + 2)
    return format[index].equals('E', ignoreCase = true) &&
        (sign == '+' || sign == '-') &&
        digit != null &&
        digit in DIGITS
}

/** `t` directly before a digit shows a number in Thai digits (section 18.8.30, format 60). */
private fun isBeforeThaiDigits(
    format: String,
    index: Int,
): Boolean {
    val digit = format.getOrNull(index + 1)
    return format[index].equals('t', ignoreCase = true) && digit != null && digit in DIGITS
}

private fun styles(part: ByteArray): Styles {
    val xml = XmlCursor(part)
    xml.root(MAIN, "styleSheet")
    val formats = HashMap<Int, String>()
    val cellFormats = mutableListOf<Int>()
    while (xml.nextChild()) {
        when {
            xml.at(MAIN, "numFmts") ->
                while (xml.nextChild()) {
                    val id = xml.attribute("numFmtId")
                    val code = xml.attribute("formatCode")
                    if (xml.at(MAIN, "numFmt") && id != null && code != null) {
                        formats[id.toInt()] = code
                    }
                    xml.skip()
                }
            xml.at(MAIN, "cellXfs") ->
                while (xml.nextChild()) {
                    if (xml.at(MAIN, "xf")) cellFormats += xml.attribute("numFmtId")?.toInt() ?: 0
                    xml.skip()
                }
            else -> xml.skip()
        }
    }
    return Styles(formats, cellFormats)
}

/**
 * The rows of a sheet. A row or a cell without a reference follows the one before it. Rows and
 * cells that do not follow each other from top to bottom and from left to right make the sheet
 * invalid: reading never goes back.
 */
private fun rows(part: ByteArray): Sequence<SheetRow> =
    sequence {
        val xml = XmlCursor(part)
        xml.root(MAIN, "worksheet")
        var last = 0
        while (xml.nextChild()) {
            if (!xml.at(MAIN, "sheetData")) {
                xml.skip()
                continue
            }
            while (xml.nextChild()) {
                if (!xml.at(MAIN, "row")) {
                    xml.skip()
                    continue
                }
                val number = xml.attribute("r")?.toInt() ?: (last + 1)
                if (number <= last || number > MAX_ROW) throw InvalidWorkbook()
                last = number
                yield(row(xml, number))
            }
        }
    }

private fun row(
    xml: XmlCursor,
    number: Int,
): SheetRow {
    val cells = mutableListOf<SheetCell>()
    val arrayFormulas = mutableListOf<ArrayFormula>()
    var last = -1
    while (xml.nextChild()) {
        if (!xml.at(MAIN, "c")) {
            xml.skip()
            continue
        }
        val column = xml.attribute("r")?.let(::column) ?: (last + 1)
        if (column <= last || column >= MAX_COLUMNS) throw InvalidWorkbook()
        last = column
        val type = xml.attribute("t")
        val style = xml.attribute("s")
        var hasFormula = false
        var value: String? = null
        var inline: String? = null
        while (xml.nextChild()) {
            when {
                xml.at(MAIN, "f") -> {
                    val kind = xml.attribute("t")
                    val range = xml.attribute("ref")
                    // The cells of a data table name the table, they have no formula of their own.
                    if (kind != "dataTable") hasFormula = true
                    if (kind == "array" && range != null) arrayFormulas += arrayFormula(range)
                    xml.skip()
                }
                xml.at(MAIN, "v") -> value = xml.text()
                xml.at(MAIN, "is") -> inline = richText(xml)
                else -> xml.skip()
            }
        }
        cells += SheetCell(column, type, style, hasFormula, value, inline)
    }
    return SheetRow(number, cells, arrayFormulas)
}

/** The range of an array formula: two corners like `E2:E3`, or one cell like `E2`. */
private fun arrayFormula(range: String): ArrayFormula {
    val corners = range.split(':', limit = 3)
    val rows = corners.map { it.dropWhile(::isColumnLetter).toInt() }
    if (corners.size > 2 || rows.any { it !in 1..MAX_ROW }) throw InvalidWorkbook()
    val columns = corners.map(::column)
    return ArrayFormula(columns.min()..columns.max(), rows.max())
}

/** The index of the column in a reference like `D2`, counted from 0. */
private fun column(reference: String): Int {
    val letters = reference.takeWhile(::isColumnLetter)
    if (letters.isEmpty() || letters.length > MAX_COLUMN_LETTERS) throw InvalidWorkbook()
    return letters.fold(0) { index, letter -> index * LETTERS + (letter - 'A' + 1) } - 1
}

private fun isColumnLetter(character: Char) = character in 'A'..'Z'
