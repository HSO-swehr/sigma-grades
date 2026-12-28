package sigma

import org.assertj.core.api.Assertions.assertThat
import org.jooq.SQLDialect
import org.jooq.impl.DSL
import sigma.adapter.persistence.EventLog
import sigma.adapter.persistence.JooqPruefungsblockRepository
import sigma.domain.ActionOutcome
import sigma.domain.Aenderungsvorgang
import sigma.domain.BenutzerRolle
import sigma.domain.Bewertung
import sigma.domain.BewertungArt
import sigma.domain.BewertungEingetragen
import sigma.domain.PruefungsblockAbgeschlossen
import sigma.domain.PruefungsblockAngelegt
import sigma.domain.PruefungsblockBewertungen
import sigma.domain.PruefungsblockEvent
import sigma.domain.PruefungsblockId
import sigma.domain.PruefungsblockStammdaten
import sigma.ports.PruefungsblockRepository
import java.net.http.HttpResponse
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.util.concurrent.atomic.AtomicReference

/** What prepares the data. Nothing that a test checks has this Kennung. */
private val BY_HAND = Aenderungsvorgang(kennung("irichter"), BenutzerRolle.Pruefungsamt, "Test")

/**
 * The complete server for the tests of what the Pruefungsamt does after the Abschluss: single
 * Bewertungen (user story U15) and revoking it (user story U16).
 */
class KorrekturServer : AutoCloseable {
    val database = TestDatabase().withBenutzer()
    val clock = TestClock()
    private val read =
        InterruptedRepository(JooqPruefungsblockRepository(database.asApplication(), clock))
    private val server = startServer(database, clock = clock, repository = read)
    private val repository =
        JooqPruefungsblockRepository(database.asApplication(), Clock.systemUTC())

    override fun close() = server.close()

    /**
     * The Klausur with three Bewertungen, abgeschlossen. Its version is 5 then. Another
     * Pruefungsblock is abgeschlossen as well, and nothing of it may ever change.
     */
    fun restore() {
        execute(
            database.asMigration(),
            "TRUNCATE pruefungsblock_events, pruefungsblock, pruefungsblock_pruefer, " +
                "pruefungsblock_studiengang, bewertung, benutzer",
        )
        database.withBenutzer()
        write(PruefungsblockAngelegt(KLAUSUR), MUELLER, LEFEVRE, GROSS)
        write(PruefungsblockAbgeschlossen(3))
        val projekt = KLAUSUR.copy(beginn = LocalTime.of(13, 30), namen = listOf("Projekt"))
        write(
            PruefungsblockAngelegt(projekt),
            BewertungEingetragen(MUELLER.matrikelnummer, Bewertung.NOTE_5_0),
            PruefungsblockAbgeschlossen(1),
            id = PROJEKT_ID,
        )
    }

    /** Somebody else changes the Pruefungsblock. */
    fun write(
        vararg events: PruefungsblockEvent,
        id: PruefungsblockId = KLAUSUR_ID,
    ) {
        val outcome = repository.change(id, BY_HAND) { ActionOutcome.Accepted(events.toList()) }
        check(outcome is ActionOutcome.Accepted)
    }

    /** Somebody else is faster: runs [action] once, right after the server has read a state. */
    fun afterNextRead(action: () -> Unit) = read.afterNextRead.set(action)

    fun url() = server.url()

    fun client() = TestClient(url())

    fun loggedIn(kennung: String) = client().apply { check(login(kennung).statusCode() == 303) }

    fun sql(sql: String) = execute(database.asMigration(), sql)

    fun klausur(): PruefungsblockBewertungen = repository.find(KLAUSUR_ID)!!

    /** The valid Bewertungen of the Klausur by Matrikelnummer, for example `100001 1,3`. */
    fun valid(): List<String> =
        klausur()
            .bewertungen
            .map { (matrikelnummer, it) -> "${matrikelnummer.value} ${it.bewertung.notation}" }
            .sorted()

