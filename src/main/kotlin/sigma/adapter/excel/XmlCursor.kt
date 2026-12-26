package sigma.adapter.excel

import java.io.ByteArrayInputStream
import javax.xml.XMLConstants
import javax.xml.stream.XMLInputFactory
import javax.xml.stream.XMLStreamConstants
import javax.xml.stream.XMLStreamException
import javax.xml.stream.XMLStreamReader

/** A file that is a ZIP archive, but no workbook that can be read. */
internal class InvalidWorkbook : RuntimeException()

/**
 * Reads one XML part of a workbook from the front to the back, element by element. Nothing is kept
 * as a tree, so reading costs as much as the part is long, whatever it contains.
 *
 * A document type makes the part invalid. So there are no entities, and nothing is fetched.
 *
 * After [nextChild] has found an element, exactly one of these reads it to its end: [skip], [text],
 * or a loop over [nextChild] until that returns `false`.
 */
internal class XmlCursor(
    content: ByteArray,
) {
    private val reader: XMLStreamReader =
        factory().createXMLStreamReader(ByteArrayInputStream(content))

    /** Moves to the root element, which must have this name. */
    fun root(
        namespace: String,
        name: String,
    ) {
        while (true) {
            when (next()) {
                XMLStreamConstants.START_ELEMENT -> {
                    if (!at(namespace, name)) throw InvalidWorkbook()
                    return
                }
                XMLStreamConstants.END_DOCUMENT -> throw InvalidWorkbook()
            }
        }
    }

    /** Moves to the next child of the element that is being read. `false` if it has no more. */
    fun nextChild(): Boolean {
        while (true) {
            when (next()) {
                XMLStreamConstants.START_ELEMENT -> return true
                XMLStreamConstants.END_ELEMENT, XMLStreamConstants.END_DOCUMENT -> return false
            }
        }
    }

    /** Whether the element at the cursor has this name. */
    fun at(
        namespace: String,
        name: String,
    ): Boolean = reader.localName == name && reader.namespaceURI == namespace

    /** The attribute of the element at the cursor, by default one without a namespace. */
    fun attribute(
        name: String,
        namespace: String = "",
    ): String? {
        for (i in 0 until reader.attributeCount) {
            val found =
                reader.getAttributeLocalName(i) == name &&
                    reader.getAttributeNamespace(i).orEmpty() == namespace
            if (found) return reader.getAttributeValue(i)
        }
        return null
    }

    /** Passes the element at the cursor with everything in it. */
    fun skip() {
        var open = 1
        while (open > 0) {
            when (next()) {
                XMLStreamConstants.START_ELEMENT -> open++
                XMLStreamConstants.END_ELEMENT -> open--
                XMLStreamConstants.END_DOCUMENT -> throw InvalidWorkbook()
            }
        }
    }

    /** The text of the element at the cursor, which must not contain other elements. */
    fun text(): String {
        val text = StringBuilder()
        while (true) {
            when (next()) {
                XMLStreamConstants.CHARACTERS, XMLStreamConstants.CDATA, XMLStreamConstants.SPACE ->
                    text.append(reader.textCharacters, reader.textStart, reader.textLength)
                XMLStreamConstants.START_ELEMENT, XMLStreamConstants.END_DOCUMENT ->
                    throw InvalidWorkbook()
                XMLStreamConstants.END_ELEMENT -> return text.toString()
            }
        }
    }

    private fun next(): Int {
        val event = reader.next()
        val forbidden =
            event == XMLStreamConstants.DTD || event == XMLStreamConstants.ENTITY_REFERENCE
        if (forbidden) throw InvalidWorkbook()
        return event
    }
}

/**
 * The parser of the JDK, not one that happens to be on the classpath. It processes no document
 * type and fetches nothing. A factory is not made for several threads, so every part gets its own.
 *
 * The parser counts every `&amp;`, `&lt;`, `&gt;`, `&quot;` and `&apos;` as an entity of one
 * character, and on its own it allows a part 100,000 of them. A part may have as many as fit: each
 * takes at least four bytes, so a part within [MAX_UNPACKED_BYTES] never reaches that number.
 * There are no other entities without a document type.
 */
private fun factory(): XMLInputFactory =
    XMLInputFactory.newDefaultFactory().apply {
        setProperty(XMLInputFactory.IS_NAMESPACE_AWARE, true)
        setProperty(XMLInputFactory.SUPPORT_DTD, false)
        setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false)
        setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "")
        setProperty("jdk.xml.maxGeneralEntitySizeLimit", MAX_UNPACKED_BYTES)
        setProperty("jdk.xml.totalEntitySizeLimit", MAX_UNPACKED_BYTES)
        setXMLResolver { _, _, _, _ -> throw XMLStreamException() }
    }
