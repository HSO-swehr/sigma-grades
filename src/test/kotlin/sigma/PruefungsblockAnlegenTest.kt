package sigma

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import sigma.adapter.persistence.JooqPruefungsblockRepository
import sigma.domain.ActionOutcome
import sigma.domain.Aenderungsvorgang
import sigma.domain.BenutzerRolle
import sigma.domain.EventNummer
import sigma.domain.PruefungsblockAngelegt
import sigma.domain.PruefungsblockEntfernt
import sigma.domain.PruefungsblockId
import sigma.main.studiengaenge
import java.net.http.HttpResponse
import java.time.Clock
import java.util.concurrent.CompletableFuture

private const val FORM = "/pruefungsblock/anlegen"
private const val PAGE = "/pruefungsblock/"
private const val NAMEN = "Einführung in die Informatik\r\nInformatik 1"
private val CREATE = "aktion" to "anlegen"
private val SEARCH_PRUEFER = "aktion" to "suchenPruefer"
private val SEARCH_STUDIENGAENGE = "aktion" to "suchenStudiengaenge"

/** Creating and viewing a Pruefungsblock, tested with the complete server. */
class PruefungsblockAnlegenTest {
    private val client = TestClient(server.url())

    private val valid =
        listOf(
            "datum" to "2027-02-01",
            "beginn" to "08:00",
            "namen" to "Einführung",
            "art" to "benotet",
            "pruefer" to "tfischer",
            "studiengang" to "AI-B",
        )
    private val withoutStudiengang = valid.filterNot { it.first == "studiengang" }

    @BeforeEach
    fun restoreBenutzer() {
        execute(
            database.asMigration(),
            "TRUNCATE pruefungsblock_events, pruefungsblock, pruefungsblock_pruefer, " +
                "pruefungsblock_studiengang, bewertung, benutzer",
        )
        database.withBenutzer()
        client.login("uhoffmann")
    }

    // ---------- Creating ----------

    @Test
    fun `creates a Pruefungsblock with a complete event`() {
        val response =
            create(
                valid.with("namen", NAMEN) + ("pruefer" to "cdupont") + ("studiengang" to "WIN-B"),
            )

        assertThat(response.statusCode()).isEqualTo(303)
        val id = id(response)
        assertThat(
            rows(
                "SELECT pruefungsblock_id, nummer, typ, daten_version, zeitpunkt = " +
                    "'2026-12-23T08:00Z', " +
                    "kennung, rolle, begruendung, vorgang_id IS NOT NULL FROM " +
                    "pruefungsblock_events",
            ),
        ).containsExactly(
            "$id|1|PruefungsblockAngelegt|1|t|uhoffmann|pruefungsamt|Prüfungsblock angelegt|t",
        )
        val pruefungsblock = repository.find(id)!!
        assertThat(pruefungsblock.letzteEventNummer).isEqualTo(EventNummer(1))
        assertThat(pruefungsblock.stammdaten)
            .isEqualTo(STAMMDATEN.copy(pruefer = setOf(kennung("tfischer"), kennung("cdupont"))))
        assertThat(
            rows(
                "SELECT id, datum, beginn, array_to_string(namen, ' + '), art, " +
                    "abgeschlossen, letzte_event_nummer FROM pruefungsblock",
            ),
        ).containsExactly(
            "$id|2027-02-01|08:00:00|Einführung in die Informatik + Informatik 1|" +
                "benotet|f|1",
        )
        assertThat(rows("SELECT kennung FROM pruefungsblock_pruefer ORDER BY 1"))
            .containsExactly("cdupont", "tfischer")
        assertThat(rows("SELECT studiengang FROM pruefungsblock_studiengang ORDER BY 1"))
            .containsExactly("AI-B", "WIN-B")
    }

