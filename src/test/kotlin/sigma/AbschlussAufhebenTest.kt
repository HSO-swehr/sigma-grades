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
import sigma.KorrekturServer.Companion.GROSS
import sigma.KorrekturServer.Companion.KLAUSUR
import sigma.KorrekturServer.Companion.KLAUSUR_ID
import sigma.KorrekturServer.Companion.KLAUSUR_URL
import sigma.KorrekturServer.Companion.LEFEVRE
import sigma.KorrekturServer.Companion.MUELLER
import sigma.KorrekturServer.Companion.MUELLER_NUMMER
import sigma.KorrekturServer.Companion.PROJEKT_ID
import sigma.domain.Bewertung
import sigma.domain.BewertungGeaendert
import sigma.domain.BewertungGeloescht
import sigma.domain.PruefungsblockAbgeschlossen
import sigma.domain.PruefungsblockAbschlussAufgehoben
import sigma.domain.PruefungsblockAngelegt
import sigma.domain.PruefungsblockEntfernt
import sigma.domain.PruefungsblockEvent
import sigma.domain.PruefungsblockId
import sigma.domain.PruefungsblockStammdatenGeaendert
import java.net.http.HttpResponse
import java.time.LocalDate
import java.time.LocalTime
import java.util.concurrent.CompletableFuture

private const val TITLE = "<h1>Abschluss aufheben</h1>"
private const val BUTTON = "<button>Abschluss aufheben</button>"
private const val URL = "$KLAUSUR_URL/abschluss-aufheben"
private const val LINK = "<a href=\"$URL\">Abschluss aufheben</a>"
private const val NOTICE =
    "<p role=\"status\">Der Abschluss wurde aufgehoben. Die Studierenden sehen die Bewertungen " +
        "nicht mehr. Bitte informieren Sie die Prüfer*innen.</p>"
private const val CHANGED =
    "<p role=\"alert\">Der Abschluss wurde nicht aufgehoben, weil sich der Prüfungsblock seit " +
        "der Anzeige geändert hat. Unten steht der aktuelle Stand.</p>"
private const val REVOKED_MEANWHILE =
    "<p role=\"alert\">Der Abschluss wurde inzwischen aufgehoben. Das kann auch ein doppelter " +
        "Klick auf die Schaltfläche gewesen sein.</p>"
private const val NOT_ABGESCHLOSSEN =
    "<strong>Dieser Prüfungsblock ist nicht abgeschlossen. Es gibt keinen Abschluss, der sich " +
        "aufheben lässt.</strong>"
private const val ERRORS =
    "<p>Der Abschluss wurde nicht aufgehoben. Bitte korrigieren Sie diese Angaben:</p>"
private const val NO_KORREKTUR = "Einzelne Bewertungen lassen sich erst nach dem Abschluss"
private const val EMPTY = "Für Sie gibt es hier noch keine Noten."
private const val WHY = "Falsche Datei hochgeladen"

private val DELETED =
    listOf(MUELLER, LEFEVRE, GROSS)
        .map { BewertungGeloescht(it.matrikelnummer, it.bewertung) }
        .toTypedArray()

/** Revoking the Abschluss of a Pruefungsblock (user story U16), with the complete server. */
class AbschlussAufhebenTest {
    private lateinit var pruefungsamt: TestClient
    private lateinit var pruefer: TestClient

    @BeforeEach
    fun restore() {
        server.restore()
        pruefungsamt = server.loggedIn("uhoffmann")
        pruefer = server.loggedIn("tfischer")
    }

    // ---------- The whole flow of the story ----------

