package sigma.application

import sigma.domain.ActionOutcome
import sigma.domain.Bewertung
import sigma.domain.BewertungAendern
import sigma.domain.BewertungHinzufuegen
import sigma.domain.BewertungLoeschen
import sigma.domain.CommandRejection
import sigma.domain.EventNummer
import sigma.domain.GueltigeBewertung
import sigma.domain.Matrikelnummer
import sigma.domain.PersonName
import sigma.domain.PruefungsblockBewertungen
import sigma.domain.PruefungsblockCommand
import sigma.domain.PruefungsblockId
import sigma.domain.PruefungsblockStammdaten
import sigma.ports.BenutzerDirectory
import sigma.ports.PruefungsblockRepository

/**
 * Adds, changes and deletes single Bewertungen after the Abschluss (user story U15). Only allowed
 * with [Aktion.EINZELNE_BEWERTUNG_AENDERN]. Without it, the functions answer as if there were no
 * such Pruefungsblock (architecture, section 8.5).
 *
 * The Benutzerverzeichnis is asked before the lock. All other rules are checked again under it.
 */
class Korrekturen(
    private val repository: PruefungsblockRepository,
    private val directory: BenutzerDirectory,
) {
    /**
     * The Pruefungsblock for the page that adds a Bewertung. Returns `null` if it does not exist or
     * the Benutzer must not correct its Bewertungen.
     */
    fun find(
        benutzer: AngemeldeterBenutzer,
        id: PruefungsblockId,
    ): KorrekturTarget? = load(benutzer, id)?.let { KorrekturTarget(id, it) }

    /**
     * The Bewertung whose last event has the number [nummer], for the pages that change and delete it.
     * Returns `null` in the same cases as the function above, but not if there is no such
     * Bewertung.
     */
    fun find(
        benutzer: AngemeldeterBenutzer,
        id: PruefungsblockId,
        nummer: EventNummer,
    ): KorrekturAnsicht? {
        val pruefungsblock = load(benutzer, id) ?: return null
        val found = pruefungsblock.bewertungen.entries.find { it.value.letzteEventNummer == nummer }
        return ansicht(id, pruefungsblock, found?.key)
    }

    // ---------- Adding ----------

    /**
     * Checks the [input] and saves nothing. The result names the student, so that the Benutzer
     * notices a wrong Matrikelnummer. Returns `null` in the same cases as [find].
     */
    fun checkAddition(
        benutzer: AngemeldeterBenutzer,
        id: PruefungsblockId,
        input: AdditionInput,
    ): AdditionCheck? {
        val pruefungsblock = load(benutzer, id) ?: return null
        val target = KorrekturTarget(id, pruefungsblock)
        if (!target.abgeschlossen) return AdditionCheck.NotPossible(target)
        val matrikelnummer = enteredMatrikelnummer(input.matrikelnummer)
        val existing = matrikelnummer?.let { pruefungsblock.bewertungen[it] }
        val name = matrikelnummer?.let(::findName)
        val begruendung = EnteredBegruendung(input.begruendung)
        val errors =
            setOfNotNull(
                when {
                    matrikelnummer == null -> KorrekturError.MATRIKELNUMMER_INVALID
                    existing != null -> KorrekturError.BEWERTUNG_EXISTS
                    name == null -> KorrekturError.MATRIKELNUMMER_UNKNOWN
                    else -> null
                },
                bewertungError(input.bewertung, target.stammdaten),
                begruendung.error?.korrekturError,
            )
        return if (matrikelnummer == null ||
            name == null ||
            input.bewertung == null ||
            errors.isNotEmpty()
        ) {
            AdditionCheck.Rejected(target, errors, existing)
        } else {
            val neu = NeueBewertung(matrikelnummer, name, input.bewertung, begruendung.text)
            AdditionCheck.Accepted(target, neu)
        }
    }

    /**
     * Adds the Bewertung if the [input] is still valid. The [version] is the state that the
     * Benutzer has seen, `null` if the request names none (ADR 7).
     */
    fun add(
        benutzer: AngemeldeterBenutzer,
        id: PruefungsblockId,
        version: EventNummer?,
        input: AdditionInput,
    ): AdditionResult {
        val check = checkAddition(benutzer, id, input) ?: return AdditionResult.NotFound
        if (check !is AdditionCheck.Accepted ||
            version == null ||
            version != check.target.version
        ) {
            return AdditionResult.NotAdded(check, version)
        }
        val neu = check.neu
        val outcome =
            change(
                benutzer,
                id,
                neu.begruendung,
                BewertungHinzufuegen(version, neu.matrikelnummer, neu.bewertung),
            )
        return when (outcome) {
            is ActionOutcome.Accepted -> AdditionResult.Added
            is ActionOutcome.Rejected ->
                when (outcome.reason) {
                    CommandRejection.PRUEFUNGSBLOCK_MISSING -> AdditionResult.NotFound
                    CommandRejection.VERSION_OUTDATED ->
                        checkAddition(benutzer, id, input)
                            ?.let { AdditionResult.NotAdded(it, version) }
                            ?: AdditionResult.NotFound
                    // The same version has the same state, so the check has found everything else.
                    else -> error("Unexpected rejection: ${outcome.reason}")
                }
        }
    }

    // ---------- Changing and deleting ----------

    /**
     * Gives the Bewertung of the [matrikelnummer] the value [neu]. The [letzteEventNummer] is the one of
     * the Bewertung that the Benutzer has seen (ADR 7). The Matrikelnummer says which Bewertung to
     * show if it has another one by now. It is `null` if the request names none.
     */
    fun change(
        benutzer: AngemeldeterBenutzer,
        id: PruefungsblockId,
        matrikelnummer: Matrikelnummer?,
        letzteEventNummer: EventNummer,
        neu: Bewertung?,
        begruendung: String,
    ): KorrekturResult =
        onSeen(benutzer, id, matrikelnummer, letzteEventNummer) { current, seen ->
            val entered = EnteredBegruendung(begruendung)
            val errors =
                setOfNotNull(
                    bewertungError(neu, current.target.stammdaten)
                        ?: KorrekturError.BEWERTUNG_UNCHANGED.takeIf { neu == seen.bewertung },
                    entered.error?.korrekturError,
                )
            when {
                // Only for students whom the Benutzerverzeichnis knows (architecture, 5.2.3).
                seen.name == null ->
                    KorrekturResult.NotSaved(current, KorrekturRefusal.NOT_POSSIBLE)
                neu == null || errors.isNotEmpty() ->
                    KorrekturResult.NotSaved(current, KorrekturRefusal.INPUT, errors)
                else -> {
                    val command = BewertungAendern(seen.matrikelnummer, letzteEventNummer, neu)
                    save(benutzer, id, seen.matrikelnummer, entered.text, command)
                }
            }
        }

    /**
     * Deletes the Bewertung of the [matrikelnummer], see [change]. [endsAbschluss] is what the page
     * has announced: that the Abschluss is revoked, because it is the last Bewertung. Nothing is
     * deleted if that is not true any more, in both directions.
     */
    fun delete(
        benutzer: AngemeldeterBenutzer,
        id: PruefungsblockId,
        matrikelnummer: Matrikelnummer?,
        letzteEventNummer: EventNummer,
        endsAbschluss: Boolean,
        begruendung: String,
    ): KorrekturResult =
        onSeen(benutzer, id, matrikelnummer, letzteEventNummer) { current, seen ->
            val entered = EnteredBegruendung(begruendung)
            val error = entered.error?.korrekturError
            when {
                seen.isLast != endsAbschluss ->
                    KorrekturResult.NotSaved(current, KorrekturRefusal.OTHER_ANNOUNCEMENT)
                error != null ->
                    KorrekturResult.NotSaved(current, KorrekturRefusal.INPUT, setOf(error))
                else -> {
                    val command =
                        BewertungLoeschen(seen.matrikelnummer, letzteEventNummer, endsAbschluss)
                    save(benutzer, id, seen.matrikelnummer, entered.text, command)
                }
            }
        }

    /**
     * Calls [action] with the current state and its Bewertung, if that is still the one that the
     * Benutzer has seen and can be corrected. This comes before the errors of the input, so that
     * nobody corrects an input for a state that he has not seen.
     */
    private fun onSeen(
        benutzer: AngemeldeterBenutzer,
        id: PruefungsblockId,
        matrikelnummer: Matrikelnummer?,
        letzteEventNummer: EventNummer,
        action: (KorrekturAnsicht, KorrigierbareBewertung) -> KorrekturResult,
    ): KorrekturResult {
        val current = ansicht(benutzer, id, matrikelnummer) ?: return KorrekturResult.NotFound
        val seen = current.bewertung?.takeIf { it.letzteEventNummer == letzteEventNummer }
        return when {
            seen == null -> KorrekturResult.NotSaved(current, KorrekturRefusal.OUTDATED)
            !current.target.abgeschlossen ->
                KorrekturResult.NotSaved(current, KorrekturRefusal.NOT_POSSIBLE)
            else -> action(current, seen)
        }
    }

    private fun save(
        benutzer: AngemeldeterBenutzer,
        id: PruefungsblockId,
        matrikelnummer: Matrikelnummer,
        begruendung: String,
        command: PruefungsblockCommand,
    ): KorrekturResult =
        when (val outcome = change(benutzer, id, begruendung, command)) {
            is ActionOutcome.Accepted ->
                KorrekturResult.Saved(abschlussAufgehoben = !outcome.value.abgeschlossen)
            is ActionOutcome.Rejected -> {
                // Somebody else was faster than the lock.
                val refusal =
                    when (outcome.reason) {
                        CommandRejection.PRUEFUNGSBLOCK_MISSING -> null
                        CommandRejection.BEWERTUNG_OUTDATED -> KorrekturRefusal.OUTDATED
                        CommandRejection.NOT_ABGESCHLOSSEN -> KorrekturRefusal.NOT_POSSIBLE
                        CommandRejection.ABSCHLUSS_NOT_AS_EXPECTED ->
                            KorrekturRefusal.OTHER_ANNOUNCEMENT
                        else -> error("Unexpected rejection: ${outcome.reason}")
                    }
                val current = ansicht(benutzer, id, matrikelnummer)
                if (refusal == null || current == null) {
                    KorrekturResult.NotFound
                } else {
                    KorrekturResult.NotSaved(current, refusal)
                }
            }
        }

    // ---------- For all of them ----------

    private fun change(
        benutzer: AngemeldeterBenutzer,
        id: PruefungsblockId,
        begruendung: String,
        command: PruefungsblockCommand,
    ): ActionOutcome<PruefungsblockBewertungen> =
        repository.changeAllowed(
            benutzer,
            id,
            Aktion.EINZELNE_BEWERTUNG_AENDERN,
            begruendung,
            command,
        )

    private fun load(
        benutzer: AngemeldeterBenutzer,
        id: PruefungsblockId,
    ): PruefungsblockBewertungen? =
        repository.find(id)?.takeIf {
            Rechte.darf(benutzer, Aktion.EINZELNE_BEWERTUNG_AENDERN, it.stammdaten.pruefer)
        }

    private fun ansicht(
        benutzer: AngemeldeterBenutzer,
        id: PruefungsblockId,
        matrikelnummer: Matrikelnummer?,
    ): KorrekturAnsicht? = load(benutzer, id)?.let { ansicht(id, it, matrikelnummer) }

    private fun ansicht(
        id: PruefungsblockId,
        pruefungsblock: PruefungsblockBewertungen,
        matrikelnummer: Matrikelnummer?,
    ): KorrekturAnsicht {
        val bewertungen = pruefungsblock.bewertungen
        val bewertung =
            matrikelnummer?.let { bewertungen[it] }?.let {
                KorrigierbareBewertung(
                    matrikelnummer,
                    findName(matrikelnummer),
                    it.bewertung,
                    it.letzteEventNummer,
                    isLast = bewertungen.size == 1,
                )
            }
        return KorrekturAnsicht(KorrekturTarget(id, pruefungsblock), bewertung)
    }

    /** Also of students who have left the university (requirements, section 6.2). */
    private fun findName(matrikelnummer: Matrikelnummer): PersonName? =
        directory.findStudenten(setOf(matrikelnummer))[matrikelnummer]?.name

    private fun bewertungError(
        bewertung: Bewertung?,
        stammdaten: PruefungsblockStammdaten,
    ): KorrekturError? =
        when {
            bewertung == null -> KorrekturError.BEWERTUNG_MISSING
            stammdaten.art !in bewertung.arten -> KorrekturError.BEWERTUNG_OTHER_ART
            else -> null
        }
}

