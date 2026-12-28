package sigma.application

import sigma.domain.ActionOutcome
import sigma.domain.Aenderungsvorgang
import sigma.domain.Benutzer
import sigma.domain.Benutzerkennung
import sigma.domain.CommandRejection
import sigma.domain.EventNummer
import sigma.domain.PruefungsblockAendern
import sigma.domain.PruefungsblockAnlegen
import sigma.domain.PruefungsblockEntfernen
import sigma.domain.PruefungsblockId
import sigma.domain.PruefungsblockStammdaten
import sigma.domain.Studiengang
import sigma.domain.StudiengangId
import sigma.domain.decide
import sigma.ports.BenutzerDirectory
import sigma.ports.PruefungsblockRepository
import sigma.ports.StudiengangDirectory
import java.time.LocalDate

/**
 * Edits the Katalog. Only allowed with [Aktion.KATALOG_BEARBEITEN]. Without it, the functions for
 * an existing Pruefungsblock answer as if there were none (architecture, section 8.5).
 */
class Katalog(
    private val repository: PruefungsblockRepository,
    private val directory: BenutzerDirectory,
    private val studiengaenge: StudiengangDirectory,
    private val rules: StammdatenRules,
) {
    /**
     * What the form for the [input] offers. Returns `null` if the Benutzer must not use it. The
     * Studiengaenge that the input contains and that are unknown are not offered, because saving
     * removes them.
     */
    fun choices(
        benutzer: AngemeldeterBenutzer,
        input: PruefungsblockInput,
        prueferSearch: String,
        studiengangSearch: String,
    ): KatalogChoices? {
        if (!Rechte.darf(benutzer, Aktion.KATALOG_BEARBEITEN)) return null
        val kennungen = input.pruefer.mapNotNull(Benutzerkennung::of).toSet()
        val ids = input.studiengaenge.mapNotNull(StudiengangId::of).toSet()
        return KatalogChoices(
            selectedPruefer = input.pruefer.map { SelectedPruefer(it, rules.findPruefer(it)) },
            pruefer =
                search(prueferSearch) { words, limit ->
                    directory.searchPruefer(words, without = kennungen, limit)
                },
            selectedStudiengaenge = ids.mapNotNull(studiengaenge::find),
            studiengaenge =
                search(studiengangSearch) { words, limit ->
                    studiengaenge.search(words, without = ids, limit)
                },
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
        val aenderungsvorgang =
            Aenderungsvorgang(benutzer.kennung, benutzer.rolle, "Prüfungsblock angelegt")
        val outcome =
            repository.change(
                id,
                aenderungsvorgang,
            ) { decide(it, PruefungsblockAnlegen(stammdaten)) }
        return when (outcome) {
            is ActionOutcome.Accepted -> CreateResult.Created(id)
            // The new ID is random, so this never happens. A second attempt gets another one.
            is ActionOutcome.Rejected -> error("The new ID exists already")
        }
    }

    /**
     * The Pruefungsblock as the pages for changing and removing show it. Returns `null` if it
     * does not exist, has been removed or the Benutzer must not edit the Katalog.
     */
    fun edit(
        benutzer: AngemeldeterBenutzer,
        id: PruefungsblockId,
    ): EditablePruefungsblock? {
        if (!Rechte.darf(benutzer, Aktion.KATALOG_BEARBEITEN)) return null
        val pruefungsblock = repository.find(id) ?: return null
        val stammdaten = pruefungsblock.stammdaten
        return EditablePruefungsblock(
            id = id,
            version = pruefungsblock.letzteEventNummer,
            stammdaten = stammdaten,
            pruefer = stammdaten.pruefer.associateWith(directory::find),
            studiengaenge = stammdaten.studiengaenge.associateWith(studiengaenge::find),
            locked = pruefungsblock.locked,
            removable = pruefungsblock.removable,
        )
    }

    /**
     * Replaces the Stammdaten by the [input], or returns all errors at once. The [version] is the
     * state that the Benutzer has seen, `null` if the request names none (ADR 7).
     */
    fun change(
        benutzer: AngemeldeterBenutzer,
        id: PruefungsblockId,
        version: EventNummer?,
        input: PruefungsblockInput,
    ): ChangeResult {
        if (!Rechte.darf(benutzer, Aktion.KATALOG_BEARBEITEN)) return ChangeResult.NotFound
        val current = repository.find(id) ?: return ChangeResult.NotFound
        if (version == null || version != current.letzteEventNummer) return ChangeResult.Outdated
        val checked = rules.check(input)
        val existing = findSame(checked, unlessSameAs = current.stammdaten)
        // Somebody may have saved since the state was loaded, even the same change. Then the
        // found one can be this Pruefungsblock itself. The answer is the newer state (ADR 7).
        if (existing != null && repository.find(id)?.letzteEventNummer != version) {
            return ChangeResult.Outdated
        }
        val stammdaten = checked.stammdaten
        if (existing != null || stammdaten == null) {
            val exists = setOfNotNull(InputError.EXISTS.takeIf { existing != null })
            return ChangeResult.Rejected(checked.errors + exists, existing)
        }
        val aenderungsvorgang =
            Aenderungsvorgang(benutzer.kennung, benutzer.rolle, "Prüfungsblock geändert")
        val command = PruefungsblockAendern(version, stammdaten)
        return when (
            val outcome =
                repository.change(
                    id,
                    aenderungsvorgang,
                ) { decide(it, command) }
        ) {
            // Without an event the version stays the same.
            is ActionOutcome.Accepted -> {
                val unchanged = outcome.value.letzteEventNummer == version
                if (unchanged) ChangeResult.Unchanged else ChangeResult.Changed
            }
            is ActionOutcome.Rejected ->
                when (outcome.reason) {
                    CommandRejection.PRUEFUNGSBLOCK_MISSING -> ChangeResult.NotFound
                    CommandRejection.VERSION_OUTDATED -> ChangeResult.Outdated
                    CommandRejection.STAMMDATEN_LOCKED ->
                        ChangeResult.Rejected(setOf(InputError.LOCKED))
                    else -> error("Unexpected rejection: ${outcome.reason}")
                }
        }
    }

    /**
     * Removes the Pruefungsblock for good. The [version] is the state that the Benutzer has seen,
     * `null` if the request names none (ADR 7).
     */
    fun remove(
        benutzer: AngemeldeterBenutzer,
        id: PruefungsblockId,
        version: EventNummer?,
    ): RemoveResult {
        if (!Rechte.darf(benutzer, Aktion.KATALOG_BEARBEITEN)) return RemoveResult.NotFound
        val current = repository.find(id) ?: return RemoveResult.NotFound
        if (version == null || version != current.letzteEventNummer) return RemoveResult.Outdated
        val aenderungsvorgang =
            Aenderungsvorgang(benutzer.kennung, benutzer.rolle, "Prüfungsblock entfernt")
        val command = PruefungsblockEntfernen(version)
        return when (
            val outcome =
                repository.change(
                    id,
                    aenderungsvorgang,
                ) { decide(it, command) }
        ) {
            is ActionOutcome.Accepted -> RemoveResult.Removed(outcome.value.stammdaten.datum)
            is ActionOutcome.Rejected ->
                when (outcome.reason) {
                    CommandRejection.PRUEFUNGSBLOCK_MISSING -> RemoveResult.NotFound
                    CommandRejection.VERSION_OUTDATED -> RemoveResult.Outdated
                    CommandRejection.HAD_BEWERTUNGEN -> RemoveResult.HadBewertungen
                    else -> error("Unexpected rejection: ${outcome.reason}")
                }
        }
    }

    /**
     * The Pruefungsblock that exists already with the Datum, the Beginn and the names of the
     * input. Asked for every input with these three values, also if others have errors.
     *
     * A change that keeps the three values of [unlessSameAs] is not asked, so that also one of
     * two equal Pruefungsbloecke can still be changed (ADR 5). The order of the names does not
     * count. So a change finds its own Pruefungsblock only if somebody else has saved these
     * values since [unlessSameAs] was loaded.
     */
    private fun findSame(
        checked: CheckedInput,
        unlessSameAs: PruefungsblockStammdaten? = null,
    ): PruefungsblockId? {
        val datum = checked.datum ?: return null
        val beginn = checked.beginn ?: return null
        val namen = checked.namen?.toSet() ?: return null
        val kept =
            unlessSameAs != null &&
                datum == unlessSameAs.datum &&
                beginn == unlessSameAs.beginn &&
                namen == unlessSameAs.namen.toSet()
        return if (kept) null else repository.findSame(datum, beginn, namen)
    }
}

class KatalogChoices(
    val selectedPruefer: List<SelectedPruefer>,
    /** `null` without a search. */
    val pruefer: SearchResult<Benutzer>?,
    val selectedStudiengaenge: List<Studiengang>,
    /** `null` without a search. */
    val studiengaenge: SearchResult<Studiengang>?,
)

/** The [benutzer] is `null` if the Kennung cannot be assigned, or not any more. */
class SelectedPruefer(
    val kennung: String,
    val benutzer: Benutzer?,
)

/**
 * A Pruefungsblock for the pages that change or remove it, in the state with the [version]. A
 * change names this version, so that nobody overwrites what somebody else has saved meanwhile
 * (ADR 7).
 */
class EditablePruefungsblock(
    val id: PruefungsblockId,
    val version: EventNummer,
    val stammdaten: PruefungsblockStammdaten,
    /** With `null` for those who are missing in the Benutzerverzeichnis. */
    val pruefer: Map<Benutzerkennung, Benutzer?>,
    /** With `null` for those who are not in the list any more. */
    val studiengaenge: Map<StudiengangId, Studiengang?>,
    /** Datum, Beginn, Namen and Art cannot change, because there are Bewertungen. */
    val locked: Boolean,
    /** It never had Bewertungen. */
    val removable: Boolean,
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

sealed interface ChangeResult {
    data object Changed : ChangeResult

    /** The input equals the stored Stammdaten, so there is no event. */
    data object Unchanged : ChangeResult

    /** [existing] belongs to [InputError.EXISTS]. */
    data class Rejected(
        val errors: Set<InputError>,
        val existing: PruefungsblockId? = null,
    ) : ChangeResult

    /** The Pruefungsblock has changed since the Benutzer has seen it. Nothing was saved. */
    data object Outdated : ChangeResult

    data object NotFound : ChangeResult
}

sealed interface RemoveResult {
    /** [datum] is the Datum that the removed Pruefungsblock had. */
    data class Removed(
        val datum: LocalDate,
    ) : RemoveResult

    /** It stays, because it has or had Bewertungen (requirements, section 4.1). */
    data object HadBewertungen : RemoveResult

    /** The Pruefungsblock has changed since the Benutzer has seen it. Nothing was removed. */
    data object Outdated : RemoveResult

    data object NotFound : RemoveResult
}

/** The value is missing or not allowed. In the order of the form. */
enum class InputError {
    DATUM,

    /** There is such a Pruefungsblock already (requirements, section 4.1). */
    EXISTS,
    BEGINN,
    NAMEN,
    ART,

    /** Datum, Beginn, Namen or Art would change while there are Bewertungen. */
    LOCKED,
    PRUEFER,
    STUDIENGAENGE,
}