    @Test
    fun `students see a Bewertung only while the Pruefungsblock is abgeschlossen`() {
        // Only the new Pruefungsblock matters here.
        server.write(PruefungsblockAbschlussAufgehoben)
        server.write(PruefungsblockAbschlussAufgehoben, id = PROJEKT_ID)
        val id = pruefungsblockId(3)
        server.write(PruefungsblockAngelegt(KLAUSUR.copy(beginn = LocalTime.of(17, 0))), id = id)
        val students = listOf("amueller", "rlefevre").map(server::loggedIn)
        val nobody = noten(server.loggedIn("ksschulz"))
        assertThat(nobody).contains(EMPTY)

        upload("1,3", id)
        assertThat(students.map(::noten)).containsOnly(nobody)
        close(id)
        assertThat(students.map(::values)).containsExactly(listOf("1,3"), listOf("2,0"))

        val tabs = List(2) { pruefungsamt.get(url(id)) }
        assertThat(revoke(tabs[0]).statusCode()).isEqualTo(303)
        assertThat(students.map(::noten)).containsOnly(nobody)

        upload("1,7", id)
        assertThat(students.map(::noten)).containsOnly(nobody)
        close(id)
        assertThat(students.map(::values)).containsExactly(listOf("1,7"), listOf("2,0"))

        // The second tab is from before the revocation.
        val refused = refused { revoke(tabs[1], "Zweiter\r\nReiter") }
        assertThat(refused.body()).contains(CHANGED, BUTTON).doesNotContain(NOT_ABGESCHLOSSEN)
        val form = TestForm(refused)
        assertThat(form.begruendung).isEqualTo("Zweiter\r\nReiter")
        assertThat(form.hidden["version"]).isNotEqualTo(TestForm(tabs[1]).hidden["version"])
        assertThat(students.map(::values)).containsExactly(listOf("1,7"), listOf("2,0"))

        // Whoever has seen the new Abschluss can revoke it.
        assertThat(revoke(refused, form.begruendung).statusCode()).isEqualTo(303)
        assertThat(students.map(::noten)).containsOnly(nobody)
    }

    @Test
    fun `after the last Bewertung was deleted the Pruefer can upload and close again`() {
        server.write(DELETED[1], DELETED[2])
        val last = pruefungsamt.get("$KLAUSUR_URL/bewertung/$MUELLER_NUMMER/loeschen")
        assertThat(TestForm(last).send(pruefungsamt, "begruendung" to WHY).statusCode())
            .isEqualTo(303)

        assertNotRevocable()

        upload("1,7")
        close()
        assertThat(server.note("amueller")).isEqualTo("1,7")
    }

    // ---------- The way to it and the page ----------

    @Test
    fun `only the Pruefungsamt gets the action, and only after the Abschluss`() {
        assertThat(pruefungsamt.get(KLAUSUR_URL).body()).contains(LINK)
        assertThat(pruefer.get(KLAUSUR_URL).body())
            .doesNotContain("abschluss-aufheben", "Abschluss aufheben")

        server.write(PruefungsblockAbschlussAufgehoben)
        assertThat(pruefungsamt.get(KLAUSUR_URL).body()).doesNotContain("abschluss-aufheben")
        server.write(*DELETED)
        assertThat(pruefungsamt.get(KLAUSUR_URL).body()).doesNotContain("abschluss-aufheben")
    }

    @Test
    fun `the page says what the revocation means and asks for a Begruendung`() {
        val page = server.withoutChange { pruefungsamt.get(URL) }

        assertThat(page.statusCode()).isEqualTo(200)
        assertThat(page.body())
            .contains(TITLE, BUTTON, backLink(KLAUSUR_URL, "Analysis, Mathematik 1"))
            .contains("<dd>Analysis</dd>", "<dd>Mathematik 1</dd>", "<dd>01.02.2027</dd>")
            .contains(
                "<strong>Dieser Prüfungsblock hat 3 Bewertungen.</strong>",
                "<p>Studierende sehen ihre Bewertungen dann nicht mehr, bis der Prüfungsblock " +
                    "wieder abgeschlossen ist. Die Bewertungen bleiben gespeichert.</p>",
                "<p>Danach können wieder Bewertungen hochgeladen werden. Ein neuer Upload " +
                    "ersetzt alle, auch die einzeln korrigierten.</p>",
                "<p>sigma benachrichtigt niemanden. Bitte informieren Sie die Prüfer*innen.</p>",
                "Höchstens 500 Zeichen.",
                "<a href=\"$KLAUSUR_URL\">Abbrechen</a>",
            )
            // The Bewertungen do not change, so the page does not show them.
            .doesNotContain("<table", "Müller", "100001", "<p role=\"alert\">", NOT_ABGESCHLOSSEN)
        val form = TestForm(page)
        assertThat(form.action).isEqualTo(URL)
        assertThat(form.hidden).containsOnlyKeys("_csrf", "version").containsEntry("version", "5")
        assertThat(form.begruendung).isEmpty()
        // The other Pruefungsblock has a single one.
        assertThat(pruefungsamt.get(url(PROJEKT_ID)).body())
            .contains("<strong>Dieser Prüfungsblock hat 1 Bewertung.</strong>")
    }

