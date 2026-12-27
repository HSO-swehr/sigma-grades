package sigma.domain

/**
 * Marks what creates a [PruefungsblockScope] or an [EigeneBewertungenScope]. Only `Rechte` may opt
 * in (ADR 10), everywhere else the compiler rejects the call.
 */
@RequiresOptIn(level = RequiresOptIn.Level.ERROR)
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CONSTRUCTOR)
annotation class CreatesScope

/**
 * Which Pruefungsbloecke a query for a list may return. A query demands it as a parameter, so none
 * can be written without this restriction by accident. The cases are no data classes, because
 * `copy` would create one without the opt-in.
 */
sealed interface PruefungsblockScope {
    class All
        @CreatesScope
        constructor() : PruefungsblockScope

    /** Only those to which the [pruefer] is assigned. */
    class AssignedTo
        @CreatesScope
        constructor(
            val pruefer: Benutzerkennung,
        ) : PruefungsblockScope
}

/**
 * Whose Bewertungen a query for a student may return: those of the student with the
 * [matrikelnummer]. It is no [PruefungsblockScope], because students never get whole
 * Pruefungsbloecke. Like there, a data class would have a `copy` without the opt-in.
 */
class EigeneBewertungenScope
    @CreatesScope
    constructor(
        val matrikelnummer: Matrikelnummer,
    )