/** The Pruefungsblock of a Korrektur, in the state with the [version]. */
class KorrekturTarget(
    val id: PruefungsblockId,
    pruefungsblock: PruefungsblockBewertungen,
) {
    val version: EventNummer = pruefungsblock.letzteEventNummer
    val stammdaten: PruefungsblockStammdaten = pruefungsblock.stammdaten

    /** Only then single Bewertungen can be corrected. */
    val abgeschlossen: Boolean = pruefungsblock.abgeschlossen
}

/** What the pages that change and delete a Bewertung show. */
class KorrekturAnsicht(
    val target: KorrekturTarget,
    /** `null` if it has changed or was deleted in the meantime. */
    val bewertung: KorrigierbareBewertung?,
)

/** A valid Bewertung with what its Korrektur needs. */
class KorrigierbareBewertung(
    val matrikelnummer: Matrikelnummer,
    /** `null` if the student is missing in the Benutzerverzeichnis. */
    val name: PersonName?,
    val bewertung: Bewertung,
    /** The number of the event that has set its value. */
    val letzteEventNummer: EventNummer,
    /** Whether it is the only valid one, so that its deletion revokes the Abschluss. */
    val isLast: Boolean,
)

/** What somebody has entered to add a Bewertung. The [bewertung] is `null` if none is chosen. */
class AdditionInput(
    val matrikelnummer: String,
    val bewertung: Bewertung?,
    val begruendung: String,
)

