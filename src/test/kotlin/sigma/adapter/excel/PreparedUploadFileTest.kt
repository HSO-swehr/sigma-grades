package sigma.adapter.excel

import com.sun.net.httpserver.HttpServer
import org.apache.poi.xssf.usermodel.XSSFWorkbookType
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.function.ThrowingSupplier
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import sigma.UPLOAD_HEADERS
import sigma.bewertungen
import sigma.domain.UploadFile
import sigma.domain.UploadFileError
import sigma.entry
import sigma.inlineCell
import sigma.rawXlsx
import sigma.unzip
import sigma.withEntries
import sigma.xlsx
import sigma.zip
import java.net.InetAddress
import java.net.InetSocketAddress
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList

private const val MB = 1024 * 1024
private const val SECRET = "Geheimname"
private const val SHEET = "xl/worksheets/sheet1.xml"
private const val STRINGS = "xl/sharedStrings.xml"
private const val WORKBOOK = "xl/workbook.xml"
private const val TYPES = "[Content_Types].xml"
private val ROW = listOf("100001", SECRET, "Müller", "1,3")
private val HEADER_CELLS = UPLOAD_HEADERS.joinToString("", transform = ::inlineCell)
private val HEADERS = "<row>$HEADER_CELLS</row>"
private const val ONE_ROW = "<row><c r=\"D2\" t=\"inlineStr\"><is><t>krank</t></is></c></row>"

/** Reading a prepared file may take this long, as in [PreparedExcelFileTest]. */
private const val SECONDS = 30L

/**
 * Prepared files for the reader of Bewertungen (user story U8, ADR 16). The function that opens
 * every Excel file has its tests in [PreparedExcelFileTest]. The tests here show that this reader
 * opens files with it, and that what it does with the cells itself costs no more than the file is
 * large. The files are built here, so the repository contains none of them.
 */
@Timeout(120)
class PreparedUploadFileTest {
    private val reader = ExcelUploadFileReader()
    private val file = bewertungen(ROW)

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

    // ---------- Texts to which many cells point ----------

    @Test
    fun `thousands of cells with the same long text are rejected`() {
        val long = "a".repeat(30_000)
        val file = bewertungen(*Array(2000) { listOf(long, long, long, long) })

        // The file stores the text once.
        assertThat(unzip(file).values.sumOf { it.size }).isLessThan(MB)
        assertThat(readInTime(file)).isEqualTo(UploadFileError.TooMuchText)
    }

    @Test
    fun `cells of the first row that point to one long text count for the limit`() {
        // Every cell would be normalized again, and the text has letters with separate accents.
        val more = "<c t=\"s\"><v>0</v></c>".repeat(16_384 - UPLOAD_HEADERS.size)
        val text = "a\u0308".repeat(1_200_000)
        val file =
            rawXlsx("<row>$HEADER_CELLS$more</row>$ONE_ROW", strings = "<si><t>$text</t></si>")

        assertThat(file.size).isLessThan(100_000)
        assertThat(readInTime(file)).isEqualTo(UploadFileError.TooMuchText)
    }

    @Test
    fun `rows of spaces count for the limit, although they are empty`() {
        val row = "<row>${"<c t=\"s\"><v>0</v></c>".repeat(4)}</row>"
        val spaces = " ".repeat(2_000_000)
        val file =
            rawXlsx(
                HEADERS + row.repeat(11_000),
                strings = "<si><t xml:space=\"preserve\">$spaces</t></si>",
            )

        assertThat(file.size).isLessThan(100_000)
        assertThat(readInTime(file)).isEqualTo(UploadFileError.TooMuchText)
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
    fun `names with thousands of accents are read as they are`() {
        // The reader hands the texts on. Whoever compares names limits their length first.
        val accents = "a" + "\u0308".repeat(15_000) + "\u0323".repeat(15_000)
        val name = "<c t=\"s\"><v>0</v></c>"
        val row = "<row><c><v>100001</v></c>$name$name<c><v>1.3</v></c></row>"
        val file = rawXlsx(HEADERS + row.repeat(15), strings = "<si><t>$accents</t></si>")

        assertThat(readInTime(file)).isNull()
    }

    // ---------- Cost of reading ----------

    @Test
    fun `thousands of array formulas with large ranges are read in time`() {
        // Each fills nearly the whole sheet, but none of the four columns.
        val formula = "<c><f t=\"array\" ref=\"E1:XFD1048576\"/><v>1</v></c>"
        val formulas =
            (3..86).joinToString("") {
                "<row r=\"$it\"><c r=\"E$it\"/>${formula.repeat(1000)}</row>"
            }
        val file = rawXlsx(HEADERS + ONE_ROW + formulas)

        assertThat(file.size).isLessThan(100_000)
        assertThat(unzip(file).values.sumOf { it.size }).isGreaterThan(4_000_000)
        assertThat(readInTime(file)).isNull()
    }

