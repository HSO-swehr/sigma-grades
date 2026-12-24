package sigma.main

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import sigma.domain.Studiengang
import sigma.studiengangId

class StudiengaengeTest {
    @Test
    fun `the list of the release is valid`() {
        assertThat(studiengaenge().all()).contains(
            Studiengang(studiengangId("AI-B"), "Angewandte Informatik"),
            Studiengang(studiengangId("WIN-B"), "Wirtschaftsinformatik"),
        )
    }

    @Test
    fun `the name tells a Bachelor from a Master`() {
        assertThat(studiengaenge().all().map { it.name.lowercase() }).doesNotHaveDuplicates()
    }
}
