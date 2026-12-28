package sigma.adapter.web

import org.springframework.util.LinkedMultiValueMap
import org.springframework.util.MultiValueMap
import sigma.application.InputError
import sigma.application.PruefungsblockInput
import sigma.application.words
import sigma.domain.BewertungArt
import sigma.domain.EventNummer
import sigma.domain.PruefungsblockId
import sigma.domain.PruefungsblockStammdaten
import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** The four digits exclude typing errors like the year 0026. */
private val DATUM_FORMAT = Regex("[1-9][0-9]{3}-[0-9]{2}-[0-9]{2}")

/** Hours and minutes, as a time field sends them. */
private val BEGINN_FORMAT = Regex("[0-9]{2}:[0-9]{2}")
private val BEGINN = DateTimeFormatter.ofPattern("HH:mm")

/** A positive number that fits into an `Int`. */
private val EVENT_NUMMER_FORMAT = Regex("[1-9][0-9]{0,8}")

/** The fields that a form does not offer while their values are locked. */
private val LOCKED_FIELDS = listOf("datum", "beginn", "namen", "art")

/** The element of the form that shows the locked values. */
const val LOCKED_FIELD = "gesperrt"

/**
 * The number of an event from a request, for example the version of a Pruefungsblock that a form
 * has shown (ADR 7). Returns `null` if it is missing or no such number. In a form that counts like
 * an outdated one.
 */
fun parseEventNummer(text: String?): EventNummer? =
    text?.takeIf(EVENT_NUMMER_FORMAT::matches)?.let { EventNummer(it.toInt()) }

/** The submitted form exactly as entered, so that it can be shown again. */
class PruefungsblockForm(
    private val parameters: MultiValueMap<String, String>,
) {
    /** Only with the button for it, all other ones search. */
    val create = value("aktion") == "anlegen"

    /** The button of the form that changes a Pruefungsblock. */
    val save = value("aktion") == "speichern"

    /** The first button, which the Enter key uses. It belongs to neither of the two searches. */
    private val searchBoth = value("aktion") == "suchen"

    /** The buttons that search for a Pruefer and for a Studiengang. */
    private val searchPruefer = value("aktion") == "suchenPruefer"
    private val searchStudiengaenge = value("aktion") == "suchenStudiengaenge"

    /** Only the form that changes a Pruefungsblock sends it. */
    val version: EventNummer? = parseEventNummer(parameters.getFirst("version"))

    val datum = value("datum")
    val beginn = value("beginn")

    /** One name per line. */
    val namen = value("namen")
    val art = value("art")
    val prueferSearch = value("prueferSuche")
    val studiengaenge = values("studiengang")
    val studiengangSearch = value("studiengangSuche").take(MAX_SEARCH_LENGTH)

    /**
     * The search that was submitted has no word. The other search is not affected. Without a word
     * for both, the note is where the first button leads.
     */
    val prueferSearchNothing =
        words(prueferSearch).isEmpty() &&
            (searchPruefer || searchBoth && words(studiengangSearch).isEmpty())
    val studiengangSearchNothing = searchStudiengaenge && words(studiengangSearch).isEmpty()

    val input =
        PruefungsblockInput(
            datum = parseDatum(datum),
            beginn = parseBeginn(beginn),
            namen = namen.lines(),
            art = BewertungArt.entries.find { it.text == art },
            pruefer = values("pruefer"),
            studiengaenge = studiengaenge,
        )

    /**
     * The same form with Datum, Beginn, Namen and Art of the [stammdaten]. A form with locked
     * values always shows the stored ones, whatever the request contains.
     */
    fun withLocked(stammdaten: PruefungsblockStammdaten): PruefungsblockForm {
        val stored = fields(stammdaten)
        val result = LinkedMultiValueMap(parameters)
        LOCKED_FIELDS.forEach { result[it] = stored[it].orEmpty() }
        return PruefungsblockForm(result)
    }

    private fun value(name: String): String = parameters.getFirst(name).orEmpty()

    private fun values(name: String): Set<String> =
        parameters[name].orEmpty().filter { it.isNotBlank() }.toSet()

    private fun parseDatum(text: String): LocalDate? =
        try {
            text.takeIf(DATUM_FORMAT::matches)?.let(LocalDate::parse)
        } catch (_: DateTimeException) {
            null
        }

    private fun parseBeginn(text: String): LocalTime? =
        try {
            text.takeIf(BEGINN_FORMAT::matches)?.let(LocalTime::parse)
        } catch (_: DateTimeException) {
            null
        }

    companion object {
        /** The form as it looks if somebody enters the [stammdaten]. */
        fun of(stammdaten: PruefungsblockStammdaten) = PruefungsblockForm(fields(stammdaten))

        private fun fields(stammdaten: PruefungsblockStammdaten): MultiValueMap<String, String> =
            LinkedMultiValueMap<String, String>().apply {
                add("datum", "${stammdaten.datum}")
                add("beginn", stammdaten.beginn.format(BEGINN))
                add("namen", stammdaten.namen.joinToString("\n"))
                add("art", stammdaten.art.text)
                stammdaten.pruefer.forEach { add("pruefer", it.value) }
                stammdaten.studiengaenge.forEach { add("studiengang", it.value) }
            }
    }
}

