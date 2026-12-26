package sigma.application

import sigma.domain.ActionOutcome
import sigma.domain.Benutzer
import sigma.domain.Benutzerkennung
import sigma.domain.PruefungsblockAnlegen
import sigma.domain.PruefungsblockId
import sigma.domain.Studiengang
import sigma.domain.Vorgang
import sigma.domain.decide
import sigma.ports.BenutzerDirectory
import sigma.ports.PruefungsblockRepository
import sigma.ports.StudiengangDirectory

private const val MAX_RESULTS = 20
private val BETWEEN_WORDS = Regex("[\\s\\p{Z}\\p{Cc},]+")

/** Edits the Katalog. Only allowed with [Aktion.KATALOG_BEARBEITEN]. */
class Katalog(
    private val repository: PruefungsblockRepository,
    private val directory: BenutzerDirectory,
    private val studiengaenge: StudiengangDirectory,
    private val rules: StammdatenRules,
) {
    /** What the form for the [input] offers. Returns `null` if the Benutzer must not use it. */
    fun choices(
        benutzer: AngemeldeterBenutzer,
        input: PruefungsblockInput,
        prueferSearch: String,
    ): KatalogChoices? {
        if (!Rechte.darf(benutzer, Aktion.KATALOG_BEARBEITEN)) return null
        val kennungen = input.pruefer.mapNotNull(Benutzerkennung::of).toSet()
        return KatalogChoices(
            selectedPruefer = input.pruefer.map { SelectedPruefer(it, rules.findPruefer(it)) },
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
        val checked = rules.check(input)
        val existing = findSame(checked)
        val stammdaten = checked.stammdaten
        if (existing != null || stammdaten == null) {
            val exists = setOfNotNull(InputError.EXISTS.takeIf { existing != null })
            return CreateResult.Rejected(checked.errors + exists, existing)
        }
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

    /**
     * The Pruefungsblock that exists already with the Datum, the Beginn and the names of the
     * input. Asked for every input with these three values, also if others have errors.
     */
    private fun findSame(checked: CheckedInput): PruefungsblockId? {
        val datum = checked.datum ?: return null
        val beginn = checked.beginn ?: return null
        val namen = checked.namen ?: return null
        return repository.findSame(datum, beginn, namen.toSet())
    }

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

class KatalogChoices(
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
    DATUM,

    /** There is such a Pruefungsblock already (requirements, section 4.1). */
    EXISTS,
    BEGINN,
    NAMEN,
    ART,
    PRUEFER,
    STUDIENGAENGE,
}
