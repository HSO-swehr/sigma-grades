package sigma.adapter.web

import org.springframework.util.MultiValueMap
import sigma.application.KorrekturAnsicht
import sigma.application.KorrekturError
import sigma.application.KorrekturRefusal
import sigma.application.KorrekturResult
import sigma.application.KorrigierbareBewertung
import sigma.application.MAX_BEGRUENDUNG_LENGTH
import sigma.application.MAX_MATRIKELNUMMER_DIGITS
import sigma.domain.Bewertung
import sigma.domain.EventNr
import sigma.domain.Matrikelnummer
import sigma.domain.PruefungsblockId

/** The address of the page that changes the Bewertung whose last event has the number [nr]. */
fun PruefungsblockId.changeBewertungUrl(nr: EventNr): String = "$url/bewertung/$nr/aendern"

/** The address of the page that deletes the Bewertung whose last event has the number [nr]. */
fun PruefungsblockId.deleteBewertungUrl(nr: EventNr): String = "$url/bewertung/$nr/loeschen"

/** The field of the form for deleting that says what its page has announced. */
const val ENDS_ABSCHLUSS = "beendetAbschluss"

/** The submitted form of a Korrektur (user story U15) exactly as entered. */
class KorrekturForm(
    private val parameters: MultiValueMap<String, String>,
) {
    val matrikelnummer = value("matrikelnummer")

    /** The notation of the chosen Bewertung. */
    val bewertung = value("bewertung")
    val begruendung = value("begruendung")

    /** Only the form for deleting sends it. */
    val endsAbschluss = value(ENDS_ABSCHLUSS) == "ja"

    /** The Matrikelnummer of a stored Bewertung, which the form has as a hidden field. */
    val storedMatrikelnummer: Matrikelnummer? = Matrikelnummer.of(matrikelnummer)

    /** Only a value that the form offers, in exactly its notation. */
    val chosenBewertung: Bewertung? = Bewertung.entries.find { it.notation == bewertung }

    private fun value(name: String): String = parameters.getFirst(name).orEmpty()
}

/**
 * What the pages show that change and delete a Bewertung. After a refused request it contains the
 * [form] and the [refused] result.
 */
class KorrekturView(
    val ansicht: KorrekturAnsicht,
    form: KorrekturForm? = null,
    refused: KorrekturResult.NotSaved? = null,
) {
    val refusal: KorrekturRefusal? = refused?.refusal

    /** The Bewertung, if it can be corrected now. */
    val correctable: KorrigierbareBewertung? =
        ansicht.bewertung.takeIf { ansicht.target.abgeschlossen }

    /** Whoever has not seen the current value has to choose the new one again. */
    val chosen: String = form?.bewertung?.takeIf { refusal == KorrekturRefusal.INPUT }.orEmpty()

    /** Stays after every refusal. */
    val begruendung: String = form?.begruendung.orEmpty()

    val errors: List<KorrekturFieldError> =
        refused
            ?.errors
            .orEmpty()
            .sorted()
            .map { KorrekturFieldError(it, "Neue Bewertung") }
}

/** An error of the form for a Korrektur. The field for the Bewertung has the label [bewertung]. */
class KorrekturFieldError(
    error: KorrekturError,
    bewertung: String,
) : FormError {
    override val field: String =
        when (error) {
            KorrekturError.MATRIKELNUMMER_INVALID,
            KorrekturError.MATRIKELNUMMER_UNKNOWN,
            KorrekturError.BEWERTUNG_EXISTS,
            -> "matrikelnummer"
            KorrekturError.BEWERTUNG_MISSING,
            KorrekturError.BEWERTUNG_OTHER_ART,
            KorrekturError.BEWERTUNG_UNCHANGED,
            -> "bewertung"
            KorrekturError.BEGRUENDUNG_MISSING,
            KorrekturError.BEGRUENDUNG_INVISIBLE_CHARACTERS,
            KorrekturError.BEGRUENDUNG_TOO_LONG,
            -> "begruendung"
        }

    override val text: String =
        when (error) {
            KorrekturError.MATRIKELNUMMER_INVALID ->
                "Matrikelnummer: Bitte geben Sie eine Matrikelnummer ein. Sie besteht aus " +
                    "höchstens $MAX_MATRIKELNUMMER_DIGITS Ziffern und beginnt nicht mit 0."
            KorrekturError.MATRIKELNUMMER_UNKNOWN ->
                "Matrikelnummer: Diese Matrikelnummer ist nicht bekannt."
            KorrekturError.BEWERTUNG_EXISTS ->
                "Matrikelnummer: Für diese Matrikelnummer gibt es schon eine Bewertung."
            KorrekturError.BEWERTUNG_MISSING -> "$bewertung: Bitte wählen Sie eine Bewertung."
            KorrekturError.BEWERTUNG_OTHER_ART ->
                "$bewertung: Dieser Wert passt nicht zur Art der Bewertung. Bitte wählen Sie " +
                    "einen anderen."
            KorrekturError.BEWERTUNG_UNCHANGED ->
                "$bewertung: Das ist schon die aktuelle Bewertung. Bitte wählen Sie eine andere."
            KorrekturError.BEGRUENDUNG_MISSING ->
                "Begründung: Bitte geben Sie eine Begründung ein."
            KorrekturError.BEGRUENDUNG_INVISIBLE_CHARACTERS ->
                "Begründung: Der Text enthält unsichtbare Zeichen. Bitte entfernen Sie sie, oder " +
                    "tippen Sie ihn neu ein."
            KorrekturError.BEGRUENDUNG_TOO_LONG ->
                "Begründung: Der Text hat mehr als $MAX_BEGRUENDUNG_LENGTH Zeichen. Bitte kürzen " +
                    "Sie ihn."
        }

    override val link: ErrorLink? = null
}
