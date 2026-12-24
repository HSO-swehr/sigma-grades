package sigma.adapter.persistence

import org.jooq.JSONB
import sigma.domain.AbweichenderNameBestaetigt
import sigma.domain.Benutzerkennung
import sigma.domain.Bewertung
import sigma.domain.BewertungArt
import sigma.domain.BewertungEingetragen
import sigma.domain.BewertungGeaendert
import sigma.domain.BewertungGeloescht
import sigma.domain.Matrikelnummer
import sigma.domain.PruefungsblockAbgeschlossen
import sigma.domain.PruefungsblockAbschlussAufgehoben
import sigma.domain.PruefungsblockAngelegt
import sigma.domain.PruefungsblockEntfernt
import sigma.domain.PruefungsblockEvent
import sigma.domain.PruefungsblockStammdaten
import sigma.domain.PruefungsblockStammdatenGeaendert
import sigma.domain.Semester
import sigma.domain.StudiengangId
import tools.jackson.databind.JsonNode
import tools.jackson.module.kotlin.jacksonMapperBuilder
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.reflect.KClass

/**
 * All types of events and the versions of their JSON format, which must stay readable forever. If a
 * format changes, it gets a new entry with a new class, and only the new one is written from then on.
 *
 * Every entry needs an example in src/test/resources/events and a line in deploy/RELEASES.md.
 */
internal enum class EventFormat(
    val typ: String,
    val version: Int,
    val type: KClass<out EventData>,
) {
    PRUEFUNGSBLOCK_ANGELEGT_1("PruefungsblockAngelegt", 1, PruefungsblockAngelegtV1::class),
    PRUEFUNGSBLOCK_STAMMDATEN_GEAENDERT_1(
        "PruefungsblockStammdatenGeaendert",
        1,
        PruefungsblockStammdatenGeaendertV1::class,
    ),
    PRUEFUNGSBLOCK_ENTFERNT_1("PruefungsblockEntfernt", 1, PruefungsblockEntferntV1::class),
    BEWERTUNG_EINGETRAGEN_1("BewertungEingetragen", 1, BewertungEingetragenV1::class),
    BEWERTUNG_GEAENDERT_1("BewertungGeaendert", 1, BewertungGeaendertV1::class),
    BEWERTUNG_GELOESCHT_1("BewertungGeloescht", 1, BewertungGeloeschtV1::class),
    ABWEICHENDER_NAME_BESTAETIGT_1(
        "AbweichenderNameBestaetigt",
        1,
        AbweichenderNameBestaetigtV1::class,
    ),
    PRUEFUNGSBLOCK_ABGESCHLOSSEN_1(
        "PruefungsblockAbgeschlossen",
        1,
        PruefungsblockAbgeschlossenV1::class,
    ),
    PRUEFUNGSBLOCK_ABSCHLUSS_AUFGEHOBEN_1(
        "PruefungsblockAbschlussAufgehoben",
        1,
        PruefungsblockAbschlussAufgehobenV1::class,
    ),
}

/** An event as it is stored. */
internal class EventJson(
    val typ: String,
    val version: Int,
    val daten: JSONB,
)

private val mapper = jacksonMapperBuilder().build()

/** The notation of the Beginn. Reading is stricter, see [exact]. */
private val HOURS_AND_MINUTES = DateTimeFormatter.ofPattern("HH:mm")

internal fun toJson(event: PruefungsblockEvent): EventJson {
    val data = data(event)
    val format = EventFormat.entries.single { it.type == data::class }
    return EventJson(format.typ, format.version, JSONB.valueOf(mapper.writeValueAsString(data)))
}

/**
 * Reads an event. No format contains the ID of its Pruefungsblock, which is a column of the table.
 *
 * Fails if the type or version is unknown, or if the data does not have exactly the expected format.
 * The message does not contain the data, because logs must not contain personal data.
 */