    // ---------- What is saved ----------

    @Test
    fun `revoking writes one complete event and only changes the Zustand`() {
        val bewertungen = server.bewertungen()
        val projekt = server.bewertungen(PROJEKT_ID)

        val response = revoke(pruefungsamt.get(URL), "  Falsche Datei\r\n\thochgeladen ")

        assertThat(response.statusCode()).isEqualTo(303)
        assertThat(response.location).isEqualTo(KLAUSUR_URL)
        assertThat(server.newEvents()).containsExactly(PruefungsblockAbschlussAufgehoben)
        assertThat(server.korrekturen()).containsExactly(
            "6|PruefungsblockAbschlussAufgehoben|1|t|uhoffmann|pruefungsamt|$WHY",
        )
        assertThat(server.vorgaenge()).isEqualTo("1|1")
        // The derived tables. The other Pruefungsblock stays abgeschlossen.
        assertThat(
            server.rows(
                "SELECT id, abgeschlossen, letzte_event_nummer FROM pruefungsblock ORDER BY id",
            ),
        ).containsExactly("$KLAUSUR_ID|f|6", "$PROJEKT_ID|t|3")
        assertThat(server.bewertungen()).isEqualTo(bewertungen)
        assertThat(server.bewertungen(PROJEKT_ID)).isEqualTo(projekt)
        val saved = server.data()
        server.database.recalculateDerivedTables()
        assertThat(server.data()).isEqualTo(saved)
    }

    @Test
    fun `afterwards the pages show the new Zustand, and the message appears once`() {
        assertThat(revoke(pruefungsamt.get(URL)).statusCode()).isEqualTo(303)

        val zustand = zustandMark("Bewertungen eingetragen")
        assertThat(pruefungsamt.get(KLAUSUR_URL).body())
            .contains(NOTICE, zustand, "Thomas Fischer (tfischer)")
        assertThat(pruefungsamt.get(KLAUSUR_URL).body())
            .contains(zustand)
            .doesNotContain("role=\"status\"")
        assertThat(pruefer.get(KLAUSUR_URL).body())
            .contains(zustand, ">Prüfungsblock abschließen</a>", ">Bewertungen hochladen</a>")
            .doesNotContain("aufgehoben", WHY)
        listOf(pruefungsamt, pruefer).forEach { client ->
            val rows = tableRows(client.get("/pruefungsbloecke").body())
            assertThat(rows.single { "Analysis" in it }).endsWith("|$zustand")
            assertThat(rows.single { "Projekt" in it }).endsWith(zustandMark("abgeschlossen"))
        }
    }

    // ---------- After the revocation (requirements, sections 4.2 to 4.6) ----------

    @Test
    fun `the Pruefer can close again without another upload`() {
        val students = listOf("amueller", "rlefevre", "jgross")
        val before = students.map(server::note)
        assertThat(before).containsExactly("1,3", "2,0", "krank")
        assertThat(revoke(pruefungsamt.get(URL)).statusCode()).isEqualTo(303)
        assertThat(students.map(server::note)).containsOnlyNulls()

        close()

        assertThat(students.map(server::note)).isEqualTo(before)
        assertThat(server.newEvents()).containsExactly(
            PruefungsblockAbschlussAufgehoben,
            PruefungsblockAbgeschlossen(3),
        )
    }

