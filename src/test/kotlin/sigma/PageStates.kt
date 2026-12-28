package sigma

import com.microsoft.playwright.Page
import com.microsoft.playwright.options.AriaRole
import com.microsoft.playwright.options.FilePayload
import com.microsoft.playwright.options.SelectOption
import sigma.adapter.web.MessageKind
import sigma.adapter.web.MessageKind.ERROR
import sigma.adapter.web.MessageKind.SUCCESS
import sigma.adapter.web.MessageKind.WARNING
import sigma.domain.Bewertung
import sigma.domain.BewertungArt
import sigma.domain.BewertungEingetragen
import sigma.domain.BewertungGeaendert
import sigma.domain.BewertungGeloescht
import sigma.domain.PruefungsblockAbgeschlossen
import sigma.domain.PruefungsblockAbschlussAufgehoben
import sigma.domain.PruefungsblockAngelegt
import sigma.domain.PruefungsblockEvent
import sigma.domain.PruefungsblockId
import sigma.domain.PruefungsblockStammdaten
import sigma.domain.PruefungsblockStammdatenGeaendert
import java.time.LocalDate

/**
 * A page in one of its important states, for [JedeSeiteUiTest]. The page has the address [path],
 * as the server maps it. [open] leads the logged in [kennung] to it, and then it shows [text] and
 * messages in the colours of [messages].
 */
class PageState(
    val path: String,
    private val name: String,
    val kennung: String?,
    val text: String,
    vararg val messages: MessageKind,
    val open: Visit.() -> Unit,
) {
    override fun toString() = "$path: $name, ${kennung ?: "without login"}"
}

/** What a [PageState] needs to reach its page: the browser and events of other people. */
class Visit(
    val page: Page,
    private val url: String,
    private val write: (PruefungsblockId, List<PruefungsblockEvent>) -> Unit,
) {
    fun go(path: String) {
        page.navigate(url + path)
    }

    fun click(button: String) {
        val options = Page.GetByRoleOptions().setName(button).setExact(true)
        page.getByRole(AriaRole.BUTTON, options).click()
    }

    fun fill(
        label: String,
        value: String,
    ) = page.getByLabel(label, Page.GetByLabelOptions().setExact(true)).fill(value)

    fun select(
        label: String,
        option: String,
    ) {
        page
            .getByLabel(label, Page.GetByLabelOptions().setExact(true))
            .selectOption(SelectOption().setLabel(option))
    }

    fun tick(label: String) = page.getByLabel(label).check()

    /** Chooses the file on the page and sends it. */
    fun check(file: ByteArray) {
        page
            .getByLabel("Excel-Datei", Page.GetByLabelOptions().setExact(true))
            .setInputFiles(FilePayload("datei.xlsx", "application/octet-stream", file))
        click("Datei prüfen")
    }

    fun openHelp() = page.getByText("Aufbau der Datei").click()

    fun create(vararg events: PruefungsblockEvent): PruefungsblockId =
        pruefungsblockId(++created).also {
            write(it, listOf(PruefungsblockAngelegt(BLOCK)) + events)
        }

    fun write(
        id: PruefungsblockId,
        vararg events: PruefungsblockEvent,
    ) = write(id, events.toList())

    private companion object {
        var created = 1000
    }
}

private const val PRUEFER = "tfischer"
private const val PRUEFUNGSAMT = "uhoffmann"
private const val STUDENT = "amueller"

/** German has long words, and a name can have up to 200 characters without a space. */
private const val WORD = "Wirtschaftsingenieurwesen/Elektrotechnik-Informationstechnik"

private val BLOCK: PruefungsblockStammdaten =
    STAMMDATEN.copy(
        namen = listOf(WORD, "Analysis"),
        pruefer = setOf(kennung(PRUEFER), kennung("cdupont")),
        art = BewertungArt.UNBENOTET,
    )
private val CHANGED = BLOCK.copy(pruefer = setOf(kennung(PRUEFER)))
private val ENTERED = BewertungEingetragen(matrikelnummer("100001"), Bewertung.NICHT_BESTANDEN)
private val ALSO_ENTERED = BewertungEingetragen(matrikelnummer("100002"), Bewertung.TAEUSCHUNG)
private val UNKNOWN = BewertungEingetragen(matrikelnummer("888888"), Bewertung.BESTANDEN)
private val CLOSED = PruefungsblockAbgeschlossen(1)