    @Test
    fun `the page of the new Pruefungsblock confirms once and shows everything`() {
        val url = create(valid.with("namen", NAMEN)).location!!

        val html = client.get(url).body()

        assertThat(html).contains(
            "Der Prüfungsblock wurde angelegt.",
            "<h1>Einführung in die Informatik, Informatik 1</h1>",
            "ohne Bewertungen",
            "01.02.2027",
            "08:00 Uhr",
            "benotet",
            "Thomas Fischer (tfischer)",
            "Angewandte Informatik (AI-B)",
        )
        assertThat(html).doesNotContain("<dt>Semester", "Wintersemester", "Sommersemester")
        assertThat(client.get(url).body()).doesNotContain("Der Prüfungsblock wurde angelegt.")
    }

    @Test
    fun `Pruefer and Studiengaenge may be missing, and the page says so`() {
        val url =
            create(
                valid.filterNot { it.first in listOf("pruefer", "studiengang") },
            ).location!!

        assertThat(client.get(url).body())
            .contains("Es sind keine Prüfer*innen zugeordnet.", "Es sind keine Studiengänge")
    }

    @Test
    fun `every line is a name, without blank lines, spaces at the edges and duplicates`() {
        val namen = "  Informatik 2 \r\n\r\nAlgebra\n \t \nInformatik 2\rZoologie\n"

        val response = create(valid.with("namen", namen))

        assertThat(response.statusCode()).isEqualTo(303)
        assertThat(repository.find(id(response))?.stammdaten?.namen)
            .containsExactly("Informatik 2", "Algebra", "Zoologie")
        assertThat(client.get(response.location!!).body())
            .contains("<h1>Informatik 2, Algebra, Zoologie</h1>")
    }

    @Test
    fun `accepts 20 names with 200 characters each`() {
        val namen = (10..29).map { "ü".repeat(198) + it }

        val response = create(valid.with("namen", namen.joinToString("\n")))

        assertThat(response.statusCode()).isEqualTo(303)
        assertThat(repository.find(id(response))?.stammdaten?.namen).isEqualTo(namen)
    }

    /** Also outside of the Semester that the lists offer (requirements, section 4.5). */
    @ParameterizedTest
    @ValueSource(strings = ["2019-01-15", "2026-02-28", "2027-09-01", "2031-05-06", "9999-12-31"])
    fun `accepts every valid Datum, and a sent Semester has no effect`(datum: String) {
        val response = create(valid.with("datum", datum) + ("semester" to "2026-WS"))

        assertThat(response.statusCode()).isEqualTo(303)
        assertThat(repository.find(id(response))?.stammdaten?.datum).hasToString(datum)
        assertThat(rows("SELECT datum FROM pruefungsblock")).containsExactly(datum)
        val (year, month, day) = datum.split("-")
        assertThat(client.get(response.location!!).body())
            .contains("<dd>$day.$month.$year</dd>")
            .doesNotContain("<dt>Semester", "Wintersemester", "Sommersemester")
    }

    @Test
    fun `nobody enters an ID, the address contains a new one`() {
        assertThat(client.get(FORM).body()).doesNotContain("name=\"id\"", "for=\"id\"")

        val first = create(valid + ("id" to "INF 007a"))
        val second = create(valid.with("beginn", "10:30"))

        assertThat(first.statusCode()).isEqualTo(303)
        assertThat(id(first)).isNotEqualTo(id(second))
        assertThat(rows("SELECT pruefungsblock_id FROM pruefungsblock_events"))
            .containsExactlyInAnyOrder("${id(first)}", "${id(second)}")
    }

    // ---------- Exists already ----------

    @Test
    fun `rejects a Pruefungsblock that exists already and links to it`() {
        val existing = id(create(valid.with("namen", NAMEN)))
        val before = data()
        val reordered = "Informatik 1\r\nEinführung in die Informatik"

        // The names in another order. Art and Studiengaenge do not matter.
        val response =
            create(
                valid
                    .with("namen", reordered)
                    .with("art", "unbenotet")
                    .with("studiengang", "WIN-B"),
            )

        assertThat(response.statusCode()).isEqualTo(200)
        assertThat(response.body()).contains(
            "Der Prüfungsblock wurde nicht angelegt",
            "Datum: Diesen Prüfungsblock gibt es schon. Es gibt einen mit demselben Datum, " +
                "demselben Beginn und denselben Namen.",
            "<a href=\"$PAGE$existing\">Vorhandenen Prüfungsblock öffnen</a>",
            ">$reordered</textarea>",
        )
        assertThat(data()).isEqualTo(before)
    }

