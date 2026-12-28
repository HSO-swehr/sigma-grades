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
import sigma.KorrekturServer.Companion.GROSS_NUMMER
import sigma.KorrekturServer.Companion.KLAUSUR
import sigma.KorrekturServer.Companion.KLAUSUR_URL
import sigma.KorrekturServer.Companion.LEFEVRE
import sigma.KorrekturServer.Companion.LEFEVRE_NUMMER
import sigma.KorrekturServer.Companion.MUELLER
import sigma.KorrekturServer.Companion.MUELLER_NUMMER
import sigma.KorrekturServer.Companion.PROJEKT_ID
import sigma.KorrekturServer.Companion.WHY
import sigma.domain.Bewertung
import sigma.domain.BewertungArt
import sigma.domain.BewertungEingetragen
import sigma.domain.BewertungGeaendert
import sigma.domain.BewertungGeloescht
import sigma.domain.PruefungsblockAbgeschlossen
import sigma.domain.PruefungsblockAbschlussAufgehoben
import sigma.domain.PruefungsblockEntfernt
import sigma.domain.PruefungsblockStammdatenGeaendert
import java.net.http.HttpResponse
import java.time.LocalDate
import java.util.concurrent.CompletableFuture

private const val CHANGE = "<h1>Bewertung ändern</h1>"
private const val DELETE = "<h1>Bewertung löschen</h1>"
private const val SAVE_BUTTON = "<button>Änderung speichern</button>"
private const val DELETE_BUTTON = "<button>Endgültig löschen</button>"
private const val OUTDATED =
    "<p role=\"alert\">Diese Eingabe wurde nicht gespeichert, weil sich die Bewertung seit der " +
        "Anzeige geändert hat. Das kann auch ein doppelter Klick auf die Schaltfläche gewesen " +
        "sein, dann ist Ihre Änderung schon gespeichert. Unten steht der aktuelle Stand.</p>"
private const val NOT_DELETED =
    "<p role=\"alert\">Die Bewertung wurde nicht gelöscht, weil sie sich seit der Anzeige " +
        "geändert hat. Unten steht der aktuelle Stand.</p>"
private const val GONE =
    "<strong>Diese Bewertung wurde inzwischen geändert oder gelöscht. Den aktuellen Stand zeigt " +
        "die Seite des Prüfungsblocks.</strong>"
private const val GONE_MEANWHILE =
    "<p role=\"alert\">Diese Bewertung wurde inzwischen geändert oder gelöscht. Das kann auch " +
        "ein doppelter Klick auf die Schaltfläche gewesen sein. Den aktuellen Stand zeigt die " +
        "Seite des Prüfungsblocks.</p>"
private const val NOT_ABGESCHLOSSEN =
    "<strong>Dieser Prüfungsblock ist nicht abgeschlossen. Einzelne Bewertungen lassen sich " +
        "erst nach dem Abschluss korrigieren. Vorher korrigiert sie ein neuer Upload.</strong>"
private const val NOT_SAVED = "<p role=\"alert\">Diese Eingabe wurde nicht gespeichert.</p>"
private const val IS_LAST =
    "<strong>Das ist die letzte Bewertung dieses Prüfungsblocks. Mit ihr wird auch der " +
        "Abschluss aufgehoben.</strong>"
private const val NOW_LAST =
    "<p role=\"alert\">Die Bewertung wurde nicht gelöscht, weil sie inzwischen die letzte " +
        "dieses Prüfungsblocks ist. Mit ihr würde auch der Abschluss aufgehoben. Bitte " +
        "bestätigen Sie das Löschen noch einmal.</p>"
private const val NOT_LAST_ANY_MORE =
    "<p role=\"alert\">Die Bewertung wurde nicht gelöscht, weil sie inzwischen nicht mehr die " +
        "letzte dieses Prüfungsblocks ist. Der Abschluss bliebe also bestehen. Bitte bestätigen " +
        "Sie das Löschen noch einmal.</p>"
private const val UNKNOWN_PERSON =
    "<strong>Diese Person steht nicht im Benutzerverzeichnis. Ihre Bewertung lässt sich nur " +
        "löschen, aber nicht ändern.</strong>"
private const val HEADERS = "Nachname|Vorname|Matrikelnummer|Bewertung"
private const val AENDERN = "aendern"
private const val LOESCHEN = "loeschen"

/** Changing and deleting single Bewertungen (user story U15), with the complete server. */
class BewertungAendernTest {
    private lateinit var pruefungsamt: TestClient

    @BeforeEach
    fun restore() {
        server.restore()
        pruefungsamt = server.loggedIn("uhoffmann")
    }

    // ---------- The page of the Pruefungsblock ----------

    @Test
    fun `after the Abschluss the Pruefungsamt gets a link for every Bewertung`() {
        server.sql("DELETE FROM benutzer WHERE kennung = 'jgross'")

        fun link(
            nummer: Int,
            who: String,
        ) = "<a href=\"${url(nummer)}\">Ändern<span class=\"nur-vorlesen\"> ($who)</span></a>"

        val page = pruefungsamt.get(KLAUSUR_URL).body()

        assertThat(tableRows(page)).containsExactly(
            "$HEADERS|Korrektur",
            "Lefèvre|René|100002|2,0|${link(LEFEVRE_NUMMER, "René Lefèvre 100002")}",
            "Müller|Anna|100001|1,3|${link(MUELLER_NUMMER, "Anna Müller 100001")}",
            "nicht im Benutzerverzeichnis|100005|krank|${link(GROSS_NUMMER, "100005")}",
        )
        // Nothing changes for the Pruefer.
        val pruefer = server.loggedIn("tfischer").get(KLAUSUR_URL).body()
        assertThat(tableRows(pruefer)).containsExactly(
            HEADERS,
            "Lefèvre|René|100002|2,0",
            "Müller|Anna|100001|1,3",
            "nicht im Benutzerverzeichnis|100005|krank",
        )
        assertThat(pruefer).doesNotContain("$KLAUSUR_URL/bewertung/", "Ändern")
    }

