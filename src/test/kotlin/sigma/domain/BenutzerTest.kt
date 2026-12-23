package sigma.domain

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatIllegalArgumentException
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

class BenutzerTest {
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
    fun `names must not be empty`() {
        val benutzer = benutzer(null)
        assertThatIllegalArgumentException().isThrownBy { benutzer.copy(vorname = " ") }
        assertThatIllegalArgumentException().isThrownBy { benutzer.copy(nachname = "") }
    }

    @Test
    fun `inactive people have no other Rolle than Student`() {
        listOf(student(null), null).forEach { benutzer(it).copy(aktiv = false) }
        listOf(Rolle.Pruefer, Rolle.Pruefungsamt).forEach {
            assertThatIllegalArgumentException()
                .isThrownBy { benutzer(it).copy(aktiv = false) }
        }
    }

    @Test
    fun `a Studiengang may be missing but not empty`() {
        assertThat(student(null).studiengang).isNull()
        assertThatIllegalArgumentException().isThrownBy { student("") }
        assertThatIllegalArgumentException().isThrownBy { student(" ") }
    }

    @Test
    fun `the texts for logs contain no personal data except the Kennung`() {
        val student = student("Informatik")

        assertThat(student.toString()).isEqualTo("Student")
        assertThat(benutzer(student).toString()).isEqualTo("Benutzer(kennung)")
    }

    private fun student(studiengang: String?) =
        Rolle.Student(Matrikelnummer.of("123456")!!, studiengang)

    private fun benutzer(rolle: Rolle?) =
        Benutzer(Benutzerkennung.of("kennung")!!, "Vera", "Beispiel", rolle)
}
