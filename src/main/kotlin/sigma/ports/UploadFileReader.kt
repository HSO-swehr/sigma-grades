package sigma.ports

import sigma.domain.UploadFile

/** Reads the Bewertungen of an uploaded Excel file. Knows no rules of Bewertungen. */
interface UploadFileReader {
    /** The [file] is the content of an upload. A prepared file does no harm and is unreadable. */
    fun read(file: ByteArray): UploadFile
}