/** Without another student, because the page of that student has to stay empty. */
private val TWO_CLOSED = arrayOf(ENTERED, UNKNOWN, PruefungsblockAbgeschlossen(2))

private const val BLOCK_PATH = "/pruefungsblock/{id}"
private val PruefungsblockId.path get() = "/pruefungsblock/$this"

/** Every page of sigma in its important states. A new page has to be added here. */
val PAGE_STATES: List<PageState> =
    login() + errors() + noten() + liste() + studenten() + pruefungsblock() + felder() +
        confirmations() + korrekturen() + upload() + import()

private fun login() =
    listOf(
        PageState("/login", "empty", null, "Anmeldung") { go("/login") },
        PageState("/login", "after the end of the Sitzung", null, "nicht aktiv", WARNING) {
            go("/login?meldung=inaktiv")
        },
        PageState("/login", "after the logout", null, "Sie sind abgemeldet.", SUCCESS) {
            go("/login?meldung=abgemeldet")
        },
        PageState("/login", "a wrong password", null, "Kennung unbekannt", ERROR) {
            go("/login?ziel=%2Fnoten")
            fill("Kennung", STUDENT)
            fill("Passwort", "wrong")
            click("Anmelden")
        },
    )

private fun errors() =
    listOf(
        PageState("/error", "unknown address", STUDENT, "Diese Seite gibt es nicht.") {
            go("/gibt-es-nicht")
        },
        // The Benutzerdatenbank has an invalid Rolle for this Kennung, so nobody is logged in.
        PageState("/error", "before the login", null, "Es ist ein Fehler aufgetreten.") {
            go("/login")
            fill("Kennung", BROKEN_KENNUNG)
            fill("Passwort", TEST_PASSWORD)
            click("Anmelden")
        },
    )

private fun noten() =
    listOf(
        PageState("/noten", "empty", "rlefevre", "Für Sie gibt es hier noch keine Noten.") {
            go("/noten")
        },
        PageState("/noten", "two Semesters", STUDENT, "Sommersemester 2027") {
            create(ENTERED, CLOSED)
            val id = create()
            val summer = BLOCK.copy(datum = LocalDate.of(2027, 7, 1), namen = listOf("Physik"))
            write(id, PruefungsblockStammdatenGeaendert(BLOCK, summer), ENTERED, CLOSED)
            go("/noten")
        },
    )

private fun liste() =
    listOf(PRUEFER, PRUEFUNGSAMT).flatMap { kennung ->
        listOf(
            PageState("/pruefungsbloecke", "empty", kennung, "Im Sommersemester 2026") {
                go("/pruefungsbloecke?semester=2026-SS")
            },
            PageState("/pruefungsbloecke", "every Zustand", kennung, "abgeschlossen") {
                create()
                create(ENTERED)
                create(ENTERED, CLOSED)
                // With the Semester, because the Sitzung remembers what the states below select.
                go("/pruefungsbloecke?semester=2026-WS")
            },
        )
    } +
        PageState(
            "/pruefungsbloecke",
            "with a message",
            PRUEFUNGSAMT,
            "Der Prüfungsblock wurde entfernt.",
            SUCCESS,
        ) {
            go("${create().path}/entfernen")
            click("Endgültig entfernen")
        } +
        PageState("/pruefungsbloecke", "with every filter", PRUEFUNGSAMT, "Semester, gefiltert") {
            val id = create()
            write(id, PruefungsblockStammdatenGeaendert(BLOCK, BLOCK.copy(pruefer = emptySet())))
            filter("ingenieur")
        } +
        PageState("/pruefungsbloecke", "nothing found", PRUEFUNGSAMT, "Kein Prüfungsblock") {
            filter("gibt es nicht")
        }

/** Uses every field above the list of the Pruefungsamt and opens the list with this selection. */
private fun Visit.filter(search: String) {
    go("/pruefungsbloecke?semester=2026-WS")
    select("Semester", "Alle Semester")
    fill("Studiengang suchen: Name oder ID", "AI-B")
    page.waitForResponse({ "studiengangSuche" in it.request().postData().orEmpty() }) {
        click("Studiengänge suchen")
    }
    page.waitForResponse({ "studiengang=AI-B" in it.request().postData().orEmpty() }) {
        tick("Angewandte Informatik (AI-B)")
    }
    fill("Suche in den Namen", search)
    // Every choice changes the list, so the request of the last one contains all of them.
    page.waitForResponse({ "ohnePruefer" in it.request().postData().orEmpty() }) {
        tick("Nur ohne Prüfer*innen")
    }
    go("/pruefungsbloecke")
}