    @Test
    fun `before the Abschluss there is no link, and the pages say why`() {
        server.write(PruefungsblockAbschlussAufgehoben)
        val page = pruefungsamt.get(KLAUSUR_URL).body()
        assertThat(tableRows(page).first()).isEqualTo(HEADERS)
        assertThat(page).doesNotContain("$KLAUSUR_URL/bewertung/", "Ändern")
        val closing = pruefungsamt.get("$KLAUSUR_URL/abschliessen").body()
        assertThat(tableRows(closing).first()).isEqualTo(HEADERS)

        val answers =
            server.withoutChange {
                listOf(
                    pruefungsamt.get(url(MUELLER_NUMMER)),
                    pruefungsamt.get(url(MUELLER_NUMMER, LOESCHEN)),
                )
            }
        assertThat(answers).allSatisfy {
            assertThat(it.statusCode()).isEqualTo(200)
            assertThat(it.body())
                .contains(NOT_ABGESCHLOSSEN, "<dd>Analysis</dd>", "<dd>1,3</dd>")
                .doesNotContain("<p role=\"alert\">", GONE, ">Bewertung löschen</a>")
            assertNoForm(it)
        }
    }

    // ---------- Changing ----------

    @Test
    fun `the page for changing shows the Bewertung and offers the values of the Art`() {
        val page = server.withoutChange { pruefungsamt.get(url(MUELLER_NUMMER)) }

        assertThat(page.statusCode()).isEqualTo(200)
        assertThat(page.body())
            .contains(CHANGE, SAVE_BUTTON)
            .contains(backLink(KLAUSUR_URL, "Analysis, Mathematik 1"))
            .contains("<dd>Analysis</dd>", "<dd>01.02.2027</dd>", "<dd>benotet</dd>")
            .contains("<dd>Anna Müller</dd>", "<dd>100001</dd>", "<dd>1,3</dd>")
            .contains("<a href=\"${url(MUELLER_NUMMER, LOESCHEN)}\">Bewertung löschen</a>")
            .contains("<a href=\"$KLAUSUR_URL\">Abbrechen</a>")
            .contains(
                "Höchstens 500 Zeichen. Die Begründung wird dauerhaft gespeichert und lässt sich " +
                    "nicht mehr ändern. Bitte nennen Sie keine Namen und keine gesundheitlichen " +
                    "Gründe.",
            )
            // A browser would cut off a longer text without a word.
            .doesNotContain("maxlength", "<p role=\"alert\">", GONE, NOT_ABGESCHLOSSEN)
        val form = TestForm(page)
        assertThat(form.action).isEqualTo(url(MUELLER_NUMMER))
        assertThat(form.hidden).containsOnlyKeys("_csrf", "matrikelnummer")
        assertThat(form.begruendung).isEmpty()
        assertThat(form.chosen).isEmpty()
        assertThat(form.offered).containsExactly(
            "",
            *"1,0 1,3 1,7 2,0 2,3 2,7 3,0 3,3 3,7 4,0 4,3 4,7 5,0 krank fehlt taeuschung"
                .split(" ")
                .toTypedArray(),
        )
    }

    @Test
    fun `an unbenoteter Pruefungsblock offers other values`() {
        server.write(
            BewertungGeloescht(MUELLER.matrikelnummer, MUELLER.bewertung),
            BewertungGeloescht(LEFEVRE.matrikelnummer, LEFEVRE.bewertung),
            BewertungGeloescht(GROSS.matrikelnummer, GROSS.bewertung),
            PruefungsblockAbschlussAufgehoben,
            PruefungsblockStammdatenGeaendert(KLAUSUR, KLAUSUR.copy(art = BewertungArt.UNBENOTET)),
            BewertungEingetragen(MUELLER.matrikelnummer, Bewertung.BESTANDEN),
            PruefungsblockAbgeschlossen(1),
        )

        assertThat(TestForm(pruefungsamt.get(url(11))).offered)
            .containsExactly("", "bestanden", "nicht bestanden", "krank", "fehlt", "taeuschung")
    }

    @Test
    fun `changing gives one complete event, and the student sees the new value at once`() {
        assertThat(server.note("amueller")).isEqualTo("1,3")
        val projekt = server.bewertungen(PROJEKT_ID)

        val response =
            change(pruefungsamt.get(url(MUELLER_NUMMER)), "1,7", " Punkte\r\n falsch\taddiert ")

        assertSaved(response, "Die Bewertung wurde geändert.")
        assertThat(server.newEvents()).containsExactly(
            BewertungGeaendert(MUELLER.matrikelnummer, Bewertung.NOTE_1_3, Bewertung.NOTE_1_7),
        )
        assertThat(server.korrekturen())
            .containsExactly("6|BewertungGeaendert|1|t|uhoffmann|pruefungsamt|$WHY")
        assertThat(server.vorgaenge()).isEqualTo("1|1")
        assertThat(server.bewertungen())
            .containsExactly("100001|1,7|f|6", "100002|2,0|f|3", "100005|krank|f|4")
        assertThat(server.bewertungen(PROJEKT_ID)).isEqualTo(projekt)
        assertThat(
            server.rows(
                "SELECT abgeschlossen, letzte_event_nummer FROM pruefungsblock ORDER BY id",
            ),
        ).containsExactly("t|6", "t|3")
        assertThat(server.note("amueller")).isEqualTo("1,7")
        assertThat(server.note("rlefevre")).isEqualTo("2,0")
        // The next Korrektur starts at the new number.
        assertThat(pruefungsamt.get(KLAUSUR_URL).body()).contains(url(6)).doesNotContain(url(2))
    }