    @Test
    fun `other, more, fewer or no Pruefer do not make a new Pruefungsblock`() {
        val existing = id(create(valid + ("pruefer" to "cdupont")))
        val before = data()
        val without = valid.filterNot { it.first == "pruefer" }

        val responses =
            listOf(
                without + ("pruefer" to "sfischer"),
                valid + ("pruefer" to "cdupont") + ("pruefer" to "sfischer"),
                valid,
                without,
            ).map { create(it) }

        assertThat(responses).allSatisfy {
            assertThat(it.statusCode()).isEqualTo(200)
            assertThat(it.body())
                .contains("Diesen Prüfungsblock gibt es schon.", "href=\"$PAGE$existing\"")
        }
        assertThat(data()).isEqualTo(before)
    }

    @Test
    fun `another Datum or Beginn and more, fewer or other names make a new one`() {
        val both = valid.with("namen", NAMEN)
        val created =
            listOf(
                both,
                both.with("datum", "2027-02-02"),
                both.with("beginn", "08:01"),
                both.with("namen", "$NAMEN\r\nInformatik 2"),
                both.with("namen", "Informatik 1"),
                both.with("namen", "Informatik 1\r\nInformatik 2"),
                // Upper and lower case count.
                both.with("namen", "informatik 1"),
            ).map { create(it) }

        assertThat(created.map { it.statusCode() }).containsOnly(303)
        assertThat(created.map { it.location }).doesNotHaveDuplicates()
        assertThat(rows("SELECT id FROM pruefungsblock")).hasSize(7)
    }

    @Test
    fun `of two Pruefungsbloecke without Pruefer at the same time the second is rejected`() {
        val without = valid.filterNot { it.first == "pruefer" }
        val first = create(without)
        val before = data()

        val second = create(without)

        assertThat(first.statusCode()).isEqualTo(303)
        assertThat(second.statusCode()).isEqualTo(200)
        assertThat(second.body()).contains("href=\"$PAGE${id(first)}\"")
        assertThat(data()).isEqualTo(before)
        assertThat(rows("SELECT nummer FROM pruefungsblock_events")).containsExactly("1")
    }

    /** Different names, because the same ones would be the same Pruefungsblock. */
    @Test
    fun `simultaneous requests create Pruefungsbloecke with different IDs`() {
        val fields = valid + CREATE + client.csrf("/")
        val clients = List(8) { TestClient(server.url()).apply { cookie = client.cookie } }

        val responses =
            clients
                .mapIndexed { index, it ->
                    val own = fields.with("namen", "Einführung $index").toTypedArray()
                    CompletableFuture.supplyAsync { it.post(FORM, *own) }
                }.map { it.join() }

        assertThat(responses.map { it.statusCode() }).containsOnly(303)
        assertThat(responses.map { it.location }).doesNotHaveDuplicates()
        assertThat(rows("SELECT nummer FROM pruefungsblock_events")).isEqualTo(List(8) { "1" })
    }

    @Test
    fun `a removed Pruefungsblock stays removed, the same values create a new one`() {
        val removed = create(valid)
        val aenderungsvorgang =
            Aenderungsvorgang(kennung("uhoffmann"), BenutzerRolle.Pruefungsamt, "Entfernt")
        repository.change(id(removed), aenderungsvorgang) {
            ActionOutcome.Accepted(listOf(PruefungsblockEntfernt(it!!.stammdaten)))
        }
        assertThat(client.get(removed.location!!).statusCode()).isEqualTo(404)

        val new = create(valid)

        assertThat(new.statusCode()).isEqualTo(303)
        assertThat(id(new)).isNotEqualTo(id(removed))
        assertThat(client.get(new.location!!).statusCode()).isEqualTo(200)
        assertThat(client.get(removed.location!!).statusCode()).isEqualTo(404)
        assertThat(rows("SELECT pruefungsblock_id, nummer FROM pruefungsblock_events ORDER BY id"))
            .containsExactly("${id(removed)}|1", "${id(removed)}|2", "${id(new)}|1")
    }