private fun studenten(): List<PageState> {
    val search = "/studenten"
    val uebersicht = "/studenten/{kennung}"

    /** The Sitzung remembers the search, so the page is opened again with its result. */
    fun Visit.send(
        text: String,
        button: String = "Suchen",
    ) {
        go(search)
        fill("Name oder Matrikelnummer", text)
        page.waitForResponse({ it.request().method() == "POST" }) { click(button) }
        go(search)
    }
    return listOf(
        PageState(search, "empty", PRUEFUNGSAMT, "Bitte geben Sie einen Namen") {
            send("", "Suche zurücksetzen")
        },
        PageState(search, "with hits", PRUEFUNGSAMT, "Treffer: 16") { send("1000") },
        PageState(search, "nothing found", PRUEFUNGSAMT, "niemand gefunden") {
            send("gibt es nicht")
        },
        PageState(uebersicht, "without Bewertungen", PRUEFUNGSAMT, "keine Bewertungen") {
            go("$search/nohnefach")
        },
        PageState(uebersicht, "two Semesters", PRUEFUNGSAMT, "noch nicht sehen") {
            create(ENTERED, CLOSED)
            val id = create()
            val summer = BLOCK.copy(datum = LocalDate.of(2027, 7, 1), namen = listOf("Physik"))
            write(id, PruefungsblockStammdatenGeaendert(BLOCK, summer), ENTERED)
            go("$search/$STUDENT")
        },
    )
}

private fun pruefungsblock() =
    listOf(PRUEFER, PRUEFUNGSAMT).flatMap { kennung ->
        listOf(
            PageState(BLOCK_PATH, "ohne Bewertungen", kennung, "ohne Bewertungen") {
                go(create().path)
            },
            PageState(BLOCK_PATH, "with Bewertungen", kennung, "Bewertungen eingetragen") {
                go(create(ENTERED, ALSO_ENTERED).path)
            },
            PageState(BLOCK_PATH, "abgeschlossen", kennung, "abgeschlossen") {
                go(create(ENTERED, CLOSED).path)
            },
        )
    } +
        PageState(BLOCK_PATH, "with a message", PRUEFER, "wurde abgeschlossen.", SUCCESS) {
            go("${create(ENTERED).path}/abschliessen")
            click("Prüfungsblock abschließen")
        } +
        PageState(BLOCK_PATH, "after a revocation", PRUEFUNGSAMT, "informieren Sie", SUCCESS) {
            go("${create(ENTERED, CLOSED).path}/abschluss-aufheben")
            fill("Begründung", "Falsche Datei")
            click("Abschluss aufheben")
        } +
        PageState(BLOCK_PATH, "unchanged", PRUEFUNGSAMT, "Es wurde nichts gespeichert", WARNING) {
            go("${create().path}/aendern")
            click("Änderungen speichern")
        }

private const val ANLEGEN = "/pruefungsblock/anlegen"
private const val AENDERN = "$BLOCK_PATH/aendern"

private fun felder() =
    listOf(
        PageState(ANLEGEN, "empty", PRUEFUNGSAMT, "Pflicht") { go(ANLEGEN) },
        PageState(ANLEGEN, "with errors", PRUEFUNGSAMT, "Bitte korrigieren Sie", ERROR) {
            go(ANLEGEN)
            click("Prüfungsblock anlegen")
        },
        PageState(ANLEGEN, "after a search", PRUEFUNGSAMT, "Treffer zum Auswählen") {
            go(ANLEGEN)
            fill("Name oder Kennung", "fischer")
            click("Prüfer*innen suchen")
        },
        PageState(AENDERN, "without Bewertungen", PRUEFUNGSAMT, "Pflicht") {
            go("${create().path}/aendern")
        },
        PageState(AENDERN, "locked", PRUEFUNGSAMT, "Nicht änderbare Angaben") {
            go("${create(ENTERED).path}/aendern")
        },
        PageState(AENDERN, "with an error", PRUEFUNGSAMT, "Bitte korrigieren Sie", ERROR) {
            go("${create().path}/aendern")
            fill("Namen", "")
            click("Änderungen speichern")
        },
        PageState(AENDERN, "somebody else was faster", PRUEFUNGSAMT, "Ihre Eingaben", ERROR) {
            val id = create()
            go("${id.path}/aendern")
            write(id, PruefungsblockStammdatenGeaendert(BLOCK, CHANGED))
            click("Änderungen speichern")
        },
    )

