package sigma.domain

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatIllegalArgumentException
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import sigma.studiengangId

class StudiengangTest {
    @ParameterizedTest
    @ValueSource(strings = ["AI", " WIN ", "a", "X-2b", "3D", "Ü"])
    fun `accepts IDs without the spaces around them`(text: String) {
        assertThat(StudiengangId.of(text)?.value).isEqualTo(text.trim())
    }

    @ParameterizedTest
    @ValueSource(strings = ["", " ", "AI3", "WIN10", "AI 3", "3", "A\u0000I", "A\u200BI"])
    fun `rejects empty IDs, a Fachsemester and invisible characters`(text: String) {
        assertThat(StudiengangId.of(text)?.value).isNull()
    }

    @Test
    fun `rejects an empty name`() {
        assertThatIllegalArgumentException().isThrownBy { Studiengang(studiengangId("AI"), " ") }
    }
}
