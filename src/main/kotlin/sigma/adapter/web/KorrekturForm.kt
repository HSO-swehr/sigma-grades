package sigma.adapter.web

import org.springframework.util.MultiValueMap
import sigma.application.AdditionCheck
import sigma.application.AdditionInput
import sigma.application.AdditionResult
import sigma.application.KorrekturAnsicht
import sigma.application.KorrekturError
import sigma.application.KorrekturRefusal
import sigma.application.KorrekturResult
import sigma.application.KorrekturTarget
import sigma.application.KorrigierbareBewertung
import sigma.application.MAX_BEGRUENDUNG_LENGTH
import sigma.application.MAX_MATRIKELNUMMER_DIGITS
import sigma.domain.Bewertung
import sigma.domain.EventNr
import sigma.domain.GueltigeBewertung
import sigma.domain.Matrikelnummer
import sigma.domain.PruefungsblockId

/** The address of the page that adds a Bewertung. */
val PruefungsblockId.addBewertungUrl: String get() = "$url/bewertung-hinzufuegen"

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

    /** The state that was checked. Only the second step of adding a Bewertung sends it. */
    val version = value("version")

    /** Only the form for deleting sends it. */
    val endsAbschluss = value(ENDS_ABSCHLUSS) == "ja"

    /** The Matrikelnummer of a stored Bewertung, which the form has as a hidden field. */
    val storedMatrikelnummer: Matrikelnummer? = Matrikelnummer.of(matrikelnummer)

    /** Only a value that the form offers, in exactly its notation. */
    val chosenBewertung: Bewertung? = Bewertung.entries.find { it.notation == bewertung }

    val addition: AdditionInput
        get() = AdditionInput(matrikelnummer, chosenBewertung, begruendung)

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

/**
 * What the page with the form shows that adds a Bewertung. After a request it contains the [form],
 * the [check] of the input, and the result [notAdded] if the Bewertung should have been saved.
 */
class AdditionView(
    val target: KorrekturTarget,
    form: KorrekturForm? = null,
    check: AdditionCheck? = null,
    notAdded: AdditionResult.NotAdded? = null,
) {
    private val rejected = check as? AdditionCheck.Rejected

    val refused: Boolean = notAdded != null

    /** The Pruefungsblock has changed since the second step was shown. */
    val outdated: Boolean = notAdded?.outdated == true

    /** The student has a valid Bewertung already. */
    val exists: Boolean = rejected?.existing != null

    val matrikelnummer: String = form?.matrikelnummer.orEmpty()
    val bewertung: String = form?.bewertung.orEmpty()
    val begruendung: String = form?.begruendung.orEmpty()

    val errors: List<KorrekturFieldError> =
        rejected
            ?.errors
            .orEmpty()
            .sorted()
            .map { KorrekturFieldError(it, "Bewertung", target.id, rejected?.existing) }
}

/**
 * An error of the form for a Korrektur. The field for the Bewertung has the label [bewertung]. If
 * there is an [existing] Bewertung, the error leads to the page that changes it.
 */
class KorrekturFieldError(
    error: KorrekturError,
    bewertung: String,
    id: PruefungsblockId? = null,
    existing: GueltigeBewertung? = null,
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
                "Matrikelnummer: Für diese Matrikelnummer gibt es schon eine Bewertung: " +
                    "${existing?.bewertung?.notation}."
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

    override val link: ErrorLink? =
        if (error == KorrekturError.BEWERTUNG_EXISTS && id != null && existing != null) {
            ErrorLink("Vorhandene Bewertung ändern", id.changeBewertungUrl(existing.lastEvent))
        } else {
            null
        }
}