    @Test
    fun `all errors of the input appear at once, and the input stays`() {
        val page = pruefungsamt.get(url(MUELLER_NUMMER))

        val empty = refused { change(page, "", " \r\n\t") }
        assertThat(empty.body())
            .contains("Die Bewertung wurde nicht geändert. Bitte korrigieren Sie diese Angaben:")
            .contains("<a href=\"#bewertung\">Neue Bewertung: Bitte wählen Sie eine Bewertung.</a>")
            .contains("<a href=\"#begruendung\">Begründung: Bitte geben Sie eine Begründung ein.")
            .contains("<p id=\"bewertung-fehler\">", "<p id=\"begruendung-fehler\">")
            .contains("aria-describedby=\"begruendung-hinweis begruendung-fehler\"")

        val same = refused { change(page, "1,3", "Zeile 1\r\nZeile 2 <b>\u0000") }
        assertThat(same.body())
            .contains("Neue Bewertung: Das ist schon die aktuelle Bewertung.")
            .contains("Begründung: Der Text enthält unsichtbare Zeichen.")
        assertThat(TestForm(same).chosen).isEqualTo("1,3")
        assertThat(TestForm(same).begruendung).isEqualTo("Zeile 1\r\nZeile 2 <b>\u0000")

        val long = refused { change(page, "bestanden", "x".repeat(501)) }
        assertThat(long.body())
            .contains("Neue Bewertung: Dieser Wert passt nicht zur Art der Bewertung.")
            .contains("Begründung: Der Text hat mehr als 500 Zeichen.")
        assertThat(TestForm(long).begruendung).isEqualTo("x".repeat(501))

        // Only what the form offers, also not in another notation that a file may use.
        listOf("1,7 ", "1.7", "NOTE_1_7", "6,0").forEach {
            assertThat(refused { change(page, it, WHY) }.body())
                .contains("Neue Bewertung: Bitte wählen Sie eine Bewertung.")
        }
        // The corrected input is saved.
        assertThat(change(long, "1,7", "x".repeat(500)).statusCode()).isEqualTo(303)
    }

    // ---------- Deleting ----------

    @Test
    fun `the page for deleting shows the Bewertung and what happens`() {
        val page = server.withoutChange { pruefungsamt.get(url(GROSS_NUMMER, LOESCHEN)) }

        assertThat(page.statusCode()).isEqualTo(200)
        assertThat(page.body())
            .contains(DELETE, DELETE_BUTTON)
            .contains(backLink(KLAUSUR_URL, "Analysis, Mathematik 1"))
            .contains(
                "<dd>Analysis</dd>",
                "<dd>Jörg Groß</dd>",
                "<dd>100005</dd>",
                "<dd>krank</dd>",
            ).contains("Die gelöschte Bewertung bleibt protokolliert.", "Höchstens 500 Zeichen.")
            .contains("<a href=\"$KLAUSUR_URL\">Abbrechen</a>")
            .doesNotContain("<p role=\"alert\">", IS_LAST, "maxlength")
        assertThat(TestForm(page).action).isEqualTo(url(GROSS_NUMMER, LOESCHEN))
    }

    @Test
    fun `deleting one of several gives one complete event, and only this student sees nothing`() {
        assertThat(server.note("jgross")).isEqualTo("krank")

        val response = delete(pruefungsamt.get(url(GROSS_NUMMER, LOESCHEN)))

        assertSaved(response, "Die Bewertung wurde gelöscht.")
        assertThat(server.newEvents())
            .containsExactly(BewertungGeloescht(GROSS.matrikelnummer, Bewertung.KRANK))
        assertThat(server.korrekturen())
            .containsExactly("6|BewertungGeloescht|1|t|uhoffmann|pruefungsamt|$WHY")
        assertThat(server.vorgaenge()).isEqualTo("1|1")
        assertThat(server.bewertungen())
            .containsExactly("100001|1,3|f|2", "100002|2,0|f|3", "100005|krank|t|6")
        assertThat(pruefungsamt.get(KLAUSUR_URL).body())
            .contains(zustandMark("abgeschlossen"))
            .doesNotContain("100005")
        assertThat(server.note("jgross")).isNull()
        assertThat(server.note("amueller")).isEqualTo("1,3")
    }

    @Test
    fun `the last deletion also revokes the Abschluss, in the same Aenderungsvorgang`() {
        leaveOne()
        val projekt = server.bewertungen(PROJEKT_ID)
        val page = pruefungsamt.get(url(MUELLER_NUMMER, LOESCHEN))
        assertThat(page.body())
            .contains(IS_LAST, "Der Prüfungsblock ist danach ohne Bewertungen.")
            .doesNotContain("<p role=\"alert\">")

        val response = delete(page)

        assertSaved(response, "Die letzte Bewertung wurde gelöscht und der Abschluss aufgehoben.")
        assertThat(server.newEvents().drop(2)).containsExactly(
            BewertungGeloescht(MUELLER.matrikelnummer, Bewertung.NOTE_1_3),
            PruefungsblockAbschlussAufgehoben,
        )
        assertThat(server.korrekturen()).containsExactly(
            "8|BewertungGeloescht|1|t|uhoffmann|pruefungsamt|$WHY",
            "9|PruefungsblockAbschlussAufgehoben|1|t|uhoffmann|pruefungsamt|$WHY",
        )
        assertThat(server.vorgaenge()).isEqualTo("1|2")
        assertThat(server.bewertungen()).hasSize(3).allMatch { "|t|" in it }
        assertThat(server.bewertungen(PROJEKT_ID)).isEqualTo(projekt)
        assertThat(
            server.rows(
                "SELECT abgeschlossen, letzte_event_nummer FROM pruefungsblock ORDER BY id",
            ),
        ).containsExactly("f|9", "t|3")
        // On the page and in the list.
        assertThat(pruefungsamt.get(KLAUSUR_URL).body())
            .contains(zustandMark("ohne Bewertungen"), "Bewertungen hochladen")
            .doesNotContain("<table")
        val list = tableRows(withoutLinkIds(pruefungsamt.get("/pruefungsbloecke").body()))
        assertThat(list.single { "Analysis" in it }).endsWith(zustandMark("ohne Bewertungen"))
        assertThat(server.note("amueller")).isNull()
    }