    @Test
    fun `the Datum stays locked until all Bewertungen are deleted`() {
        assertThat(revoke(pruefungsamt.get(URL)).statusCode()).isEqualTo(303)
        assertThat(refused { changeDatum() }.body()).contains("<a href=\"#gesperrt\">")

        val deletion = TestForm(pruefer.get("$KLAUSUR_URL/bewertungen-loeschen"))
        assertThat(deletion.send(pruefer).statusCode()).isEqualTo(303)

        assertThat(server.valid()).isEmpty()
        assertThat(changeDatum().statusCode()).isEqualTo(303)
        assertThat(server.klausur().stammdaten.datum).isEqualTo(LocalDate.of(2027, 2, 8))
    }

    @Test
    fun `single Bewertungen cannot be corrected any more`() {
        assertThat(revoke(pruefungsamt.get(URL)).statusCode()).isEqualTo(303)

        listOf("bewertung-hinzufuegen", "bewertung/$MUELLER_NUMMER/aendern").forEach {
            val page = pruefungsamt.get("$KLAUSUR_URL/$it")
            assertThat(page.body()).contains(NO_KORREKTUR)
            assertNoForm(page)
        }
    }

    // ---------- Other pages that were opened before the revocation (ADR 7) ----------

    @Test
    fun `an old preview and an old page for the Abschluss save nothing`() {
        server.write(PruefungsblockAbschlussAufgehoben)
        val preview = pruefer.uploadBewertungen(KLAUSUR_ID, file("1,7"))
        val closing = pruefer.get("$KLAUSUR_URL/abschliessen")
        server.write(PruefungsblockAbgeschlossen(3))
        assertThat(revoke(pruefungsamt.get(URL)).statusCode()).isEqualTo(303)

        val confirmed = arrayOf(WEGFALL_BESTAETIGT)
        val uploaded = refused { pruefer.saveBewertungen(KLAUSUR_ID, preview, *confirmed) }
        val closed = refused { TestForm(closing).send(pruefer) }

        assertThat(uploaded.body())
            .contains("Es wurde nichts gespeichert, weil sich seit der Vorschau etwas geändert")
        assertThat(closed.body())
            .contains("Der Prüfungsblock wurde nicht abgeschlossen, weil er sich seit der Anzeige")
        assertThat(server.valid()).containsExactly("100001 1,3", "100002 2,0", "100005 krank")
    }

    @Test
    fun `an old form for a single Bewertung works only after another Abschluss`() {
        val changing = TestForm(pruefungsamt.get("$KLAUSUR_URL/bewertung/$MUELLER_NUMMER/aendern"))
        val fields = arrayOf("bewertung" to "1,7", "begruendung" to "Punkte falsch addiert")
        assertThat(revoke(pruefungsamt.get(URL)).statusCode()).isEqualTo(303)

        assertThat(refused { changing.send(pruefungsamt, *fields) }.body()).contains(NO_KORREKTUR)

        // It is about this Bewertung alone, which is still the same (ADR 7).
        close()
        assertThat(changing.send(pruefungsamt, *fields).statusCode()).isEqualTo(303)
        assertThat(server.note("amueller")).isEqualTo("1,7")
    }

    // ---------- Something changes after the page was shown (ADR 7) ----------

    @Test
    fun `any change prevents the revocation, and the page shows the new state`() {
        val (matrikelnummer, alt) = MUELLER
        val other = KLAUSUR.copy(pruefer = setOf(kennung("sfischer")))
        val changes: Map<PruefungsblockEvent, String> =
            mapOf(
                BewertungGeaendert(matrikelnummer, alt, Bewertung.NOTE_1_7) to "3 Bewertungen",
                BewertungGeloescht(matrikelnummer, alt) to "2 Bewertungen",
                PruefungsblockStammdatenGeaendert(KLAUSUR, other) to "3 Bewertungen",
            )
        changes.forEach { (change, anzahl) ->
            server.restore()
            val page = pruefungsamt.get(URL)
            server.write(change)

            val refused = refused { revoke(page, "Falsche\r\nDatei") }

            assertThat(refused.body())
                .contains(TITLE, CHANGED, "<strong>Dieser Prüfungsblock hat $anzahl.</strong>")
                .doesNotContain(NOT_ABGESCHLOSSEN, REVOKED_MEANWHILE)
            val form = TestForm(refused)
            assertThat(form.hidden["version"]).isEqualTo("6")
            assertThat(form.begruendung).isEqualTo("Falsche\r\nDatei")
            assertThat(revoke(refused, form.begruendung).statusCode()).isEqualTo(303)
            assertThat(server.newEvents())
                .containsExactly(change, PruefungsblockAbschlussAufgehoben)
        }
    }

