package sigma.domain

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatIllegalArgumentException
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import sigma.studiengangId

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
    fun `Matrikelnummern have the order of the numbers and Kennungen that of the text`() {
        val nummern = listOf("9", "10", "99999", "100001", "100002", "12345678901234567890")
        val kennungen = listOf("a", "aa", "ab", "b")

        assertThat(
            nummern
                .reversed()
                .map { Matrikelnummer.of(it)!! }
                .sorted()
                .map { it.value },
        ).isEqualTo(nummern)
        assertThat(
            kennungen
                .reversed()
                .map { Benutzerkennung.of(it)!! }
                .sorted()
                .map { it.value },
        ).isEqualTo(kennungen)
        assertThat(Matrikelnummer.of("10")!!.compareTo(Matrikelnummer.of("10")!!)).isZero()
    }

    @Test
    fun `names must not be empty`() {
        val benutzer = benutzer(null)
        assertThatIllegalArgumentException().isThrownBy { benutzer.copy(vorname = " ") }
        assertThatIllegalArgumentException().isThrownBy { benutzer.copy(nachname = "") }
    }

    @Test
    fun `a Fachsemester is positive but may be missing`() {
        val studiengang = studiengangId("AI")
        assertThat(Kohorte(studiengang).fachsemester).isNull()
        assertThat(Kohorte(studiengang, 3).fachsemester).isEqualTo(3)
        assertThatIllegalArgumentException().isThrownBy { Kohorte(studiengang, 0) }
    }

    @Test
    fun `the texts for logs contain no personal data except the Kennung`() {
        val nummer = Matrikelnummer.of("123456")!!
        val student = BenutzerRolle.Student(nummer, Kohorte(studiengangId("AI"), 3))

        assertThat(student.toString()).isEqualTo("Student")
        assertThat(benutzer(student).toString()).isEqualTo("Benutzer(kennung)")
        assertThat(benutzer(student).name).isEqualTo(PersonName("Vera", "Beispiel"))
        assertThat(benutzer(student).name.toString()).isEqualTo("PersonName")
    }

    private fun benutzer(rolle: BenutzerRolle?) =
        Benutzer(Benutzerkennung.of("kennung")!!, "Vera", "Beispiel", rolle)
}
