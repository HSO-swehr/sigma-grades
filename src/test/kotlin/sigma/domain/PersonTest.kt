package sigma.domain

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatIllegalArgumentException
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

class PersonTest {
    @Test
    fun `Kennungen ignore upper case and spaces around them`() {
        assertThat(Benutzerkennung.of(" AMüller\t")).isEqualTo(Benutzerkennung.of("amüller"))
        assertThat(Benutzerkennung.of(" AMüller\t")?.value).isEqualTo("amüller")
    }

    @ParameterizedTest
    @CsvSource("ΟΣ, οσ", "ΟΣ, ος", "STRAẞE, straße", "𐐀, 𐐨", "İX, ix")
    fun `Kennungen that only differ in case are equal`(
        first: String,
        second: String,
    ) {
        assertThat(Benutzerkennung.of(first)).isEqualTo(Benutzerkennung.of(second))
    }

    @Test
    fun `Kennungen with different letters are different`() {
        assertThat(Benutzerkennung.of("straße")).isNotEqualTo(Benutzerkennung.of("strasse"))
        assertThat(Benutzerkennung.of("müller")).isNotEqualTo(Benutzerkennung.of("muller"))
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "  ", "a b", "a\nb", "a\u0000b", "a\u00A0b", "a\u200Bb"])
    fun `rejects invalid Kennungen`(text: String) {
        assertThat(Benutzerkennung.of(text)?.value).isNull()
    }

    @ParameterizedTest
    @ValueSource(strings = ["1", "123456", " 123456 ", "\u00A0123456\t", "12345678901234567890"])
    fun `accepts Matrikelnummern without the spaces around them`(text: String) {
        assertThat(Matrikelnummer.of(text)?.value).isEqualTo(text.trim())
    }

    @ParameterizedTest
    @ValueSource(strings = ["", " ", "0", "012345", "12 345", "12a", "-1", "1.0", "１２", "12\n3"])
    fun `rejects invalid Matrikelnummern`(text: String) {
        assertThat(Matrikelnummer.of(text)?.value).isNull()
    }

    @Test
    fun `a student needs a Matrikelnummer and nobody else may have one`() {
        assertThatIllegalArgumentException().isThrownBy { person(setOf(Rolle.STUDENT), null) }
        assertThatIllegalArgumentException().isThrownBy { person(setOf(Rolle.PRUEFER), "1") }
        assertThatIllegalArgumentException().isThrownBy { person(emptySet(), "1") }
    }

    @Test
    fun `names must not be empty`() {
        val person = person(emptySet(), null)
        assertThatIllegalArgumentException().isThrownBy { person.copy(vorname = " ") }
        assertThatIllegalArgumentException().isThrownBy { person.copy(nachname = "") }
        assertThatIllegalArgumentException().isThrownBy { person.copy(studiengang = "") }
    }

    @Test
    fun `the text for logs contains only the Kennung`() {
        assertThat(person(setOf(Rolle.STUDENT), "123456").toString()).isEqualTo("Person(kennung)")
    }

    private fun person(
        rollen: Set<Rolle>,
        nummer: String?,
    ) = Person(
        Benutzerkennung.of("kennung")!!,
        "Vera",
        "Beispiel",
        rollen,
        nummer?.let(Matrikelnummer::of),
        null,
    )
}