    @Test
    fun `after the last deletion the Stammdaten can change, but the Pruefungsblock stays`() {
        leaveOne()
        val neu =
            KLAUSUR.copy(
                datum = LocalDate.of(2027, 2, 8),
                beginn = KLAUSUR.beginn.plusHours(1),
                namen = listOf("Analysis 1"),
                art = BewertungArt.UNBENOTET,
            )

        fun changeStammdaten() =
            pruefungsamt.post(
                "$KLAUSUR_URL/aendern",
                pruefungsamt.csrf("/"),
                "aktion" to "speichern",
                "version" to "${server.klausur().letzteEventNummer}",
                "datum" to "${neu.datum}",
                "beginn" to "${neu.beginn}",
                "namen" to "Analysis 1",
                "art" to "unbenotet",
                "pruefer" to "tfischer",
                "studiengang" to "AI-B",
            )
        assertThat(changeStammdaten().body()).contains("<a href=\"#gesperrt\">")
        assertThat(server.klausur().stammdaten).isEqualTo(KLAUSUR)

        assertThat(delete(pruefungsamt.get(url(MUELLER_NUMMER, LOESCHEN))).statusCode())
            .isEqualTo(303)

        assertThat(changeStammdaten().statusCode()).isEqualTo(303)
        assertThat(server.klausur().stammdaten).isEqualTo(neu)
        server.withoutChange {
            val version = "version" to "${server.klausur().letzteEventNummer}"
            val removal =
                pruefungsamt.post("$KLAUSUR_URL/entfernen", pruefungsamt.csrf("/"), version)
            assertThat(removal.body())
                .contains("weil für ihn schon Bewertungen eingetragen wurden.")
        }
    }

    @Test
    fun `deleting needs a Begruendung, and the input stays`() {
        val page = pruefungsamt.get(url(MUELLER_NUMMER, LOESCHEN))

        mapOf(
            " \r\n " to "Bitte geben Sie eine Begründung ein.",
            "x\u0000y" to "Der Text enthält unsichtbare Zeichen.",
            "\u3164" to "Der Text enthält unsichtbare Zeichen.",
            "x".repeat(501) to "Der Text hat mehr als 500 Zeichen.",
        ).forEach { (begruendung, error) ->
            val again = refused { delete(page, begruendung) }
            assertThat(again.body())
                .contains(DELETE, DELETE_BUTTON)
                .contains("Die Bewertung wurde nicht gelöscht. Bitte korrigieren Sie diese")
                .contains("<a href=\"#begruendung\">Begründung: $error")
            assertThat(TestForm(again).begruendung).isEqualTo(begruendung)
        }
    }

    @Test
    fun `the recalculation from the events gives the same state`() {
        assertThat(change(pruefungsamt.get(url(MUELLER_NUMMER)), "5,0").statusCode()).isEqualTo(303)
        listOf(LEFEVRE_NUMMER, GROSS_NUMMER).forEach {
            assertThat(delete(pruefungsamt.get(url(it, LOESCHEN))).statusCode()).isEqualTo(303)
        }
        val withOne = server.data()
        server.database.recalculateDerivedTables()
        assertThat(server.data()).isEqualTo(withOne)

        assertThat(delete(pruefungsamt.get(url(6, LOESCHEN))).statusCode()).isEqualTo(303)
        val empty = server.data()
        server.database.recalculateDerivedTables()

        assertThat(server.data()).isEqualTo(empty)
        assertThat(server.klausur().bewertungen).isEmpty()
        assertThat(server.klausur().abgeschlossen).isFalse()
    }

    // ---------- The same Bewertung (ADR 7) ----------

    @Test
    fun `of two changes of the same Bewertung the second one is refused and shown again`() {
        val other = server.loggedIn("mklein")
        val page = other.get(url(MUELLER_NUMMER))
        val first = change(pruefungsamt.get(url(MUELLER_NUMMER)), "1,7")
        assertThat(first.statusCode()).isEqualTo(303)

        val refused = refused { change(page, "2,3", "Aufgabe 3\r\nübersehen", by = other) }

        assertThat(refused.body()).contains(CHANGE, OUTDATED, "<dd>1,7</dd>")
        val form = TestForm(refused)
        assertThat(form.action).isEqualTo(url(6))
        assertThat(form.begruendung).isEqualTo("Aufgabe 3\r\nübersehen")
        // Whoever has not seen the current value has to choose again.
        assertThat(form.chosen).isEmpty()
        assertThat(change(refused, "2,3", form.begruendung, by = other).statusCode()).isEqualTo(303)
        assertThat(server.korrekturen()).containsExactly(
            "6|BewertungGeaendert|1|t|uhoffmann|pruefungsamt|$WHY",
            "7|BewertungGeaendert|1|t|mklein|pruefungsamt|Aufgabe 3 übersehen",
        )
    }

