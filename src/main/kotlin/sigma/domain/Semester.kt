package sigma.domain

/** The [jahr] of a Wintersemester is the one in which it begins. */
data class Semester(
    val jahr: Int,
    val art: Semesterart,
) : Comparable<Semester> {
    init {
        require(jahr in YEARS) { "The year must have four digits" }
    }

    val previous: Semester
        get() =
            when (art) {
                Semesterart.SOMMERSEMESTER -> Semester(jahr - 1, Semesterart.WINTERSEMESTER)
                Semesterart.WINTERSEMESTER -> Semester(jahr, Semesterart.SOMMERSEMESTER)
            }

    val next: Semester
        get() =
            when (art) {
                Semesterart.SOMMERSEMESTER -> Semester(jahr, Semesterart.WINTERSEMESTER)
                Semesterart.WINTERSEMESTER -> Semester(jahr + 1, Semesterart.SOMMERSEMESTER)
            }

    override fun compareTo(other: Semester) = compareValuesBy(this, other, { it.jahr }, { it.art })

    /** The notation that [of] reads, for example `2026-WS`. Its text sorts by time, too. */
    override fun toString() = "$jahr-${art.kuerzel}"

    companion object {
        private val YEARS = 1000..9999
        private val FORMAT = Regex("([1-9][0-9]{3})-(SS|WS)")

        /** Returns `null` if the text is not valid. */
        fun of(text: String): Semester? =
            FORMAT.matchEntire(text)?.destructured?.let { (jahr, kuerzel) ->
                Semester(jahr.toInt(), Semesterart.entries.single { it.kuerzel == kuerzel })
            }
    }
}

/** In the order in which they begin within a year. */
enum class Semesterart(
    val kuerzel: String,
) {
    SOMMERSEMESTER("SS"),
    WINTERSEMESTER("WS"),
}