    @Test
    fun `after the last Bewertung was deleted the Abschluss is revoked already`() {
        val page = pruefungsamt.get(URL)
        server.write(*DELETED, PruefungsblockAbschlussAufgehoben)

        assertRevokedMeanwhile(refused { revoke(page) })
    }

    @Test
    fun `a double click revokes once, and the page does not deny it`() {
        val page = pruefungsamt.get(URL)
        assertThat(revoke(page).statusCode()).isEqualTo(303)

        assertRevokedMeanwhile(refused { revoke(page) })

        assertThat(server.newEvents()).containsExactly(PruefungsblockAbschlussAufgehoben)
    }

    @Test
    fun `of eight people who revoke at the same time exactly one succeeds`() {
        val clients = List(8) { server.loggedIn("uhoffmann") }
        val pages = clients.map { it.get(URL) }

        val responses =
            simultaneously(clients.zip(pages).map { (by, page) -> { revoke(page, by = by) } })

        assertThat(responses.map { it.statusCode() })
            .containsExactlyInAnyOrder(303, 200, 200, 200, 200, 200, 200, 200)
        responses.filter { it.statusCode() == 200 }.forEach(::assertRevokedMeanwhile)
        assertThat(server.newEvents()).containsExactly(PruefungsblockAbschlussAufgehoben)
    }

    @Test
    fun `of a revocation and a Korrektur at the same time exactly one succeeds`() {
        val (matrikelnummer, alt) = MUELLER
        val clients = List(2) { server.loggedIn("uhoffmann") }
        repeat(5) {
            server.restore()
            val revoking = clients[0].get(URL)
            val changing = clients[1].get("$KLAUSUR_URL/bewertung/$MUELLER_NUMMER/aendern")
            val fields = arrayOf("bewertung" to "1,7", "begruendung" to WHY)

            val (revoked, changed) =
                simultaneously(
                    listOf(
                        { revoke(revoking, by = clients[0]) },
                        { TestForm(changing).send(clients[1], *fields) },
                    ),
                )

            if (revoked.statusCode() == 303) {
                assertThat(changed.statusCode()).isEqualTo(200)
                assertThat(changed.body()).contains(NO_KORREKTUR)
                assertThat(server.newEvents()).containsExactly(PruefungsblockAbschlussAufgehoben)
            } else {
                assertThat(changed.statusCode()).isEqualTo(303)
                assertThat(revoked.body()).contains(CHANGED)
                assertThat(server.newEvents())
                    .containsExactly(BewertungGeaendert(matrikelnummer, alt, Bewertung.NOTE_1_7))
            }
        }
    }

    // ---------- Input ----------

    @Test
    fun `a wrong Begruendung is refused, and the input stays`() {
        val missing = "Begründung: Bitte geben Sie eine Begründung ein."
        val errors =
            mapOf(
                "" to missing,
                " \r\n\t " to missing,
                "x".repeat(501) to "Begründung: Der Text hat mehr als 500 Zeichen.",
                "Falsche\u200BDatei" to "Begründung: Der Text enthält unsichtbare Zeichen.",
            )
        val page = pruefungsamt.get(URL)

        errors.forEach { (begruendung, error) ->
            val refused = refused { revoke(page, begruendung) }

            assertThat(refused.body())
                .contains(TITLE, ERRORS, "<li><a href=\"#begruendung\">$error")
                .contains("aria-invalid=\"true\"", "begruendung-hinweis begruendung-fehler")
                .doesNotContain(CHANGED, NOT_ABGESCHLOSSEN)
            assertThat(TestForm(refused).begruendung).isEqualTo(begruendung)
            assertThat(TestForm(refused).hidden["version"]).isEqualTo("5")
        }
        // A request without the field.
        assertThat(refused { TestForm(page).send(pruefungsamt) }.body()).contains(missing)
        // As long as possible.
        assertThat(revoke(page, "x".repeat(500)).statusCode()).isEqualTo(303)
    }

