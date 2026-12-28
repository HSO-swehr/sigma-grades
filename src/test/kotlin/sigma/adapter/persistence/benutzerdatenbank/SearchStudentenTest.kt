package sigma.adapter.persistence.benutzerdatenbank

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import sigma.TestDatabase
import sigma.domain.Benutzer
import sigma.domain.BenutzerRolle
import sigma.execute
import sigma.kennung
import sigma.matrikelnummer
import sigma.testBenutzer

class SearchStudentenTest {
    private val database = TestDatabase().withBenutzer()
    private val directory = JooqBenutzerDirectory(database.asApplication())

    @ParameterizedTest
    @CsvSource(
        "Müller,           amueller",
        "Anna,             'amueller,hvogel'",
        "Anna Müller,      amueller",
        "müller ANNA,      amueller",
        // Other spellings (user story U8).
        "mueller,          amueller",
        "Muller,           amueller",
        "yildiz ayse,      ayildiz",
        "gross,            jgross",
        "pawel,            pkowalski",
        "lefevre,          rlefevre",
        "obrien,           sobrien",
        "vandenberg,       lvdberg",
        "karlheinz,        ksschulz",
        // The Matrikelnummer.
        "100001,           amueller",
        "00001,            amueller",
        "10001,            'fbecker,dkaiser,pkowalski,emaier,emeier,nohnefach,hvogel'",
        "100012 meier,     emeier",
        "meier 0012 emma,  emeier",
        "1000011,          ''",
        // Every word fits somebody, but not the same person.
        "Müller René,      ''",
        "Müller 100002,    ''",
        // The Kennung and the Studiengang are not searched.
        "amueller,         ''",
        "ksschulz,         ''",
        "AI-B,             ''",
        // A Pruefer, somebody of the Pruefungsamt and somebody without a Rolle.
        "Fischer,          ''",
        "Hoffmann,         ''",
        "Rollenlos,        ''",
        // No wildcards.
        "%,                ''",
        "_,                ''",
        "-,                ksschulz",
    )
    fun `every word must occur in the name or the Matrikelnummer of a student`(
        words: String,
        expected: String,
    ) {
        assertThat(studenten(words).joinToString(",")).isEqualTo(expected)
    }

    @Test
    fun `a student is found with all data`() {
        val expected = testBenutzer().single { it.kennung == kennung("rlefevre") }

        assertThat(directory.searchStudenten(listOf("lefevre"), 1)).containsExactly(expected)
    }

    @Test
    fun `results are sorted by Nachname, Vorname and Matrikelnummer, and limited`() {
        val same =
            listOf(
                student("x1", "Berta", "Zöllner", "200003"),
                student("x2", "Anton", "Zöllner", "200009"),
                student("x3", "Berta", "Zöllner", "200001"),
                student("x4", "Zoe", "Zobel", "200002"),
            )
        JooqBenutzerRepository(database.asMigration()).addOrUpdate(testBenutzer() + same)
        val sorted = listOf("x4", "x2", "x3", "x1")

        assertThat(studenten("20000")).isEqualTo(sorted)
        (1..4).forEach { assertThat(studenten("20000", it)).isEqualTo(sorted.take(it)) }
    }

    @Test
    fun `an inactive student is found`() {
        execute(
            database.asMigration(),
            "UPDATE benutzer SET aktiv = false WHERE kennung = 'amueller'",
        )
        assertThat(studenten("mueller")).containsExactly("amueller")
    }

    private fun student(
        kennung: String,
        vorname: String,
        nachname: String,
        nummer: String,
    ) = Benutzer(
        kennung(kennung),
        vorname,
        nachname,
        BenutzerRolle.Student(matrikelnummer(nummer), null),
    )

    private fun studenten(
        words: String,
        limit: Int = 100,
    ) = directory.searchStudenten(words.split(" "), limit).map { it.kennung.value }
}
