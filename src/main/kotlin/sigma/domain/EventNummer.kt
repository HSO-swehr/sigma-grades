package sigma.domain

/** The number of an event within the events of its Pruefungsblock. The first one is 1. */
@JvmInline
value class EventNummer(
    val value: Int,
) {
    init {
        require(value > 0) { "The number of an event must be positive" }
    }

    val next: EventNummer get() = EventNummer(value + 1)

    override fun toString() = "$value"

    companion object {
        val FIRST = EventNummer(1)
    }
}