    /** Whoever corrects the Begruendung must not revoke a state that he has not seen (ADR 7). */
    @Test
    fun `an error of the Begruendung does not hide that somebody else was faster`() {
        val (matrikelnummer, alt) = MUELLER
        val changes: Map<PruefungsblockEvent, String> =
            mapOf(
                // The page looks the same afterwards.
                BewertungGeaendert(matrikelnummer, alt, Bewertung.NOTE_1_7) to CHANGED,
                PruefungsblockAbschlussAufgehoben to REVOKED_MEANWHILE,
            )
        changes.forEach { (change, alert) ->
            server.restore()
            val page = pruefungsamt.get(URL)
            server.afterNextRead { server.write(change) }

            val invalid = revoke(page, " ")

            // It shows the state for which the Begruendung was checked, and that has a form.
            assertThat(server.newEvents()).containsExactly(change)
            assertThat(invalid.body()).contains(ERRORS).doesNotContain(CHANGED, NOT_ABGESCHLOSSEN)
            assertThat(TestForm(invalid).hidden["version"]).isEqualTo("5")
            assertThat(refused { revoke(invalid) }.body()).contains(alert)
        }
    }

    @Test
    fun `revoking needs the current version`() {
        val versions =
            listOf(null, "", "abc", "0", "-5", "05", "4", "6", "4294967301", "9".repeat(30))
        versions.forEach {
            val fields =
                listOfNotNull(
                    it?.let { "version" to it },
                    pruefungsamt.csrf("/"),
                    "begruendung" to WHY,
                )
            val refused = refused { pruefungsamt.post(URL, *fields.toTypedArray()) }

            assertThat(refused.body()).describedAs(it).contains(CHANGED, BUTTON)
            assertThat(TestForm(refused).hidden["version"]).isEqualTo("5")
            assertThat(TestForm(refused).begruendung).isEqualTo(WHY)
        }
        // Nobody has to correct the Begruendung for a state that he has not seen.
        val both = refused { post(pruefungsamt, URL, version = "4", begruendung = "") }
        assertThat(both.body()).contains(CHANGED).doesNotContain(ERRORS)
    }

    @Test
    fun `without an Abschluss there is no form, and nothing is revoked`() {
        server.write(PruefungsblockAbschlussAufgehoben)
        assertNotRevocable()

        server.write(*DELETED)
        assertNotRevocable()
    }

    // ---------- Permissions and protection ----------

    @ParameterizedTest
    @ValueSource(
        // With and without a Bewertung, the assigned Pruefer and another one.
        strings = ["amueller", "ksschulz", "tfischer", "sfischer"],
    )
    fun `everybody but the Pruefungsamt gets the answer of an unknown address`(kennung: String) {
        val other = server.loggedIn(kennung)

        fun assertUnknown() =
            server.withoutChange {
                assertUnknownAddress(other.get(URL), other)
                val current = "${server.klausur().letzteEventNummer}"
                assertUnknownAddress(post(other, URL, current), other)
                assertUnknownAddress(post(other, URL, version = "1", begruendung = ""), other)
                assertUnknownAddress(other.post(URL, other.csrf("/")), other)
            }

        assertUnknown()
        // Also before the Abschluss, when the Pruefungsamt sees an explanation.
        server.write(PruefungsblockAbschlussAufgehoben)
        assertUnknown()
    }

