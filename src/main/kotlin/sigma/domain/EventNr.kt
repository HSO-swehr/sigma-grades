package sigma.domain

/** The number of an event within the stream of its Pruefung. The first one is 1. */
@JvmInline
value class EventNr(
    val value: Int,
) {
    init {
        require(value > 0) { "The number of an event must be positive" }
    }

    val next: EventNr get() = EventNr(value + 1)

    override fun toString() = "$value"
}
