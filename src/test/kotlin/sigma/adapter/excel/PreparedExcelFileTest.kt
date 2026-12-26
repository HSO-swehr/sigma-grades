package sigma.adapter.excel

import com.sun.net.httpserver.HttpServer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.function.ThrowingSupplier
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import sigma.IMPORT_HEADERS
import sigma.domain.ImportFile
import sigma.domain.ImportFileError
import sigma.entry
import sigma.importList
import sigma.inlineCell
import sigma.rawXlsx
import sigma.unzip
import sigma.withEntries
import sigma.xlsx
import sigma.zip
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private const val MB = 1024 * 1024
private const val SECRET = "Geheimname"
private const val SHEET = "xl/worksheets/sheet1.xml"
private const val STRINGS = "xl/sharedStrings.xml"
private const val WORKBOOK = "xl/workbook.xml"
private const val TYPES = "[Content_Types].xml"
private val ROW = listOf(null, "26.01.2027", "08:00", SECRET, "tfischer", "benotet", "AI-B")
private const val STYLES = "xl/styles.xml"
private val HEADER_CELLS = IMPORT_HEADERS.joinToString("", transform = ::inlineCell)
private val HEADERS = "<row>$HEADER_CELLS</row>"
private const val ONE_ROW = "<row><c r=\"D2\" t=\"inlineStr\"><is><t>x</t></is></c></row>"

/**
 * Reading a prepared file may take this long. With a library that builds the whole workbook, the
 * files below took minutes or hours, or they filled the memory.
 */
private const val SECONDS = 30L

/**
 * Files that somebody has prepared to do harm: zip bombs, files that are expensive to read, macros
 * and external content (architecture, section 8.6, and ADR 16). The files are built here, so the
 * repository contains none of them.
 */
@Timeout(120)
class PreparedExcelFileTest {
    private val reader = ExcelImportFileReader()
    private val list = importList(ROW)