    @Test
    fun `the same form for changing twice saves once and does not deny it`() {
        val page = pruefungsamt.get(url(MUELLER_NUMMER))
        assertThat(change(page, "1,7").statusCode()).isEqualTo(303)

        val again = refused { change(page, "1,7") }

        assertThat(again.body()).contains(OUTDATED, "<dd>1,7</dd>")
        assertThat(server.newEvents()).hasSize(1)
    }

    @Test
    fun `after a change nobody deletes the Bewertung with an old page`() {
        val page = pruefungsamt.get(url(MUELLER_NUMMER, LOESCHEN))
        assertThat(change(pruefungsamt.get(url(MUELLER_NUMMER)), "1,7").statusCode()).isEqualTo(303)

        val refused = refused { delete(page, "Falsche\r\nPerson") }

        assertThat(refused.body()).contains(DELETE, NOT_DELETED, "<dd>1,7</dd>")
        assertThat(TestForm(refused).begruendung).isEqualTo("Falsche\r\nPerson")
        assertThat(delete(refused).statusCode()).isEqualTo(303)
        assertThat(server.newEvents().last())
            .isEqualTo(BewertungGeloescht(MUELLER.matrikelnummer, Bewertung.NOTE_1_7))
    }

    @Test
    fun `after the deletion nobody changes or deletes the Bewertung with an old page`() {
        val changing = pruefungsamt.get(url(MUELLER_NUMMER))
        val deleting = pruefungsamt.get(url(MUELLER_NUMMER, LOESCHEN))
        assertThat(delete(deleting).statusCode()).isEqualTo(303)

        val answers = listOf(refused { change(changing, "1,7") }, refused { delete(deleting) })

        assertThat(answers).allSatisfy {
            assertThat(it.body())
                .contains(GONE_MEANWHILE, "<dd>Analysis</dd>")
                .doesNotContain("Müller", "100001", NOT_ABGESCHLOSSEN)
            assertNoForm(it)
        }
        // The addresses with the old number and with that of the deletion.
        listOf(MUELLER_NUMMER, 6).forEach {
            listOf(AENDERN, LOESCHEN).forEach { action ->
                val page = pruefungsamt.get(url(it, action))
                assertThat(page.statusCode()).isEqualTo(200)
                assertThat(page.body()).contains(GONE).doesNotContain("<p role=\"alert\">")
                assertNoForm(page)
            }
        }
    }

    @Test
    fun `the same form for the last deletion twice deletes once and does not deny it`() {
        leaveOne()
        val page = pruefungsamt.get(url(MUELLER_NUMMER, LOESCHEN))
        assertThat(delete(page).statusCode()).isEqualTo(303)

        val again = refused { delete(page) }

        assertThat(again.body())
            .contains(GONE_MEANWHILE, NOT_ABGESCHLOSSEN)
            .doesNotContain(NOT_SAVED, "nicht gelöscht")
        assertNoForm(again)
        assertThat(server.newEvents()).hasSize(4)
    }

    @Test
    fun `an old form fails after the Bewertung was deleted and added again`() {
        val changing = pruefungsamt.get(url(MUELLER_NUMMER))
        val deleting = pruefungsamt.get(url(MUELLER_NUMMER, LOESCHEN))
        // With the same value, so only the number tells the difference.
        server.write(BewertungGeloescht(MUELLER.matrikelnummer, MUELLER.bewertung), MUELLER)

        val changed = refused { change(changing, "1,7") }
        val deleted = refused { delete(deleting) }

        assertThat(changed.body()).contains(OUTDATED, "<dd>1,3</dd>")
        assertThat(TestForm(changed).action).isEqualTo(url(7))
        assertThat(deleted.body()).contains(NOT_DELETED, "<dd>1,3</dd>")
        assertThat(TestForm(deleted).action).isEqualTo(url(7, LOESCHEN))
        assertThat(change(changed, "1,7").statusCode()).isEqualTo(303)
    }

    @Test
    fun `of eight changes of the same Bewertung at the same time exactly one is saved`() {
        val clients = List(8) { server.loggedIn("uhoffmann") }
        val pages = clients.map { it.get(url(MUELLER_NUMMER)) }
        val values = listOf("1,0", "1,7", "2,0", "2,3", "2,7", "3,0", "3,3", "3,7")

        val responses =
            simultaneously(
                clients.indices.map { i -> { change(pages[i], values[i], by = clients[i]) } },
            )

        assertThat(responses.map { it.statusCode() })
            .containsExactlyInAnyOrder(303, 200, 200, 200, 200, 200, 200, 200)
        assertThat(responses.filter { it.statusCode() == 200 })
            .allSatisfy { assertThat(it.body()).contains(OUTDATED) }
        val winner = values[responses.indexOfFirst { it.statusCode() == 303 }]
        assertThat(server.valid()).containsExactly("100001 $winner", "100002 2,0", "100005 krank")
        assertThat(server.newEvents()).hasSize(1)
    }

    // ---------- Different Bewertungen (ADR 7) ----------

    @Test
    fun `changes of other Bewertungen and of the Stammdaten do not matter`() {
        val first = pruefungsamt.get(url(MUELLER_NUMMER))
        val second = pruefungsamt.get(url(LEFEVRE_NUMMER))
        val third = pruefungsamt.get(url(GROSS_NUMMER, LOESCHEN))
        val neu = KLAUSUR.copy(pruefer = emptySet())
        server.write(PruefungsblockStammdatenGeaendert(KLAUSUR, neu))

        val responses = listOf(change(first, "1,7"), change(second, "1,7"), delete(third))

        assertThat(responses.map { it.statusCode() }).containsOnly(303)
        assertThat(server.valid()).containsExactly("100001 1,7", "100002 1,7")
    }

