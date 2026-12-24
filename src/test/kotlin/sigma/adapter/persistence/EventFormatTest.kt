package sigma.adapter.persistence

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatIllegalStateException
import org.jooq.JSONB
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource
import sigma.OTHER_STAMMDATEN
import sigma.PRUEFUNG_ID
import sigma.STAMMDATEN
import sigma.domain.AbweichenderNameBestaetigt
import sigma.domain.Bewertung
import sigma.domain.BewertungEingetragen
import sigma.domain.BewertungGeaendert
import sigma.domain.BewertungGeloescht
import sigma.domain.PruefungAbgeschlossen
import sigma.domain.PruefungAbschlussAufgehoben
import sigma.domain.PruefungAngelegt
import sigma.domain.PruefungEntfernt
import sigma.domain.PruefungEvent
import sigma.domain.PruefungStammdatenGeaendert
import sigma.matrikelnummer
import sigma.pruefungId
import tools.jackson.databind.json.JsonMapper
import java.nio.file.Path
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.readText

private val NUMMER = matrikelnummer("123456")

/** The expected objects for the examples. The files are never changed or deleted. */
private val EXAMPLES: Map<Pair<String, Int>, PruefungEvent> =
    mapOf(
        "PruefungAngelegt" to 1 to PruefungAngelegt(STAMMDATEN),
        "PruefungStammdatenGeaendert" to 1 to
            PruefungStammdatenGeaendert(STAMMDATEN, OTHER_STAMMDATEN),
        "PruefungEntfernt" to 1 to PruefungEntfernt(STAMMDATEN),
        "BewertungEingetragen" to 1 to BewertungEingetragen(NUMMER, Bewertung.NOTE_1_3),
        "BewertungGeaendert" to 1 to
            BewertungGeaendert(NUMMER, Bewertung.NOTE_1_3, Bewertung.NICHT_BESTANDEN),
        "BewertungGeloescht" to 1 to BewertungGeloescht(NUMMER, Bewertung.TAEUSCHUNG),
        "AbweichenderNameBestaetigt" to 1 to
            AbweichenderNameBestaetigt(NUMMER, "Zoë", "Beispiel-Muster"),
        "PruefungAbgeschlossen" to 1 to PruefungAbgeschlossen(2),
        "PruefungAbschlussAufgehoben" to 1 to PruefungAbschlussAufgehoben,
    )

class EventFormatTest {
    private val directory = Path.of("src/test/resources/events")
    private val formats = EventFormat.entries.map { it.typ to it.version }

    @Test
    fun `there is an example for every format`() {
        assertThat(formats).doesNotHaveDuplicates()
        assertThat(EXAMPLES.keys).containsExactlyInAnyOrderElementsOf(formats)
        assertThat(directory.listDirectoryEntries().map { it.name })
            .containsExactlyInAnyOrderElementsOf(formats.map { (typ, v) -> "$typ-$v.json" })
    }

    @Test
    fun `every type of event has a format with the same name`() {
        assertThat(formats.map { it.first }.toSet())
            .isEqualTo(PruefungEvent::class.sealedSubclasses.map { it.simpleName }.toSet())
    }

    @ParameterizedTest
    @EnumSource
    internal fun `reads all examples`(format: EventFormat) {
        val json = EventJson(format.typ, format.version, example(format))

        assertThat(fromJson(PRUEFUNG_ID, json)).isEqualTo(EXAMPLES[format.typ to format.version])
    }

    @Test
    fun `the ID of a changed or removed Pruefung comes from the stream`() {
        val other = pruefungId("other")
        val format = EventFormat.PRUEFUNG_ENTFERNT_1
        val json = EventJson(format.typ, format.version, example(format))

        assertThat(fromJson(other, json)).isEqualTo(PruefungEntfernt(STAMMDATEN.copy(id = other)))
    }

    @ParameterizedTest
    @EnumSource
    internal fun `writes the newest version like the example`(format: EventFormat) {
        val newest = EventFormat.entries.filter { it.typ == format.typ }.maxBy { it.version }

        val json = toJson(EXAMPLES.getValue(newest.typ to newest.version))

        assertThat(json.typ to json.version).isEqualTo(newest.typ to newest.version)
        val mapper = JsonMapper()
        assertThat(mapper.readTree(json.daten.data()))
            .isEqualTo(mapper.readTree(example(newest).data()))
    }

    /** If a name changed, old events could not be read any more. */
    @Test
    fun `all Bewertungen have a fixed name`() {
        val names =
            "1,0;1,3;1,7;2,0;2,3;2,7;3,0;3,3;3,7;4,0;4,3;4,7;5,0;" +
                "bestanden;nicht bestanden;krank;fehlt;taeuschung"

        assertThat(Bewertung.entries.map(::name)).isEqualTo(names.split(";"))
        Bewertung.entries.forEach {
            val event = BewertungEingetragen(NUMMER, it)
            assertThat(fromJson(PRUEFUNG_ID, toJson(event))).isEqualTo(event)
        }
    }

