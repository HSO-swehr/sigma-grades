package sigma

import org.assertj.core.api.Assertions.assertThat
import org.jooq.SQLDialect
import org.jooq.impl.DSL
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import sigma.adapter.persistence.EventLog
import sigma.adapter.persistence.JooqPruefungsblockRepository
import sigma.domain.ActionOutcome
import sigma.domain.Aenderungsvorgang
import sigma.domain.BenutzerRolle
import sigma.domain.Bewertung
import sigma.domain.BewertungArt
import sigma.domain.BewertungEingetragen
import sigma.domain.BewertungGeloescht
import sigma.domain.EventNummer
import sigma.domain.PruefungsblockAbgeschlossen
import sigma.domain.PruefungsblockAngelegt
import sigma.domain.PruefungsblockEntfernt
import sigma.domain.PruefungsblockEvent
import sigma.domain.PruefungsblockId
import sigma.domain.PruefungsblockStammdaten
import sigma.domain.PruefungsblockStammdatenGeaendert
import java.net.http.HttpResponse
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.util.concurrent.CompletableFuture

private const val LISTE = "/pruefungsbloecke"
private const val PAGE = "/pruefungsblock/"
private const val REJECTED =
    "Der Prüfungsblock wurde nicht geändert. Bitte korrigieren Sie diese Angaben:"
private const val OUTDATED =
    "Der Prüfungsblock wurde nicht geändert, weil er sich inzwischen geändert hat. Unten steht " +
        "der aktuelle Stand. Ihre Eingaben stehen noch im Formular. Bitte prüfen Sie sie und " +
        "speichern Sie noch einmal."
private const val NOT_REMOVED =
    "Der Prüfungsblock wurde nicht entfernt, weil er sich inzwischen geändert hat. Unten steht " +
        "der aktuelle Stand."
private const val LOCKED =
    "Datum, Beginn, Namen und Art der Bewertung lassen sich nicht ändern, solange Bewertungen " +
        "vorhanden sind."
private const val LOCKED_VALUES = "<legend>Nicht änderbare Angaben</legend>"
private const val STAYS =
    "Dieser Prüfungsblock kann nicht entfernt werden, weil für ihn schon Bewertungen " +
        "eingetragen wurden."
private const val REMOVE_BUTTON = ">Endgültig entfernen</button>"
private const val EXISTS =
    "Datum: Es gibt schon einen anderen Prüfungsblock mit demselben Datum, demselben Beginn " +
        "und denselben Namen."
private val SAVE = "aktion" to "speichern"
private val SEARCH_PRUEFER = "aktion" to "suchenPruefer"
private val SEARCH_STUDIENGAENGE = "aktion" to "suchenStudiengaenge"
private val VORGANG = Aenderungsvorgang(kennung("irichter"), BenutzerRolle.Pruefungsamt, "Test")
private val EINGETRAGEN = BewertungEingetragen(matrikelnummer("100001"), Bewertung.NOTE_1_3)
private val GELOESCHT = BewertungGeloescht(matrikelnummer("100001"), Bewertung.NOTE_1_3)

/** What most tests store: with a Pruefer and a Studiengang that exist. */
private val STORED =
    STAMMDATEN.copy(
        pruefer = setOf(kennung("tfischer")),
        studiengaenge = studiengangIds("AI-B"),
    )

/** Differs from [STORED] in every value. */
private val CHANGED =
    PruefungsblockStammdaten(
        datum = LocalDate.of(2027, 7, 8),
        beginn = LocalTime.of(13, 30),
        namen = listOf("Projektarbeit", "Kolloquium"),
        pruefer = setOf(kennung("cdupont"), kennung("sfischer")),
        art = BewertungArt.UNBENOTET,
        studiengaenge = studiengangIds("WIN-B"),
    )

/**
 * Changing and removing a Pruefungsblock, tested with the complete server. The tests write
 * Bewertungen as events, without an upload. BewertungenSpeichernTest shows that uploaded ones lock
 * the Stammdaten as well.
 */
class PruefungsblockAendernTest {
    private val client = TestClient(server.url())
    private var created = 0

    @BeforeEach
    fun restore() {
        execute(
            database.asMigration(),
            "TRUNCATE pruefungsblock_events, pruefungsblock, pruefungsblock_pruefer, " +
                "pruefungsblock_studiengang, bewertung, benutzer",
        )
        database.withBenutzer()
        client.login("uhoffmann")
    }

    // ---------- Form ----------

    @Test
    fun `the form shows the stored values and the version`() {
        val id =
            create(
                STORED.copy(
                    pruefer = setOf(kennung("tfischer"), kennung("cdupont")),
                    studiengaenge = studiengangIds("AI-B", "WIN-B"),
                ),
            )
        val before = data()

        val html = client.get(formUrl(id)).body()

        assertThat(html).contains(
            "<h1>Prüfungsblock ändern</h1>",
            "<form method=\"post\" action=\"$PAGE$id/aendern\" novalidate>",
            "name=\"datum\" type=\"date\" value=\"2027-02-01\"",
            "name=\"beginn\" type=\"time\" value=\"08:00\"",
            ">Einführung in die Informatik\nInformatik 1</textarea>",
            "value=\"benotet\" checked",
            "value=\"tfischer\" checked",
            "Thomas Fischer (tfischer)",
            "value=\"cdupont\" checked",
            "Chloé Dupont-Lang (cdupont)",
            "value=\"AI-B\" checked",
            "value=\"WIN-B\" checked",
            "<input type=\"hidden\" name=\"version\" value=\"1\">",
            ">Prüfer*innen suchen</button>",
            "<button name=\"aktion\" value=\"speichern\">Änderungen speichern</button>",
            "<a href=\"$PAGE$id\">Abbrechen</a>",
            backLink("$PAGE$id", "Einführung in die Informatik, Informatik 1"),
            "Prüfer*innen und Studiengänge dürfen fehlen, alle anderen Angaben sind Pflicht.",
        )
        assertThat(html)
            .doesNotContain("value=\"unbenotet\" checked", "Der Prüfungsblock wurde nicht")
            .doesNotContain("Aktueller Stand", LOCKED_VALUES, "Nicht mehr in der Liste")
        // Only the two stored Studiengaenge are selected.
        assertThat(html.split("name=\"studiengang\" value=\"[^\"]+\" checked".toRegex()))
            .hasSize(3)
        // The Enter key uses the first button, so that must be a search.
        assertThat(
            buttons(html),
        ).containsExactly("suchen", "suchenPruefer", "suchenStudiengaenge", "speichern")
        assertThat(data()).isEqualTo(before)
    }

    // ---------- Changing ----------

    @Test
    fun `changes all values with a complete event`() {
        val id = create()

        val response = save(id, fields(CHANGED))

        assertThat(response.statusCode()).isEqualTo(303)
        assertThat(response.location).isEqualTo("$PAGE$id")
        assertThat(
            rows(
                "SELECT pruefungsblock_id, nummer, typ, daten_version, zeitpunkt = " +
                    "'2026-12-23T08:00Z', " +
                    "kennung, rolle, begruendung, daten #>> '{alt,datum}', " +
                    "daten #>> '{neu,datum}' FROM pruefungsblock_events WHERE nummer > 1",
            ),
        ).containsExactly(
            "$id|2|PruefungsblockStammdatenGeaendert|1|t|uhoffmann|pruefungsamt|" +
                "Prüfungsblock geändert|2027-02-01|2027-07-08",
        )
        // The change is an Aenderungsvorgang of its own.
        assertThat(
            rows("SELECT count(DISTINCT vorgang_id) FROM pruefungsblock_events"),
        ).containsExactly("2")
        assertThat(events(id))
            .containsExactly(
                PruefungsblockAngelegt(STORED),
                PruefungsblockStammdatenGeaendert(STORED, CHANGED),
            )
        val pruefungsblock = repository.find(id)!!
        assertThat(pruefungsblock.letzteEventNummer).isEqualTo(EventNummer(2))
        assertThat(pruefungsblock.stammdaten).isEqualTo(CHANGED)
        assertThat(
            rows(
                "SELECT id, datum, beginn, array_to_string(namen, ' + '), art, " +
                    "abgeschlossen, letzte_event_nummer FROM pruefungsblock",
            ),
        ).containsExactly("$id|2027-07-08|13:30:00|Projektarbeit + Kolloquium|unbenotet|f|2")
        assertThat(rows("SELECT kennung FROM pruefungsblock_pruefer ORDER BY 1"))
            .containsExactly("cdupont", "sfischer")
        assertThat(rows("SELECT studiengang FROM pruefungsblock_studiengang ORDER BY 1"))
            .containsExactly("WIN-B")
    }

