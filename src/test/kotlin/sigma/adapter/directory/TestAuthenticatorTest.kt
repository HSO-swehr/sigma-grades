package sigma.adapter.directory

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatIllegalArgumentException
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import sigma.TestBenutzerDirectory
import sigma.domain.Authentication
import sigma.domain.Benutzer
import sigma.domain.BenutzerRolle
import sigma.domain.Benutzerkennung
import sigma.domain.Matrikelnummer

class TestAuthenticatorTest {
    private val nummer = Matrikelnummer.of("123")!!
    private val student =
        Benutzer(kennung("student"), "Vera", "Beispiel", BenutzerRolle.Student(nummer, null))
    private val authenticator = TestAuthenticator("right", TestBenutzerDirectory(student))

    @Test
    fun `accepts every Kennung with the password`() {
        assertThat(authenticator.authenticate(" STUDENT ", "right"))
            .isEqualTo(Authentication.Successful(kennung("student"), nummer))
        assertThat(authenticator.authenticate("unknown", "right"))
            .isEqualTo(Authentication.Successful(kennung("unknown"), null))
    }

    @ParameterizedTest
    @CsvSource("student, wrong", "student, ''", "student, Right", "'', right", "a b, right")
    fun `rejects a wrong password and an invalid Kennung`(
        kennung: String,
        password: String,
    ) {
        assertThat(authenticator.authenticate(kennung, password)).isEqualTo(Authentication.Failed)
    }

    @Test
    fun `needs a password`() {
        assertThatIllegalArgumentException()
            .isThrownBy { TestAuthenticator(" ", TestBenutzerDirectory()) }
    }

    private fun kennung(text: String) = Benutzerkennung.of(text)!!
}