    @ParameterizedTest
    @CsvSource("BewertungGeraten, 1", "BewertungEingetragen, 2", "bewertungEingetragen, 1")
    fun `rejects unknown types and versions`(
        typ: String,
        version: Int,
    ) {
        assertThatIllegalStateException()
            .isThrownBy {
                fromJson(
                    PRUEFUNG_ID,
                    EventJson(typ, version, example(EventFormat.BEWERTUNG_EINGETRAGEN_1)),
                )
            }.withMessage("Unknown event $typ version $version")
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            """{"matrikelnummer": "987654"}""",
            """{"matrikelnummer": "987654", "bewertung": null}""",
            """{"matrikelnummer": "987654", "bewertung": "1,3", "extra": 1}""",
            """{"matrikelnummer": 987654, "bewertung": "1,3"}""",
            """{"matrikelnummer": "0987654", "bewertung": "1,3"}""",
            """{"matrikelnummer": " 987654", "bewertung": "1,3"}""",
            """{"matrikelnummer": "987654", "bewertung": "1,5"}""",
            """{"matrikelnummer": "987654", "bewertung": ["1,3"]}""",
            """["987654", "1,3"]""",
            """"987654"""",
            """null""",
        ],
    )
    fun `rejects invalid data without revealing it`(daten: String) {
        assertInvalid(EventFormat.BEWERTUNG_EINGETRAGEN_1, daten)
    }

    @ParameterizedTest
    @ValueSource(strings = ["\"2\"", "2.0", "2.5", "0", "-1", "true", "null", "3000000000"])
    fun `rejects invalid numbers`(anzahl: String) {
        assertInvalid(
            EventFormat.PRUEFUNG_ABGESCHLOSSEN_1,
            """{"anzahlBewertungen": $anzahl}""",
        )
    }

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        quoteCharacter = '`',
        value = [
            """"2026-WS"                  | "WS 2026"""",
            """"INF 007a"                 | " INF 007a"""",
            """"INF 007a"                 | """"",
            """"2027-02-01"               | "2027-02-30"""",
            """"2027-02-01"               | "1.2.2027"""",
            """"Einführung in die Informatik" | " """",
            """"amüller"                  | "AMüller"""",
            """"amüller"                  | "pmeier"""",
            """"amüller"                  | null""",
            """"benotet"                  | "BENOTET"""",
            """"Medientechnik"            | "Informatik"""",
            """"Medientechnik"            | """"",
            """"Medientechnik"            | "Medientechnik3"""",
            """"Medientechnik"            | " Medientechnik"""",
        ],
    )
    fun `rejects invalid Stammdaten`(
        old: String,
        new: String,
    ) {
        val example = example(EventFormat.PRUEFUNG_ANGELEGT_1).data()
        assertThat(example).containsOnlyOnce(old)

        assertInvalid(EventFormat.PRUEFUNG_ANGELEGT_1, example.replace(old, new))
    }

    @Test
    fun `every format is listed in the release notes`() {
        assertThat(releaseNotesProblems(formats)).isEmpty()
    }

    @Test
    fun `the comparison with the release notes notices additional formats`() {
        val newVersion = "BewertungEingetragen" to 2
        val newType = "PruefungVerschoben" to 1

        assertThat(releaseNotesProblems(formats + newVersion + newType))
            .containsExactly(newVersion, newType)
    }

    /** All formats that are not listed exactly once, and all lines without a format. */
    private fun releaseNotesProblems(formats: List<Pair<String, Int>>): Set<Pair<String, Int>> {
        val listed =
            Regex("^- `(\\w+)` version (\\d+)$", RegexOption.MULTILINE)
                .findAll(Path.of("deploy/RELEASES.md").readText())
                .map { it.groupValues[1] to it.groupValues[2].toInt() }
                .toList()
        return (formats + listed)
            .filter { f ->
                f !in formats || listed.count { it == f } != 1
            }.toSet()
    }

    private fun assertInvalid(
        format: EventFormat,
        daten: String,
    ) {
        val json = EventJson(format.typ, format.version, JSONB.valueOf(daten))
        assertThatIllegalStateException()
            .isThrownBy {
                fromJson(
                    PRUEFUNG_ID,
                    EventJson(format.typ, format.version, JSONB.valueOf(daten)),
                )
            }.withMessage("Invalid data in event ${format.typ} version ${format.version}")
            .withNoCause()
    }

    private fun example(format: EventFormat): JSONB =
        JSONB.valueOf(directory.resolve("${format.typ}-${format.version}.json").readText())
}
