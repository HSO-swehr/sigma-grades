package sigma.domain

/** The result of an action that the rules can reject. */
sealed interface Outcome<out T> {
    data class Accepted<T>(
        val value: T,
    ) : Outcome<T>

    data class Rejected(
        val reason: RejectionReason,
    ) : Outcome<Nothing>
}

/** Every group of commands has its own reasons. */
interface RejectionReason
