package sigma.application

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import sigma.domain.BenutzerRolle
import sigma.domain.Benutzerkennung
import sigma.domain.Matrikelnummer
import sigma.domain.PruefungsblockScope
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.isRegularFile
import kotlin.io.path.name
import kotlin.io.path.readText

private val KENNUNG = Benutzerkennung.of("kennung")!!
private val OTHER = Benutzerkennung.of("other")!!

class RechteTest {
    /** The table of the requirements, section 2.2, with "ja" instead of "alle". */
    @ParameterizedTest
    @CsvSource(
        "EIGENE_BEWERTUNGEN_SEHEN,     JA,   NEIN,   NEIN",
        "PRUEFUNGSBLOECKE_SEHEN,       NEIN, EIGENE, JA",
        "BEWERTUNGEN_SEHEN,            NEIN, EIGENE, JA",
        "HOCHLADEN_UND_ABSCHLIESSEN,   NEIN, EIGENE, JA",
        "ALLE_BEWERTUNGEN_LOESCHEN,    NEIN, EIGENE, JA",
        "ABSCHLUSS_AUFHEBEN,           NEIN, NEIN,   JA",
        "EINZELNE_BEWERTUNG_AENDERN,   NEIN, NEIN,   JA",
        "GELOESCHTE_BEWERTUNGEN_SEHEN, NEIN, NEIN,   JA",
        "HISTORIE_SEHEN,               NEIN, NEIN,   JA",
        "STUDENTEN_SUCHEN,             NEIN, NEIN,   JA",
        "KATALOG_BEARBEITEN,           NEIN, NEIN,   JA",
    )
    fun `follows the table of permissions`(
        aktion: Aktion,
        student: Umfang,
        pruefer: Umfang,
        pruefungsamt: Umfang,
    ) {
        val expected =
            mapOf(
                BenutzerRolle.Student(Matrikelnummer.of("1")!!, null) to student,
                BenutzerRolle.Pruefer to pruefer,
                BenutzerRolle.Pruefungsamt to pruefungsamt,
            )
        expected.forEach { (rolle, umfang) ->
            val benutzer = AngemeldeterBenutzer(KENNUNG, "Vera", "Beispiel", rolle)

            assertThat(Rechte.umfang(benutzer, aktion)).describedAs("$rolle").isEqualTo(umfang)

            val always = umfang == Umfang.JA
            assertThat(Rechte.darf(benutzer, aktion)).isEqualTo(always)
            assertThat(Rechte.darf(benutzer, aktion, setOf(OTHER))).isEqualTo(always)
            assertThat(Rechte.darf(benutzer, aktion, setOf(OTHER, KENNUNG)))
                .isEqualTo(umfang != Umfang.NEIN)

            // A list contains what the cell allows. Students never get whole Pruefungsbloecke.
            val scope = Rechte.scope(benutzer, aktion)
            when {
                rolle is BenutzerRolle.Student || umfang == Umfang.NEIN ->
                    assertThat(scope).describedAs("$rolle").isNull()
                umfang == Umfang.EIGENE ->
                    assertThat((scope as? PruefungsblockScope.AssignedTo)?.pruefer)
                        .describedAs("$rolle")
                        .isEqualTo(KENNUNG)
                else ->
                    assertThat(scope)
                        .describedAs("$rolle")
                        .isInstanceOf(PruefungsblockScope.All::class.java)
            }
        }
    }

    /** Requirements, section 2.2: "Eigene Bewertungen abgeschlossener Prüfungsblöcke sehen". */
    @Test
    fun `only a student gets a scope for Bewertungen, with the own Matrikelnummer`() {
        fun scope(rolle: BenutzerRolle) =
            Rechte.eigeneBewertungen(AngemeldeterBenutzer(KENNUNG, "Vera", "Beispiel", rolle))

        listOf("1", "100001").map { Matrikelnummer.of(it)!! }.forEach {
            assertThat(scope(BenutzerRolle.Student(it, null))?.matrikelnummer).isEqualTo(it)
        }
        assertThat(scope(BenutzerRolle.Pruefer)).isNull()
        assertThat(scope(BenutzerRolle.Pruefungsamt)).isNull()
    }

    /** User story U14: only whoever sees all Pruefungsbloecke. */
    @Test
    fun `only the Pruefungsamt may filter the list`() {
        fun mayFilter(rolle: BenutzerRolle) =
            Rechte.mayFilter(AngemeldeterBenutzer(KENNUNG, "Vera", "Beispiel", rolle))

        assertThat(mayFilter(BenutzerRolle.Pruefungsamt)).isTrue()
        assertThat(mayFilter(BenutzerRolle.Pruefer)).isFalse()
        val student = BenutzerRolle.Student(Matrikelnummer.of("1")!!, null)
        assertThat(mayFilter(student)).isFalse()
    }

    @Test
    fun `the table above is complete`() {
        assertThat(Aktion.entries).hasSize(11)
    }

    /**
     * The compiler rejects a scope that is created without the opt-in, and its message proposes
     * the opt-in. So nothing but `Rechte` may contain it, also no test.
     */
    @Test
    fun `only Rechte opts in to creating a scope`() {
        val files =
            Files.walk(Path.of("src")).use { paths ->
                paths
                    .filter { it.isRegularFile() && it.name.endsWith(".kt") }
                    .filter { "CreatesScope" in it.readText() }
                    .map { it.name }
                    .toList()
            }

        assertThat(files)
            .containsExactlyInAnyOrder("PruefungsblockScope.kt", "Rechte.kt", "RechteTest.kt")
    }
}