/**
 * An error with the ID of the element to which it belongs. [existing] is the Pruefungsblock that
 * [InputError.EXISTS] is about. [changes] says that the form changes a Pruefungsblock instead of
 * creating one, and [locked] that it shows Datum, Beginn, Namen and Art as text.
 */
class FieldError(
    val error: InputError,
    existing: PruefungsblockId? = null,
    changes: Boolean = false,
    locked: Boolean = false,
) : FormError {
    private val ownField: String =
        when (error) {
            // The Datum stands for all values that make two Pruefungsbloecke the same, and for
            // the locked ones if the lock has ended since the request.
            InputError.DATUM, InputError.EXISTS, InputError.LOCKED -> "datum"
            InputError.BEGINN -> "beginn"
            InputError.NAMEN -> "namen"
            InputError.ART -> "art"
            InputError.PRUEFER -> "pruefer"
            InputError.STUDIENGAENGE -> "studiengaenge"
        }

    /** A form with locked values has no fields for them, only the element that shows them. */
    override val field: String = if (locked && ownField in LOCKED_FIELDS) LOCKED_FIELD else ownField

    override val text: String =
        when (error) {
            InputError.DATUM -> "Datum: Bitte geben Sie ein gültiges Datum ein."
            InputError.BEGINN ->
                "Beginn: Bitte geben Sie eine Uhrzeit mit Stunde und Minute ein, zum Beispiel " +
                    "08:00."
            InputError.NAMEN ->
                "Namen: Bitte geben Sie mindestens einen und höchstens 20 Namen ein, einen pro " +
                    "Zeile. Ein Name hat höchstens 200 Zeichen und keine unsichtbaren Zeichen."
            InputError.ART -> "Art der Bewertung: Bitte wählen Sie benotet oder unbenotet."
            InputError.PRUEFER ->
                "Prüfer*innen: Mindestens eine ausgewählte Person hat nicht oder nicht mehr die " +
                    "Rolle Prüfer*innen. Bitte entfernen Sie die Auswahl."
            InputError.STUDIENGAENGE ->
                "Studiengänge: Mindestens ein ausgewählter Studiengang ist unbekannt und wurde " +
                    "aus der Auswahl entfernt. Bitte prüfen Sie die Auswahl."
            InputError.EXISTS ->
                if (changes) {
                    "Datum: Es gibt schon einen anderen Prüfungsblock mit demselben Datum, " +
                        "demselben Beginn und denselben Namen."
                } else {
                    "Datum: Diesen Prüfungsblock gibt es schon. Es gibt einen mit demselben " +
                        "Datum, demselben Beginn und denselben Namen."
                }
            InputError.LOCKED ->
                "Datum, Beginn, Namen und Art der Bewertung lassen sich nicht ändern, solange " +
                    "Bewertungen vorhanden sind."
        }

    /** Leads to the existing Pruefungsblock. */
    override val link: ErrorLink? =
        existing
            ?.takeIf { error == InputError.EXISTS }
            ?.let { ErrorLink("Vorhandenen Prüfungsblock öffnen", it.url) }
}