    @Test
    fun `the page of the Pruefungsblock confirms the change once and shows the new values`() {
        val id = create()
        val url = save(id, fields(CHANGED)).location!!

        val html = client.get(url).body()

        assertThat(html).contains(
            "<p role=\"status\">Der Prüfungsblock wurde geändert.</p>",
            "<h1>Projektarbeit, Kolloquium</h1>",
            "<dd>08.07.2027</dd>",
            "<dd>13:30 Uhr</dd>",
            "<dd>unbenotet</dd>",
            "<dd>Chloé Dupont-Lang (cdupont)</dd>",
            "<dd>Sabine Fischer (sfischer)</dd>",
            "<dd>Wirtschaftsinformatik (WIN-B)</dd>",
        )
        assertThat(html).doesNotContain("Thomas Fischer", "Einführung", "(AI-B)")
        assertThat(client.get(url).body()).doesNotContain("role=\"status\"", "wurde geändert")
    }

    @Test
    fun `saving the same values creates no event, and the page says so once`() {
        val id = create()
        val before = data()
        // The names are cleaned as when creating, so these are the stored ones.
        val namen = " Einführung in die Informatik \r\n\r\nInformatik 1\nInformatik 1\r\n"

        val responses =
            listOf(save(id, fields(STORED)), save(id, fields(STORED).with("namen", namen)))

        assertThat(responses).allSatisfy {
            assertThat(it.statusCode()).isEqualTo(303)
            assertThat(it.location).isEqualTo("$PAGE$id")
        }
        assertThat(data()).isEqualTo(before)
        assertThat(client.get("$PAGE$id").body()).contains(
            "<p role=\"status\">Es wurde nichts gespeichert, weil die Angaben unverändert " +
                "sind.</p>",
        )
        assertThat(client.get("$PAGE$id").body()).doesNotContain("role=\"status\"")
    }

    @Test
    fun `every value can change alone, also the order of the names`() {
        val id = create()
        val datum = STORED.copy(datum = LocalDate.of(2027, 2, 2))
        val beginn = datum.copy(beginn = LocalTime.of(8, 1))
        val order = beginn.copy(namen = STORED.namen.reversed())
        val namen = order.copy(namen = listOf("Informatik 1"))
        val art = namen.copy(art = BewertungArt.UNBENOTET)
        val pruefer = art.copy(pruefer = emptySet())
        val studiengaenge = pruefer.copy(studiengaenge = emptySet())
        val steps = listOf(datum, beginn, order, namen, art, pruefer, studiengaenge)

        steps.forEach {
            assertThat(save(id, fields(it)).statusCode()).isEqualTo(303)
            assertThat(repository.find(id)?.stammdaten).isEqualTo(it)
        }

        assertThat(events(id).drop(1)).isEqualTo(
            (listOf(STORED) + steps).zipWithNext(::PruefungsblockStammdatenGeaendert),
        )
        assertThat(
            rows("SELECT array_to_string(namen, ' + '), letzte_event_nummer FROM pruefungsblock"),
        ).containsExactly("Informatik 1|8")
    }

    @Test
    fun `a notice waits for its own page only`() {
        val id = create()
        val other = create(STORED.copy(namen = listOf("Algebra")))
        save(id, fields(CHANGED))

        assertThat(client.get("$PAGE$other").body()).doesNotContain("role=\"status\"")
        assertThat(client.get(LISTE).body()).doesNotContain("role=\"status\"")
        assertThat(loggedIn("irichter").get("$PAGE$id").body()).doesNotContain("role=\"status\"")
        assertThat(client.get("$PAGE$id").body()).contains("Der Prüfungsblock wurde geändert.")
    }

    // ---------- Datum ----------

    @Test
    fun `a changed Datum moves the Pruefungsblock to the list of another Semester`() {
        val id = create()
        assertThat(client.get(LISTE).body()).contains("href=\"$PAGE$id\"")

        val response = save(id, fields(STORED.copy(datum = LocalDate.of(2027, 7, 12))))

        assertThat(response.statusCode()).isEqualTo(303)
        assertThat(client.get(LISTE).body()).doesNotContain("$PAGE$id")
        assertThat(client.get("$LISTE?semester=2027-SS").body()).contains("href=\"$PAGE$id\"")
        assertThat(client.get("$PAGE$id").body())
            .contains(backLink("$LISTE?semester=2027-SS", "Prüfungsblöcke"))
    }

    /** Any valid Datum, as when creating (requirements, section 4.5). */
    @ParameterizedTest
    @ValueSource(strings = ["2019-01-15", "2026-02-28", "2027-09-01", "9999-12-31"])
    fun `a Datum outside of the offered Semester is accepted`(datum: String) {
        val id = create()

        val response = save(id, fields(STORED).with("datum", datum))

        assertThat(response.statusCode()).isEqualTo(303)
        assertThat(repository.find(id)?.stammdaten?.datum).hasToString(datum)
        listOf(LISTE, "$LISTE?semester=2026-SS", "$LISTE?semester=2027-SS").forEach {
            assertThat(client.get(it).body()).doesNotContain("$PAGE$id")
        }
        val (year, month, day) = datum.split("-")
        assertThat(client.get("$PAGE$id").body())
            .contains("<dd>$day.$month.$year</dd>", backLink(LISTE, "Prüfungsblöcke"))
    }

    // ---------- Input ----------

    @ParameterizedTest
    @CsvSource(
        "datum,    '',         Datum: Bitte geben",
        "datum,    2027-02-30, Datum: Bitte geben",
        "datum,    01.02.2027, Datum: Bitte geben",
        "datum,    0027-02-01, Datum: Bitte geben",
        "beginn,   '',         Beginn: Bitte geben",
        "beginn,   8:00,       Beginn: Bitte geben",
        "beginn,   24:00,      Beginn: Bitte geben",
        "namen,    '',         Namen: Bitte geben",
        "namen,    ' ',        Namen: Bitte geben",
        "art,      '',         Art der Bewertung: Bitte",
        "art,      other,      Art der Bewertung: Bitte",
        "pruefer,  amueller,   Prüfer*innen: Mindestens",
        "pruefer,  uhoffmann,  Prüfer*innen: Mindestens",
        "pruefer,  orollenlos, Prüfer*innen: Mindestens",
        "pruefer,  unknown,    Prüfer*innen: Mindestens",
        "pruefer,  a b,        Prüfer*innen: Mindestens",
        "studiengang, AI-B3,   Studiengänge: Mindestens",
        "studiengang, XY,      Studiengänge: Mindestens",
        "studiengang, ai-b,    Studiengänge: Mindestens",
    )
    fun `rejects invalid values like the form for creating`(
        field: String,
        value: String,
        message: String,
    ) {
        val id = create()

        assertRejected(id, fields(CHANGED).with(field, value), message)
    }

    @Test
    fun `rejects no name, too many names, too long ones and invisible characters`() {
        val id = create()

        listOf(
            "\r\n \n",
            (1..21).joinToString("\n") { "Name $it" },
            "x".repeat(201),
            "Informatik 1\n" + "x".repeat(201),
            "a\u0000b",
            "a\u200Bb",
        ).forEach { assertRejected(id, fields(CHANGED).with("namen", it), "Namen: Bitte geben") }
    }

    @Test
    fun `accepts 20 names with 200 characters each and cleans them`() {
        val id = create()
        val namen = (10..29).map { "ü".repeat(198) + it }
        val entered = namen.joinToString("\n") { "  $it \r\n" } + "\n${namen.first()}"

        val response = save(id, fields(STORED).with("namen", entered))

        assertThat(response.statusCode()).isEqualTo(303)
        assertThat(repository.find(id)?.stammdaten?.namen).isEqualTo(namen)
    }

    @Test
    fun `shows all errors at once, each linked to its field`() {
        val id = create()
        val before = data()

        val html = save(id, listOf("pruefer" to "x", "studiengang" to "\t\u0001")).body()

        val links = errorLinks(html)
        assertThat(links)
            .containsExactly("datum", "beginn", "namen", "art", "pruefer", "studiengaenge")
        assertThat(links).allSatisfy {
            assertThat(html).contains("id=\"$it\"", "<p id=\"$it-fehler\">")
        }
        assertThat(html).contains(REJECTED, "aria-describedby=\"namen-hinweis namen-fehler\"")
        assertThat(data()).isEqualTo(before)
    }

