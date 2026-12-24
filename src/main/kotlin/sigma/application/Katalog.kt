package sigma.application

import sigma.domain.ActionOutcome
import sigma.domain.Benutzer
import sigma.domain.BenutzerRolle
import sigma.domain.Benutzerkennung
import sigma.domain.BewertungArt
import sigma.domain.PruefungsblockAnlegen
import sigma.domain.PruefungsblockId
import sigma.domain.PruefungsblockStammdaten
import sigma.domain.Semester
import sigma.domain.Studiengang
import sigma.domain.StudiengangId
import sigma.domain.Vorgang
import sigma.domain.decide
import sigma.domain.hasInvisibleCharacters
import sigma.ports.BenutzerDirectory
import sigma.ports.PruefungsblockRepository
import sigma.ports.StudiengangDirectory
import java.time.LocalDate
import java.time.LocalTime

private const val MAX_RESULTS = 20
private const val MAX_LENGTH = 200
private const val MAX_NAMEN = 20
private val BETWEEN_WORDS = Regex("[\\s\\p{Z}\\p{Cc},]+")

/** Edits the Katalog. Only allowed with [Aktion.KATALOG_BEARBEITEN]. */
class Katalog(
    private val repository: PruefungsblockRepository,
    private val directory: BenutzerDirectory,
    private val studiengaenge: StudiengangDirectory,
    private val currentSemester: Semester,
) {
    private val semesters =
        listOf(currentSemester.previous, currentSemester, currentSemester.next)

    /** What the form for the [input] offers. Returns `null` if the Benutzer must not use it. */
    fun choices(
        benutzer: AngemeldeterBenutzer,
        input: PruefungsblockInput,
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

    /** Creates a Pruefungsblock, or returns all errors at once. */
    fun create(
        benutzer: AngemeldeterBenutzer,
        input: PruefungsblockInput,
    ): CreateResult {
        if (!Rechte.darf(benutzer, Aktion.KATALOG_BEARBEITEN)) return CreateResult.NotAllowed
        val errors = mutableSetOf<InputError>()

        fun <T> require(
            value: T?,
            error: InputError,
        ): T? = value.also { if (it == null) errors += error }

        val semester =
            require(input.semester?.takeIf { it in semesters }, InputError.SEMESTER)
        val datum = require(input.datum, InputError.DATUM)
        val beginn = require(input.beginn?.takeIf(::isToTheMinute), InputError.BEGINN)
        val namen = require(cleanNamen(input.namen), InputError.NAMEN)
        val art = require(input.art, InputError.ART)
        val pruefer = input.pruefer.map { require(findPruefer(it), InputError.PRUEFER)?.kennung }
        val studiengaenge =
            input.studiengaenge.map {
                require(findStudiengang(it), InputError.STUDIENGAENGE)?.id
            }
        val existing =
            if (semester != null && datum != null && beginn != null && null !in pruefer) {
                findSame(semester, datum, beginn, pruefer.filterNotNull().toSet())
            } else {
                null
            }
        if (existing != null) errors += InputError.EXISTS

        // The conditions after the first one only tell the compiler what follows from it.
        if (errors.isNotEmpty() ||
            semester == null ||
            datum == null ||
            beginn == null ||
            namen == null ||
            art == null
        ) {
            return CreateResult.Rejected(errors, existing)
        }
        val stammdaten =
            PruefungsblockStammdaten(
                semester = semester,
                datum = datum,
                beginn = beginn,
                namen = namen,
                pruefer = pruefer.filterNotNull().toSet(),
                art = art,
                studiengaenge = studiengaenge.filterNotNull().toSet(),
            )
        val id = PruefungsblockId.create()
        val vorgang = Vorgang(benutzer.kennung, benutzer.rolle, "Prüfungsblock angelegt")
        val outcome =
            repository.change(id, vorgang) { decide(it, PruefungsblockAnlegen(stammdaten)) }
        return when (outcome) {
            is ActionOutcome.Accepted -> CreateResult.Created(id)
            // The new ID is random, so this never happens. A second attempt gets another one.
            is ActionOutcome.Rejected -> error("The new ID exists already")
        }
    }

    /** A Pruefungsblock without Pruefer is never the same as another one. */
    private fun findSame(
        semester: Semester,
        datum: LocalDate,
        beginn: LocalTime,
        pruefer: Set<Benutzerkennung>,
    ): PruefungsblockId? =
        if (pruefer.isEmpty()) null else repository.findSame(semester, datum, beginn, pruefer)

    private fun isToTheMinute(time: LocalTime) = time.second == 0 && time.nano == 0

    /** Returns `null` if nobody with this Kennung can be assigned to a Pruefungsblock. */
    private fun findPruefer(kennung: String): Benutzer? =
        Benutzerkennung
            .of(kennung)
            ?.let(directory::find)
            ?.takeIf { it.rolle == BenutzerRolle.Pruefer }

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

    private fun searchPruefer(
        text: String,
        without: Set<Benutzerkennung>,
    ): SearchResult? {
        val words = text.split(BETWEEN_WORDS).filter { it.isNotEmpty() }
        if (words.isEmpty()) return null
        val found = directory.searchPruefer(words, without, limit = MAX_RESULTS + 1)
        return SearchResult(found.take(MAX_RESULTS), hasMore = found.size > MAX_RESULTS)
    }
}

/** What somebody has entered, not checked yet. `null` stands for missing or unreadable values. */
class PruefungsblockInput(
    val semester: Semester?,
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
        val id: PruefungsblockId,
    ) : CreateResult

    /** [existing] belongs to [InputError.EXISTS]. */
    data class Rejected(
        val errors: Set<InputError>,
        val existing: PruefungsblockId? = null,
    ) : CreateResult

    data object NotAllowed : CreateResult
}

/** The value is missing or not allowed. In the order of the form. */
enum class InputError {
    SEMESTER,
    DATUM,

    /** There is such a Pruefungsblock already (requirements, section 4.1). */
    EXISTS,
    BEGINN,
    NAMEN,
    ART,
    PRUEFER,
    STUDIENGAENGE,
}