/** The pages with a button for the Abschluss, for revoking it, for deleting and for removing. */
private fun confirmations(): List<PageState> {
    val close = "$BLOCK_PATH/abschliessen"
    val revoke = "$BLOCK_PATH/abschluss-aufheben"
    val delete = "$BLOCK_PATH/bewertungen-loeschen"
    val remove = "$BLOCK_PATH/entfernen"
    return listOf(
        PageState(close, "possible", PRUEFER, "Nach dem Abschluss sehen") {
            go("${create(ENTERED).path}/abschliessen")
        },
        PageState(close, "without Bewertungen", PRUEFER, "hat keine Bewertungen", WARNING) {
            go("${create().path}/abschliessen")
        },
        PageState(close, "changed by somebody else", PRUEFER, "seit der Anzeige", ERROR) {
            val id = create(ENTERED)
            go("${id.path}/abschliessen")
            write(id, ALSO_ENTERED)
            click("Prüfungsblock abschließen")
        },
        PageState(close, "double click", PRUEFER, "doppelter Klick", WARNING, WARNING) {
            val id = create(ENTERED)
            go("${id.path}/abschliessen")
            write(id, CLOSED)
            click("Prüfungsblock abschließen")
        },
        PageState(revoke, "possible", PRUEFUNGSAMT, "Ein neuer Upload ersetzt alle") {
            go("${create(*TWO_CLOSED).path}/abschluss-aufheben")
        },
        PageState(revoke, "with an error", PRUEFUNGSAMT, "Bitte korrigieren Sie", ERROR) {
            go("${create(*TWO_CLOSED).path}/abschluss-aufheben")
            fill("Begründung", WORD.repeat(10))
            click("Abschluss aufheben")
        },
        PageState(revoke, "changed by somebody else", PRUEFUNGSAMT, "seit der Anzeige", ERROR) {
            val id = create(*TWO_CLOSED)
            go("${id.path}/abschluss-aufheben")
            write(id, PruefungsblockStammdatenGeaendert(BLOCK, CHANGED))
            fill("Begründung", "Falsche Datei")
            click("Abschluss aufheben")
        },
        PageState(revoke, "double click", PRUEFUNGSAMT, "doppelter Klick", WARNING, WARNING) {
            val id = create(ENTERED, CLOSED)
            go("${id.path}/abschluss-aufheben")
            write(id, PruefungsblockAbschlussAufgehoben)
            click("Abschluss aufheben")
        },
        PageState(revoke, "not abgeschlossen", PRUEFUNGSAMT, "Es gibt keinen", WARNING) {
            go("${create(ENTERED).path}/abschluss-aufheben")
        },
        PageState(delete, "possible", PRUEFER, "1 Bewertung wird gelöscht.") {
            go("${create(ENTERED).path}/bewertungen-loeschen")
        },
        PageState(delete, "abgeschlossen", PRUEFER, "nicht mehr auf einmal", WARNING) {
            go("${create(ENTERED, CLOSED).path}/bewertungen-loeschen")
        },
        PageState(delete, "changed by somebody else", PRUEFER, "Es wurde nichts gelöscht", ERROR) {
            val id = create(ENTERED)
            go("${id.path}/bewertungen-loeschen")
            write(id, ALSO_ENTERED)
            click("Endgültig löschen")
        },
        PageState(remove, "possible", PRUEFUNGSAMT, "bleibt entfernt") {
            go("${create().path}/entfernen")
        },
        PageState(remove, "with Bewertungen", PRUEFUNGSAMT, "kann nicht entfernt", WARNING) {
            go("${create(ENTERED).path}/entfernen")
        },
        PageState(remove, "changed by somebody else", PRUEFUNGSAMT, "nicht entfernt", ERROR) {
            val id = create()
            go("${id.path}/entfernen")
            write(id, PruefungsblockStammdatenGeaendert(BLOCK, CHANGED))
            click("Endgültig entfernen")
        },
    )
}

/** The number of the event [ENTERED] of a Pruefungsblock that was created with it. */
private const val ENTERED_NUMMER = 2