    @Test
    fun `Korrekturen of different Bewertungen at the same time are all saved`() {
        val clients = List(3) { server.loggedIn("uhoffmann") }
        val first = clients[0].get(url(MUELLER_NUMMER))
        val second = clients[1].get(url(LEFEVRE_NUMMER))
        val third = clients[2].get(url(GROSS_NUMMER, LOESCHEN))

        val responses =
            simultaneously(
                listOf(
                    { change(first, "5,0", by = clients[0]) },
                    { change(second, "4,0", by = clients[1]) },
                    { delete(third, by = clients[2]) },
                ),
            )

        assertThat(responses.map { it.statusCode() }).containsOnly(303)
        assertThat(server.valid()).containsExactly("100001 5,0", "100002 4,0")
        assertThat(server.vorgaenge()).isEqualTo("3|3")
    }

    @Test
    fun `with exactly two Bewertungen the second deletion is refused first`() {
        server.write(BewertungGeloescht(GROSS.matrikelnummer, GROSS.bewertung))
        val first = pruefungsamt.get(url(MUELLER_NUMMER, LOESCHEN))
        val other = server.loggedIn("mklein")
        val second = other.get(url(LEFEVRE_NUMMER, LOESCHEN))
        assertThat(listOf(first, second))
            .allSatisfy { assertThat(it.body()).doesNotContain(IS_LAST) }
        assertThat(delete(first).statusCode()).isEqualTo(303)

        val refused = refused { delete(second, "Falsche\r\nPerson", by = other) }

        assertThat(refused.body()).contains(DELETE, NOW_LAST, IS_LAST, "<dd>René Lefèvre</dd>")
        val form = TestForm(refused)
        assertThat(form.begruendung).isEqualTo("Falsche\r\nPerson")
        assertThat(server.valid()).containsExactly("100002 2,0")
        // Sent again as it is.
        assertThat(delete(refused, form.begruendung, by = other).statusCode()).isEqualTo(303)
        assertThat(server.newEvents().drop(2)).containsExactly(
            BewertungGeloescht(LEFEVRE.matrikelnummer, LEFEVRE.bewertung),
            PruefungsblockAbschlussAufgehoben,
        )
    }

    @Test
    fun `two simultaneous deletions never leave an Abschluss without Bewertungen`() {
        repeat(5) {
            server.restore()
            server.write(BewertungGeloescht(GROSS.matrikelnummer, GROSS.bewertung))
            val clients = List(2) { server.loggedIn("uhoffmann") }
            val pages =
                listOf(
                    clients[0].get(url(MUELLER_NUMMER, LOESCHEN)),
                    clients[1].get(url(LEFEVRE_NUMMER, LOESCHEN)),
                )

            val responses =
                simultaneously(pages.indices.map { i -> { delete(pages[i], by = clients[i]) } })

            assertThat(responses.map { it.statusCode() }).containsExactlyInAnyOrder(303, 200)
            assertThat(server.valid()).hasSize(1)
            assertThat(server.klausur().abgeschlossen).isTrue()
            val refused = responses.indexOfFirst { it.statusCode() == 200 }
            assertThat(responses[refused].body()).contains(NOW_LAST, IS_LAST)
            assertThat(TestForm(responses[refused]).begruendung).isEqualTo(WHY)
            assertThat(delete(responses[refused], by = clients[refused]).statusCode())
                .isEqualTo(303)
            assertThat(server.klausur().abgeschlossen).isFalse()
        }
    }

    @Test
    fun `with three Bewertungen two simultaneous deletions both succeed`() {
        val clients = List(2) { server.loggedIn("uhoffmann") }
        val pages =
            listOf(
                clients[0].get(url(MUELLER_NUMMER, LOESCHEN)),
                clients[1].get(url(LEFEVRE_NUMMER, LOESCHEN)),
            )

        val responses =
            simultaneously(pages.indices.map { i -> { delete(pages[i], by = clients[i]) } })

        assertThat(responses.map { it.statusCode() }).containsOnly(303)
        assertThat(server.valid()).containsExactly("100005 krank")
        assertThat(server.klausur().abgeschlossen).isTrue()
    }

    @Test
    fun `a deletion is also refused if the Abschluss would stay unexpectedly`() {
        leaveOne()
        val page = pruefungsamt.get(url(MUELLER_NUMMER, LOESCHEN))
        assertThat(page.body()).contains(IS_LAST)
        server.write(LEFEVRE)

        val refused = refused { delete(page) }

        assertThat(refused.body()).contains(NOT_LAST_ANY_MORE).doesNotContain(IS_LAST)
        assertThat(TestForm(refused).begruendung).isEqualTo(WHY)
        assertThat(delete(refused).statusCode()).isEqualTo(303)
        assertThat(server.klausur().abgeschlossen).isTrue()
    }

    @Test
    fun `nothing is corrected after somebody has revoked the Abschluss`() {
        val changing = pruefungsamt.get(url(MUELLER_NUMMER))
        val deleting = pruefungsamt.get(url(MUELLER_NUMMER, LOESCHEN))
        server.write(PruefungsblockAbschlussAufgehoben)

        val answers = listOf(refused { change(changing, "1,7") }, refused { delete(deleting) })

        assertThat(answers).allSatisfy {
            assertThat(it.body()).contains(NOT_SAVED, NOT_ABGESCHLOSSEN)
            assertNoForm(it)
        }
    }