    @Test
    fun `keeps the input and the version after an error`() {
        val id = create()
        val namen = "Algebra\r\nAnalysis"
        val input =
            fields(CHANGED)
                .with("datum", "")
                .with("namen", namen)
                .with("pruefer", "tfischer") + ("prueferSuche" to "dupont")

        val html = save(id, input).body()

        assertThat(html)
            .contains("value=\"13:30\"", ">$namen</textarea>", "value=\"unbenotet\" checked")
            .contains("value=\"tfischer\" checked", "value=\"WIN-B\" checked")
            .doesNotContain("value=\"AI-B\" checked", "value=\"2027-02-01\"", "Aktueller Stand")
            .contains("value=\"dupont\"", "Chloé Dupont-Lang (cdupont)")
            .contains("<input type=\"hidden\" name=\"version\" value=\"1\">")
    }

    // ---------- Old values ----------

    @Test
    fun `a stored Pruefer without the Rolle blocks saving until deselected`() {
        val all = setOf(kennung("tfischer"), kennung("cdupont"), kennung("sfischer"))
        val id = create(STORED.copy(pruefer = all))
        // One lost the Rolle, one is missing in the Benutzerverzeichnis.
        sql("UPDATE benutzer SET rolle = NULL WHERE kennung = 'tfischer'")
        sql("DELETE FROM benutzer WHERE kennung = 'cdupont'")
        val before = data()
        val later = STORED.copy(beginn = LocalTime.of(9, 0))

        val form = client.get(formUrl(id)).body()
        val rejected =
            listOf(all, all - kennung("tfischer"), all - kennung("cdupont"))
                .map { save(id, fields(later.copy(pruefer = it))) }

        assertThat(form).contains(
            "value=\"tfischer\" checked",
            "tfischer (kann nicht zugeordnet werden)",
            "value=\"cdupont\" checked",
            "cdupont (kann nicht zugeordnet werden)",
            "Sabine Fischer (sfischer)",
        )
        assertThat(rejected).allSatisfy {
            assertThat(it.statusCode()).isEqualTo(200)
            assertThat(it.body())
                .contains(REJECTED, "Prüfer*innen: Mindestens", "(kann nicht zugeordnet werden)")
            assertThat(errorLinks(it.body())).containsExactly("pruefer")
        }
        // Also the change of the Beginn is not saved before.
        assertThat(data()).isEqualTo(before)

        val remaining = later.copy(pruefer = setOf(kennung("sfischer")))
        assertThat(save(id, fields(remaining)).statusCode()).isEqualTo(303)
        assertThat(events(id).last())
            .isEqualTo(PruefungsblockStammdatenGeaendert(STORED.copy(pruefer = all), remaining))
    }

    @Test
    fun `a Studiengang that is no longer in the list is announced and dropped when saving`() {
        val old = STORED.copy(studiengaenge = studiengangIds("AI-B", "ALT"))
        val id = create(old)
        val before = data()

        val form = client.get(formUrl(id)).body()
        val manipulated = save(id, fields(old))

        assertThat(form)
            .contains(
                "<p id=\"studiengaenge-hinweis\"><strong>Nicht mehr in der Liste: ALT. Beim " +
                    "Speichern wird dieser Studiengang entfernt.</strong></p>",
                "aria-describedby=\"studiengaenge-hinweis\"",
                "value=\"AI-B\" checked",
            ).doesNotContain("value=\"ALT\"")
        // The form has no field for it. A request that names it anyway is rejected.
        assertThat(manipulated.statusCode()).isEqualTo(200)
        assertThat(manipulated.body()).contains(REJECTED, "Studiengänge: Mindestens")
        assertThat(data()).isEqualTo(before)

        // Exactly what the form sends.
        val response = save(id, fields(STORED))

        assertThat(response.statusCode()).isEqualTo(303)
        assertThat(events(id).last()).isEqualTo(PruefungsblockStammdatenGeaendert(old, STORED))
        assertThat(rows("SELECT studiengang FROM pruefungsblock_studiengang"))
            .containsExactly("AI-B")
        assertThat(client.get(formUrl(id)).body()).doesNotContain("Nicht mehr in der Liste")
    }

    @Test
    fun `several Studiengaenge that are no longer in the list are announced together`() {
        val id = create(STORED.copy(studiengaenge = studiengangIds("XY", "AI-B", "ALT")))

        val form = client.get(formUrl(id)).body()
        val withError = save(id, fields(STORED).with("datum", "")).body()

        assertThat(listOf(form, withError)).allSatisfy {
            assertThat(it).contains(
                "Nicht mehr in der Liste: ALT, XY. Beim Speichern werden diese Studiengänge " +
                    "entfernt.",
            )
        }
    }

    // ---------- Exists already ----------

    @Test
    fun `rejects a change that makes the Pruefungsblock equal to another one and links to it`() {
        val id = create()
        val others =
            listOf(
                STORED.copy(datum = LocalDate.of(2027, 2, 2)),
                STORED.copy(beginn = LocalTime.of(10, 30)),
                STORED.copy(namen = listOf("Algebra", "Analysis")),
            ).map { it.copy(pruefer = setOf(kennung("sfischer")), art = BewertungArt.UNBENOTET) }
        val ids = others.map { create(it) }
        val before = data()

        others.zip(ids).forEach { (other, existing) ->
            // Datum, Beginn or names of the other one, the names in another order.
            val same =
                STORED.copy(
                    datum = other.datum,
                    beginn = other.beginn,
                    namen = other.namen.reversed(),
                )

            val response = save(id, fields(same))

            assertThat(response.statusCode()).isEqualTo(200)
            assertThat(response.body()).contains(
                REJECTED,
                EXISTS,
                "<a href=\"$PAGE$existing\">Vorhandenen Prüfungsblock öffnen</a>",
                ">${same.namen.joinToString("\r\n")}</textarea>",
            )
            assertThat(errorLinks(response.body())).containsExactly("datum")
        }
        assertThat(data()).isEqualTo(before)
    }

    /** Two equal ones can come into being at the same time (ADR 5). Both stay changeable. */
    @Test
    fun `one of two equal Pruefungsbloecke can still be changed`() {
        val first = create()
        val second = create()
        val steps =
            listOf(
                STORED.copy(pruefer = setOf(kennung("cdupont"))),
                STORED.copy(art = BewertungArt.UNBENOTET),
                STORED.copy(studiengaenge = studiengangIds("WIN-B")),
                STORED.copy(namen = STORED.namen.reversed()),
                STORED.copy(datum = LocalDate.of(2027, 2, 2)),
            )

        steps.forEach {
            assertThat(save(second, fields(it)).statusCode()).isEqualTo(303)
            assertThat(repository.find(second)?.stammdaten).isEqualTo(it)
        }

        assertThat(repository.find(first)?.stammdaten).isEqualTo(STORED)
        assertThat(repository.find(first)?.letzteEventNummer).isEqualTo(EventNummer(1))
        // Back to the values of the first one is a change that is asked again.
        assertThat(save(second, fields(STORED)).body()).contains(EXISTS, "href=\"$PAGE$first\"")
    }

    @Test
    fun `shows an existing Pruefungsblock together with other errors, in the order of the form`() {
        val id = create()
        val other = create(CHANGED)
        val before = data()

        val html = save(id, fields(CHANGED).with("art", "").with("pruefer", "unknown")).body()

        assertThat(errorLinks(html)).containsExactly("datum", "art", "pruefer")
        assertThat(html).contains(EXISTS, "href=\"$PAGE$other\"", "Prüfer*innen: Mindestens")
        assertThat(data()).isEqualTo(before)
    }

    // ---------- Changed in the meantime (ADR 7) ----------

