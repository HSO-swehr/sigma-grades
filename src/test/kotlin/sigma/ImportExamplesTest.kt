package sigma

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import sigma.adapter.excel.ExcelImportFileReader
import sigma.domain.ImportFile
import java.net.http.HttpResponse

/**
 * The two example lists in the repository are what their source in [ImportExamples] says, and
 * importing them one after the other into the test data shows every outcome of a row (user story
 * U20).
 */
class ImportExamplesTest {
    private val client = TestClient(server.url()).apply { login("bbutterblume") }

    @Test
    fun `the example files contain the rows of their source`() {
        val reader = ExcelImportFileReader()

        assertThat(reader.read(ImportExamples.file(ImportExamples.FIRST)))
            .isEqualTo(ImportFile.Rows(ImportExamples.expected(ImportExamples.first)))
        assertThat(reader.read(ImportExamples.file(ImportExamples.CHANGED)))
            .isEqualTo(ImportFile.Rows(ImportExamples.expected(ImportExamples.changed)))
        // What the source says, for the first list: five rows, and the numbers as in Excel.
        val rows = ImportExamples.expected(ImportExamples.first)
        assertThat(rows.map { it.number }).containsExactly(2, 3, 4, 6, 7)
        assertThat(rows.first().datum).isEqualTo("15.02.2027")
        assertThat(rows.first().beginn).isEqualTo("08:00")
        assertThat(rows.last().id).isEmpty()
    }

    @Test
    fun `the first list creates five Pruefungsbloecke, the changed one shows every outcome`() {
        val first = upload(ImportExamples.FIRST)

        assertThat(first.body())
            .contains(
                "5 Prüfungsblöcke werden erstellt und 0 werden geändert, 0 Zeilen werden " +
                    "abgelehnt.",
                // All existing Pruefungsbloecke of the test data stay, in every Semester.
                "14 existierende Prüfungsblöcke bleiben unverändert.",
            ).contains(">Import bestätigen</button>")
        assertThat(follow(confirm(first)).body())
            .contains("Der Import ist gespeichert: 5 Prüfungsblöcke wurden erstellt")
            // With the ten Pruefungsbloecke of the test data in this Semester.
            .contains("Wintersemester 2026/27: 15 Prüfungsblöcke")

        // The same file again has nothing to import.
        assertThat(upload(ImportExamples.FIRST).body())
            .contains(
                "0 Prüfungsblöcke werden erstellt und 0 werden geändert, 1 Zeile wird " +
                    "abgelehnt.",
                "19 existierende Prüfungsblöcke bleiben unverändert.",
            ).contains("Es gibt nichts zu importieren.")

        val changed = upload(ImportExamples.CHANGED)

        assertThat(changed.body()).contains(
            "1 Prüfungsblock wird erstellt und 2 werden geändert, 2 Zeilen werden abgelehnt.",
            "17 existierende Prüfungsblöcke bleiben unverändert.",
        )
        // Every row of the list has its own line, with its outcome in the status cell.
        val html = changed.body()
        assertThat(count(html, "Prüfungsblock wird neu angelegt")).isEqualTo(1)
        assertThat(count(html, "Existierender Prüfungsblock wird geändert")).isEqualTo(2)
        assertThat(count(html, "Existierender Prüfungsblock bleibt unverändert")).isEqualTo(1)
        assertThat(count(html, "Änderung abgelehnt weil")).isEqualTo(2)
        assertThat(html).contains(
            "Studiengang kommt hinzu: Angewandte Künstliche Intelligenz (AKI-B)",
            "Prüfer*in kommt hinzu: Claudia Kranich (ckranich)",
            "Prüfer*innen: Die Kennung „xmuster“ ist nicht bekannt.",
            "demselben Datum, demselben Beginn und denselben Namen.",
        )
        val list = follow(confirm(changed)).body()
        assertThat(list)
            .contains(
                "Der Import ist gespeichert: 1 Prüfungsblock wurde erstellt und 2 wurden " +
                    "geändert. 2 Zeilen wurden abgelehnt. 17 existierende Prüfungsblöcke " +
                    "bleiben unverändert.",
            ).contains("Wintersemester 2026/27: 16 Prüfungsblöcke")
            .contains("Compilerbau", "Mathematik 2, Lineare Algebra")
        // The rejected row has changed nothing.
        assertThat(list).contains("Sabine Fink (sfink)").doesNotContain("xmuster")
    }

    private fun count(
        html: String,
        text: String,
    ): Int = Regex(Regex.escape(text)).findAll(html).count()

    private fun upload(name: String): HttpResponse<String> =
        client.uploadList(ImportExamples.file(name))

    private fun confirm(preview: HttpResponse<String>) = client.confirmImport(preview)

    private fun follow(response: HttpResponse<String>) = client.get(checkNotNull(response.location))

    private companion object {
        val database = TestDatabase().withTestdaten()
        val server = startServer(database, clock = TestClock())

        /** See [ImportExamples] for when the files are written. */
        @JvmStatic
        @BeforeAll
        fun writeExamples() {
            if (System.getenv("SIGMA_WRITE_IMPORT_EXAMPLES") == "1") ImportExamples.write()
        }

        @JvmStatic
        @AfterAll
        fun stop() = server.close()
    }
}
