package sigma.adapter.web

import org.springframework.util.MultiValueMap
import sigma.application.InputError
import sigma.application.PruefungsblockInput
import sigma.domain.BewertungArt
import sigma.domain.PruefungsblockId
import sigma.domain.Semester
import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalTime

/** The four digits exclude typing errors like the year 0026. */
private val DATUM_FORMAT = Regex("[1-9][0-9]{3}-[0-9]{2}-[0-9]{2}")

/** Hours and minutes, as a time field sends them. */
private val BEGINN_FORMAT = Regex("[0-9]{2}:[0-9]{2}")

/** The submitted form exactly as entered, so that it can be shown again. */
class PruefungsblockForm(
    private val parameters: MultiValueMap<String, String>,
) {
    /** Only with the button for it, all other ones search. */
    val create = value("aktion") == "anlegen"
    private val search = value("aktion") == "suchen"

    val semester = value("semester")
    val datum = value("datum")
    val beginn = value("beginn")

    /** One name per line. */
    val namen = value("namen")
    val art = value("art")
    val prueferSearch = value("prueferSuche")
    val studiengaenge = values("studiengang")

    val searchesNothing = search && prueferSearch.isBlank()

    val input =
        PruefungsblockInput(
            semester = Semester.of(semester),
            datum = parseDatum(datum),
            beginn = parseBeginn(beginn),
            namen = namen.lines(),
            art = BewertungArt.entries.find { it.text == art },
            pruefer = values("pruefer"),
            studiengaenge = studiengaenge,
        )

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
}

/**
 * An error with the ID of the element to which it belongs. [existing] is the Pruefungsblock that
 * [InputError.EXISTS] is about.
 */
class FieldError(
    val error: InputError,
    existing: PruefungsblockId? = null,
) {
    val field: String =
        when (error) {
            InputError.SEMESTER -> "semester"
            // The Datum stands for all values that make two Pruefungsbloecke the same.
            InputError.DATUM, InputError.EXISTS -> "datum"
            InputError.BEGINN -> "beginn"
            InputError.NAMEN -> "namen"
            InputError.ART -> "art"
            InputError.PRUEFER -> "pruefer"
            InputError.STUDIENGAENGE -> "studiengaenge"
        }

    val text: String =
        when (error) {
            InputError.SEMESTER ->
                "Semester: Bitte wählen Sie das vorige, das aktuelle oder das kommende Semester."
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
                "Datum: Diesen Prüfungsblock gibt es schon. Das Semester hat einen mit demselben " +
                    "Datum, demselben Beginn und denselben Prüfer*innen."
        }

    /** Where the existing Pruefungsblock can be seen. */
    val existingUrl: String? = existing?.takeIf { error == InputError.EXISTS }?.url
}