private fun korrekturen(): List<PageState> {
    val add = "$BLOCK_PATH/bewertung-hinzufuegen"
    val change = "$BLOCK_PATH/bewertung/{nummer}/aendern"
    val delete = "$BLOCK_PATH/bewertung/{nummer}/loeschen"

    fun Visit.goTo(
        id: PruefungsblockId,
        action: String,
    ) = go("${id.path}/bewertung/$ENTERED_NUMMER/$action")
    val changed =
        BewertungGeaendert(ENTERED.matrikelnummer, ENTERED.bewertung, Bewertung.BESTANDEN)
    val deleted = BewertungGeloescht(ENTERED.matrikelnummer, ENTERED.bewertung)
    val otherDeleted = BewertungGeloescht(UNKNOWN.matrikelnummer, UNKNOWN.bewertung)

    fun Visit.goToSecondStep(id: PruefungsblockId) {
        go("${id.path}/bewertung-hinzufuegen")
        fill("Matrikelnummer", "100004")
        select("Bewertung", "bestanden")
        fill("Begründung", WORD.repeat(8))
        click("Weiter")
    }
    return listOf(
        PageState(add, "possible", PRUEFUNGSAMT, "Weiter") {
            go("${create(ENTERED, CLOSED).path}/bewertung-hinzufuegen")
        },
        PageState(add, "with errors", PRUEFUNGSAMT, "Vorhandene Bewertung", ERROR) {
            go("${create(ENTERED, CLOSED).path}/bewertung-hinzufuegen")
            fill("Matrikelnummer", ENTERED.matrikelnummer.value)
            click("Weiter")
        },
        PageState(add, "second step", PRUEFUNGSAMT, "Bisher ist nichts gespeichert.") {
            goToSecondStep(create(ENTERED, CLOSED))
        },
        PageState(add, "somebody else was faster", PRUEFUNGSAMT, "noch einmal", ERROR) {
            val id = create(ENTERED, CLOSED)
            goToSecondStep(id)
            write(id, changed)
            click("Bewertung hinzufügen")
        },
        PageState(add, "double click", PRUEFUNGSAMT, "doppelter Klick", ERROR, ERROR) {
            val id = create(ENTERED, CLOSED)
            goToSecondStep(id)
            write(id, BewertungEingetragen(matrikelnummer("100004"), Bewertung.BESTANDEN))
            click("Bewertung hinzufügen")
        },
        PageState(add, "not abgeschlossen", PRUEFUNGSAMT, "ein neuer Upload", WARNING) {
            go("${create(ENTERED).path}/bewertung-hinzufuegen")
        },
        PageState(change, "possible", PRUEFUNGSAMT, "Neue Bewertung") {
            goTo(create(*TWO_CLOSED), "aendern")
        },
        PageState(change, "with errors", PRUEFUNGSAMT, "Bitte korrigieren Sie", ERROR) {
            goTo(create(*TWO_CLOSED), "aendern")
            fill("Begründung", WORD.repeat(10))
            click("Änderung speichern")
        },
        PageState(change, "somebody else was faster", PRUEFUNGSAMT, "seit der Anzeige", ERROR) {
            val id = create(*TWO_CLOSED)
            goTo(id, "aendern")
            write(id, changed)
            click("Änderung speichern")
        },
        PageState(change, "no such Bewertung", PRUEFUNGSAMT, "inzwischen geändert", WARNING) {
            goTo(create(*TWO_CLOSED, deleted), "aendern")
        },
        PageState(change, "not abgeschlossen", PRUEFUNGSAMT, "ein neuer Upload", WARNING) {
            goTo(create(ENTERED), "aendern")
        },
        PageState(change, "of a missing person", PRUEFUNGSAMT, "nur löschen", WARNING) {
            goTo(create(UNKNOWN, CLOSED), "aendern")
        },
        PageState(delete, "possible", PRUEFUNGSAMT, "bleibt protokolliert") {
            goTo(create(*TWO_CLOSED), "loeschen")
        },
        PageState(delete, "the last one", PRUEFUNGSAMT, "Das ist die letzte", WARNING) {
            goTo(create(ENTERED, CLOSED), "loeschen")
        },
        PageState(delete, "with an error", PRUEFUNGSAMT, "Bitte korrigieren Sie", ERROR) {
            goTo(create(*TWO_CLOSED), "loeschen")
            click("Endgültig löschen")
        },
        PageState(delete, "now the last one", PRUEFUNGSAMT, "noch einmal", ERROR, WARNING) {
            val id = create(*TWO_CLOSED)
            goTo(id, "loeschen")
            write(id, otherDeleted)
            fill("Begründung", "Falsche Person")
            click("Endgültig löschen")
        },
        PageState(delete, "double click", PRUEFUNGSAMT, "doppelter Klick", WARNING, WARNING) {
            val id = create(ENTERED, CLOSED)
            goTo(id, "loeschen")
            write(id, deleted, PruefungsblockAbschlussAufgehoben)
            click("Endgültig löschen")
        },
        PageState(delete, "no such Bewertung", PRUEFUNGSAMT, "inzwischen geändert", WARNING) {
            goTo(create(*TWO_CLOSED, deleted), "loeschen")
        },
    )
}

