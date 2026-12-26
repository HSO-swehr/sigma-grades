package sigma.ports

import sigma.domain.ImportFile

/** Reads a list of Pruefungsbloecke from an Excel file. Knows no rules of Pruefungsbloecke. */
interface ImportFileReader {
    /** The [file] is the content of an upload. A prepared file does no harm and is unreadable. */
    fun read(file: ByteArray): ImportFile
}