    @Test
    fun `the second of two changes is rejected, shows the new state and keeps the input`() {
        val id = create()
        val second = loggedIn("irichter")
        val shown = listOf(client, second).map { version(it.get(formUrl(id)).body()) }
        val first = STORED.copy(beginn = LocalTime.of(9, 0))
        val input = STORED.copy(namen = listOf("Algebra"), pruefer = setOf(kennung("cdupont")))

        assertThat(save(id, fields(first), version = shown[0]).statusCode()).isEqualTo(303)
        val before = data()
        val response = save(id, fields(input), version = shown[1], by = second)

        assertThat(shown).containsExactly("1", "1")
        assertThat(response.statusCode()).isEqualTo(200)
        val html = response.body()
        assertThat(html).contains(
            "<p role=\"alert\">$OUTDATED</p>",
            "<h2>Aktueller Stand</h2>",
            "<dd>Einführung in die Informatik</dd>",
            "<dd>09:00 Uhr</dd>",
            "<dd>Thomas Fischer (tfischer)</dd>",
            "<h2>Ihre Eingaben</h2>",
            ">Algebra</textarea>",
            "name=\"beginn\" type=\"time\" value=\"08:00\"",
            "value=\"cdupont\" checked",
        )
        assertThat(html).doesNotContain("value=\"tfischer\" checked", REJECTED)
        assertThat(html.indexOf("Aktueller Stand"))
            .isLessThan(html.indexOf("<form method=\"post\" action=\"$PAGE"))
        assertThat(version(html)).isEqualTo("2")
        assertThat(data()).isEqualTo(before)

        // Saving that page replaces the state that it has shown.
        val again = save(id, fields(input), version = version(html), by = second)

        assertThat(again.statusCode()).isEqualTo(303)
        assertThat(events(id).last()).isEqualTo(PruefungsblockStammdatenGeaendert(first, input))
        assertThat(rows("SELECT nummer, kennung FROM pruefungsblock_events ORDER BY nummer"))
            .containsExactly("1|irichter", "2|uhoffmann", "3|irichter")
    }

    @Test
    fun `of simultaneous changes with the same version exactly one is saved`() {
        val id = create()
        val shared = listOf(SAVE, "version" to "1", client.csrf("/"))
        val clients = List(8) { TestClient(server.url()).apply { cookie = client.cookie } }

        val responses =
            clients
                .mapIndexed { index, it ->
                    val own = fields(STORED.copy(namen = listOf("Name $index"))) + shared
                    CompletableFuture.supplyAsync { it.post(formUrl(id), *own.toTypedArray()) }
                }.map { it.join() }

        val saved = responses.indices.filter { responses[it].statusCode() == 303 }
        assertThat(saved).hasSize(1)
        assertThat(responses.filter { it.statusCode() == 200 })
            .hasSize(7)
            .allSatisfy { assertThat(it.body()).contains(OUTDATED, "Aktueller Stand") }
        assertThat(
            rows("SELECT nummer FROM pruefungsblock_events ORDER BY nummer"),
        ).containsExactly("1", "2")
        assertThat(repository.find(id)?.stammdaten?.namen).containsExactly("Name ${saved[0]}")
        assertThat(
            rows("SELECT array_to_string(namen, ' + '), letzte_event_nummer FROM pruefungsblock"),
        ).containsExactly("Name ${saved[0]}|2")
    }

    /**
     * Everybody sends the same change. Whoever comes second must not be told that the saved
     * change is another Pruefungsblock that exists already. `KatalogTest` has the exact moment.
     */
    @Test
    fun `of simultaneous equal changes one is saved, and the others are outdated`() {
        val id = create()
        val neu = STORED.copy(datum = LocalDate.of(2027, 2, 2), namen = listOf("Algebra"))
        val input = fields(neu) + SAVE + ("version" to "1") + client.csrf("/")
        val clients = List(8) { TestClient(server.url()).apply { cookie = client.cookie } }

        val responses =
            clients
                .map {
                    CompletableFuture.supplyAsync { it.post(formUrl(id), *input.toTypedArray()) }
                }.map { it.join() }

        assertThat(responses.filter { it.statusCode() == 303 }).hasSize(1)
        assertThat(responses.filter { it.statusCode() == 200 })
            .hasSize(7)
            .allSatisfy {
                assertThat(it.body())
                    .contains(OUTDATED, "<h2>Aktueller Stand</h2>", "<dd>02.02.2027</dd>")
                    .doesNotContain(EXISTS, "Vorhandenen Prüfungsblock öffnen", REJECTED)
            }
        assertThat(events(id))
            .containsExactly(
                PruefungsblockAngelegt(STORED),
                PruefungsblockStammdatenGeaendert(STORED, neu),
            )
    }

    @Test
    fun `a missing, an unreadable and another version count as outdated`() {
        val id = create()
        val before = data()

        listOf(null, "", "abc", "0", "-1", "01", "1.0", " 1", "2", "4294967297", "9".repeat(30))
            .forEach {
                val response = save(id, fields(CHANGED), version = it)

                assertThat(response.statusCode()).isEqualTo(200)
                assertThat(response.body())
                    .contains(OUTDATED, ">Projektarbeit\r\nKolloquium</textarea>")
                // The page shows the current version, whatever was sent.
                assertThat(version(response.body())).isEqualTo("1")
            }
        assertThat(data()).isEqualTo(before)
    }

    /** Also if the input is what has been saved meanwhile (choice 7 of the plan). */
    @Test
    fun `an outdated version is rejected even if the input equals the new state`() {
        val id = create()
        write(id, PruefungsblockStammdatenGeaendert(STORED, CHANGED))
        val before = data()

        val response = save(id, fields(CHANGED), version = "1")

        assertThat(response.statusCode()).isEqualTo(200)
        assertThat(response.body()).contains(OUTDATED)
        assertThat(data()).isEqualTo(before)
    }

    @Test
    fun `a search keeps the version, so a change in the meantime is still noticed`() {
        val id = create()
        val shown = version(client.get(formUrl(id)).body())
        val newer = STORED.copy(art = BewertungArt.UNBENOTET)
        write(id, PruefungsblockStammdatenGeaendert(STORED, newer))
        val before = data()
        val input = fields(STORED) + ("prueferSuche" to "dupont")

        val searched = post(id, input + SEARCH_PRUEFER + ("version" to shown))
        val kept = version(searched.body())
        val response = save(id, input + ("pruefer" to "cdupont"), version = kept)

        assertThat(searched.statusCode()).isEqualTo(200)
        assertThat(searched.body())
            .contains("Chloé Dupont-Lang (cdupont)", "value=\"benotet\" checked")
            .doesNotContain(OUTDATED, "Aktueller Stand")
        assertThat(kept).isEqualTo("1")
        assertThat(response.statusCode()).isEqualTo(200)
        assertThat(response.body()).contains(OUTDATED, "<dd>unbenotet</dd>")
        assertThat(data()).isEqualTo(before)
    }

    @Test
    fun `a search needs no version and shows no invalid one`() {
        val id = create()

        val input = fields(STORED) + SEARCH_PRUEFER + ("prueferSuche" to "dupont")

        listOf(null, "\"><script>x</script>", "0", "keine-zahl").forEach {
            val response = post(id, input + listOfNotNull(it?.let { text -> "version" to text }))

            assertThat(response.statusCode()).isEqualTo(200)
            assertThat(response.body())
                .contains("Chloé Dupont-Lang (cdupont)")
                .doesNotContain("<script>x", "script&gt;", "keine-zahl")
            assertThat(version(response.body())).isEmpty()
        }
    }

    // ---------- Search and buttons ----------

    @Test
    fun `a search for Studiengaenge keeps the input and saves nothing`() {
        val id = create()
        val before = data()
        val input = fields(CHANGED) + ("version" to "1") + SEARCH_STUDIENGAENGE

        val found = post(id, input + ("studiengangSuche" to "energie gebaeude")).body()
        val nothing = post(id, input).body()

        assertThat(found)
            .contains("Energie- und Gebäudetechnik (EGT-B)", "<p>1 Treffer zum Auswählen:</p>")
            .contains("value=\"13:30\"", "formaction=\"$PAGE$id/aendern#studiengaenge\"")
            .doesNotContain(REJECTED, "weil der Suchbegriff fehlt")
        assertThat(nothing.substringAfter("id=\"studiengaenge\"")).contains(
            "Es wurde nichts gesucht, weil der Suchbegriff fehlt. Die Änderungen sind noch nicht " +
                "gespeichert.",
        )
        assertThat(data()).isEqualTo(before)
    }

    @Test
    fun `a search keeps the input and saves nothing`() {
        val id = create()
        val before = data()
        val input = fields(CHANGED).with("pruefer", "tfischer") + ("version" to "1")

        val found = post(id, input + SEARCH_PRUEFER + ("prueferSuche" to "fischer")).body()
        val nothing = post(id, input + SEARCH_PRUEFER).body()

        assertThat(found)
            .contains("value=\"13:30\"", ">Projektarbeit\r\nKolloquium</textarea>")
            .contains("value=\"tfischer\" checked", "value=\"WIN-B\" checked")
            .contains("Sabine Fischer (sfischer)", "formaction=\"$PAGE$id/aendern#pruefer\"")
            .doesNotContain(REJECTED, "weil der Suchbegriff fehlt")
        // The selected one is not offered a second time.
        assertThat(found.split("value=\"tfischer\"")).hasSize(2)
        assertThat(nothing).contains(
            "Es wurde nichts gesucht, weil der Suchbegriff fehlt. Die Änderungen sind noch nicht " +
                "gespeichert.",
            "value=\"13:30\"",
        )
        assertThat(data()).isEqualTo(before)
    }

