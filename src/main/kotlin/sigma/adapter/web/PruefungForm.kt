package sigma.adapter.web

import org.springframework.util.MultiValueMap
import sigma.application.InputError
import sigma.application.PruefungInput
import sigma.domain.BewertungArt
import sigma.domain.Semester
import java.time.DateTimeException
import java.time.LocalDate

/** The four digits exclude typing errors like the year 0026. */
private val DATUM_FORMAT = Regex("[1-9][0-9]{3}-[0-9]{2}-[0-9]{2}")

/** The submitted form exactly as entered, so that it can be shown again. */
class PruefungForm(
    private val parameters: MultiValueMap<String, String>,
) {
    /** Only with the button for it, all other ones search. */
    val create = value("aktion") == "anlegen"
    private val search = value("aktion") == "suchen"

    val semester = value("semester")
    val id = value("id")
    val name = value("name")
    val datum = value("datum")
    val art = value("art")
    val prueferSearch = value("prueferSuche")
    val studiengangSearch = value("studiengangSuche")
    val studiengaenge = values("studiengang")

    /** One per line. */
    val otherStudiengaenge = value("weitereStudiengaenge")

    val searchesNothing = search && prueferSearch.isBlank() && studiengangSearch.isBlank()

    val input =
        PruefungInput(
            semester = Semester.of(semester),
            nummer = id,
            name = name,
            datum = parseDatum(datum),
            art = BewertungArt.entries.find { it.text == art },
            pruefer = values("pruefer"),
            studiengaenge =
                studiengaenge +
                    otherStudiengaenge.lines().map(String::trim).filter(String::isNotEmpty),
        )

    /** Links to the Pruefung that already has this ID. */
    val existingUrl: String? get() = pruefungId(semester, id)?.url

    private fun value(name: String): String = parameters.getFirst(name).orEmpty()

    private fun values(name: String): Set<String> =
        parameters[name].orEmpty().filter { it.isNotBlank() }.toSet()

    private fun parseDatum(text: String): LocalDate? =
        try {
            text.takeIf(DATUM_FORMAT::matches)?.let(LocalDate::parse)
        } catch (_: DateTimeException) {
            null
        }
}

/** An error with the ID of the element to which it belongs. */
class FieldError(
    val error: InputError,
) {
    val field: String =
        when (error) {
            InputError.SEMESTER -> "semester"
            InputError.NUMMER, InputError.NUMMER_TAKEN -> "id"
            InputError.NAME -> "name"
            InputError.DATUM -> "datum"
            InputError.ART -> "art"
            InputError.PRUEFER -> "pruefer"
            InputError.STUDIENGAENGE -> "studiengaenge"
        }

    val text: String =
        when (error) {
            InputError.SEMESTER ->
                "Semester: Bitte wählen Sie das vorige, das aktuelle oder das kommende Semester."
            InputError.NUMMER -> "ID: Bitte geben Sie eine ID ein. $TEXT_RULE"
            InputError.NUMMER_TAKEN -> "ID: In diesem Semester gibt es schon eine Prüfung damit."
            InputError.NAME -> "Name: Bitte geben Sie einen Namen ein. $TEXT_RULE"
            InputError.DATUM -> "Datum: Bitte geben Sie ein gültiges Datum ein."
            InputError.ART -> "Art der Bewertung: Bitte wählen Sie benotet oder unbenotet."
            InputError.PRUEFER ->
                "Prüfer*innen: Mindestens eine ausgewählte Person hat nicht oder nicht mehr die " +
                    "Rolle Prüfer*innen. Bitte entfernen Sie die Auswahl."
            InputError.STUDIENGAENGE -> "Studiengänge: Ein Eintrag ist ungültig. $TEXT_RULE"
        }

    private companion object {
        const val TEXT_RULE = "Erlaubt sind höchstens 200 Zeichen und keine unsichtbaren Zeichen."
    }
}
