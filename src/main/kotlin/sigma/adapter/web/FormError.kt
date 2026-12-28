package sigma.adapter.web

/** An error of a form. A list at the top of the page and the field itself show it. */
interface FormError {
    /** The ID of the element to which it belongs. */
    val field: String

    val text: String

    /** Leads to what the error is about, if the Benutzer can do something there. */
    val link: ErrorLink?
}

class ErrorLink(
    val text: String,
    val url: String,
)
