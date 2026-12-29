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
                // All existing Pruefungsbloecke of the test data stay, in every Semester.
                "5 Prüfungsblöcke werden neu erstellt. 0 bereits existierende werden geändert, " +
                    "14 bleiben unverändert. 0 Zeilen aus der Datei werden abgelehnt.",
            ).contains(">Import bestätigen</button>")
        assertThat(follow(confirm(first)).body())
            .contains("Der Import ist gespeichert: 5 Prüfungsblöcke wurden neu erstellt.")
            // With the ten Pruefungsbloecke of the test data in this Semester.
            .contains("Wintersemester 2026/27: 15 Prüfungsblöcke")

        // The same file again has nothing to import.
        assertThat(upload(ImportExamples.FIRST).body())
            .contains(
                "0 Prüfungsblöcke werden neu erstellt. 0 bereits existierende werden geändert, " +
                    "19 bleiben unverändert. 1 Zeile aus der Datei wird abgelehnt.",
            ).contains("Es gibt nichts zu importieren.")

        val changed = upload(ImportExamples.CHANGED)

        assertThat(changed.body()).contains(
            "1 Prüfungsblock wird neu erstellt. 2 bereits existierende werden geändert, " +
                "17 bleiben unverändert. 2 Zeilen aus der Datei werden abgelehnt.",
        )
        assertThat(previewRows(changed.body())).containsExactly(
            PREVIEW_HEADERS,
            listOf("2", "15.02.2027", "08:00", "Mathematik 1|Analysis", "gadler") +
                listOf("benotet", "AI-B,AKI-B", "unverändert"),
            listOf("3", "15.02.2027", "14:00", "Mathematik 2|Lineare Algebra") +
                listOf("mmeise,wzeisig", "benotet", "AI-B,AKI-B") +
                listOf(
                    "geändert",
                    "Bisher:",
                    "- 15.02.2027, 13:00 Uhr",
                    "- Mathematik 2",
                    "Änderungen:",
                    "- Beginn: 14:00 Uhr",
                    "- Name: Mathematik 2",
                    "- Name: Lineare Algebra",
                    "- Prüfer*in kommt hinzu: Walter Zeisig (wzeisig)",
                    "- Prüfer*in fällt weg: Gerd Adler (gadler)",
                    "- Studiengang kommt hinzu: Angewandte Künstliche Intelligenz (AKI-B)",
                ),
            listOf("4", "16.02.2027", "08:00", "Webtechnologien", "xmuster,aahorn") +
                listOf("unbenotet", "AI-B,WIN-B") +
                listOf(
                    "abgelehnt",
                    "- Prüfer*innen: Die Kennung „xmuster“ ist nicht bekannt.",
                    "- Prüfer*innen: „aahorn“ hat nicht die Rolle Prüfer*in.",
                ),
            listOf(
                "5",
                "17.02.2027",
                "10:30",
                "IT-Sicherheit",
                "ckranich",
                "unbenotet",
                "",
            ) +
                listOf(
                    "geändert",
                    "Bisher:",
                    "- 17.02.2027, 10:30 Uhr",
                    "- IT-Sicherheit",
                    "Änderungen:",
                    "- Art der Bewertung: unbenotet",
                    "- Prüfer*in kommt hinzu: Claudia Kranich (ckranich)",
                ),
            listOf("6", "18.02.2027", "08:00", "Projektmanagement", "bbussard", "unbenotet") +
                listOf(
                    "WIN-B",
                    "abgelehnt",
                    "- Es gibt schon einen Prüfungsblock mit demselben Datum, demselben Beginn " +
                        "und denselben Namen.",
                ),
            listOf("7", "19.02.2027", "8:00", "Compilerbau", "hhabicht", "benotet") +
                listOf("AI-B", "neu"),
        )
        val list = follow(confirm(changed)).body()
        assertThat(list)
            .contains(
                "Der Import ist gespeichert: 1 Prüfungsblock wurde neu erstellt. 2 bereits " +
                    "existierende wurden geändert, 17 bleiben unverändert. 2 Zeilen aus der " +
                    "Datei wurden abgelehnt.",
            ).contains("Wintersemester 2026/27: 16 Prüfungsblöcke")
            .contains("Compilerbau", "Mathematik 2, Lineare Algebra")
        // The rejected row has changed nothing.
        assertThat(list).contains("Sabine Fink (sfink)").doesNotContain("xmuster")
    }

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
