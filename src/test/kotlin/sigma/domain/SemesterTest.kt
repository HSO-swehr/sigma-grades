package sigma.domain

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import java.time.LocalDate

class SemesterTest {
    @Test
    fun `Semester are sorted by time, also as text`() {
        val sorted = listOf("2025-WS", "2026-SS", "2026-WS", "2027-SS")

        assertThat(
            sorted
                .shuffled()
                .map { Semester.of(it)!! }
                .sorted()
                .map { "$it" },
        ).isEqualTo(sorted)
        assertThat(sorted.sorted()).isEqualTo(sorted)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "",
            "2026",
            "2026-ws",
            "26-WS",
            "0026-WS",
            " 2026-WS",
            "2026-WS1",
            // The one before the first year that somebody can enter.
            "999-WS",
            "0999-WS",
        ],
    )
    fun `rejects invalid Semester`(text: String) {
        assertThat(Semester.of(text)).isNull()
    }

    @ParameterizedTest
    @CsvSource("2026-WS, 2027-SS", "2027-SS, 2027-WS")
    fun `knows the next and the previous Semester`(
        earlier: String,
        later: String,
    ) {
        assertThat(Semester.of(earlier)!!.next).isEqualTo(Semester.of(later))
        assertThat(Semester.of(later)!!.previous).isEqualTo(Semester.of(earlier))
    }

    /** Requirements, section 4.1. */
    @ParameterizedTest
    @CsvSource(
        "2027-SS, 2027-03-01, 2027-08-31",
        "2026-WS, 2026-09-01, 2027-02-28",
        // The last day of February in a leap year.
        "2027-WS, 2027-09-01, 2028-02-29",
        "2028-SS, 2028-03-01, 2028-08-31",
    )
    fun `a Semester reaches from its first to its last day`(
        text: String,
        first: LocalDate,
        last: LocalDate,
    ) {
        val semester = Semester.of(text)!!

        assertThat(semester.firstDay).isEqualTo(first)
        assertThat(semester.lastDay).isEqualTo(last)
        assertThat(first in semester).isTrue()
        assertThat(last in semester).isTrue()
        assertThat(first.plusMonths(2) in semester).isTrue()
        assertThat(first.minusDays(1) in semester).isFalse()
        assertThat(last.plusDays(1) in semester).isFalse()
    }

    @ParameterizedTest
    @CsvSource(
        "2027-02-28, 2026-WS",
        "2027-03-01, 2027-SS",
        "2027-08-31, 2027-SS",
        "2027-09-01, 2027-WS",
        "2027-12-31, 2027-WS",
        "2028-01-01, 2027-WS",
        "2028-02-29, 2027-WS",
        "2028-03-01, 2028-SS",
    )
    fun `every Datum is in exactly one Semester`(
        datum: LocalDate,
        expected: String,
    ) {
        val arten = Semesterart.entries
        val semesters = (2025..2029).flatMap { jahr -> arten.map { Semester(jahr, it) } }

        assertThat(semesters.filter { datum in it }.map { "$it" }).containsExactly(expected)
        assertThat("${Semester.containing(datum)}").isEqualTo(expected)
    }

    /** Every Datum that somebody can enter has a year with four digits (user story U6). */
    @ParameterizedTest
    @CsvSource(
        "1000-01-01, 999, WINTERSEMESTER",
        "1000-02-28, 999, WINTERSEMESTER",
        "1000-03-01, 1000, SOMMERSEMESTER",
        "9999-02-28, 9998, WINTERSEMESTER",
        "9999-08-31, 9999, SOMMERSEMESTER",
        "9999-12-31, 9999, WINTERSEMESTER",
    )
    fun `the first and the last possible Datum have a Semester, too`(
        datum: LocalDate,
        jahr: Int,
        art: Semesterart,
    ) {
        val semester = Semester.containing(datum)

        assertThat(semester).isEqualTo(Semester(jahr, art))
        assertThat(datum in semester).isTrue()
    }

    @Test
    fun `every day of a leap year and of the year before is in its Semester`() {
        val first = LocalDate.of(2027, 1, 1)

        val days = first.datesUntil(LocalDate.of(2029, 1, 1)).toList()

        assertThat(days).hasSize(365 + 366).allSatisfy {
            assertThat(it in Semester.containing(it)).isTrue()
        }
    }

    @ParameterizedTest
    @ValueSource(strings = ["2026-SS", "2026-WS", "2027-SS", "2027-WS", "2028-SS"])
    fun `the next Semester begins on the day after the last one`(text: String) {
        val semester = Semester.of(text)!!

        assertThat(semester.next.firstDay).isEqualTo(semester.lastDay.plusDays(1))
        assertThat(semester.previous.lastDay).isEqualTo(semester.firstDay.minusDays(1))
    }
}
