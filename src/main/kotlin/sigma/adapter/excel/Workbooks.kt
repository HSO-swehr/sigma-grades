package sigma.adapter.excel

import org.apache.poi.openxml4j.opc.OPCPackage
import org.apache.poi.openxml4j.opc.PackageRelationshipTypes
import org.apache.poi.xssf.usermodel.XSSFRelation
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.slf4j.LoggerFactory
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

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
 * so that a prepared file does no harm (architecture, section 8.6):
 *
 * - **Zip bomb:** the archive is unpacked here, and never beyond the limit. The library gets a
 *   copy of exactly the bytes that were counted, without compression. So it cannot unpack more,
 *   whatever the archive claims about itself.
 * - **Macros:** only the content type of an `.xlsx` workbook is accepted, not that of a file with
 *   macros enabled. Nothing in a file is ever executed.
 * - **External content:** nothing is fetched. Links to other workbooks are not followed, and the
 *   XML parsers of the library accept no document type, so there are no entities.
 *
 * Whatever goes wrong while reading makes the file unreadable. The log only names the class of the
 * exception, because its message can quote the content of the file.
 */
internal fun <T> readWorkbook(
    file: ByteArray,
    read: (XSSFWorkbook) -> T,
): OpenedWorkbook<T> =
    try {
        when (val copy = unpack(file)) {
            is Unpacked.Copy -> open(copy.archive, read)
            Unpacked.NoArchive -> OpenedWorkbook.NotXlsx
            Unpacked.TooLarge -> OpenedWorkbook.TooLarge
        }
    } catch (e: Exception) {
        unreadable(e)
    } catch (e: StackOverflowError) {
        // XML that is nested too deeply.
        unreadable(e)
    }

private fun unreadable(e: Throwable): OpenedWorkbook.NotXlsx {
    log.info("An Excel file could not be read: {}", e.javaClass.name)
    return OpenedWorkbook.NotXlsx
}

private sealed interface Unpacked {
    /** A ZIP archive with the same entries, stored without compression. */
    class Copy(
        val archive: ByteArray,
    ) : Unpacked

    data object NoArchive : Unpacked

    data object TooLarge : Unpacked
}

/** Counts the names and the unpacked content of all entries, and stops at the limit. */
private fun unpack(file: ByteArray): Unpacked {
    val archive = ByteArrayOutputStream()
    var entries = 0
    var remaining = MAX_UNPACKED_BYTES
    ZipOutputStream(archive).use { copy ->
        ZipInputStream(ByteArrayInputStream(file)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entries++
                remaining -= entry.name.toByteArray().size
                if (entries > MAX_ENTRIES || remaining < 0) return Unpacked.TooLarge
                // One byte more than allowed shows that there is more.
                val content = zip.readNBytes(remaining + 1)
                remaining -= content.size
                if (remaining < 0) return Unpacked.TooLarge
                if (!entry.isDirectory) copy.store(entry.name, content)
            }
        }
    }
    // Something that is no ZIP archive has no entries.
    return if (entries == 0) Unpacked.NoArchive else Unpacked.Copy(archive.toByteArray())
}

private fun ZipOutputStream.store(
    name: String,
    content: ByteArray,
) {
    val entry =
        ZipEntry(name).apply {
            method = ZipEntry.STORED
            size = content.size.toLong()
            compressedSize = content.size.toLong()
            crc = CRC32().apply { update(content) }.value
        }
    putNextEntry(entry)
    write(content)
    closeEntry()
}

private fun <T> open(
    archive: ByteArray,
    read: (XSSFWorkbook) -> T,
): OpenedWorkbook<T> {
    val opcPackage = OPCPackage.open(ByteArrayInputStream(archive))
    try {
        if (!isXlsx(opcPackage)) return OpenedWorkbook.NotXlsx
        return OpenedWorkbook.Read(read(XSSFWorkbook(opcPackage)))
    } finally {
        // Closes it without saving anything.
        opcPackage.revert()
    }
}

/** The content type of the main part says what a file is, not its name. */
private fun isXlsx(opcPackage: OPCPackage): Boolean {
    val main = opcPackage.getRelationshipsByType(PackageRelationshipTypes.CORE_DOCUMENT)
    if (main.size() != 1) return false
    val part = opcPackage.getPart(main.getRelationship(0))
    return part?.contentType == XSSFRelation.WORKBOOK.contentType
}
