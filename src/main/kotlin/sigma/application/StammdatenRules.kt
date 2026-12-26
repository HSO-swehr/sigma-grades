package sigma.application

import sigma.domain.Benutzer
import sigma.domain.BenutzerRolle
import sigma.domain.Benutzerkennung
import sigma.domain.BewertungArt
import sigma.domain.PruefungsblockStammdaten
import sigma.domain.Studiengang
import sigma.domain.StudiengangId
import sigma.domain.hasInvisibleCharacters
import sigma.ports.BenutzerDirectory
import sigma.ports.StudiengangDirectory
import java.time.LocalDate
import java.time.LocalTime

private const val MAX_LENGTH = 200
private const val MAX_NAMEN = 20

/**
 * The rules for the input of Stammdaten, the same ones for creating, changing and the import. They
 * are not part of [PruefungsblockStammdaten], because that type also reads stored events: a limit
 * there could never be lowered again (ADR 5).
 */
class StammdatenRules(
    private val directory: BenutzerDirectory,
    private val studiengaenge: StudiengangDirectory,
) {
    /**
     * Turns the [input] into Stammdaten or into all its errors at once. Whether such a
     * Pruefungsblock exists already is not checked here, because that depends on the action.
     *
     * [find] looks up a person. The import passes people that it has looked up before, so that
     * it does not ask the Benutzerverzeichnis once per row.
     */
    fun check(
        input: PruefungsblockInput,
        find: (Benutzerkennung) -> Benutzer? = directory::find,
    ): CheckedInput {
        val errors = mutableSetOf<InputError>()

        fun <T> require(
            value: T?,
            error: InputError,
        ): T? = value.also { if (it == null) errors += error }

        val datum = require(input.datum, InputError.DATUM)
        val beginn = require(input.beginn?.takeIf(::isToTheMinute), InputError.BEGINN)
        val namen = require(cleanNamen(input.namen), InputError.NAMEN)
        val art = require(input.art, InputError.ART)
        val people = input.pruefer.associateWith { Benutzerkennung.of(it)?.let(find) }
        val unknownPruefer = people.filterValues { it == null }.keys
        val notPruefer = people.filterValues { it != null && !isPruefer(it) }.keys
        if (unknownPruefer.isNotEmpty() || notPruefer.isNotEmpty()) errors += InputError.PRUEFER
        val pruefer = people.values.mapNotNull { it?.takeIf(::isPruefer)?.kennung }
        val studiengaenge = input.studiengaenge.associateWith(::findStudiengang)
        val unknownStudiengaenge = studiengaenge.filterValues { it == null }.keys
        if (unknownStudiengaenge.isNotEmpty()) errors += InputError.STUDIENGAENGE
        // The conditions after the first one only tell the compiler what follows from it.
        val stammdaten =
            if (errors.isNotEmpty() ||
                datum == null ||
                beginn == null ||
                namen == null ||
                art == null
            ) {
                null
            } else {
                PruefungsblockStammdaten(
                    datum = datum,
                    beginn = beginn,
                    namen = namen,
                    pruefer = pruefer.toSet(),
                    art = art,
                    studiengaenge = studiengaenge.values.mapNotNull { it?.id }.toSet(),
                )
            }
        return CheckedInput(
            errors = errors,
            stammdaten = stammdaten,
            datum = datum,
            beginn = beginn,
            namen = namen,
            unknownPruefer = unknownPruefer.toList(),
            notPruefer = notPruefer.toList(),
            unknownStudiengaenge = unknownStudiengaenge.toList(),
        )
    }

    /** Returns `null` if nobody with this Kennung can be assigned to a Pruefungsblock. */
    fun findPruefer(kennung: String): Benutzer? =
        Benutzerkennung.of(kennung)?.let(directory::find)?.takeIf(::isPruefer)

    private fun isPruefer(benutzer: Benutzer) = benutzer.rolle == BenutzerRolle.Pruefer

    private fun isToTheMinute(time: LocalTime) = time.second == 0 && time.nano == 0

    private fun findStudiengang(id: String): Studiengang? =
        StudiengangId.of(id)?.let(studiengaenge::find)

    /**
     * Without spaces at the edges, blank lines and duplicates. Returns `null` if there is no name,
     * there are too many, or one is invalid.
     */
    private fun cleanNamen(lines: List<String>): List<String>? =
        lines
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .takeIf { namen -> namen.size in 1..MAX_NAMEN && namen.all(::isValidName) }

    private fun isValidName(name: String) =
        name.length <= MAX_LENGTH && !name.hasInvisibleCharacters()
}

/**
 * What somebody has entered, not checked yet. `null` stands for missing or unreadable values. Any
 * valid Datum is allowed, and nobody enters a Semester (requirements, section 4.1).
 */
class PruefungsblockInput(
    val datum: LocalDate?,
    val beginn: LocalTime?,
    /** One name per entry, with all lines of the input. */
    val namen: List<String>,
    val art: BewertungArt?,
    /** Kennungen. */
    val pruefer: Set<String>,
    /** IDs. */
    val studiengaenge: Set<String>,
)

/** The result of [StammdatenRules.check]. */
class CheckedInput(
    val errors: Set<InputError>,
    /** `null` if and only if there are [errors]. */
    val stammdaten: PruefungsblockStammdaten?,
    /**
     * The three values that tell whether a Pruefungsblock exists already (requirements, section
     * 4.1). Each one is `null` if it is invalid, also if other values have errors.
     */
    val datum: LocalDate?,
    val beginn: LocalTime?,
    /** Cleaned, in the order of the input. */
    val namen: List<String>?,
    /**
     * What [InputError.PRUEFER] and [InputError.STUDIENGAENGE] are about, as entered: the
     * Kennungen that nobody has, those of people without the Rolle Pruefer, and the Studiengaenge
     * that are not in the list.
     */
    val unknownPruefer: List<String>,
    val notPruefer: List<String>,
    val unknownStudiengaenge: List<String>,
)
