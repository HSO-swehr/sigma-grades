package sigma.adapter.web

import sigma.application.BegruendungError
import sigma.application.MAX_BEGRUENDUNG_LENGTH

/** What the forms say about a wrong Begruendung. */
val BegruendungError.text: String
    get() =
        when (this) {
            BegruendungError.MISSING -> "Begründung: Bitte geben Sie eine Begründung ein."
            BegruendungError.INVISIBLE_CHARACTERS ->
                "Begründung: Der Text enthält unsichtbare Zeichen. Bitte entfernen Sie sie, oder " +
                    "tippen Sie ihn neu ein."
            BegruendungError.TOO_LONG ->
                "Begründung: Der Text hat mehr als $MAX_BEGRUENDUNG_LENGTH Zeichen. Bitte kürzen " +
                    "Sie ihn."
        }

/** An error of a form that only asks for a Begruendung. */
class BegruendungFieldError(
    error: BegruendungError,
) : FormError {
    override val field: String = "begruendung"
    override val text: String = error.text
    override val link: ErrorLink? = null
}