    @Test
    fun `an invalid and an unknown ID and a removed Pruefungsblock do not exist`() {
        val removed = pruefungsblockId(3)
        server.write(PruefungsblockAngelegt(KLAUSUR), PruefungsblockEntfernt(KLAUSUR), id = removed)

        server.withoutChange {
            listOf("$removed", "${pruefungsblockId(99)}", "1", "$KLAUSUR_ID%20").forEach {
                val url = "/pruefungsblock/$it/abschluss-aufheben"
                assertUnknownAddress(pruefungsamt.get(url), pruefungsamt)
                assertUnknownAddress(post(pruefungsamt, url, version = "2"), pruefungsamt)
                assertUnknownAddress(
                    pruefungsamt.post(url, pruefungsamt.csrf("/")),
                    pruefungsamt,
                )
            }
        }
    }

    /** The Rolle is read with every request (ADR 10). */
    @ParameterizedTest
    @CsvSource("pruefer, 404, ''", "'', 302, /login?meldung=zugang")
    fun `losing the Rolle while the page is open prevents the revocation`(
        rolle: String,
        status: Int,
        location: String,
    ) {
        val page = pruefungsamt.get(URL)
        server.sql("UPDATE benutzer SET rolle = nullif('$rolle', '') WHERE kennung = 'uhoffmann'")

        val response = server.withoutChange { revoke(page) }

        assertThat(response.statusCode()).isEqualTo(status)
        assertThat(response.location.orEmpty()).isEqualTo(location)
    }

    @Test
    fun `revoking needs a CSRF token and a login`() {
        val fields = arrayOf("version" to "5", "begruendung" to WHY)

        server.withoutChange {
            listOf(
                pruefungsamt.post(URL, *fields),
                pruefungsamt.post(URL, *fields, "_csrf" to "invented"),
            ).forEach { assertThat(it.statusCode()).isEqualTo(403) }
            listOf(server.client().get(URL), server.client().post(URL, *fields)).forEach {
                assertThat(it.statusCode()).isIn(302, 303)
                assertThat(it.location).startsWith("/login")
            }
        }
    }

    @Test
    @ExtendWith(OutputCaptureExtension::class)
    fun `HTML appears as text, and no address and no log contains names or the Begruendung`(
        output: CapturedOutput,
    ) {
        val html = "Geheim</textarea><script>x</script>"
        val id = pruefungsblockId(3)
        val stammdaten = KLAUSUR.copy(beginn = LocalTime.of(17, 0), namen = listOf(html))
        server.write(
            PruefungsblockAngelegt(stammdaten),
            MUELLER,
            GROSS,
            PruefungsblockAbgeschlossen(2),
            id = id,
        )

        val page = pruefungsamt.get(url(id))
        val invisible = revoke(page, "$html\u0000")
        val tooLong = revoke(page, html.repeat(20))
        val outdated = post(pruefungsamt, url(id), version = "3", begruendung = html)
        val revoked = revoke(page, html)
        val twice = revoke(page, html)

        assertThat(revoked.statusCode()).isEqualTo(303)
        val url = "/pruefungsblock/$id"
        assertThat(revoked.location).isEqualTo(url)
        val afterwards = pruefungsamt.get(url)
        assertThat(afterwards.body()).contains(NOTICE)
        listOf(page, invisible, tooLong, outdated, twice, afterwards).forEach {
            assertThat(it.statusCode()).isEqualTo(200)
            assertThat(it.body())
                .contains("Geheim&lt;/textarea&gt;&lt;script&gt;x&lt;/script&gt;")
                .doesNotContain("<script>x")
            val addresses =
                Regex("(?:href|action|src)=\"([^\"]*)\"")
                    .findAll(it.body())
                    .map { match -> match.groupValues[1] }
                    .toSet()
            assertThat(addresses).allSatisfy { address ->
                assertThat(address).matches(
                    "$FRAME_ADDRESS|#begruendung|/pruefungsbloecke.*|$url(/[a-z-]+)?",
                )
            }
        }
        assertThat(TestForm(outdated).begruendung).isEqualTo(html)
        assertThat(server.korrekturen().single()).endsWith("|$html")
        assertThat(output.all).doesNotContain("Geheim", "script", "100001", "krank", "1,3")
    }

    // ---------- Helpers ----------

