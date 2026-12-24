package sigma.domain

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatIllegalArgumentException
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import sigma.STAMMDATEN
import java.time.LocalTime
import java.util.UUID

class PruefungsblockTest {
    @Test
    fun `a new ID is random and can be read from its text`() {
        val id = PruefungsblockId.create()

        assertThat(PruefungsblockId.of("$id")).isEqualTo(id)
        assertThat(PruefungsblockId.create()).isNotEqualTo(id)
    }

    @Test
    fun `the text of an ID is the usual notation of a UUID`() {
        val text = "0f8fad5b-d9cb-469f-a165-70867728950e"

        assertThat(PruefungsblockId.of(text)).isEqualTo(PruefungsblockId(UUID.fromString(text)))
        assertThat("${PruefungsblockId.of(text)}").isEqualTo(text)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "",
            "anlegen",
            "0F8FAD5B-D9CB-469F-A165-70867728950E",
            "0f8fad5bd9cb469fa16570867728950e",
            "{0f8fad5b-d9cb-469f-a165-70867728950e}",
            " 0f8fad5b-d9cb-469f-a165-70867728950e",
            "0f8fad5b-d9cb-469f-a165-70867728950e\n",
            "0f8fad5b-d9cb-469f-a165-70867728950",
            "0f8fad5b-d9cb-469f-a165-70867728950g",
            // Java reads this as a UUID.
            "1-2-3-4-5",
        ],
    )
    fun `rejects every other notation of an ID`(text: String) {
        assertThat(PruefungsblockId.of(text)).isNull()
    }

    @Test
    fun `a Pruefungsblock has at least one name and no name twice`() {
        listOf(
            emptyList(),
            listOf("Informatik 1", " "),
            listOf(""),
            listOf("Informatik 1", "Informatik 2", "Informatik 1"),
        ).forEach { namen ->
            assertThatIllegalArgumentException()
                .describedAs("$namen")
                .isThrownBy { STAMMDATEN.copy(namen = namen) }
        }
    }

    @Test
    fun `the names keep their order`() {
        val namen = listOf("Informatik 2", "Informatik 1", "Algorithmen")

        assertThat(STAMMDATEN.copy(namen = namen).namen).isEqualTo(namen)
        assertThat(
            STAMMDATEN.copy(namen = namen),
        ).isNotEqualTo(STAMMDATEN.copy(namen = namen.sorted()))
    }

    @Test
    fun `the Beginn has no seconds`() {
        listOf(LocalTime.of(8, 0, 1), LocalTime.of(8, 0, 0, 1)).forEach { beginn ->
            assertThatIllegalArgumentException().isThrownBy { STAMMDATEN.copy(beginn = beginn) }
        }
        assertThat(STAMMDATEN.copy(beginn = LocalTime.of(23, 59)).beginn)
            .isEqualTo(LocalTime.of(23, 59))
    }

    /** Stored events are read with this type, so a later limit must not make them unreadable. */
    @Test
    fun `the limits for input do not apply to the Stammdaten`() {
        val namen = (1..21).map { "$it".repeat(201) }

        assertThat(STAMMDATEN.copy(namen = namen).namen).hasSize(21)
    }
}
