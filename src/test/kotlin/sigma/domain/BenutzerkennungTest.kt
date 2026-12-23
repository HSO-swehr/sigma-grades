package sigma.domain

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

class BenutzerkennungTest {
    @ParameterizedTest
    @ValueSource(strings = ["", " ", "a b", "a\u00A0b", "a\u0000b", "a\u200Bb", "a\uDB40\uDC61b"])
    fun `rejects spaces and invisible characters`(text: String) {
        assertThat(Benutzerkennung.of(text)?.value).isNull()
    }
}
