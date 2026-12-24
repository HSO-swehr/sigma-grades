package sigma.application

import sigma.domain.ActionOutcome
import sigma.domain.Benutzer
import sigma.domain.Benutzerkennung
import sigma.domain.BewertungArt
import sigma.domain.PruefungAnlegen
import sigma.domain.PruefungId
import sigma.domain.PruefungStammdaten
import sigma.domain.Pruefungsnummer
import sigma.domain.Rolle
import sigma.domain.Semester
import sigma.domain.Studiengang
import sigma.domain.StudiengangId
import sigma.domain.Vorgang
import sigma.domain.decide
import sigma.domain.hasInvisibleCharacters
import sigma.ports.BenutzerDirectory
import sigma.ports.PruefungRepository
import sigma.ports.StammdatenSuche
import sigma.ports.StudiengangDirectory
import java.time.LocalDate

private const val MAX_RESULTS = 20
private const val MAX_LENGTH = 200
private val BETWEEN_WORDS = Regex("[\\s\\p{Z}\\p{Cc},]+")

/** Edits the Katalog. Only allowed with [Aktion.KATALOG_BEARBEITEN]. */
class Katalog(
    private val repository: PruefungRepository,
    private val directory: BenutzerDirectory,
    private val suche: StammdatenSuche,
    private val studiengaenge: StudiengangDirectory,
    private val currentSemester: Semester,
) {
    private val semesters =
        listOf(currentSemester.previous, currentSemester, currentSemester.next)

    /** What the form for the [input] offers. Returns `null` if the Benutzer must not use it. */
    fun choices(
        benutzer: AngemeldeterBenutzer,
        input: PruefungInput,
        prueferSearch: String,
    ): KatalogChoices? {
        if (!Rechte.darf(benutzer, Aktion.KATALOG_BEARBEITEN)) return null
        val kennungen = input.pruefer.mapNotNull(Benutzerkennung::of).toSet()
        return KatalogChoices(
            semesters = semesters,
            currentSemester = currentSemester,
            selectedPruefer = input.pruefer.map { SelectedPruefer(it, findPruefer(it)) },
            pruefer = searchPruefer(prueferSearch, without = kennungen),
            studiengaenge = studiengaenge.all(),
        )
    }

    /** Creates a Pruefung, or returns all errors at once. */
    fun create(
        benutzer: AngemeldeterBenutzer,
        input: PruefungInput,
    ): CreateResult {
        if (!Rechte.darf(benutzer, Aktion.KATALOG_BEARBEITEN)) return CreateResult.NotAllowed
        val errors = mutableSetOf<InputError>()

        fun <T> require(
            value: T?,
            error: InputError,
        ): T? = value.also { if (it == null) errors += error }

        val semester =
            require(input.semester?.takeIf { it in semesters }, InputError.SEMESTER)
        val nummer =
            require(
                Pruefungsnummer.of(input.nummer)?.takeIf { it.value.length <= MAX_LENGTH },
                InputError.NUMMER,
            )
        val name = require(cleanText(input.name), InputError.NAME)
        val datum = require(input.datum, InputError.DATUM)
        val art = require(input.art, InputError.ART)
        val pruefer = input.pruefer.map { require(findPruefer(it), InputError.PRUEFER)?.kennung }
        val studiengaenge =
            input.studiengaenge.map {
                require(findStudiengang(it), InputError.STUDIENGAENGE)?.id
            }
        val id = if (semester != null && nummer != null) PruefungId(semester, nummer) else null
        if (id != null && repository.find(id) != null) errors += InputError.NUMMER_TAKEN

        // The conditions after the first one only tell the compiler what follows from it.
        if (errors.isNotEmpty() || id == null || name == null || datum == null || art == null) {
            return CreateResult.Rejected(errors)
        }
        val stammdaten =
            PruefungStammdaten(
                id = id,
                datum = datum,
                name = name,
                pruefer = pruefer.filterNotNull().toSet(),
                art = art,
                studiengaenge = studiengaenge.filterNotNull().toSet(),
            )
        val vorgang = Vorgang(benutzer.kennung, benutzer.rolle, "Prüfung angelegt")
        val outcome =
            repository.change(id, vorgang) { decide(it, PruefungAnlegen(stammdaten)) }
        return when (outcome) {
            is ActionOutcome.Accepted -> CreateResult.Created(id)
            // Somebody else was faster.
            is ActionOutcome.Rejected -> CreateResult.Rejected(setOf(InputError.NUMMER_TAKEN))
        }
    }

    /** Returns `null` if nobody with this Kennung can be assigned to a Pruefung. */
    private fun findPruefer(kennung: String): Benutzer? =
        Benutzerkennung
            .of(kennung)
            ?.let(directory::find)
            ?.takeIf { it.aktiv && it.rolle == Rolle.Pruefer }

    private fun findStudiengang(id: String): Studiengang? =
        StudiengangId.of(id)?.let(studiengaenge::find)

    /** Without spaces at the edges. Returns `null` if the text is invalid. */
    private fun cleanText(text: String): String? =
        text.trim().takeIf { it.length in 1..MAX_LENGTH && !it.hasInvisibleCharacters() }

    private fun searchPruefer(
        text: String,
        without: Set<Benutzerkennung>,
    ): SearchResult? {
        val words = text.split(BETWEEN_WORDS).filter { it.isNotEmpty() }
        if (words.isEmpty()) return null
        val found = suche.pruefer(words, without, limit = MAX_RESULTS + 1)
        return SearchResult(found.take(MAX_RESULTS), hasMore = found.size > MAX_RESULTS)
    }
}

/** What somebody has entered, not checked yet. `null` stands for missing or unreadable values. */
class PruefungInput(
    val semester: Semester?,
    val nummer: String,
    val name: String,
    val datum: LocalDate?,
    val art: BewertungArt?,
    /** Kennungen. */
    val pruefer: Set<String>,
    /** IDs. */
    val studiengaenge: Set<String>,
)

class KatalogChoices(
    val semesters: List<Semester>,
    val currentSemester: Semester,
    val selectedPruefer: List<SelectedPruefer>,
    /** `null` without a search. */
    val pruefer: SearchResult?,
    /** All of them, because there are only a few. */
    val studiengaenge: List<Studiengang>,
)

/** The [benutzer] is `null` if the Kennung cannot be assigned, or not any more. */
class SelectedPruefer(
    val kennung: String,
    val benutzer: Benutzer?,
)

class SearchResult(
    val found: List<Benutzer>,
    val hasMore: Boolean,
)

sealed interface CreateResult {
    data class Created(
        val id: PruefungId,
    ) : CreateResult

    data class Rejected(
        val errors: Set<InputError>,
    ) : CreateResult

    data object NotAllowed : CreateResult
}

/** The value is missing or not allowed. */
enum class InputError {
    SEMESTER,
    NUMMER,

    /** The Pruefung already exists. */
    NUMMER_TAKEN,
    NAME,
    DATUM,
    ART,
    PRUEFER,
    STUDIENGAENGE,
}
