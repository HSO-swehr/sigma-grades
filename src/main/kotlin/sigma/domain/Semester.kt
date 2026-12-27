package sigma.domain

import java.time.LocalDate
import java.time.Month

/**
 * A range of dates (requirements, section 4.1). A Pruefungsblock does not store its Semester, it
 * belongs to the one that contains its Datum. The [jahr] of a Wintersemester is the one in which
 * it begins.
 */
data class Semester(
    val jahr: Int,
    val art: Semesterart,
) : Comparable<Semester> {
    init {
        require(jahr in YEARS) { "The year is out of range" }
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

    /** 1 March for a Sommersemester, 1 September for a Wintersemester. */
    val firstDay: LocalDate
        get() =
            when (art) {
                Semesterart.SOMMERSEMESTER -> LocalDate.of(jahr, Month.MARCH, 1)
                Semesterart.WINTERSEMESTER -> LocalDate.of(jahr, Month.SEPTEMBER, 1)
            }

    /** 31 August for a Sommersemester, the last day of February of the next year otherwise. */
    val lastDay: LocalDate
        get() =
            when (art) {
                Semesterart.SOMMERSEMESTER -> LocalDate.of(jahr, Month.AUGUST, 31)
                Semesterart.WINTERSEMESTER -> LocalDate.of(jahr + 1, Month.MARCH, 1).minusDays(1)
            }

    operator fun contains(datum: LocalDate): Boolean = datum in firstDay..lastDay

    override fun compareTo(other: Semester) = compareValuesBy(this, other, { it.jahr }, { it.art })

    /** The notation that [of] reads, for example `2026-WS`. Such texts sort by time, too. */
    override fun toString() = "$jahr-${art.kuerzel}"

    companion object {
        /**
         * Nobody enters a Datum or a Semester before the year 1000. But January and February of
         * that year belong to the Wintersemester that begins in 999.
         */
        private val YEARS = 999..9999
        private val FORMAT = Regex("([1-9][0-9]{3})-(SS|WS)")

        /** Returns `null` if the text is not valid. The year must have four digits. */
        fun of(text: String): Semester? =
            FORMAT.matchEntire(text)?.destructured?.let { (jahr, kuerzel) ->
                Semester(jahr.toInt(), Semesterart.entries.single { it.kuerzel == kuerzel })
            }

        /** The one that contains the [datum]. */
        fun containing(datum: LocalDate): Semester =
            when (datum.month) {
                in Month.MARCH..Month.AUGUST -> Semester(datum.year, Semesterart.SOMMERSEMESTER)
                in Month.SEPTEMBER..Month.DECEMBER ->
                    Semester(datum.year, Semesterart.WINTERSEMESTER)
                else -> Semester(datum.year - 1, Semesterart.WINTERSEMESTER)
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