internal fun fromJson(json: EventJson): PruefungsblockEvent {
    val format =
        EventFormat.entries.find { it.typ == json.typ && it.version == json.version }
            ?: error("Unknown event ${json.typ} version ${json.version}")
    return try {
        val tree = mapper.readTree(json.daten.data())
        val data = mapper.treeToValue(tree, format.type.java)
        // Jackson converts some wrong types silently, for example numbers into texts.
        check(mapper.valueToTree<JsonNode>(data) == tree) { "The format differs" }
        event(data)
    } catch (_: Exception) {
        // Without the cause, because its message can contain the data.
        error("Invalid data in event ${json.typ} version ${json.version}")
    }
}

/** The data of an event in its JSON format, independent of the classes in `domain`. */
internal sealed interface EventData

internal data class StammdatenV1(
    val semester: String,
    val datum: String,
    /** Hours and minutes, for example `08:00`. */
    val beginn: String,
    val namen: List<String>,
    val pruefer: List<String>,
    val art: String,
    val studiengaenge: List<String>,
)

internal data class PruefungsblockAngelegtV1(
    val stammdaten: StammdatenV1,
) : EventData

internal data class PruefungsblockStammdatenGeaendertV1(
    val alt: StammdatenV1,
    val neu: StammdatenV1,
) : EventData

internal data class PruefungsblockEntferntV1(
    val stammdaten: StammdatenV1,
) : EventData

internal data class BewertungEingetragenV1(
    val matrikelnummer: String,
    val bewertung: String,
) : EventData

internal data class BewertungGeaendertV1(
    val matrikelnummer: String,
    val alt: String,
    val neu: String,
) : EventData

internal data class BewertungGeloeschtV1(
    val matrikelnummer: String,
    val bewertung: String,
) : EventData

internal data class AbweichenderNameBestaetigtV1(
    val matrikelnummer: String,
    val vorname: String,
    val nachname: String,
) : EventData

internal data class PruefungsblockAbgeschlossenV1(
    val anzahlBewertungen: Int,
) : EventData

internal class PruefungsblockAbschlussAufgehobenV1 : EventData

private fun data(event: PruefungsblockEvent): EventData =
    when (event) {
        is PruefungsblockAngelegt -> PruefungsblockAngelegtV1(data(event.stammdaten))
        is PruefungsblockStammdatenGeaendert ->
            PruefungsblockStammdatenGeaendertV1(data(event.alt), data(event.neu))
        is PruefungsblockEntfernt -> PruefungsblockEntferntV1(data(event.stammdaten))
        is BewertungEingetragen ->
            BewertungEingetragenV1(event.matrikelnummer.value, name(event.bewertung))
        is BewertungGeaendert ->
            BewertungGeaendertV1(event.matrikelnummer.value, name(event.alt), name(event.neu))
        is BewertungGeloescht ->
            BewertungGeloeschtV1(event.matrikelnummer.value, name(event.bewertung))
        is AbweichenderNameBestaetigt ->
            AbweichenderNameBestaetigtV1(event.matrikelnummer.value, event.vorname, event.nachname)
        is PruefungsblockAbgeschlossen -> PruefungsblockAbgeschlossenV1(event.anzahlBewertungen)
        PruefungsblockAbschlussAufgehoben -> PruefungsblockAbschlussAufgehobenV1()
    }

private fun event(data: EventData): PruefungsblockEvent =
    when (data) {
        is PruefungsblockAngelegtV1 -> PruefungsblockAngelegt(stammdaten(data.stammdaten))
        is PruefungsblockStammdatenGeaendertV1 ->
            PruefungsblockStammdatenGeaendert(stammdaten(data.alt), stammdaten(data.neu))
        is PruefungsblockEntferntV1 -> PruefungsblockEntfernt(stammdaten(data.stammdaten))
        is BewertungEingetragenV1 ->
            BewertungEingetragen(matrikelnummer(data.matrikelnummer), bewertung(data.bewertung))
        is BewertungGeaendertV1 ->
            BewertungGeaendert(
                matrikelnummer(data.matrikelnummer),
                bewertung(data.alt),
                bewertung(data.neu),
            )
        is BewertungGeloeschtV1 ->
            BewertungGeloescht(matrikelnummer(data.matrikelnummer), bewertung(data.bewertung))
        is AbweichenderNameBestaetigtV1 ->
            AbweichenderNameBestaetigt(
                matrikelnummer(data.matrikelnummer),
                data.vorname,
                data.nachname,
            )
        is PruefungsblockAbgeschlossenV1 -> PruefungsblockAbgeschlossen(data.anzahlBewertungen)
        is PruefungsblockAbschlussAufgehobenV1 -> PruefungsblockAbschlussAufgehoben
    }