    // ---------- Students (requirements, section 6.2) ----------

    @Test
    fun `the Bewertung of a student who has left the university can be changed`() {
        server.sql("UPDATE benutzer SET aktiv = false WHERE kennung = 'amueller'")
        val page = pruefungsamt.get(url(MUELLER_NUMMER))
        assertThat(page.body()).contains("<dd>Anna Müller</dd>")

        assertThat(change(page, "1,7").statusCode()).isEqualTo(303)

        assertThat(server.note("amueller")).isEqualTo("1,7")
    }

    @Test
    fun `the Bewertung of a missing person can be deleted but not changed`() {
        val old = pruefungsamt.get(url(MUELLER_NUMMER))
        server.sql("DELETE FROM benutzer WHERE kennung = 'amueller'")

        val page = pruefungsamt.get(url(MUELLER_NUMMER))
        assertThat(page.body())
            .contains(UNKNOWN_PERSON, "<dd>nicht im Benutzerverzeichnis</dd>", "<dd>100001</dd>")
            .contains("<a href=\"${url(MUELLER_NUMMER, LOESCHEN)}\">Bewertung löschen</a>")
            .doesNotContain("<p role=\"alert\">")
        assertNoForm(page)
        val sent = refused { change(old, "1,7") }
        assertThat(sent.body()).contains(NOT_SAVED, UNKNOWN_PERSON)
        assertNoForm(sent)

        assertThat(delete(pruefungsamt.get(url(MUELLER_NUMMER, LOESCHEN))).statusCode())
            .isEqualTo(303)
        assertThat(server.valid()).containsExactly("100002 2,0", "100005 krank")
    }

    // ---------- Permissions and protection ----------

    @ParameterizedTest
    @CsvSource(
        // Whose Bewertung it is, another student, the assigned Pruefer and another one.
        "amueller",
        "rlefevre",
        "tfischer",
        "sfischer",
    )
    fun `everybody but the Pruefungsamt gets the answer of an unknown address`(kennung: String) {
        val other = server.loggedIn(kennung)

        server.withoutChange {
            listOf(MUELLER_NUMMER, 99).forEach { nummer ->
                listOf(AENDERN, LOESCHEN).forEach { action ->
                    assertUnknownAddress(other.get(url(nummer, action)), other)
                    assertUnknownAddress(post(other, url(nummer, action)), other)
                }
            }
        }
        // Also before the Abschluss, when the Pruefungsamt sees an explanation.
        server.write(PruefungsblockAbschlussAufgehoben)
        assertUnknownAddress(other.get(url(MUELLER_NUMMER)), other)
    }

    @Test
    fun `an invalid address, an unknown ID and a removed Pruefungsblock do not exist`() {
        val removed = pruefungsblockId(3)
        server.write(
            sigma.domain.PruefungsblockAngelegt(KLAUSUR),
            PruefungsblockEntfernt(KLAUSUR),
            id = removed,
        )

        val addresses =
            listOf("$removed", "${pruefungsblockId(99)}", "1").map {
                "/pruefungsblock/$it/bewertung/$MUELLER_NUMMER"
            } +
                listOf("0", "-2", "02", "2%20", "abc", "4294967298", "9".repeat(30)).map {
                    "$KLAUSUR_URL/bewertung/$it"
                }
        server.withoutChange {
            addresses.forEach {
                listOf(AENDERN, LOESCHEN).forEach { action ->
                    assertUnknownAddress(pruefungsamt.get("$it/$action"), pruefungsamt)
                    assertUnknownAddress(post(pruefungsamt, "$it/$action"), pruefungsamt)
                }
            }
        }
    }