    @Test
    fun `a search with nothing but separators misses a word and saves nothing`() {
        val id = create()
        val before = data()
        val message =
            "Es wurde nichts gesucht, weil der Suchbegriff fehlt. Die Änderungen sind noch nicht " +
                "gespeichert."
        val search = listOf("prueferSuche" to " , ", "studiengangSuche" to " , ")
        val input = fields(CHANGED) + ("version" to "1") + search

        listOf(SEARCH_PRUEFER, "aktion" to "suchen").forEach {
            val html = post(id, input + it).body()
            assertThat(html.split(message)).describedAs(it.second).hasSize(2)
            assertThat(html.indexOf(message)).isLessThan(html.indexOf("id=\"studiengaenge\""))
        }
        val html = post(id, input + SEARCH_STUDIENGAENGE).body()
        assertThat(html.split(message)).hasSize(2)
        assertThat(html.indexOf(message)).isGreaterThan(html.indexOf("id=\"studiengaenge\""))
        assertThat(data()).isEqualTo(before)
    }

    @Test
    fun `without the button for saving nothing is saved`() {
        val id = create()
        val before = data()
        val input = fields(CHANGED) + ("version" to "1")

        val responses =
            listOf(input, input + ("aktion" to "other"), input + ("aktion" to "anlegen"))
                .map { post(id, it) }

        assertThat(responses).allSatisfy {
            assertThat(it.statusCode()).isEqualTo(200)
            assertThat(it.body()).contains("<h1>Prüfungsblock ändern</h1>", "value=\"13:30\"")
        }
        assertThat(data()).isEqualTo(before)
    }

    // ---------- Access of the Pruefer ----------

    @Test
    fun `a Pruefer gains and loses the access with the next request`() {
        val id = create(STORED.copy(pruefer = emptySet()))
        val pruefer = loggedIn("sfischer")
        val unknown = pruefer.get("$PAGE${pruefungsblockId(99)}")
        assertThat(pruefer.get(LISTE).body()).doesNotContain("$PAGE$id")
        assertThat(pruefer.get("$PAGE$id").statusCode()).isEqualTo(404)

        save(id, fields(STORED.copy(pruefer = setOf(kennung("sfischer")))))

        assertThat(pruefer.get(LISTE).body()).contains("href=\"$PAGE$id\"")
        assertThat(pruefer.get("$PAGE$id").body()).contains("<h1>Einführung in die Informatik")

        save(id, fields(STORED))

        assertThat(pruefer.get(LISTE).body()).doesNotContain("$PAGE$id")
        val gone = pruefer.get("$PAGE$id")
        assertThat(gone.statusCode()).isEqualTo(404)
        assertThat(withoutToken(gone)).isEqualTo(withoutToken(unknown))
    }

    // ---------- Removing ----------

    @Test
    fun `the page for removing shows the Pruefungsblock and changes nothing`() {
        val id = create()
        val before = data()

        val html = client.get(removeUrl(id)).body()

        assertThat(html).contains(
            "<h1>Prüfungsblock entfernen</h1>",
            "<dd>Einführung in die Informatik</dd>",
            "<dd>Informatik 1</dd>",
            "<dd>01.02.2027</dd>",
            "<dd>08:00 Uhr</dd>",
            "<dd>benotet</dd>",
            "<dd>Thomas Fischer (tfischer)</dd>",
            "<dd>Angewandte Informatik (AI-B)</dd>",
            "Ein entfernter Prüfungsblock bleibt entfernt. Wer ihn noch einmal anlegt, legt " +
                "einen neuen an.",
            "<form method=\"post\" action=\"$PAGE$id/entfernen\">",
            "<input type=\"hidden\" name=\"version\" value=\"1\">",
            REMOVE_BUTTON,
            "<a href=\"$PAGE$id\">Abbrechen</a>",
            backLink("$PAGE$id", "Einführung in die Informatik, Informatik 1"),
        )
        assertThat(html).doesNotContain(STAYS, NOT_REMOVED)
        assertThat(data()).isEqualTo(before)
    }

    @Test
    fun `removes a Pruefungsblock with a complete event`() {
        val id = create()
        val other = create(STORED.copy(namen = listOf("Algebra")))

        val response = remove(id)

        assertThat(response.statusCode()).isEqualTo(303)
        assertThat(response.location).isEqualTo("$LISTE?semester=2026-WS")
        assertThat(
            rows(
                "SELECT pruefungsblock_id, nummer, typ, daten_version, zeitpunkt = " +
                    "'2026-12-23T08:00Z', " +
                    "kennung, rolle, begruendung, daten #>> '{stammdaten,datum}' " +
                    "FROM pruefungsblock_events WHERE nummer > 1",
            ),
        ).containsExactly(
            "$id|2|PruefungsblockEntfernt|1|t|uhoffmann|pruefungsamt|Prüfungsblock entfernt|" +
                "2027-02-01",
        )
        // The removal is an Aenderungsvorgang of its own, next to the two that have created.
        assertThat(
            rows("SELECT count(DISTINCT vorgang_id) FROM pruefungsblock_events"),
        ).containsExactly("3")
        assertThat(events(id))
            .containsExactly(PruefungsblockAngelegt(STORED), PruefungsblockEntfernt(STORED))
        assertThat(repository.find(id)).isNull()
        // The derived tables have no rows of it.
        assertThat(rows("SELECT id FROM pruefungsblock")).containsExactly("$other")
        assertThat(rows("SELECT DISTINCT pruefungsblock_id FROM pruefungsblock_pruefer"))
            .containsExactly("$other")
        assertThat(rows("SELECT DISTINCT pruefungsblock_id FROM pruefungsblock_studiengang"))
            .containsExactly("$other")
    }

    @Test
    fun `the list confirms the removal once, and the old addresses are unknown`() {
        val id = create()
        val other = create(STORED.copy(namen = listOf("Algebra")))
        val url = remove(id).location!!
        // The page of another Pruefungsblock does not say it.
        assertThat(client.get("$PAGE$other").body()).doesNotContain("role=\"status\"")

        val html = client.get(url).body()

        assertThat(html)
            .contains("<p role=\"status\">Der Prüfungsblock wurde entfernt.</p>", "$PAGE$other")
            .doesNotContain("$PAGE$id", "Einführung")
        assertThat(client.get(url).body()).doesNotContain("role=\"status\"")
        val unknown = client.get("$PAGE${pruefungsblockId(99)}")
        assertThat(listOf("$PAGE$id", formUrl(id), removeUrl(id)).map { client.get(it) })
            .allSatisfy {
                assertThat(it.statusCode()).isEqualTo(404)
                assertThat(withoutToken(it)).isEqualTo(withoutToken(unknown))
            }
    }

    /** The current Semester is the Wintersemester 2026/27. */
    @ParameterizedTest
    @CsvSource(
        "2026-03-01, ?semester=2026-SS",
        "2026-08-31, ?semester=2026-SS",
        "2026-09-01, ?semester=2026-WS",
        "2027-02-28, ?semester=2026-WS",
        "2027-08-31, ?semester=2027-SS",
        "2026-02-28, ''",
        "2027-09-01, ''",
        "2031-05-06, ''",
    )
    fun `after removing, the list of the Semester of the Datum appears`(
        datum: String,
        query: String,
    ) {
        val id = create(STORED.copy(datum = LocalDate.parse(datum)))

        val response = remove(id)

        assertThat(response.statusCode()).isEqualTo(303)
        assertThat(response.location).isEqualTo("$LISTE$query")
        assertThat(client.get(response.location!!).body())
            .contains("<p role=\"status\">Der Prüfungsblock wurde entfernt.</p>")
    }

    @Test
    fun `a removed Pruefungsblock stays removed, also after a new one with the same values`() {
        val id = create()
        assertThat(remove(id).statusCode()).isEqualTo(303)
        val new = create()
        val before = data()
        val unknown = client.get("$PAGE${pruefungsblockId(99)}")

        // What forms send that were opened before the removal, and what newer ones would send.
        val answers =
            listOf(
                client.get(formUrl(id)),
                client.get(removeUrl(id)),
                save(id, fields(CHANGED), version = "1"),
                save(id, fields(CHANGED), version = "2"),
                save(id, fields(STORED), version = "1"),
                save(id, fields(CHANGED), version = null),
                post(id, fields(CHANGED) + SEARCH_PRUEFER + ("version" to "1")),
                remove(id, version = "1"),
                remove(id, version = "2"),
                remove(id, version = null),
            )

        assertThat(unknown.statusCode()).isEqualTo(404)
        assertThat(answers).allSatisfy {
            assertThat(it.statusCode()).isEqualTo(404)
            assertThat(withoutToken(it)).isEqualTo(withoutToken(unknown))
        }
        assertThat(data()).isEqualTo(before)
        assertThat(repository.find(new)?.stammdaten).isEqualTo(STORED)
        assertThat(rows("SELECT pruefungsblock_id, nummer FROM pruefungsblock_events ORDER BY id"))
            .containsExactly("$id|1", "$id|2", "$new|1")
    }

