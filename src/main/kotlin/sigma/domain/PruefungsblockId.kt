package sigma.domain

import java.util.UUID

/**
 * Identifies a Pruefungsblock. sigma creates it, nothing of it comes from outside or says anything
 * about the Pruefungsblock (ADR 6).
 */
@JvmInline
value class PruefungsblockId(
    val value: UUID,
) {
    /** The notation that [of] reads. */
    override fun toString() = "$value"

    companion object {
        private val FORMAT =
            Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")

        fun create() = PruefungsblockId(UUID.randomUUID())

        /**
         * Returns `null` if the text is not valid. Accepts only the notation of [toString], so
         * that a Pruefungsblock has exactly one address.
         */
        fun of(text: String): PruefungsblockId? =
            text.takeIf(FORMAT::matches)?.let { PruefungsblockId(UUID.fromString(it)) }
    }
}