    /** The events of the Klausur after those of [restore], as the application reads them. */
    fun newEvents(): List<PruefungsblockEvent> =
        EventLog(DSL.using(database.asApplication(), SQLDialect.POSTGRES))
            .load(KLAUSUR_ID)
            .map { it.event }
            .drop(5)

    /** The derived table: Matrikelnummer, Bewertung, whether it is deleted, and its last event. */
    fun bewertungen(id: PruefungsblockId = KLAUSUR_ID): List<String> =
        rows(
            "SELECT matrikelnummer, bewertung, geloescht, letzte_event_nummer FROM bewertung " +
                "WHERE pruefungsblock_id = '$id' ORDER BY matrikelnummer",
        )

    /**
     * What the Eventlog says about the Korrekturen and revocations: the number, type, version and
     * time of each event, who has made it with which Rolle, and why.
     */
    fun korrekturen(): List<String> =
        rows(
            "SELECT nummer, typ, daten_version, zeitpunkt = '2026-12-23T08:00Z', kennung, rolle, " +
                "begruendung FROM pruefungsblock_events WHERE kennung <> 'irichter' ORDER BY id",
        )

    /** The number of Vorgaenge of the Korrekturen, and how many events these Vorgaenge have. */
    fun vorgaenge(): String {
        val own = "SELECT vorgang_id FROM pruefungsblock_events WHERE kennung <> 'irichter'"
        val query =
            "SELECT count(DISTINCT vorgang_id), count(*) FROM pruefungsblock_events " +
                "WHERE vorgang_id IN"
        return rows("$query ($own)").single()
    }

    /** Everything that a Korrektur could change. */
    fun data(): List<List<String>> =
        listOf(
            "pruefungsblock_events",
            "pruefungsblock",
            "pruefungsblock_pruefer",
            "pruefungsblock_studiengang",
            "bewertung",
        ).map { rows("SELECT t::text FROM $it t ORDER BY 1") }

    /** Fails if [action] changes anything. */
    fun <T> withoutChange(action: () -> T): T {
        val before = data()
        return action().also { assertThat(data()).isEqualTo(before) }
    }

    /** The values are separated by "|". */
    fun rows(query: String): List<String> =
        database.asApplication().connection.use { connection ->
            connection.createStatement().executeQuery(query).use {
                val columns = 1..it.metaData.columnCount
                generateSequence {
                    if (it.next()) columns.joinToString("|") { i -> "${it.getString(i)}" } else null
                }.toList()
            }
        }

    /** What the student sees about the Klausur on the own page, or `null`. */
    fun note(kennung: String): String? =
        tableRows(loggedIn(kennung).get("/noten").body())
            .find { "Analysis" in it }
            ?.substringAfterLast("|")

    companion object {
        val KLAUSUR_ID = pruefungsblockId(1)
        val PROJEKT_ID = pruefungsblockId(2)
        const val KLAUSUR_URL = "/pruefungsblock/00000000-0000-0000-0000-000000000001"

        /** The Pruefer is tfischer. */
        val KLAUSUR =
            PruefungsblockStammdaten(
                datum = LocalDate.of(2027, 2, 1),
                beginn = LocalTime.of(8, 0),
                namen = listOf("Analysis", "Mathematik 1"),
                pruefer = setOf(kennung("tfischer")),
                art = BewertungArt.BENOTET,
                studiengaenge = studiengangIds("AI-B"),
            )

        /** What [restore] has entered for the Klausur, by Matrikelnummer. */
        val MUELLER = BewertungEingetragen(matrikelnummer("100001"), Bewertung.NOTE_1_3)
        val LEFEVRE = BewertungEingetragen(matrikelnummer("100002"), Bewertung.NOTE_2_0)
        val GROSS = BewertungEingetragen(matrikelnummer("100005"), Bewertung.KRANK)

        /** The numbers of these events. */
        const val MUELLER_NUMMER = 2
        const val LEFEVRE_NUMMER = 3
        const val GROSS_NUMMER = 4

        const val WHY = "Punkte falsch addiert"
    }
}

