package sigma.main

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import sigma.domain.Studiengang
import sigma.studiengangId

class StudiengaengeTest {
    @Test
    fun `the list of the release is valid`() {
        assertThat(studiengaenge().all()).contains(
            Studiengang(studiengangId("AI"), "Angewandte Informatik"),
            Studiengang(studiengangId("WIN"), "Wirtschaftsinformatik"),
        )
    }
}