    @Test
    fun `nothing is removed if the Pruefungsblock has changed in the meantime`() {
        val id = create()
        val shown = version(client.get(removeUrl(id)).body())
        val newer = STORED.copy(beginn = LocalTime.of(9, 0), pruefer = setOf(kennung("cdupont")))
        write(id, PruefungsblockStammdatenGeaendert(STORED, newer))
        val before = data()

        val response = remove(id, version = shown)

        assertThat(response.statusCode()).isEqualTo(200)
        val html = response.body()
        assertThat(html).contains(
            "<p role=\"alert\">$NOT_REMOVED</p>",
            "<dd>09:00 Uhr</dd>",
            "<dd>Chloé Dupont-Lang (cdupont)</dd>",
            REMOVE_BUTTON,
        )
        assertThat(html).doesNotContain("08:00", "Thomas Fischer")
        assertThat(version(html)).isEqualTo("2")
        assertThat(data()).isEqualTo(before)

        // Confirming on that page removes.
        assertThat(remove(id, version = version(html)).statusCode()).isEqualTo(303)
        assertThat(repository.find(id)).isNull()
        assertThat(events(id).last()).isEqualTo(PruefungsblockEntfernt(newer))
    }

    @Test
    fun `removing needs the current version`() {
        val id = create()
        val before = data()

        listOf(null, "", "abc", "0", "-1", "01", "2", "4294967297", "9".repeat(30)).forEach {
            val response = remove(id, version = it)

            assertThat(response.statusCode()).isEqualTo(200)
            assertThat(response.body()).contains(NOT_REMOVED, REMOVE_BUTTON)
            assertThat(version(response.body())).isEqualTo("1")
        }
        assertThat(data()).isEqualTo(before)
    }