    /** The Rolle is read with every request (ADR 10). */
    @ParameterizedTest
    @CsvSource("pruefer, 404, ''", "'', 302, /login?meldung=zugang")
    fun `losing the Rolle while a form is open prevents the Korrektur`(
        rolle: String,
        status: Int,
        location: String,
    ) {
        listOf<(HttpResponse<String>) -> HttpResponse<String>>(
            { change(it, "1,7") },
            { delete(it) },
        ).zip(listOf(AENDERN, LOESCHEN)).forEach { (send, action) ->
            restore()
            val page = pruefungsamt.get(url(MUELLER_NUMMER, action))
            server.sql(
                "UPDATE benutzer SET rolle = nullif('$rolle', '') WHERE kennung = 'uhoffmann'",
            )

            val response = server.withoutChange { send(page) }

            assertThat(response.statusCode()).isEqualTo(status)
            assertThat(response.location.orEmpty()).isEqualTo(location)
        }
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "abc", "0100001", "100004", "888888"])
    fun `without the right Matrikelnummer nothing is corrected`(matrikelnummer: String) {
        val field = "matrikelnummer" to matrikelnummer
        val fields = arrayOf(field, "bewertung" to "1,7", "begruendung" to WHY)

        listOf(AENDERN, LOESCHEN).forEach {
            val form = TestForm(pruefungsamt.get(url(MUELLER_NUMMER, it)))
            val answer = refused { form.send(pruefungsamt, *fields) }
            assertThat(answer.body()).contains(GONE_MEANWHILE)
        }
    }

    @Test
    fun `the number and the Matrikelnummer must belong to the same Bewertung`() {
        val form = TestForm(pruefungsamt.get(url(MUELLER_NUMMER)))

        val answer =
            refused {
                form.send(
                    pruefungsamt,
                    "matrikelnummer" to "100002",
                    "bewertung" to "1,7",
                    "begruendung" to WHY,
                )
            }

        // The page is about the Bewertung of the form, with its own number.
        assertThat(answer.body()).contains(OUTDATED, "<dd>René Lefèvre</dd>")
        assertThat(TestForm(answer).action).isEqualTo(url(LEFEVRE_NUMMER))
    }

    @Test
    fun `a Korrektur needs a CSRF token and a login`() {
        server.withoutChange {
            listOf(AENDERN, LOESCHEN).forEach { action ->
                val url = url(MUELLER_NUMMER, action)
                val fields =
                    arrayOf(
                        "matrikelnummer" to "100001",
                        "bewertung" to "1,7",
                        "begruendung" to WHY,
                    )
                listOf(
                    pruefungsamt.post(url, *fields),
                    pruefungsamt.post(url, *fields, "_csrf" to "invented"),
                ).forEach { assertThat(it.statusCode()).isEqualTo(403) }
                listOf(server.client().get(url), server.client().post(url, *fields)).forEach {
                    assertThat(it.statusCode()).isIn(302, 303)
                    assertThat(it.location).startsWith("/login")
                }
            }
        }
    }

    @Test
    @ExtendWith(OutputCaptureExtension::class)
    fun `HTML appears as text, and no address and no log contains anything about a person`(
        output: CapturedOutput,
    ) {
        val html = "Geheim<script>x</script>"
        server.sql("UPDATE benutzer SET nachname = '$html' WHERE kennung = 'amueller'")

        val table = pruefungsamt.get(KLAUSUR_URL)
        val changing = pruefungsamt.get(url(MUELLER_NUMMER))
        val refused = change(changing, "", html)
        val invisible = change(changing, "taeuschung", "$html\u0000")
        val changed = change(changing, "taeuschung", html)
        val outdated = change(changing, "taeuschung", html)
        val deleting = pruefungsamt.get(url(6, LOESCHEN))
        val withoutText = delete(deleting, " ")
        val deleted = delete(deleting, html)
        val gone = delete(deleting, html)

        listOf(changed, deleted).forEach {
            assertThat(it.statusCode()).isEqualTo(303)
            assertThat(it.location).isEqualTo(KLAUSUR_URL)
        }
        listOf(table, changing, refused, invisible, outdated, deleting, withoutText).forEach {
            assertThat(it.body())
                .contains("Geheim&lt;script&gt;x&lt;/script&gt;")
                .doesNotContain("<script>x")
        }
        assertThat(gone.statusCode()).isEqualTo(200)
        listOf(table, changing, refused, invisible, outdated, deleting, withoutText, gone)
            .forEach {
                val addresses =
                    Regex("(?:href|action|src)=\"([^\"]*)\"")
                        .findAll(it.body())
                        .map { match -> match.groupValues[1] }
                        .toSet()
                assertThat(addresses).allSatisfy { address ->
                    assertThat(address).matches(
                        "$FRAME_ADDRESS|#(bewertung|begruendung)|/pruefungsbloecke.*|" +
                            "$KLAUSUR_URL(/aendern|/entfernen|/bewertung-hinzufuegen|" +
                            "/abschluss-aufheben)?|" +
                            "$KLAUSUR_URL/bewertung/[0-9]+/(aendern|loeschen)",
                    )
                }
            }
        assertThat(server.korrekturen()).hasSize(2).allMatch { it.endsWith("|$html") }
        assertThat(output.all)
            .doesNotContain("Geheim", "script", "100001", "100002", "taeuschung", "1,3")
    }

    // ---------- Helpers ----------

    private fun url(
        nummer: Int,
        action: String = AENDERN,
    ) = "$KLAUSUR_URL/bewertung/$nummer/$action"

    /** Sends the form for changing of the [page], which [by] has opened. */
    private fun change(
        page: HttpResponse<String>,
        bewertung: String,
        begruendung: String = WHY,
        by: TestClient = pruefungsamt,
    ): HttpResponse<String> =
        TestForm(page).send(by, "bewertung" to bewertung, "begruendung" to begruendung)

    /** Sends the form for deleting of the [page], which [by] has opened. */
    private fun delete(
        page: HttpResponse<String>,
        begruendung: String = WHY,
        by: TestClient = pruefungsamt,
    ): HttpResponse<String> = TestForm(page).send(by, "begruendung" to begruendung)

    /** A complete request for the Bewertung of 100001, without a page. */
    private fun post(
        by: TestClient,
        url: String,
    ): HttpResponse<String> =
        by.post(
            url,
            by.csrf("/"),
            "matrikelnummer" to "100001",
            "bewertung" to "1,7",
            "begruendung" to WHY,
            "beendetAbschluss" to "nein",
        )

    /** The page after a [request] that changes nothing. */
    private fun refused(request: () -> HttpResponse<String>): HttpResponse<String> {
        val response = server.withoutChange(request)
        assertThat(response.statusCode()).isEqualTo(200)
        return response
    }

    /** Leads to the Pruefungsblock, which says once what has happened. */
    private fun assertSaved(
        response: HttpResponse<String>,
        notice: String,
    ) {
        assertThat(response.statusCode()).isEqualTo(303)
        assertThat(response.location).isEqualTo(KLAUSUR_URL)
        assertThat(pruefungsamt.get(KLAUSUR_URL).body())
            .contains("<p role=\"status\">$notice</p>")
        assertThat(pruefungsamt.get(KLAUSUR_URL).body()).doesNotContain("role=\"status\"")
    }

    /** Only the Bewertung of 100001 is left, and the version is 7. */
    private fun leaveOne() =
        server.write(
            BewertungGeloescht(LEFEVRE.matrikelnummer, LEFEVRE.bewertung),
            BewertungGeloescht(GROSS.matrikelnummer, GROSS.bewertung),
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
