package sigma.adapter.web

import jakarta.servlet.http.HttpServletRequest
import org.springframework.web.multipart.MultipartRequest
import org.springframework.web.util.WebUtils
import tools.jackson.databind.JsonNode
import tools.jackson.module.kotlin.jacksonMapperBuilder

/**
 * The largest field with a preview that a form may have. It must stay below the limits for a file
 * and for a request in application.yaml, which also hold for this field.
 */
private const val MAX_FIELD_BYTES = 4 * 1024 * 1024

private val mapper = jacksonMapperBuilder().build()

/** A preview as JSON in one hidden field of its form (ADR 11). */
object FormJson {
    /** Returns `null` if the [value] is too large for a form. Then its preview must not appear. */
    fun write(value: Any): String? {
        // One line, because a browser would change line breaks while sending the form.
        val json = mapper.writeValueAsString(value)
        return json.takeIf { it.toByteArray().size <= MAX_FIELD_BYTES }
    }

    /**
     * Reads what [write] has written for a value of the [type] and lets [convert] make something
     * of it. Returns `null` for everything else, also for a text with further fields or other
     * types, and if [convert] fails. Nothing of the field is logged, it contains names.
     *
     * Jackson accepts `null` inside a list, although the type excludes it. [convert] fails for it
     * as soon as it uses the entry.
     */
    fun <T : Any, R : Any> read(
        json: String?,
        type: Class<T>,
        convert: (T) -> R,
    ): R? =
        try {
            val tree = mapper.readTree(json.orEmpty())
            val value = mapper.treeToValue(tree, type)
            // Jackson converts some wrong types silently, for example numbers into texts.
            check(mapper.valueToTree<JsonNode>(value) == tree) { "The format differs" }
            convert(value)
        } catch (_: Exception) {
            // Without the cause, because its message can contain the field.
            null
        }
}

/** What a page says if its form was sent without a file. */
const val NO_FILE = "Bitte wählen Sie eine Datei aus."

/** What a page says about a preview that [FormJson.read] or the confirmation did not accept. */
const val INVALID_PREVIEW =
    "Die Vorschau ließ sich nicht lesen. Bitte laden Sie die Datei noch einmal hoch."

/** The content of the file in the field `datei`, or `null` if there is none. */
val HttpServletRequest.uploadedFile: ByteArray?
    get() =
        WebUtils
            .getNativeRequest(this, MultipartRequest::class.java)
            ?.getFile("datei")
            // A form without a chosen file sends an empty one.
            ?.takeUnless { it.isEmpty }
            ?.bytes
