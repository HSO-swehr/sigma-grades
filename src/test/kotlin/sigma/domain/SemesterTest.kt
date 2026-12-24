package sigma.domain

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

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
    @ValueSource(strings = ["", "2026", "2026-ws", "26-WS", "0026-WS", " 2026-WS", "2026-WS1"])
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
}
