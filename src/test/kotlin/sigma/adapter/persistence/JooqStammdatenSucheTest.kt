package sigma.adapter.persistence

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import sigma.TestDatabase
import sigma.execute
import sigma.kennung

class JooqStammdatenSucheTest {
    private val database = TestDatabase().withTestdaten()
    private val suche = JooqStammdatenSuche(database.asApplication())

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

    @Test
    fun `finds every Studiengang of students and Pruefungen once`() {
        execute(
            database.asApplication(),
            """
            INSERT INTO pruefung VALUES ('2026-WS', '1', '2027-02-01', 'X', 'benotet', false, 1);
            INSERT INTO pruefung_studiengang VALUES
                ('2026-WS', '1', 'Medieninformatik'), ('2026-WS', '1', 'Maschinenbau')
            """,
        )

        assertThat(studiengaenge("INFORMATIK"))
            .containsExactly("Angewandte Informatik", "Medieninformatik", "Wirtschaftsinformatik")
        assertThat(studiengaenge("bau")).containsExactly("Maschinenbau")
        assertThat(studiengaenge("informatik", without = "Medieninformatik", limit = 2))
            .containsExactly("Angewandte Informatik", "Wirtschaftsinformatik")
        assertThat(studiengaenge("informatik wandte")).containsExactly("Angewandte Informatik")
    }

    private fun pruefer(
        words: String,
        without: String? = null,
        limit: Int = 100,
    ) = suche
        .pruefer(words.split(" "), setOfNotNull(without?.let(::kennung)), limit)
        .map { it.kennung.value }

    private fun studiengaenge(
        words: String,
        without: String? = null,
        limit: Int = 100,
    ) = suche.studiengaenge(words.split(" "), setOfNotNull(without), limit)
}