    @Test
    fun `an array formula over the four columns of the whole sheet is read in time`() {
        // Every row below has a formula without a value in all four columns.
        val formula = "<c r=\"A2\"><f t=\"array\" ref=\"A2:D1048576\"/><v>1</v></c>"
        val rows = (3..2100).joinToString("") { "<row r=\"$it\"/>" }
        val file = rawXlsx("$HEADERS<row r=\"2\">$formula</row>$rows")

        assertThat(readInTime(file)).isEqualTo(UploadFileError.TooManyRows)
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
            assertThat(readInTime(file)).isEqualTo(UploadFileError.NotXlsx)
        }
    }

    @Test
    fun `a large file that begins like an old Excel file is searched in time`() {
        val signature = listOf(0xD0, 0xCF, 0x11, 0xE0, 0xA1, 0xB1, 0x1A, 0xE1).map { it.toByte() }
        // Nearly the name of the encrypted part, again and again.
        val nearly = "EncryptedPackag".toByteArray(Charsets.UTF_16LE)
        val content = ByteArray(5 * MB) { nearly[it % nearly.size] }
        val old = signature.toByteArray() + content
        val encrypted = old + "EncryptedPackage".toByteArray(Charsets.UTF_16LE)

        assertThat(readInTime(old)).isEqualTo(UploadFileError.OldExcel)
        assertThat(readInTime(encrypted)).isEqualTo(UploadFileError.Encrypted)
    }

    // ---------- Zip bombs, macros and external content ----------

    @Test
    fun `an archive that unpacks to much more than allowed is rejected`() {
        val bomb = file.withEntries(SHEET to ByteArray(50 * MB))

        assertThat(bomb.size).isLessThan(100_000)
        assertThat(readInTime(bomb)).isEqualTo(UploadFileError.UnpackedTooLarge)
    }

    @Test
    fun `unpacking stops at the limit`() {
        // The compressed data ends in the middle. Whoever unpacks more than allowed fails there.
        val complete = zip(mapOf(SHEET to ByteArray(50 * MB)))
        val half = complete.copyOf(complete.size / 2)

        assertThat(readInTime(half)).isEqualTo(UploadFileError.UnpackedTooLarge)
    }

    @Test
    fun `a file with macros enabled is not read, and nothing of a part for macros is run`() {
        val enabled = xlsx(listOf(UPLOAD_HEADERS, ROW), type = XSSFWorkbookType.XLSM)
        val withPart =
            file.withEntries(
                "xl/vbaProject.bin" to "Sub Auto_Open()".toByteArray(),
                TYPES to
                    file
                        .entry(TYPES)
                        .replace(
                            "</Types>",
                            "<Default Extension=\"bin\" " +
                                "ContentType=\"application/vnd.ms-office.vbaProject\"/></Types>",
                        ).toByteArray(),
            )

        assertThat(read(enabled)).isEqualTo(UploadFileError.NotXlsx)
        assertThat(read(withPart)).isNull()
    }

    @Test
    fun `no part of a file can make the server fetch a document type or an entity`() {
        val needed = listOf(TYPES, "_rels/.rels", WORKBOOK, "xl/_rels/workbook.xml.rels", SHEET)
        assertThat(unzip(file).keys).containsAll(needed + STRINGS)

        (needed + STRINGS).forEach { part ->
            val external = "<!DOCTYPE x SYSTEM \"$url/dtd\">"
            val parameter = "<!DOCTYPE x [<!ENTITY % p SYSTEM \"$url/parameter\"> %p;]>"
            listOf(external, parameter).forEach { doctype ->
                val prepared = file.withEntries(part to withDoctype(file.entry(part), doctype))

                assertThat(read(prepared)).describedAs(part).isEqualTo(UploadFileError.NotXlsx)
            }
        }
        // An entity in the name of a student.
        val doctype = "<!DOCTYPE x [<!ENTITY e SYSTEM \"$url/entity\">]>"
        assertThat(file.entry(STRINGS)).contains("<t>$SECRET</t>")
        val strings =
            withDoctype(file.entry(STRINGS).replace("<t>$SECRET</t>", "<t>&e;</t>"), doctype)
        assertThat(read(file.withEntries(STRINGS to strings))).isEqualTo(UploadFileError.NotXlsx)

        assertThat(requests).isEmpty()
    }

    // ---------- Log ----------

    @Test
    @ExtendWith(OutputCaptureExtension::class)
    fun `the log names the class of an error and nothing from the file`(output: CapturedOutput) {
        // The parser names the element that is not closed.
        val files =
            listOf(
                file.withEntries(SHEET to "<worksheet><$SECRET></worksheet>".toByteArray()),
                file.withEntries(STRINGS to "<sst><$SECRET></sst>".toByteArray()),
                file.withEntries(WORKBOOK to "<workbook><$SECRET></workbook>".toByteArray()),
                zip(mapOf(SECRET to SECRET.toByteArray())),
                SECRET.toByteArray(),
            )

        files.forEach { assertThat(read(it)).isEqualTo(UploadFileError.NotXlsx) }
        // Files that are read, with and without errors in their rows.
        assertThat(read(file)).isNull()
        assertThat(read(bewertungen(listOf(SECRET, SECRET, SECRET, SECRET)))).isNull()
        assertThat(read(xlsx(listOf(listOf(SECRET), ROW)))).isNotNull()

        assertThat(output.all).contains("An Excel file could not be read: ")
        assertThat(output.all).doesNotContain(SECRET, "100001", "Müller")
    }

    private fun readInTime(file: ByteArray): UploadFileError? =
        assertTimeoutPreemptively(Duration.ofSeconds(SECONDS), ThrowingSupplier { read(file) })

    /** `null` if the file was read. */
    private fun read(file: ByteArray): UploadFileError? =
        when (val result = reader.read(file)) {
            is UploadFile.Rows -> null
            is UploadFile.Unreadable -> result.error
        }

    /** The document with the [doctype] after the declaration of XML. */
    private fun withDoctype(
        xml: String,
        doctype: String,
    ): ByteArray {
        val declaration = Regex("^<\\?xml[^>]*\\?>").find(xml)?.value.orEmpty()
        return (declaration + doctype + xml.removePrefix(declaration)).toByteArray()
    }
}
