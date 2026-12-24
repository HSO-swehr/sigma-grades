package sigma.domain

/** The result of an action that the rules can reject. */
sealed interface ActionOutcome<out T> {
    data class Accepted<T>(
        val value: T,
    ) : ActionOutcome<T>

    data class Rejected(
        val reason: RejectionReason,
    ) : ActionOutcome<Nothing>
}

/** Every group of commands has its own reasons. */
interface RejectionReason
