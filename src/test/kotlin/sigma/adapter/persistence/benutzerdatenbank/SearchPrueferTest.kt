package sigma.adapter.persistence.benutzerdatenbank

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import sigma.TestDatabase
import sigma.execute
import sigma.kennung

class SearchPrueferTest {
    private val database = TestDatabase().withTestdaten()
    private val directory = JooqBenutzerDirectory(database.asApplication())

    @ParameterizedTest
    @CsvSource(
        "fischer,          'sfischer,tfischer'",
        "FISCHER,          'sfischer,tfischer'",
        "fischer thom,     tfischer",
        "tfisch,           tfischer",
        "KÖNIG,            bkoenig",
        "fischer dupont,   ''",
        // Student, Pruefungsamt and somebody without a Rolle.
        "Müller,           ''",
        "Hoffmann,         ''",
        "Rollenlos,        ''",
        // No wildcards.
        "%,                ''",
        "_,                ''",
    )
    fun `every word must occur in the name or the Kennung of a Pruefer`(
        words: String,
        expected: String,
    ) {
        assertThat(pruefer(words).joinToString(",")).isEqualTo(expected)
    }

    @Test
    fun `results are sorted by name, limited and without those that are already selected`() {
        assertThat(pruefer("n")).containsExactly("cdupont", "sfischer", "bkoenig", "gwagner")
        assertThat(pruefer("n", limit = 2)).containsExactly("cdupont", "sfischer")
        assertThat(pruefer("n", without = "cdupont", limit = 1)).containsExactly("sfischer")
    }

    @Test
    fun `inactive people are not found`() {
        execute(
            database.asApplication(),
            "UPDATE benutzer SET aktiv = false, rolle = NULL WHERE kennung = 'tfischer'",
        )
        assertThat(pruefer("fischer")).containsExactly("sfischer")
    }

    private fun pruefer(
        words: String,
        without: String? = null,
        limit: Int = 100,
    ) = directory
        .searchPruefer(words.split(" "), setOfNotNull(without?.let(::kennung)), limit)
        .map { it.kennung.value }
}