/** Several requests can use it at the same time. */
private class InterruptedRepository(
    private val repository: PruefungsblockRepository,
) : PruefungsblockRepository by repository {
    val afterNextRead = AtomicReference<() -> Unit>()

    override fun find(id: PruefungsblockId): PruefungsblockBewertungen? =
        repository.find(id).also { afterNextRead.getAndSet(null)?.invoke() }
}

/** The form of a page about a Pruefungsblock, as a browser sends it. */
class TestForm(
    page: HttpResponse<String>,
) {
    private val html: String =
        checkNotNull(FORM.find(page.body())) { "The page has no form" }.value

    val action: String = checkNotNull(ACTION.find(html)).groupValues[1]

    /** The hidden fields with their values. */
    val hidden: Map<String, String> =
        HIDDEN.findAll(html).associate { it.groupValues[1] to unescapeHtml(it.groupValues[2]) }

    /** The text in the field for the Matrikelnummer, which only adding has. */
    val matrikelnummer: String
        get() = unescapeHtml(checkNotNull(MATRIKELNUMMER.find(html)).groupValues[1])

    /** The text in the field for the Begruendung. */
    val begruendung: String
        get() {
            val field = checkNotNull(TEXTAREA.find(html)) { "There is no Begründung" }
            return unescapeHtml(field.groupValues[1])
        }

    /** The values that the field for the Bewertung offers. */
    val offered: List<String>
        get() = OPTION.findAll(html).map { it.groupValues[1] }.toList()

    /** The chosen value. The first one is empty, a browser takes it if none is selected. */
    val chosen: String
        get() =
            SELECTED
                .find(html)
                ?.groupValues
                ?.get(1)
                .orEmpty()

    /** Sends the form with these [fields]. They replace hidden ones with the same name. */
    fun send(
        by: TestClient,
        vararg fields: Pair<String, String>,
    ): HttpResponse<String> = by.post(action, *(hidden + fields).toList().toTypedArray())

    private companion object {
        val FORM =
            Regex(
                "<form method=\"post\" action=\"/pruefungsblock/.*?</form>",
                RegexOption.DOT_MATCHES_ALL,
            )
        val ACTION = Regex("action=\"([^\"]*)\"")
        val HIDDEN = Regex("<input type=\"hidden\" name=\"([^\"]*)\" value=\"([^\"]*)\">")
        val MATRIKELNUMMER = Regex("<input id=\"matrikelnummer\"[^>]* value=\"([^\"]*)\"")
        val TEXTAREA =
            Regex(
                "<textarea id=\"begruendung\"[^>]*>(.*?)</textarea>",
                RegexOption.DOT_MATCHES_ALL,
            )
        val OPTION = Regex("<option value=\"([^\"]*)\"")
        val SELECTED = Regex("<option value=\"([^\"]*)\" selected>")
    }
}

/** The page has no form about a Pruefungsblock. */
fun assertNoForm(page: HttpResponse<String>) {
    assertThat(page.body()).doesNotContain("action=\"/pruefungsblock/", "<textarea", "Abbrechen")
}

/** The answer of the server is the same as for an address that does not exist. */
fun assertUnknownAddress(
    response: HttpResponse<String>,
    client: TestClient,
) {
    assertThat(response.statusCode()).isEqualTo(404)
    val unknown = client.get("/pruefungsblock/gibt-es-nicht")
    assertThat(withoutToken(response)).isEqualTo(withoutToken(unknown))
}

/** The token looks different in every response. */
private fun withoutToken(response: HttpResponse<String>) =
    response.body().replace(Regex("name=\"_csrf\" value=\"[^\"]+\""), "")