    private fun url(id: PruefungsblockId) = "/pruefungsblock/$id/abschluss-aufheben"

    /** Sends the form of the [page], which [by] has opened. */
    private fun revoke(
        page: HttpResponse<String>,
        begruendung: String = WHY,
        by: TestClient = pruefungsamt,
    ): HttpResponse<String> = TestForm(page).send(by, "begruendung" to begruendung)

    /** A complete request, without a page. */
    private fun post(
        by: TestClient,
        url: String,
        version: String,
        begruendung: String = WHY,
    ): HttpResponse<String> =
        by.post(url, by.csrf("/"), "version" to version, "begruendung" to begruendung)

    /** The page after a [request] that changes nothing. */
    private fun refused(request: () -> HttpResponse<String>): HttpResponse<String> {
        val response = server.withoutChange(request)
        assertThat(response.statusCode()).isEqualTo(200)
        return response
    }

    private fun assertRevokedMeanwhile(page: HttpResponse<String>) {
        assertThat(page.body())
            .contains(TITLE, REVOKED_MEANWHILE, NOT_ABGESCHLOSSEN)
            .doesNotContain("nicht aufgehoben")
        assertNoForm(page)
    }

    /** The page says why, and a request with the current version revokes nothing. */
    private fun assertNotRevocable() {
        val current = "${server.klausur().letzteEventNummer}"
        val answers =
            listOf(
                refused { pruefungsamt.get(URL) },
                refused { post(pruefungsamt, URL, current) },
                refused { post(pruefungsamt, URL, current, begruendung = "") },
            )
        assertThat(answers).allSatisfy {
            assertThat(it.body())
                .contains(TITLE, NOT_ABGESCHLOSSEN, "<dd>Analysis</dd>")
                .doesNotContain("<p role=\"alert\">", ERRORS, "hat 3 Bewertungen")
            assertNoForm(it)
        }
    }

    /** A file with the [bewertung] of 100001 and an unchanged one of 100002. */
    private fun file(bewertung: String): ByteArray =
        bewertungen(
            listOf(100001, "Anna", "Müller", bewertung),
            listOf(100002, "René", "Lefèvre", "2,0"),
        )

    /** The Pruefer uploads this [file] and saves it. */
    private fun upload(
        bewertung: String,
        id: PruefungsblockId = KLAUSUR_ID,
    ) {
        val preview = pruefer.uploadBewertungen(id, file(bewertung))
        assertThat(pruefer.saveBewertungen(id, preview).statusCode()).isEqualTo(303)
    }

    /** The Pruefer closes the Pruefungsblock. */
    private fun close(id: PruefungsblockId = KLAUSUR_ID) {
        val page = pruefer.get("/pruefungsblock/$id/abschliessen")
        assertThat(TestForm(page).send(pruefer).statusCode()).isEqualTo(303)
    }

    /** What the student sees on the own page, without the layout. */
    private fun noten(student: TestClient): String =
        student
            .get("/noten")
            .body()
            .substringAfter("<main ")
            .substringBefore("</main>")

    private fun values(student: TestClient): List<String> =
        tableRows(noten(student)).drop(1).map { it.substringAfterLast("|") }

    /** Sends the form that changes the Klausur (user story U19) with another Datum. */
    private fun changeDatum(): HttpResponse<String> =
        pruefungsamt.post(
            "$KLAUSUR_URL/aendern",
            pruefungsamt.csrf("/"),
            "aktion" to "speichern",
            "version" to "${server.klausur().letzteEventNummer}",
            "datum" to "2027-02-08",
            "beginn" to "08:00",
            "namen" to KLAUSUR.namen.joinToString("\r\n"),
            "art" to "benotet",
            "studiengang" to "AI-B",
            "pruefer" to "tfischer",
        )

    private fun simultaneously(
        requests: List<() -> HttpResponse<String>>,
    ): List<HttpResponse<String>> =
        requests.map { CompletableFuture.supplyAsync(it) }.map { it.join() }

    private companion object {
        val server = KorrekturServer()

        @JvmStatic
        @AfterAll
        fun stop() = server.close()
    }
}