private const val HOCHLADEN = "$BLOCK_PATH/hochladen"

private fun upload() =
    listOf(
        PageState(HOCHLADEN, "ohne Bewertungen", PRUEFER, "Leere Vorlage herunterladen") {
            go("${create().path}/hochladen")
        },
        PageState(HOCHLADEN, "with the help", PRUEFER, "Erlaubte Bewertungen") {
            go("${create().path}/hochladen")
            openHelp()
        },
        PageState(HOCHLADEN, "with Bewertungen", PRUEFER, "Die Datei ersetzt sie", WARNING) {
            go("${create(ENTERED, ALSO_ENTERED).path}/hochladen")
        },
        PageState(HOCHLADEN, "abgeschlossen", PRUEFER, "ist abgeschlossen.", WARNING) {
            go("${create(ENTERED, CLOSED).path}/hochladen")
        },
        PageState(HOCHLADEN, "unreadable file", PRUEFER, "keine lesbare .xlsx-Datei", ERROR) {
            go("${create().path}/hochladen")
            check("no Excel".toByteArray())
        },
        PageState(HOCHLADEN, "rejected file", PRUEFER, "Fehler in der Datei: 2", ERROR) {
            go("${create().path}/hochladen")
            check(
                bewertungen(
                    listOf(WORD, WORD, WORD, WORD),
                    listOf(100001, WORD, WORD, "1,34"),
                ),
            )
        },
        PageState(HOCHLADEN, "every table", PRUEFER, "Diese Bestätigungen fehlen", ERROR) {
            go("${create(ENTERED, ALSO_ENTERED).path}/hochladen")
            check(bewertungen(listOf(100001, WORD, WORD, "bestanden")))
            click("Bewertungen speichern")
        },
        PageState(HOCHLADEN, "outdated", PRUEFER, "Es gibt nichts zu speichern", ERROR, WARNING) {
            val id = create()
            go("${id.path}/hochladen")
            check(bewertungen(listOf(100001, "Anna", "Müller", "nicht bestanden")))
            write(id, ENTERED)
            click("Bewertungen speichern")
        },
    )

private fun import(): List<PageState> {
    val import = "/pruefungsbloecke/importieren"
    val new = listOf(null, "15.02.2027", "13:00", "$WORD|Physik", PRUEFER, "benotet", "AI-B")
    val wrong = listOf(WORD, WORD, WORD, "$WORD|$WORD-", WORD, WORD, WORD)
    return listOf(
        PageState(import, "empty", PRUEFUNGSAMT, "Excel-Datei") { go(import) },
        PageState(import, "with the help", PRUEFUNGSAMT, "Eine Zeile ohne ID") {
            go(import)
            openHelp()
        },
        PageState(import, "unreadable file", PRUEFUNGSAMT, "keine lesbare .xlsx-Datei", ERROR) {
            go(import)
            check("no Excel".toByteArray())
        },
        PageState(import, "every table", PRUEFUNGSAMT, "Änderung abgelehnt weil") {
            val changed = listOf(create().toString(), "16.02.2027") + new.drop(2)
            go(import)
            check(importList(wrong, changed, new))
        },
        PageState(import, "outdated", PRUEFUNGSAMT, "etwas geändert hat", ERROR) {
            val id = create()
            go(import)
            check(importList(listOf(id.toString()) + new.drop(1)))
            write(id, PruefungsblockStammdatenGeaendert(BLOCK, CHANGED))
            click("Import bestätigen")
        },
        PageState(import, "nothing to import", PRUEFUNGSAMT, "nichts zu importieren", WARNING) {
            go(import)
            check(importList(wrong))
        },
    )
}

/** Has a Rolle that sigma does not know, see [JedeSeiteUiTest]. */
const val BROKEN_KENNUNG = "irichter"
