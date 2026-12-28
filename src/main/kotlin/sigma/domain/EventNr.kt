package sigma.domain

/** The number of an event within the events of its Pruefungsblock. The first one is 1. */
// Q: shoulkd be named EventNummer
@JvmInline
value class EventNr(
    val value: Int,
) {
    init {
        require(value > 0) { "The number of an event must be positive" }
    }

    val next: EventNr get() = EventNr(value + 1)

    override fun toString() = "$value"

    companion object {
        val FIRST = EventNr(1)
    }
}