private fun data(stammdaten: PruefungsblockStammdaten) =
    StammdatenV1(
        semester = stammdaten.semester.toString(),
        datum = stammdaten.datum.toString(),
        beginn = beginn(stammdaten.beginn),
        namen = stammdaten.namen,
        pruefer = stammdaten.pruefer.map { it.value }.sorted(),
        art = name(stammdaten.art),
        studiengaenge = stammdaten.studiengaenge.map { it.value }.sorted(),
    )

/** The type itself rejects an empty list of names, blank names and duplicates. */
private fun stammdaten(data: StammdatenV1) =
    PruefungsblockStammdaten(
        semester = exact(data.semester, Semester::of, Semester::toString),
        datum = LocalDate.parse(data.datum),
        beginn = exact(data.beginn, { LocalTime.parse(it) }, ::beginn),
        namen = data.namen,
        pruefer =
            data.pruefer
                .map { exact(it, Benutzerkennung::of, Benutzerkennung::value) }
                .distinctSet(),
        art = ARTEN.getValue(data.art),
        studiengaenge =
            data.studiengaenge
                .map { exact(it, StudiengangId::of, StudiengangId::value) }
                .distinctSet(),
    )

private fun beginn(time: LocalTime): String = time.format(HOURS_AND_MINUTES)

private fun <T> List<T>.distinctSet(): Set<T> =
    toSet().also { check(it.size == size) { "Duplicate value" } }

private fun matrikelnummer(text: String) = exact(text, Matrikelnummer::of, Matrikelnummer::value)

/** Stored values already have the uniform notation, a different one means that they are damaged. */
internal fun <T : Any> exact(
    text: String,
    parse: (String) -> T?,
    value: (T) -> String,
): T =
    checkNotNull(parse(text)) { "Invalid value" }
        .also { check(value(it) == text) { "Different notation" } }

private fun bewertung(name: String): Bewertung = BEWERTUNGEN.getValue(name)

/** The names in the events and in the derived tables. They must never change. */
internal fun name(bewertung: Bewertung): String =
    when (bewertung) {
        Bewertung.NOTE_1_0 -> "1,0"
        Bewertung.NOTE_1_3 -> "1,3"
        Bewertung.NOTE_1_7 -> "1,7"
        Bewertung.NOTE_2_0 -> "2,0"
        Bewertung.NOTE_2_3 -> "2,3"
        Bewertung.NOTE_2_7 -> "2,7"
        Bewertung.NOTE_3_0 -> "3,0"
        Bewertung.NOTE_3_3 -> "3,3"
        Bewertung.NOTE_3_7 -> "3,7"
        Bewertung.NOTE_4_0 -> "4,0"
        Bewertung.NOTE_4_3 -> "4,3"
        Bewertung.NOTE_4_7 -> "4,7"
        Bewertung.NOTE_5_0 -> "5,0"
        Bewertung.BESTANDEN -> "bestanden"
        Bewertung.NICHT_BESTANDEN -> "nicht bestanden"
        Bewertung.KRANK -> "krank"
        Bewertung.FEHLT -> "fehlt"
        Bewertung.TAEUSCHUNG -> "taeuschung"
    }

internal fun name(art: BewertungArt): String =
    when (art) {
        BewertungArt.BENOTET -> "benotet"
        BewertungArt.UNBENOTET -> "unbenotet"
    }

private val BEWERTUNGEN = Bewertung.entries.associateBy(::name)
private val ARTEN = BewertungArt.entries.associateBy(::name)
