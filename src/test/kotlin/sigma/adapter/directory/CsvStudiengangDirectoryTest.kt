package sigma.adapter.directory

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import sigma.domain.Studiengang
import sigma.studiengangId

class CsvStudiengangDirectoryTest {
    @Test
    fun `returns the Studiengaenge in the order of the file`() {
        val directory = directory("id;name", " WIN ; Wirtschaft ", "", "BÜ;\"Büro; Übung\"")

        assertThat(directory.all()).containsExactly(
            Studiengang(studiengangId("WIN"), "Wirtschaft"),
            Studiengang(studiengangId("BÜ"), "Büro; Übung"),
        )
    }

    @Test
    fun `finds a Studiengang by its exact ID`() {
        val directory = directory("name;id", "Wirtschaft;WIN", "Informatik;AI")

        assertThat(directory.find(studiengangId("AI"))?.name).isEqualTo("Informatik")
        assertThat(directory.find(studiengangId("ai"))).isNull()
        assertThat(directory.find(studiengangId("A"))).isNull()
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "",
            "id;name",
            "AI;Informatik",
            "id\nAI",
            "id;name\nAI",
            "id;name\nAI;Informatik;x",
            "id;name\nAI; ",
            "id;name\n;Informatik",
            "id;name\nAI3;Informatik",
            "id;name\nAI;Informatik\nAI;Andere",
            "id;name\nAI;\"Informatik",
        ],
    )
    fun `rejects an invalid file`(text: String) {
        assertThatThrownBy { directory(text) }.isInstanceOf(RuntimeException::class.java)
    }

    @Test
    fun `rejects another encoding than UTF-8`() {
        val bytes = "id;name\nBÜ;Büro".toByteArray(Charsets.ISO_8859_1)

        assertThatThrownBy { CsvStudiengangDirectory { bytes.inputStream() }.all() }.isNotNull()
    }

    private fun directory(vararg lines: String) =
        CsvStudiengangDirectory { lines.joinToString("\n").byteInputStream() }
}