    // ---------- With Bewertungen ----------

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `with Bewertungen the form shows Datum, Beginn, Namen and Art as text`(
        abgeschlossen: Boolean,
    ) {
        val id = createWithBewertung(abgeschlossen)

        val html = client.get(formUrl(id)).body()

        assertThat(html).contains(
            "<fieldset id=\"gesperrt\" tabindex=\"-1\">",
            LOCKED_VALUES,
            "Für diesen Prüfungsblock sind Bewertungen vorhanden. Solange das so ist, lassen " +
                "sich Datum, Beginn, Namen und Art der Bewertung nicht ändern.",
            "<dd>01.02.2027</dd>",
            "<dd>08:00 Uhr</dd>",
            "<dd>Einführung in die Informatik</dd>",
            "<dd>Informatik 1</dd>",
            "<dd>benotet</dd>",
            // The request stays complete.
            "<input type=\"hidden\" name=\"datum\" value=\"2027-02-01\">",
            "<input type=\"hidden\" name=\"beginn\" value=\"08:00\">",
            "<input type=\"hidden\" name=\"namen\" value=\"Einführung in die Informatik\n" +
                "Informatik 1\">",
            "<input type=\"hidden\" name=\"art\" value=\"benotet\">",
            "<p>Prüfer*innen und Studiengänge dürfen fehlen.</p>",
            "value=\"tfischer\" checked",
            "value=\"AI-B\" checked",
            "Änderungen speichern",
        )
        assertThat(html)
            .doesNotContain("type=\"date\"", "type=\"time\"", "<textarea", "type=\"radio\"")
            .doesNotContain("alle anderen Angaben sind Pflicht", "id=\"datum\"", "id=\"art\"")
        assertThat(version(html)).isEqualTo(if (abgeschlossen) "3" else "2")
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `with Bewertungen Pruefer and Studiengaenge can still change, also to none`(
        abgeschlossen: Boolean,
    ) {
        val id = createWithBewertung(abgeschlossen)
        val bewertungen = rows("SELECT * FROM bewertung")
        val others =
            STORED.copy(
                pruefer = setOf(kennung("cdupont"), kennung("sfischer")),
                studiengaenge = studiengangIds("WIN-B"),
            )
        val none = STORED.copy(pruefer = emptySet(), studiengaenge = emptySet())

        val responses = listOf(others, none).map { save(id, fields(it)) }

        assertThat(responses.map { it.statusCode() }).containsOnly(303)
        assertThat(events(id).takeLast(2)).containsExactly(
            PruefungsblockStammdatenGeaendert(STORED, others),
            PruefungsblockStammdatenGeaendert(others, none),
        )
        assertThat(rows("SELECT count(*) FROM pruefungsblock_pruefer")).containsExactly("0")
        assertThat(rows("SELECT * FROM bewertung")).isEqualTo(bewertungen)
        assertThat(client.get("$PAGE$id").body())
            .contains("Der Prüfungsblock wurde geändert.", "Es sind keine Prüfer*innen zugeordnet.")
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `with Bewertungen a change of Datum, Beginn, Namen or Art is rejected`(
        abgeschlossen: Boolean,
    ) {
        val id = createWithBewertung(abgeschlossen)
        val before = data()

        listOf(
            STORED.copy(datum = LocalDate.of(2027, 2, 2)),
            STORED.copy(beginn = LocalTime.of(9, 0)),
            STORED.copy(namen = listOf("Informatik 1")),
            STORED.copy(namen = STORED.namen + "Informatik 2"),
            STORED.copy(namen = listOf("Einführung in die Informatik", "Informatik 2")),
            STORED.copy(namen = STORED.namen.reversed()),
            STORED.copy(art = BewertungArt.UNBENOTET),
            CHANGED,
        ).forEach {
            // Also together with a change that is allowed.
            val response = save(id, fields(it.copy(pruefer = setOf(kennung("cdupont")))))

            assertThat(response.statusCode()).isEqualTo(200)
            val html = response.body()
            assertThat(html).contains(
                REJECTED,
                "<li><a href=\"#gesperrt\">$LOCKED</a></li>",
                "<fieldset id=\"gesperrt\" tabindex=\"-1\" aria-describedby=\"gesperrt-fehler\">",
                "<div id=\"gesperrt-fehler\">",
                "<strong>Fehler: $LOCKED</strong>",
                // The form shows the stored values again and keeps the rest of the input.
                "<input type=\"hidden\" name=\"datum\" value=\"2027-02-01\">",
                "<input type=\"hidden\" name=\"beginn\" value=\"08:00\">",
                "<input type=\"hidden\" name=\"namen\" value=\"Einführung in die Informatik\n" +
                    "Informatik 1\">",
                "<input type=\"hidden\" name=\"art\" value=\"benotet\">",
                "value=\"cdupont\" checked",
            )
            assertThat(errorLinks(html)).containsExactly("gesperrt")
            assertThat(html).doesNotContain("value=\"tfischer\" checked")
        }
        assertThat(data()).isEqualTo(before)
    }

    /** Only a manipulated request can contain them, the form sends the stored values. */
    @Test
    fun `with Bewertungen all errors about the locked values lead to the block that shows them`() {
        val id = createWithBewertung()
        val other = create(CHANGED)
        val before = data()

        val invalid =
            save(id, fields(STORED).with("datum", "x").with("namen", "").with("pruefer", "x"))
        val exists = save(id, fields(CHANGED).with("art", "benotet"))

        assertThat(errorLinks(invalid.body())).containsExactly("gesperrt", "gesperrt", "pruefer")
        assertThat(invalid.body())
            .contains("Fehler: Datum: Bitte geben", "Fehler: Namen: Bitte geben")
            .doesNotContain("id=\"datum-fehler\"", "id=\"namen-fehler\"", "href=\"#datum\"")
        // One element describes the block, whatever the number of errors.
        assertThat(invalid.body().split("id=\"gesperrt-fehler\"")).hasSize(2)
        assertThat(errorLinks(exists.body())).containsExactly("gesperrt")
        assertThat(exists.body())
            .contains(EXISTS, "<a href=\"$PAGE$other\">Vorhandenen Prüfungsblock öffnen</a>")
        assertThat(data()).isEqualTo(before)
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `a Pruefungsblock with Bewertungen cannot be removed, and the page says why`(
        abgeschlossen: Boolean,
    ) {
        val id = createWithBewertung(abgeschlossen)
        val before = data()

        val page = client.get(removeUrl(id))
        val posted = remove(id)

        assertThat(listOf(page, posted)).allSatisfy {
            assertThat(it.statusCode()).isEqualTo(200)
            assertThat(it.body())
                .contains(
                    "<h1>Prüfungsblock entfernen</h1>",
                    "<p><strong>$STAYS</strong></p>",
                    "<dd>Einführung in die Informatik</dd>",
                    backLink("$PAGE$id", "Einführung in die Informatik, Informatik 1"),
                ).doesNotContain(REMOVE_BUTTON, "Abbrechen")
                .doesNotContain("action=\"$PAGE$id/entfernen\"", "bleibt entfernt")
                .doesNotContain("name=\"version\"", NOT_REMOVED)
        }
        assertThat(data()).isEqualTo(before)
        assertThat(repository.find(id)).isNotNull()
    }

    @Test
    fun `after the last Bewertung has been deleted, all values change, but nothing is removed`() {
        val id = create(STORED, EINGETRAGEN, GELOESCHT)

        val form = client.get(formUrl(id)).body()
        val page = client.get(removeUrl(id)).body()

        assertThat(form)
            .contains("type=\"date\"", "type=\"time\"", "<textarea", "type=\"radio\"")
            .doesNotContain(LOCKED_VALUES, "id=\"gesperrt\"")
        assertThat(page).contains(STAYS).doesNotContain(REMOVE_BUTTON)
        assertThat(save(id, fields(CHANGED)).statusCode()).isEqualTo(303)
        assertThat(repository.find(id)?.stammdaten).isEqualTo(CHANGED)
        val before = data()
        val posted = remove(id)
        assertThat(posted.statusCode()).isEqualTo(200)
        assertThat(posted.body()).contains(STAYS)
        assertThat(data()).isEqualTo(before)
    }

    /** Choice 3 of the plan: only the input for Pruefer and Studiengaenge stays. */
    @Test
    fun `if Bewertungen arrive while the form is open, the locked values replace the input`() {
        val id = create()
        val shown = version(client.get(formUrl(id)).body())
        write(id, EINGETRAGEN)
        val before = data()
        val input =
            STORED.copy(
                datum = LocalDate.of(2027, 2, 2),
                namen = listOf("Algebra"),
                pruefer = setOf(kennung("cdupont")),
                studiengaenge = studiengangIds("WIN-B"),
            )

        val response = save(id, fields(input), version = shown)

        assertThat(response.statusCode()).isEqualTo(200)
        val html = response.body()
        assertThat(html).contains(
            OUTDATED,
            "<h2>Aktueller Stand</h2>",
            LOCKED_VALUES,
            "<input type=\"hidden\" name=\"datum\" value=\"2027-02-01\">",
            "<input type=\"hidden\" name=\"namen\" value=\"Einführung in die Informatik\n" +
                "Informatik 1\">",
            "value=\"cdupont\" checked",
            "value=\"WIN-B\" checked",
        )
        assertThat(html)
            .doesNotContain("2027-02-02", "02.02.2027", "Algebra", "value=\"tfischer\" checked")
            .doesNotContain("value=\"AI-B\" checked", "type=\"date\"", "<textarea", LOCKED)
        assertThat(version(html)).isEqualTo("2")
        assertThat(data()).isEqualTo(before)

        // What that page sends changes only Pruefer and Studiengaenge.
        val kept = STORED.copy(pruefer = input.pruefer, studiengaenge = input.studiengaenge)
        val again = save(id, fields(kept), version = version(html))

        assertThat(again.statusCode()).isEqualTo(303)
        assertThat(events(id).last()).isEqualTo(PruefungsblockStammdatenGeaendert(STORED, kept))
    }

    // ---------- Permissions ----------

    @Test
    fun `only the Pruefungsamt sees the links, also for a Pruefungsblock with Bewertungen`() {
        val ids = listOf(create(), createWithBewertung(), createWithBewertung(abgeschlossen = true))
        val pruefer = loggedIn("tfischer")

        ids.forEach {
            assertThat(client.get("$PAGE$it").body()).contains(
                "<a href=\"$PAGE$it/aendern\">Prüfungsblock ändern</a>",
                "<a href=\"$PAGE$it/entfernen\">Prüfungsblock entfernen</a>",
            )
            assertThat(pruefer.get("$PAGE$it").body())
                .contains("<h1>Einführung in die Informatik, Informatik 1</h1>")
                .doesNotContain("/aendern", "/entfernen", "Prüfungsblock ändern", "entfernen")
        }
    }

    /** A student, an assigned Pruefer and another Pruefer (architecture, section 8.5). */
    @ParameterizedTest
    @ValueSource(strings = ["amueller", "tfischer", "sfischer"])
    fun `other Rollen get the answer of an unknown ID for every request`(kennung: String) {
        val id = create()
        val locked = createWithBewertung()
        val other = loggedIn(kennung)
        val unknown = other.get("$PAGE${pruefungsblockId(99)}")
        val before = data()

        val answers =
            listOf(id, locked).flatMap {
                listOf(
                    other.get(formUrl(it)),
                    save(it, fields(CHANGED), by = other),
                    save(it, fields(STORED), by = other),
                    save(it, fields(CHANGED), version = null, by = other),
                    post(
                        it,
                        fields(CHANGED) + SEARCH_PRUEFER + ("prueferSuche" to "dupont"),
                        by = other,
                    ),
                    other.get(removeUrl(it)),
                    remove(it, by = other),
                    remove(it, version = null, by = other),
                )
            }

        assertThat(unknown.statusCode()).isEqualTo(404)
        assertThat(unknown.body()).contains("Diese Seite gibt es nicht.")
        assertThat(answers).allSatisfy {
            assertThat(it.statusCode()).isEqualTo(404)
            assertThat(withoutToken(it)).isEqualTo(withoutToken(unknown))
        }
        assertThat(data()).isEqualTo(before)
    }

    @Test
    fun `an invalid and an unknown ID get the same answer for every request`() {
        // With letters, so that upper case is another text.
        val id = pruefungsblockId(0xabcdef)
        write(id, PruefungsblockAngelegt(STORED))
        val before = data()
        val unknown = client.get("$PAGE${pruefungsblockId(99)}")
        val ids =
            listOf(
                "${pruefungsblockId(99)}",
                "$id".uppercase(),
                "$id".replace("-", ""),
                "$id-",
                "INF%20007a",
                "1-2-3-4-5",
            )

        val answers =
            ids.flatMap {
                val csrf = client.csrf("/")
                val input = fields(CHANGED) + ("version" to "1") + csrf
                listOf(
                    client.get("$PAGE$it/aendern"),
                    client.post("$PAGE$it/aendern", *(input + SAVE).toTypedArray()),
                    client.post("$PAGE$it/aendern", *(input + SEARCH_PRUEFER).toTypedArray()),
                    client.get("$PAGE$it/entfernen"),
                    client.post("$PAGE$it/entfernen", "version" to "1", csrf),
                )
            } + listOf("$PAGE$id/aendern/x", "$PAGE$id/entfernen/", "$PAGE$id/x").map(client::get)

        assertThat(answers).allSatisfy {
            assertThat(it.statusCode()).isEqualTo(404)
            assertThat(withoutToken(it)).isEqualTo(withoutToken(unknown))
        }
        assertThat(data()).isEqualTo(before)
    }

    /** The Rolle is read with every request (ADR 10). */
    @ParameterizedTest
    @CsvSource(
        "pruefer, aendern,   404, ''",
        "pruefer, entfernen, 404, ''",
        "'',      aendern,   302, /login?meldung=zugang",
        "'',      entfernen, 302, /login?meldung=zugang",
    )
    fun `losing the Rolle while a form is open prevents saving and removing`(
        rolle: String,
        action: String,
        status: Int,
        location: String,
    ) {
        val id = create()
        val csrf = client.csrf("$PAGE$id/$action")
        val before = data()
        sql("UPDATE benutzer SET rolle = nullif('$rolle', '') WHERE kennung = 'uhoffmann'")

        val input = fields(CHANGED) + SAVE + ("version" to "1") + csrf
        val response = client.post("$PAGE$id/$action", *input.toTypedArray())

        assertThat(response.statusCode()).isEqualTo(status)
        assertThat(response.location.orEmpty()).isEqualTo(location)
        assertThat(data()).isEqualTo(before)
    }

    // ---------- Protection ----------

    @Test
    fun `rejects both forms without a valid CSRF token`() {
        val id = create()
        val before = data()
        val input = fields(CHANGED) + SAVE + ("version" to "1")

        val responses =
            listOf(
                client.post(formUrl(id), *input.toTypedArray()),
                client.post(formUrl(id), *(input + ("_csrf" to "invented")).toTypedArray()),
                client.post(removeUrl(id), "version" to "1"),
                client.post(removeUrl(id), "version" to "1", "_csrf" to "invented"),
            )

        assertThat(responses.map { it.statusCode() }).containsOnly(403)
        assertThat(data()).isEqualTo(before)
    }

    @Test
    @ExtendWith(OutputCaptureExtension::class)
    fun `HTML appears as text and names are neither in the addresses nor in the log`(
        output: CapturedOutput,
    ) {
        val html = "<script>x</script>"
        sql("UPDATE benutzer SET nachname = '$html' WHERE kennung = 'tfischer'")
        val stored = STORED.copy(namen = listOf(html, "Einführung"))
        val id = create(stored)
        val locked = create(stored.copy(beginn = LocalTime.of(9, 0)), EINGETRAGEN)
        val input = fields(stored) + ("prueferSuche" to html)

        val pages =
            listOf(
                client.get(formUrl(id)),
                client.get(removeUrl(id)),
                client.get(formUrl(locked)),
                client.get(removeUrl(locked)),
                // With errors, after a search and with an outdated version.
                save(id, input.with("datum", "")),
                post(id, input.with("prueferSuche", "thomas") + SEARCH_PRUEFER),
                save(id, input, version = "7"),
                save(locked, input.with("art", "unbenotet")),
                remove(id, version = "7"),
            )

        assertThat(pages).allSatisfy {
            assertThat(it.statusCode()).isEqualTo(200)
            assertThat(it.body()).contains("&lt;script&gt;x").doesNotContain("<script>x")
            // The addresses of the pages contain nothing but an ID (architecture, section 8.7).
            assertThat(addresses(it.body())).allSatisfy { address ->
                assertThat(address).matches(
                    "$FRAME_ADDRESS|/assets/suche\\.js|#[a-z]+|/pruefungsblock/[0-9a-f-]{36}" +
                        "(/aendern(#pruefer|#studiengaenge)?|/entfernen)?",
                )
            }
        }
        val saved = save(id, fields(stored.copy(namen = listOf("Einführung", html))))
        val removed = remove(id)
        assertThat(saved.location).isEqualTo("$PAGE$id")
        assertThat(removed.location).isEqualTo("$LISTE?semester=2026-WS")
        assertThat(client.get(removed.location!!).body()).doesNotContain("<script>x")
        assertThat(output.all).doesNotContain("Einführung", "Fischer", "<script>", "thomas")
    }

    // ---------- Helpers ----------

    private fun assertRejected(
        id: PruefungsblockId,
        fields: List<Pair<String, String>>,
        vararg texts: String,
    ) {
        val before = data()

        val response = save(id, fields)

        assertThat(response.statusCode()).isEqualTo(200)
        assertThat(response.body()).contains(REJECTED, *texts).doesNotContain(OUTDATED)
        assertThat(data()).isEqualTo(before)
    }

    /** Writes the events like the application. */
    private fun create(
        stammdaten: PruefungsblockStammdaten = STORED,
        vararg events: PruefungsblockEvent,
    ): PruefungsblockId {
        val id = pruefungsblockId(++created)
        write(id, PruefungsblockAngelegt(stammdaten), *events)
        return id
    }

    /** [STORED] with one Bewertung. */
    private fun createWithBewertung(abgeschlossen: Boolean = false): PruefungsblockId =
        if (abgeschlossen) {
            create(STORED, EINGETRAGEN, PruefungsblockAbgeschlossen(1))
        } else {
            create(STORED, EINGETRAGEN)
        }

    private fun write(
        id: PruefungsblockId,
        vararg events: PruefungsblockEvent,
    ) {
        val outcome = repository.change(id, VORGANG) { ActionOutcome.Accepted(events.toList()) }
        check(outcome is ActionOutcome.Accepted)
    }

    private fun formUrl(id: PruefungsblockId) = "$PAGE$id/aendern"

    private fun removeUrl(id: PruefungsblockId) = "$PAGE$id/entfernen"

    /** The fields of the form with these values, as a browser sends them. */
    private fun fields(stammdaten: PruefungsblockStammdaten): List<Pair<String, String>> =
        listOf(
            "datum" to "${stammdaten.datum}",
            "beginn" to "${stammdaten.beginn}",
            "namen" to stammdaten.namen.joinToString("\r\n"),
            "art" to if (stammdaten.art == BewertungArt.BENOTET) "benotet" else "unbenotet",
        ) + stammdaten.pruefer.map { "pruefer" to it.value } +
            stammdaten.studiengaenge.map { "studiengang" to it.value }

    /** Saves with the current version unless the test names another one, or none with `null`. */
    private fun save(
        id: PruefungsblockId,
        fields: List<Pair<String, String>>,
        version: String? = current(id),
        by: TestClient = client,
    ): HttpResponse<String> =
        post(id, fields + SAVE + listOfNotNull(version?.let { "version" to it }), by)

    /** Sends the form for changing with a valid token. */
    private fun post(
        id: PruefungsblockId,
        fields: List<Pair<String, String>>,
        by: TestClient = client,
    ): HttpResponse<String> = by.post(formUrl(id), *(fields + by.csrf("/")).toTypedArray())

    private fun remove(
        id: PruefungsblockId,
        version: String? = current(id),
        by: TestClient = client,
    ): HttpResponse<String> {
        val fields = listOfNotNull(version?.let { "version" to it }) + by.csrf("/")
        return by.post(removeUrl(id), *fields.toTypedArray())
    }

    /** The version that the Pruefungsblock has now. */
    private fun current(id: PruefungsblockId): String =
        "${checkNotNull(repository.find(id)).letzteEventNummer.value}"

    /** The version that the form of the page sends. */
    private fun version(html: String): String {
        val fields = Regex("name=\"version\" value=\"([^\"]*)\"").findAll(html).toList()
        return fields.single().groupValues[1]
    }

    /** The events of the Pruefungsblock as the application reads them. */
    private fun events(id: PruefungsblockId): List<PruefungsblockEvent> =
        EventLog(DSL.using(database.asApplication(), SQLDialect.POSTGRES))
            .load(id)
            .map { it.event }

    /** The elements to which the list of errors links, in its order. */
    private fun errorLinks(html: String): List<String> =
        Regex("<li><a href=\"#([a-z]+)\">").findAll(html).map { it.groupValues[1] }.toList()

    private fun addresses(html: String): Set<String> =
        Regex("(?:href|action|src)=\"([^\"]*)\"").findAll(html).map { it.groupValues[1] }.toSet()

    /** The token looks different in every response. */
    private fun withoutToken(response: HttpResponse<String>) =
        response.body().replace(Regex("name=\"_csrf\" value=\"[^\"]+\""), "")

    private fun loggedIn(kennung: String) =
        TestClient(server.url()).apply { check(login(kennung).statusCode() == 303) }

    private fun List<Pair<String, String>>.with(
        name: String,
        value: String,
    ) = filterNot { it.first == name } + (name to value)

    /** Everything that changing or removing a Pruefungsblock could change. */
    private fun data(): List<List<String>> =
        listOf(
            "pruefungsblock_events",
            "pruefungsblock",
            "pruefungsblock_pruefer",
            "pruefungsblock_studiengang",
            "bewertung",
        ).map { rows("SELECT * FROM $it ORDER BY 1, 2") }

    /** The values are separated by "|". */
    private fun rows(query: String): List<String> =
        database.asApplication().connection.use { connection ->
            connection.createStatement().executeQuery(query).use {
                val columns = 1..it.metaData.columnCount
                generateSequence {
                    if (it.next()) columns.joinToString("|") { i -> "${it.getString(i)}" } else null
                }.toList()
            }
        }

    /** Changes the Benutzerdatenbank, which the application itself must not do. */
    private fun sql(sql: String) = execute(database.asMigration(), sql)

    private companion object {
        val database = TestDatabase().withBenutzer()
        val server = startServer(database, clock = TestClock())
        val repository =
            JooqPruefungsblockRepository(database.asApplication(), Clock.systemUTC())

        @JvmStatic
        @AfterAll
        fun stop() = server.close()
    }
}