    // ---------- Rejections ----------

    @ParameterizedTest
    @CsvSource(
        "datum,    '',         Datum: Bitte geben",
        "datum,    2027-02-30, Datum: Bitte geben",
        "datum,    01.02.2027, Datum: Bitte geben",
        "datum,    0027-02-01, Datum: Bitte geben",
        "beginn,   '',         Beginn: Bitte geben",
        "beginn,   8:00,       Beginn: Bitte geben",
        "beginn,   08:00:00,   Beginn: Bitte geben",
        "beginn,   24:00,      Beginn: Bitte geben",
        "beginn,   08:60,      Beginn: Bitte geben",
        "beginn,   08.00,      Beginn: Bitte geben",
        "beginn,   ' 08:00',   Beginn: Bitte geben",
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
    fun `rejects invalid values, also in a manipulated form`(
        field: String,
        value: String,
        message: String,
    ) {
        assertRejected(valid.with(field, value), message)
    }

    @Test
    fun `rejects no name, too many names, too long ones and invisible characters`() {
        listOf(
            "\r\n \n",
            (1..21).joinToString("\n") { "Name $it" },
            "x".repeat(201),
            "Informatik 1\n" + "x".repeat(201),
            "a\u0000b",
            "a\tb",
            "a\u200Bb",
            "Informatik 1\na\uDB40\uDC61b",
            "\u3164",
        ).forEach { assertRejected(valid.with("namen", it), "Namen: Bitte geben") }
    }

    @Test
    fun `rejects an inactive Pruefer, also together with a valid one`() {
        sql("UPDATE benutzer SET aktiv = false, rolle = NULL WHERE kennung = 'tfischer'")

        assertRejected(
            valid + ("pruefer" to "cdupont"),
            "tfischer (kann nicht zugeordnet werden)",
            "Chloé Dupont-Lang (cdupont)",
        )
    }

    @Test
    fun `shows all errors at once`() {
        create(valid)

        val html =
            create(listOf("pruefer" to "x", "studiengang" to "\t\u0001")).body()

        assertThat(errorLinks(html))
            .containsExactly("datum", "beginn", "namen", "art", "pruefer", "studiengaenge")
        assertThat(rows("SELECT nummer FROM pruefungsblock_events")).hasSize(1)
    }

    @Test
    fun `shows an existing Pruefungsblock together with other errors, in the order of the form`() {
        create(valid)

        val html = create(valid.with("art", "").with("pruefer", "unknown")).body()

        assertThat(errorLinks(html)).containsExactly("datum", "art", "pruefer")
        assertThat(html)
            .contains("Diesen Prüfungsblock gibt es schon.", "Prüfer*innen: Mindestens")
        assertThat(rows("SELECT nummer FROM pruefungsblock_events")).hasSize(1)
    }

    @Test
    fun `every error is linked to its field and described there`() {
        val html = create(listOf("pruefer" to "x", "studiengang" to "x")).body()

        val fields = errorLinks(html)
        assertThat(fields).hasSize(6)
        assertThat(fields).allSatisfy {
            assertThat(html).contains("id=\"$it\"", "<p id=\"$it-fehler\">")
        }
        assertThat(html).contains("aria-describedby=\"namen-hinweis namen-fehler\"")
    }

    @Test
    fun `keeps the input after an error`() {
        val fields =
            valid
                .with("datum", "")
                .with("art", "unbenotet")
                .with("namen", NAMEN) + ("prueferSuche" to "dupont")

        assertThat(create(fields).body())
            .contains("value=\"08:00\"", ">$NAMEN</textarea>", "value=\"unbenotet\" checked")
            .contains("value=\"tfischer\" checked", "value=\"AI-B\" checked")
            .doesNotContain("value=\"WIN-B\" checked")
            .contains("value=\"dupont\"", "Chloé Dupont-Lang (cdupont)")
    }

    @Test
    fun `rejects a form without a valid CSRF token`() {
        val response = client.post(FORM, *(valid + CREATE).toTypedArray())

        assertThat(response.statusCode()).isEqualTo(403)
        assertThat(data()).allMatch { it.isEmpty() }
    }

    // ---------- Form and search ----------

    @Test
    fun `the empty form asks for no Semester and shows no error`() {
        val html = client.get(FORM).body()

        assertThat(html)
            .contains("name=\"datum\"", "name=\"beginn\"")
            .doesNotContain("Semester", "semester", "<select", "checked", "role=\"alert\"><p>")
    }

    @Test
    fun `Studiengaenge are chosen by a search, the form lists none in advance`() {
        val html = client.get(FORM).body()

        assertThat(html).contains("name=\"studiengangSuche\"")
        assertThat(html).doesNotContain("Angewandte Informatik (AI-B)")
    }

    @Test
    fun `a search for Studiengaenge offers those with every word in the name or the ID`() {
        val byName =
            post(
                withoutStudiengang + ("studiengangSuche" to "wirtschaft informatik") +
                    SEARCH_STUDIENGAENGE,
            ).body()
        val byId =
            post(withoutStudiengang + ("studiengangSuche" to "win-b") + SEARCH_STUDIENGAENGE)
                .body()

        assertThat(byName)
            .contains("value=\"WIN-B\"", "value=\"WIN-M\"")
            .doesNotContain("value=\"AI-B\"", "value=\"INF-M\"")
        assertThat(byId).contains("value=\"WIN-B\"").doesNotContain("value=\"AI-B\"")
    }

    @Test
    fun `a search for Studiengaenge without a match offers none`() {
        val html =
            post(withoutStudiengang + ("studiengangSuche" to "zzz") + SEARCH_STUDIENGAENGE)
                .body()

        assertThat(html)
            .contains("Keine weiteren Treffer.")
            .doesNotContain("name=\"studiengang\" value=")
    }

    @Test
    fun `a search for Studiengaenge has at most 200 characters`() {
        val search = "studiengangSuche" to "x".repeat(300)
        val html = post(withoutStudiengang + search + SEARCH_STUDIENGAENGE).body()

        assertThat(html).contains("maxlength=\"200\" value=\"${"x".repeat(200)}\"")
    }

    @Test
    fun `a Studiengang that is already chosen is not offered a second time by the search`() {
        val html = post(valid + ("studiengangSuche" to "informatik") + SEARCH_STUDIENGAENGE).body()

        assertThat(html.split("value=\"AI-B\"")).hasSize(2)
        assertThat(html).contains("value=\"INF-M\"")
    }

    @Test
    fun `a search for Studiengaenge shows 20 of more matches and says that there are more`() {
        val html =
            post(withoutStudiengang + ("studiengangSuche" to "-B") + SEARCH_STUDIENGAENGE)
                .body()

        assertThat(html)
            .contains("Die ersten 20 Treffer, es gibt noch mehr.")
            .doesNotContain("Treffer zum Auswählen:")
        assertThat(html.split("name=\"studiengang\" value=\"")).hasSize(21)
    }

    @Test
    fun `the note about a search without words stands in the section of that search`() {
        val message = "weil der Suchbegriff fehlt"

        val prueferBlank =
            post(
                withoutStudiengang + ("studiengangSuche" to "info") +
                    SEARCH_PRUEFER,
            ).body()
        val studiengangBlank =
            post(
                withoutStudiengang + ("prueferSuche" to "xyz") +
                    SEARCH_STUDIENGAENGE,
            ).body()

        assertThat(prueferBlank.split(message)).hasSize(2)
        assertThat(prueferBlank.indexOf(message))
            .isLessThan(prueferBlank.indexOf("id=\"studiengaenge\""))
        assertThat(studiengangBlank.split(message)).hasSize(2)
        assertThat(studiengangBlank.indexOf(message))
            .isGreaterThan(studiengangBlank.indexOf("id=\"studiengaenge\""))
    }

    /** The Enter key uses the first button, which belongs to neither of the two searches. */
    @Test
    fun `the first button searches with both fields and only misses a word if both are empty`() {
        val message = "weil der Suchbegriff fehlt"
        val search = "aktion" to "suchen"
        val prueferWord = "prueferSuche" to "dupont"
        val studiengangWord = "studiengangSuche" to "wirtschaft"

        val form = client.get(FORM).body()
        val both = post(withoutStudiengang + prueferWord + studiengangWord + search).body()
        val onlyPruefer = post(withoutStudiengang + prueferWord + search).body()
        val onlyStudiengang = post(withoutStudiengang + studiengangWord + search).body()
        val nothing = post(withoutStudiengang + search).body()

        assertThat(
            buttons(form),
        ).containsExactly("suchen", "suchenPruefer", "suchenStudiengaenge", "anlegen")
        assertThat(both).contains("value=\"cdupont\"", "value=\"WIN-B\"").doesNotContain(message)
        assertThat(onlyPruefer).contains("value=\"cdupont\"").doesNotContain(message)
        assertThat(onlyStudiengang).contains("value=\"WIN-B\"").doesNotContain(message)
        assertThat(nothing.split(message)).hasSize(2)
        assertThat(nothing.indexOf(message)).isLessThan(nothing.indexOf("id=\"studiengaenge\""))
        assertThat(data()).allMatch { it.isEmpty() }
    }

    /** They only separate the words of a search and are none themselves. */
    @ParameterizedTest
    @ValueSource(strings = [" , ", ",", "\u0000"])
    fun `a search with nothing but separators misses a word as well`(separators: String) {
        val message = "weil der Suchbegriff fehlt"
        val search = "aktion" to "suchen"
        val pruefer = "prueferSuche" to separators
        val studiengang = "studiengangSuche" to separators
        val input = withoutStudiengang + pruefer + studiengang

        listOf(SEARCH_PRUEFER, search).forEach {
            val html = post(input + it).body()
            assertThat(html.split(message)).describedAs(it.second).hasSize(2)
            assertThat(html.indexOf(message)).isLessThan(html.indexOf("id=\"studiengaenge\""))
        }
        val html = post(input + SEARCH_STUDIENGAENGE).body()
        assertThat(html.split(message)).hasSize(2)
        assertThat(html.indexOf(message)).isGreaterThan(html.indexOf("id=\"studiengaenge\""))

        // The first button needs a word in one of the fields only.
        val prueferWord = "prueferSuche" to "dupont"
        val studiengangWord = "studiengangSuche" to "wirtschaft"
        assertThat(post(withoutStudiengang + prueferWord + studiengang + search).body())
            .contains("value=\"cdupont\"")
            .doesNotContain(message)
        assertThat(post(withoutStudiengang + pruefer + studiengangWord + search).body())
            .contains("value=\"WIN-B\"")
            .doesNotContain(message)
        assertThat(data()).allMatch { it.isEmpty() }
    }

    @Test
    fun `a Studiengang that is not in the list any more is shown with its ID`() {
        val aenderungsvorgang =
            Aenderungsvorgang(kennung("uhoffmann"), BenutzerRolle.Pruefungsamt, "Angelegt")
        repository.change(PRUEFUNGSBLOCK_ID, aenderungsvorgang) {
            val stammdaten = STAMMDATEN.copy(studiengaenge = studiengangIds("AI-B", "ALT"))
            ActionOutcome.Accepted(listOf(PruefungsblockAngelegt(stammdaten)))
        }

        assertThat(client.get("$PAGE$PRUEFUNGSBLOCK_ID").body())
            .contains("<dd>Angewandte Informatik (AI-B)</dd>", "<dd>ALT</dd>")
    }

    @Test
    fun `a search keeps the input and creates nothing`() {
        val fields = valid + ("prueferSuche" to "fischer")

        val html = post(fields + SEARCH_PRUEFER).body()

        assertThat(html)
            .contains("value=\"08:00\"", ">Einführung</textarea>", "value=\"tfischer\" checked")
            .contains("value=\"AI-B\" checked", "Sabine Fischer (sfischer)")
            .doesNotContain("Der Prüfungsblock wurde nicht angelegt")
        // The selected one is not offered a second time.
        assertThat(html.split("value=\"tfischer\"")).hasSize(2)
        assertThat(data()).allMatch { it.isEmpty() }
    }

    @Test
    fun `without a known button nothing is created`() {
        assertThat(post(valid).statusCode()).isEqualTo(200)
        assertThat(post(valid + ("aktion" to "other")).statusCode()).isEqualTo(200)
        assertThat(data()).allMatch { it.isEmpty() }
    }

    @Test
    fun `says if there is nothing to search for, nothing found or too much`() {
        assertThat(post(listOf(SEARCH_PRUEFER)).body()).contains("weil der Suchbegriff fehlt")
        assertThat(post(listOf(SEARCH_PRUEFER, "prueferSuche" to "xyz")).body())
            .contains("Keine weiteren Treffer.")
            .doesNotContain("weil der Suchbegriff fehlt")
        sql(
            "INSERT INTO benutzer (kennung, vorname, nachname, rolle) " +
                "SELECT 'z' || i, 'Zoe', 'Zahl', 'pruefer' FROM generate_series(1, 20) i",
        )
        assertThat(post(listOf(SEARCH_PRUEFER, "prueferSuche" to "zahl")).body())
            .contains("<p>20 Treffer zum Auswählen:</p>")
        sql("INSERT INTO benutzer VALUES ('z21', 'Zoe', 'Zahl', 'pruefer', NULL, NULL, true)")

        val html = post(listOf(SEARCH_PRUEFER, "prueferSuche" to "zahl")).body()

        assertThat(html).contains("Die ersten 20 Treffer, es gibt noch mehr.")
        assertThat(html.split("Zoe Zahl")).hasSize(21)
    }

    // ---------- Permissions ----------

    @Test
    fun `only the Pruefungsamt sees the link`() {
        assertThat(client.firstPage().body()).contains("href=\"$FORM\"")
        listOf("amueller", "tfischer").forEach {
            assertThat(loggedIn(it).firstPage().body()).doesNotContain(FORM)
        }
    }

    @ParameterizedTest
    @ValueSource(strings = ["amueller", "tfischer"])
    fun `other Rollen can neither open the form nor search nor create`(kennung: String) {
        val other = loggedIn(kennung)
        val csrf = other.csrf("/")

        listOf(
            other.get(FORM),
            other.post(FORM, csrf, SEARCH_PRUEFER, "prueferSuche" to "dupont"),
            other.post(FORM, *(valid + CREATE + csrf).toTypedArray()),
        ).forEach {
            assertThat(it.statusCode()).isEqualTo(404)
            assertThat(it.body())
                .contains("Diese Seite gibt es nicht.")
                .doesNotContain("Dupont")
        }
        assertThat(data()).allMatch { it.isEmpty() }
    }

    @ParameterizedTest
    @CsvSource("'pruefer', 404, ''", "'', 302, /login?meldung=zugang")
    fun `losing the Rolle takes effect while the form is open`(
        rolle: String,
        status: Int,
        location: String,
    ) {
        val csrf = client.csrf(FORM)
        sql("UPDATE benutzer SET rolle = nullif('$rolle', '') WHERE kennung = 'uhoffmann'")

        val response = client.post(FORM, *(valid + CREATE + csrf).toTypedArray())

        assertThat(response.statusCode()).isEqualTo(status)
        assertThat(response.location.orEmpty()).isEqualTo(location)
        assertThat(data()).allMatch { it.isEmpty() }
    }

    @Test
    fun `only the Pruefungsamt and assigned Pruefer see a Pruefungsblock`() {
        val url = create(valid).location!!

        assertThat(client.get(url).statusCode()).isEqualTo(200)
        assertThat(loggedIn("tfischer").get(url).body())
            .contains("<h1>Einführung</h1>")
            .doesNotContain("Der Prüfungsblock wurde angelegt.")
        listOf("sfischer", "amueller").forEach {
            val other = loggedIn(it)
            val foreign = other.get(url)
            assertThat(foreign.statusCode()).isEqualTo(404)
            assertThat(foreign.body()).doesNotContain("Einführung")
        }
    }

    /** Nobody can find out which IDs exist (architecture, section 8.5). */
    @ParameterizedTest
    @ValueSource(strings = ["uhoffmann", "tfischer", "sfischer", "amueller"])
    fun `an invalid, an unknown and a foreign ID get the same answer`(kennung: String) {
        val foreign = id(create(valid.with("pruefer", "cdupont")))
        val other = loggedIn(kennung)
        val unknown = other.get("$PAGE${pruefungsblockId(99)}")
        val answers =
            listOf(
                "$PAGE${"$foreign".uppercase()}",
                "$PAGE${"$foreign".replace("-", "")}",
                "$PAGE$foreign-",
                "${PAGE}INF%20007a",
                "${PAGE}1-2-3-4-5",
                "$PAGE$foreign/x",
                PAGE,
                PAGE.dropLast(1),
                "/pruefung?semester=2026-WS&id=INF+007a",
            ).map { other.get(it) } +
                if (kennung == "uhoffmann") emptyList() else listOf(other.get("$PAGE$foreign"))

        assertThat(unknown.statusCode()).isEqualTo(404)
        assertThat(unknown.body()).contains("Diese Seite gibt es nicht.")
        assertThat(answers).allSatisfy {
            assertThat(it.statusCode()).isEqualTo(404)
            assertThat(withoutToken(it)).isEqualTo(withoutToken(unknown))
        }
    }

    // ---------- Protection ----------

    @Test
    @ExtendWith(OutputCaptureExtension::class)
    fun `HTML appears as text and names are neither in the URL nor in the log`(
        output: CapturedOutput,
    ) {
        val html = "<script>x</script>"
        sql("UPDATE benutzer SET nachname = '$html' WHERE kennung = 'tfischer'")
        val fields = valid.with("namen", html)

        val response = create(fields)
        val pages =
            listOf(
                client.get(response.location!!),
                create(fields.with("datum", "") + ("prueferSuche" to html)),
                post(listOf(SEARCH_PRUEFER, "prueferSuche" to "thomas")),
            )

        assertThat(pages).allSatisfy {
            assertThat(it.body()).contains("&lt;script&gt;x").doesNotContain("<script>x")
        }
        val url = create(valid.with("beginn", "10:30")).location!!
        assertThat(url).matches("/pruefungsblock/[0-9a-f-]{36}")
        assertThat(output.all).doesNotContain("Einführung", "Fischer")
    }

    private fun assertRejected(
        fields: List<Pair<String, String>>,
        vararg texts: String,
    ) {
        val response = create(fields)

        assertThat(response.statusCode()).isEqualTo(200)
        assertThat(response.body()).contains("Der Prüfungsblock wurde nicht angelegt", *texts)
        assertThat(data()).allMatch { it.isEmpty() }
    }

    private fun create(fields: List<Pair<String, String>>) = post(fields + CREATE)

    /** The ID of the Pruefungsblock that the [response] has created. */
    private fun id(response: HttpResponse<String>): PruefungsblockId =
        PruefungsblockId.of(response.location!!.removePrefix(PAGE))!!

    /** The fields to which the list of errors links, in its order. */
    private fun errorLinks(html: String): List<String> =
        Regex("<li><a href=\"#([a-z]+)\">").findAll(html).map { it.groupValues[1] }.toList()

    private fun post(fields: List<Pair<String, String>>): HttpResponse<String> =
        client.post(FORM, *(fields + client.csrf("/")).toTypedArray())

    /** The token looks different in every response. */
    private fun withoutToken(response: HttpResponse<String>) =
        response.body().replace(Regex("name=\"_csrf\" value=\"[^\"]+\""), "")

    private fun loggedIn(kennung: String) =
        TestClient(server.url()).apply { check(login(kennung).statusCode() == 303) }

    private fun List<Pair<String, String>>.with(
        name: String,
        value: String,
    ) = filterNot { it.first == name } + (name to value)

    /** Everything that creating a Pruefungsblock can change. */
    private fun data(): List<List<String>> =
        listOf(
            "pruefungsblock_events",
            "pruefungsblock",
            "pruefungsblock_pruefer",
            "pruefungsblock_studiengang",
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
        val database = TestDatabase().ready()
        val server = startServer(database, clock = TestClock())
        val repository =
            JooqPruefungsblockRepository(database.asApplication(), Clock.systemUTC())

        @JvmStatic
        @AfterAll
        fun stop() = server.close()
    }
}