/** A checked [AdditionInput], as the Benutzer confirms it. */
class NeueBewertung(
    val matrikelnummer: Matrikelnummer,
    /** From the Benutzerverzeichnis. */
    val name: PersonName,
    val bewertung: Bewertung,
    /** As it will be stored. */
    val begruendung: String,
)

/** What is wrong with the input for a Korrektur. */
enum class KorrekturError {
    /** Nothing, no number, or one that is too long. */
    MATRIKELNUMMER_INVALID,

    /** The Benutzerverzeichnis has no student with it. */
    MATRIKELNUMMER_UNKNOWN,

    /** The student has a valid Bewertung already, so it can be changed but not added. */
    BEWERTUNG_EXISTS,

    /** None is chosen. */
    BEWERTUNG_MISSING,

    /** The Art der Bewertung does not allow it. */
    BEWERTUNG_OTHER_ART,

    /** The new value is the current one. */
    BEWERTUNG_UNCHANGED,

    BEGRUENDUNG_MISSING,
    BEGRUENDUNG_INVISIBLE_CHARACTERS,
    BEGRUENDUNG_TOO_LONG,
}

private val BegruendungError.korrekturError: KorrekturError
    get() =
        when (this) {
            BegruendungError.MISSING -> KorrekturError.BEGRUENDUNG_MISSING
            BegruendungError.INVISIBLE_CHARACTERS ->
                KorrekturError.BEGRUENDUNG_INVISIBLE_CHARACTERS
            BegruendungError.TOO_LONG -> KorrekturError.BEGRUENDUNG_TOO_LONG
        }