    /** Whatever a file makes the reader fetch arrives here. */
    private val requests = CopyOnWriteArrayList<String>()
    private val server =
        HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
            createContext("/") { exchange ->
                requests += "${exchange.requestURI}"
                val answer = "<!ENTITY fetched \"fetched\">".toByteArray()
                exchange.sendResponseHeaders(200, answer.size.toLong())
                exchange.responseBody.use { it.write(answer) }
            }
            start()
        }
    private val url = "http://127.0.0.1:${server.address.port}"

    @AfterEach
    fun stop() = server.stop(0)

    // ---------- No Excel file ----------

    @Test
    fun `something that is no ZIP archive is no xlsx file`() {
        val oldExcel =
            listOf(0xD0, 0xCF, 0x11, 0xE0, 0xA1, 0xB1, 0x1A, 0xE1).map { it.toByte() } +
                List(600) { 0.toByte() }
        val files =
            listOf(
                ByteArray(0),
                "ID;Datum;Beginn;Namen;Prüfer*innen;Art;Studiengänge\n".toByteArray(),
                // The beginning of an `.xls` file and of a file with a password.
                oldExcel.toByteArray(),
                // The beginning of an archive without the rest.
                list.copyOf(100),
                list.copyOf(list.size / 2),
            )

        files.forEach { assertThat(read(it)).isEqualTo(ImportFileError.NotXlsx) }
    }

    @Test
    fun `a ZIP archive that is no workbook is no xlsx file`() {
        val files =
            listOf(
                zip(mapOf("liste.txt" to "Datum".toByteArray())),
                zip(mapOf(TYPES to "<Types/>".toByteArray())),
                zip(unzip(list) - WORKBOOK),
                zip(unzip(list) - TYPES),
                zip(unzip(list) - "_rels/.rels"),
                list.withEntries(SHEET to "<worksheet".toByteArray()),
                list.withEntries(WORKBOOK to "no XML".toByteArray()),
            )

        files.forEach { assertThat(read(it)).isEqualTo(ImportFileError.NotXlsx) }
    }

    @Test
    fun `an archive with two entries for the same part is no xlsx file`() {
        // The names of parts do not depend on upper and lower case.
        val twice = zip(unzip(list) + ("XL/Workbook.xml" to unzip(list).getValue(WORKBOOK)))

        assertThat(read(twice)).isEqualTo(ImportFileError.NotXlsx)
    }

    // ---------- Zip bombs ----------

    @Test
    fun `an archive that unpacks to much more than allowed is rejected`() {
        val bomb = list.withEntries(SHEET to ByteArray(50 * MB))

        assertThat(bomb.size).isLessThan(100_000)
        assertThat(read(bomb)).isEqualTo(ImportFileError.UnpackedTooLarge)
    }

    /**
     * The compressed data ends in the middle. Whoever unpacks more than allowed reaches that place
     * and fails, so the result shows that unpacking has stopped before.
     */
    @Test
    fun `unpacking stops at the limit`() {
        val complete = zip(mapOf(SHEET to ByteArray(50 * MB)))
        val half = complete.copyOf(complete.size / 2)

        assertThat(unzipOrNull(half)).isNull()
        assertThat(read(half)).isEqualTo(ImportFileError.UnpackedTooLarge)
    }

    @Test
    fun `several entries count together, and so do their names`() {
        val parts = (1..5).associate { "teil$it.bin" to ByteArray(MB) }
        val longNames = (1..100).associate { "$it".padStart(50_000, 'n') to ByteArray(0) }

        assertThat(read(zip(unzip(list) + parts))).isEqualTo(ImportFileError.UnpackedTooLarge)
        assertThat(read(zip(unzip(list) + longNames))).isEqualTo(ImportFileError.UnpackedTooLarge)
    }

    @Test
    fun `an archive with too many entries is rejected`() {
        val entries = unzip(list)
        val allowed = (entries.size until 1000).associate { "leer$it.xml" to ByteArray(0) }

        assertThat(read(zip(entries + allowed))).isNull()
        assertThat(read(zip(entries + allowed + ("einer-mehr.xml" to ByteArray(0)))))
            .isEqualTo(ImportFileError.UnpackedTooLarge)
    }

    @Test
    fun `exactly four megabytes are read, one byte more is rejected`() {
        val name = "fuellung.xml"
        val used = unzip(list).entries.sumOf { it.key.toByteArray().size + it.value.size }
        val padding = 4 * MB - used - name.length

        assertThat(read(list.withEntries(name to ByteArray(padding)))).isNull()
        assertThat(read(list.withEntries(name to ByteArray(padding + 1))))
            .isEqualTo(ImportFileError.UnpackedTooLarge)
    }

    @Test
    fun `an entry that is stored without compression counts like every other`() {
        val stored =
            ByteArrayOutputStream()
                .also { output ->
                    ZipOutputStream(output).use { zip ->
                        zip.setLevel(0)
                        zip.putNextEntry(ZipEntry(SHEET))
                        zip.write(ByteArray(4 * MB + 1))
                        zip.closeEntry()
                    }
                }.toByteArray()

        assertThat(read(stored)).isEqualTo(ImportFileError.UnpackedTooLarge)
    }

    @Test
    fun `thousands of cells with the same long text are rejected`() {
        val long = "a".repeat(30_000)
        val file = importList(*Array(2000) { listOf(null, null, null, long) })

        // The file stores the text once.
        assertThat(unzip(file).values.sumOf { it.size }).isLessThan(MB)
        assertThat(read(file)).isEqualTo(ImportFileError.TooMuchText)
    }

    // ---------- Cost of reading ----------

    @Test
    fun `definitions of columns that overlap cost nothing`() {
        // A library that splits such ranges needed more memory for 300 of them than a server has.
        val cols = (1..5000).joinToString("") { "<col min=\"1\" max=\"$it\"/>" }
        val file = rawXlsx(HEADERS + ONE_ROW, beforeData = "<cols>$cols</cols>")

        assertThat(file.size).isLessThan(100_000)
        assertThat(readInTime(file)).isNull()
    }

    @Test
    fun `a workbook that names its sheet thousands of times reads it once`() {
        val sheet = "<sheet name=\"T\" sheetId=\"1\" r:id=\"rId1\"/>"
        // 500,000 empty cells.
        val empty = "<row>${"<c/>".repeat(10_000)}</row>".repeat(50)
        val file = rawXlsx(HEADERS + ONE_ROW + empty, sheets = sheet.repeat(50_000))

        assertThat(file.size).isLessThan(100_000)
        assertThat(unzip(file).values.sumOf { it.size }).isGreaterThan(4_000_000)
        assertThat(readInTime(file)).isNull()
    }

    @Test
    fun `cells of the first row that point to one long text count for the limit`() {
        // Every cell would be normalized again, and the text has letters with separate accents.
        val more = "<c t=\"s\"><v>0</v></c>".repeat(16_384 - IMPORT_HEADERS.size)
        val text = "a\u0308".repeat(1_200_000)
        val file =
            rawXlsx("<row>$HEADER_CELLS$more</row>$ONE_ROW", strings = "<si><t>$text</t></si>")

        assertThat(file.size).isLessThan(100_000)
        assertThat(readInTime(file)).isEqualTo(ImportFileError.TooMuchText)
    }

    @Test
    fun `rows of spaces count for the limit, although they are empty`() {
        val row = "<row>${"<c t=\"s\"><v>0</v></c>".repeat(7)}</row>"
        val spaces = " ".repeat(2_000_000)
        val file =
            rawXlsx(
                HEADERS + row.repeat(11_000),
                strings = "<si><t xml:space=\"preserve\">$spaces</t></si>",
            )

        assertThat(file.size).isLessThan(100_000)
        assertThat(readInTime(file)).isEqualTo(ImportFileError.TooMuchText)
    }

    @Test
    fun `a long text in the first row is not normalized`() {
        // Sorting the accents of one letter takes minutes: first those above it, then those below.
        val accents = "a" + "\u0308".repeat(450_000) + "\u0323".repeat(450_000)
        val file = rawXlsx("<row>$HEADER_CELLS${inlineCell(accents)}</row>$ONE_ROW")

        assertThat(file.size).isLessThan(100_000)
        assertThat(readInTime(file)).isNull()
    }

    @Test
    fun `thousands of array formulas with large ranges are read in time`() {
        // Each fills nearly the whole sheet, but none of the seven columns.
        val formula = "<c><f t=\"array\" ref=\"H1:XFD1048576\"/><v>1</v></c>"
        val formulas =
            (3..86).joinToString("") {
                "<row r=\"$it\"><c r=\"H$it\"/>${formula.repeat(1000)}</row>"
            }
        val file = rawXlsx(HEADERS + ONE_ROW + formulas)

        assertThat(file.size).isLessThan(100_000)
        assertThat(unzip(file).values.sumOf { it.size }).isGreaterThan(4_000_000)
        assertThat(readInTime(file)).isNull()
    }

    @Test
    fun `XML that is nested deeply makes a file unreadable`() {
        val deep = "<a>".repeat(200_000) + "</a>".repeat(200_000)
        val files =
            listOf(
                rawXlsx(HEADERS + ONE_ROW, beforeData = deep),
                rawXlsx(HEADERS + ONE_ROW + "<row><c><is>$deep</is></c></row>"),
                rawXlsx(HEADERS + ONE_ROW, strings = "<si>$deep</si>"),
                rawXlsx(HEADERS + ONE_ROW, sheets = deep),
            )

        files.forEach { file ->
            assertThat(file.size).isLessThan(100_000)
            assertThat(readInTime(file)).isEqualTo(ImportFileError.NotXlsx)
        }
    }

    @Test
    fun `parts with as many entries as fit are read in time`() {
        val package2006 = "http://schemas.openxmlformats.org/package/2006"
        val small = rawXlsx(HEADERS + ONE_ROW)
        val types =
            small.entry(TYPES).replace(
                "</Types>",
                (1..12_000).joinToString("") {
                    "<Override PartName=\"/xl/teil$it.xml\" ContentType=\"text/xml\"/>"
                } + "</Types>",
            )
        val relationships =
            "<Relationships xmlns=\"$package2006/relationships\">" +
                (1..10_000).joinToString("") {
                    "<Relationship Id=\"rId9$it\" Type=\"http://sigma.invalid/teil\" " +
                        "Target=\"teil$it.xml\"/>"
                } +
                small.entry("xl/_rels/workbook.xml.rels").substringAfter(">")
        // 4002 cells with a format of their own, each as long as Excel allows.
        val formats = List(4002) { "m".repeat(245) + "X" + (100_000 + it) }
        val dates =
            (0 until 2001).joinToString("") {
                "<row><c r=\"B${it + 2}\" s=\"${2 * it}\"><v>46413</v></c>" +
                    "<c r=\"C${it + 2}\" s=\"${2 * it + 1}\"><v>0.5</v></c></row>"
            }
        val file =
            rawXlsx(HEADERS + dates, strings = "<si/>".repeat(150_000), styles = formats)
                .withEntries(
                    TYPES to types.toByteArray(),
                    "xl/_rels/workbook.xml.rels" to relationships.toByteArray(),
                )

        assertThat(unzip(file).values.sumOf { it.size }).isGreaterThan(3_500_000)
        assertThat(readInTime(file)).isEqualTo(ImportFileError.TooManyRows)
    }

    // ---------- Macros ----------

    @Test
    fun `a workbook with a part for macros is read, and nothing of it is run`() {
        val file =
            list.withEntries(
                "xl/vbaProject.bin" to "Sub Auto_Open()".toByteArray(),
                TYPES to
                    list
                        .entry(TYPES)
                        .replace(
                            "</Types>",
                            "<Default Extension=\"bin\" " +
                                "ContentType=\"application/vnd.ms-office.vbaProject\"/></Types>",
                        ).toByteArray(),
                "xl/_rels/workbook.xml.rels" to
                    list
                        .entry("xl/_rels/workbook.xml.rels")
                        .replace(
                            "</Relationships>",
                            "<Relationship Id=\"rId99\" Target=\"vbaProject.bin\" Type=\"" +
                                "http://schemas.microsoft.com/office/2006/relationships/" +
                                "vbaProject\"/></Relationships>",
                        ).toByteArray(),
            )

        assertThat(read(file)).isNull()
    }

    // ---------- External content ----------

    @Test
    fun `no part of a file can make the server fetch a document type`() {
        val parts = unzip(list).keys.filter { it.endsWith(".xml") || it.endsWith(".rels") }
        // What reading a list needs. The other parts are never opened.
        val needed =
            listOf(TYPES, "_rels/.rels", WORKBOOK, "xl/_rels/workbook.xml.rels", SHEET, STRINGS) +
                "xl/styles.xml"
        assertThat(parts).containsAll(needed).hasSizeGreaterThan(needed.size)

        parts.forEach { part ->
            val external = "<!DOCTYPE x SYSTEM \"$url/dtd\">"
            val parameter = "<!DOCTYPE x [<!ENTITY % p SYSTEM \"$url/parameter\"> %p;]>"
            listOf(external, parameter).forEach { doctype ->
                val file = list.withEntries(part to withDoctype(list.entry(part), doctype))

                val error = read(file)

                if (part in needed) {
                    assertThat(error).describedAs(part).isEqualTo(ImportFileError.NotXlsx)
                }
            }
        }

        assertThat(requests).isEmpty()
    }

    @Test
    fun `an external entity in a text is not fetched`() {
        val doctype = "<!DOCTYPE x [<!ENTITY e SYSTEM \"$url/entity\">]>"
        assertThat(list.entry(STRINGS)).contains("<t>$SECRET</t>")
        val inStrings =
            withDoctype(list.entry(STRINGS).replace("<t>$SECRET</t>", "<t>&e;</t>"), doctype)
        val cell = Regex("<c r=\"D2\"[^>]*><v>[0-9]+</v></c>")
        assertThat(cell.findAll(list.entry(SHEET)).toList()).hasSize(1)
        val inline = "<c r=\"D2\" t=\"inlineStr\"><is><t>&e;</t></is></c>"
        val inSheet = withDoctype(list.entry(SHEET).replace(cell, inline), doctype)
        val name = "<sheet name=\"Tabelle1\""
        assertThat(list.entry(WORKBOOK)).contains(name)
        val inWorkbook =
            withDoctype(list.entry(WORKBOOK).replace("<sheets>", "&e;<sheets>"), doctype)

        listOf(STRINGS to inStrings, SHEET to inSheet, WORKBOOK to inWorkbook).forEach {
            assertThat(read(list.withEntries(it))).isEqualTo(ImportFileError.NotXlsx)
        }

        assertThat(requests).isEmpty()
    }

    @Test
    fun `entities that expand to a huge text are rejected at once`() {
        val entities =
            (1..9).joinToString("") { "<!ENTITY e$it \"${"&e${it - 1};".repeat(10)}\">" }
        val doctype = "<!DOCTYPE x [<!ENTITY e0 \"${"a".repeat(100)}\">$entities]>"
        val strings =
            withDoctype(list.entry(STRINGS).replace("<t>$SECRET</t>", "<t>&e9;</t>"), doctype)

        assertThat(read(list.withEntries(STRINGS to strings))).isEqualTo(ImportFileError.NotXlsx)
    }

    @Test
    fun `a harmless document type makes a file unreadable as well`() {
        val doctype = "<!DOCTYPE sst [<!ENTITY e \"Algebra\">]>"
        val strings = withDoctype(list.entry(STRINGS), doctype)

        assertThat(read(list.withEntries(STRINGS to strings))).isEqualTo(ImportFileError.NotXlsx)
    }

    @Test
    fun `a link to another workbook gives the value that was calculated last`() {
        val other = "$url/andere.xlsx"
        val file =
            xlsx(listOf(IMPORT_HEADERS, ROW)) { workbook ->
                xlsx(listOf(listOf("unbenotet"))) { linked ->
                    workbook.linkExternalWorkbook(other, linked)
                }
                val cell = workbook.getSheetAt(0).getRow(1).getCell(5)
                cell.cellFormula = "'[$other]Tabelle1'!A1"
                cell.setCellValue("benotet")
            }
        assertThat(file.entry("xl/externalLinks/_rels/externalLink1.xml.rels"))
            .contains("Target=\"$other\"", "TargetMode=\"External\"")
        assertThat(file.entry(SHEET)).contains("<f>'[$other]Tabelle1'!A1</f><v>benotet</v>")

        val result = reader.read(file)

        assertThat((result as ImportFile.Rows).rows.single().art).isEqualTo("benotet")
        assertThat(requests).isEmpty()
    }

    @Test
    fun `external targets of relationships are not fetched`() {
        val office = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
        val types = listOf("image", "hyperlink", "oleObject", "externalLinkPath", "styles")
        val relationships =
            types.mapIndexed { i, type ->
                "<Relationship Id=\"rId9$i\" Target=\"$url/$type\" TargetMode=\"External\" " +
                    "Type=\"$office/$type\"/>"
            }
        val workbookRels = "xl/_rels/workbook.xml.rels"
        val file =
            list.withEntries(
                workbookRels to
                    list
                        .entry(workbookRels)
                        .replace(
                            "</Relationships>",
                            relationships.joinToString("") + "</Relationships>",
                        ).toByteArray(),
                "xl/worksheets/_rels/sheet1.xml.rels" to
                    (
                        "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/" +
                            "relationships\">${relationships.joinToString("")}</Relationships>"
                    ).toByteArray(),
            )

        reader.read(file)

        assertThat(requests).isEmpty()
    }

    // ---------- Log ----------

    @Test
    @ExtendWith(OutputCaptureExtension::class)
    fun `the log names the class of an error and nothing from the file`(output: CapturedOutput) {
        // The parser names the element that is not closed.
        val files =
            listOf(
                list.withEntries(SHEET to "<worksheet><$SECRET></worksheet>".toByteArray()),
                list.withEntries(STRINGS to "<sst><$SECRET></sst>".toByteArray()),
                list.withEntries(WORKBOOK to "<workbook><$SECRET></workbook>".toByteArray()),
                list.withEntries(TYPES to "<Types><$SECRET></Types>".toByteArray()),
                zip(mapOf(SECRET to SECRET.toByteArray())),
                SECRET.toByteArray(),
            )

        files.forEach { assertThat(read(it)).isEqualTo(ImportFileError.NotXlsx) }

        assertThat(output.all).contains("An Excel file could not be read: ")
        assertThat(output.all).doesNotContain(SECRET, "tfischer")
        // One line per file that the library has rejected, with the class only.
        val lines = output.all.lines().filter { "sigma.adapter.excel" in it }
        assertThat(lines).isNotEmpty().allSatisfy {
            assertThat(it).matches(
                ".* INFO +sigma\\.adapter\\.excel\\.Workbooks: " +
                    "An Excel file could not be read: [A-Za-z0-9_.$]+",
            )
        }
    }

    private fun readInTime(file: ByteArray): ImportFileError? =
        assertTimeoutPreemptively(Duration.ofSeconds(SECONDS), ThrowingSupplier { read(file) })

    /** `null` if the file was read. */
    private fun read(file: ByteArray): ImportFileError? =
        when (val result = reader.read(file)) {
            is ImportFile.Rows -> null
            is ImportFile.Unreadable -> result.error
        }

    /** The document with the [doctype] after the declaration of XML. */
    private fun withDoctype(
        xml: String,
        doctype: String,
    ): ByteArray {
        val declaration = Regex("^<\\?xml[^>]*\\?>").find(xml)?.value.orEmpty()
        return (declaration + doctype + xml.removePrefix(declaration)).toByteArray()
    }

    private fun unzipOrNull(archive: ByteArray): Map<String, ByteArray>? =
        try {
            unzip(archive)
        } catch (_: java.io.IOException) {
            null
        }
}
