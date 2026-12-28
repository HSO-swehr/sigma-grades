package sigma.application

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import sigma.domain.StudiengangId
import sigma.main.studiengaenge

/** The search for Studiengaenge in the real list (user stories U6 and U14). */
class StudiengangSearchTest {
    private val directory = studiengaenge()

    @ParameterizedTest
    @CsvSource(
        "Künstliche,    AKI-B",
        "KUENSTLICHE,   AKI-B",
        "kunstlich,     AKI-B",
        "Gebaeude,      EGT-B",
        "gebaudetechn,  EGT-B",
        "aki-b,         AKI-B",
        "win-m,         WIN-M",
    )
    fun `finds the name in other spellings, and the ID`(
        word: String,
        id: String,
    ) {
        assertThat(found(word)).containsExactly(id)
    }

    @Test
    fun `every word has to occur`() {
        assertThat(found("hoeheres", "elektro")).containsExactly("EI-BS-M")
        assertThat(found("hoeheres")).contains("EI-BS-M", "IW-BS-M", "MK-BS-M", "MW-BS-M")
        assertThat(found("hoeheres", "gebaeude")).isEmpty()
    }

    /** "EI" is not in "Angewandte Informatik", as it would be without the space. */
    @Test
    fun `the other spellings find nothing further for an ID`() {
        assertThat(directory.all()).isNotEmpty().allSatisfy {
            assertThat(found(it.id.value)).isEqualTo(containing(it.id.value))
        }
    }

    /** Such a word is empty in the other spellings and would occur everywhere. */
    @Test
    fun `a word without a letter or a digit is only compared as it is`() {
        assertThat(found("-")).isEqualTo(containing("-")).isNotEmpty()
        assertThat(found("+")).isEmpty()
        assertThat(found("´")).isEmpty()
    }

    private fun found(vararg words: String): List<String> =
        directory
            .search(words.toList(), without = emptySet<StudiengangId>(), limit = 100)
            .map { it.id.value }

    /** Those with exactly this text in the name or the ID, apart from upper and lower case. */
    private fun containing(text: String): List<String> =
        directory
            .all()
            .filter { text.lowercase() in "${it.name}\n${it.id.value}".lowercase() }
            .map { it.id.value }
}