/** The answer to an [AdditionInput]. Nothing is saved yet. */
sealed interface AdditionCheck {
    val target: KorrekturTarget

    /** The Pruefungsblock is not abgeschlossen. */
    class NotPossible(
        override val target: KorrekturTarget,
    ) : AdditionCheck

    class Rejected(
        override val target: KorrekturTarget,
        val errors: Set<KorrekturError>,
        /** The Bewertung that [KorrekturError.BEWERTUNG_EXISTS] is about. */
        val existing: GueltigeBewertung?,
    ) : AdditionCheck

    class Accepted(
        override val target: KorrekturTarget,
        val neu: NeueBewertung,
    ) : AdditionCheck
}

sealed interface AdditionResult {
    data object Added : AdditionResult

    /** Nothing was added. The [check] is the one of the current state. */
    class NotAdded(
        val check: AdditionCheck,
        seen: EventNummer?,
    ) : AdditionResult {
        /** The Pruefungsblock has changed since the Benutzer has seen it. */
        val outdated: Boolean = seen != check.target.version
    }

    data object NotFound : AdditionResult
}

/** The answer to a request that changes or deletes a Bewertung. */
sealed interface KorrekturResult {
    /** [abschlussAufgehoben] says that the last Bewertung was deleted, and the Abschluss with it. */
    data class Saved(
        val abschlussAufgehoben: Boolean,
    ) : KorrekturResult

    /** Nothing was saved. [current] is the state now, and [errors] are those of the input. */
    class NotSaved(
        val current: KorrekturAnsicht,
        val refusal: KorrekturRefusal,
        val errors: Set<KorrekturError> = emptySet(),
    ) : KorrekturResult

    data object NotFound : KorrekturResult
}

/** Why a Bewertung was neither changed nor deleted. */
enum class KorrekturRefusal {
    INPUT,

    /**
     * The Bewertung has changed since the Benutzer has seen it, or it does not exist any more. That
     * can also be the result of the same request, sent twice.
     */
    OUTDATED,

    /** The deletion would revoke the Abschluss unexpectedly, or not revoke it any more. */
    OTHER_ANNOUNCEMENT,

    /** The Pruefungsblock is not abgeschlossen, or the student of a change is unknown. */
    NOT_POSSIBLE,
}
