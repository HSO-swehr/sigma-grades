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
import sigma.domain.PruefungAbgeschlossen
import sigma.domain.PruefungAbschlussAufgehoben
import sigma.domain.PruefungAngelegt
import sigma.domain.PruefungEntfernt
import sigma.domain.PruefungEvent
import sigma.domain.PruefungId
import sigma.domain.PruefungStammdaten
import sigma.domain.PruefungStammdatenGeaendert
import sigma.domain.Pruefungsnummer
import sigma.domain.Semester
import sigma.domain.StudiengangId
import tools.jackson.databind.JsonNode
import tools.jackson.module.kotlin.jacksonMapperBuilder
import java.time.LocalDate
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
    PRUEFUNG_ANGELEGT_1("PruefungAngelegt", 1, PruefungAngelegtV1::class),
    PRUEFUNG_STAMMDATEN_GEAENDERT_1(
        "PruefungStammdatenGeaendert",
        1,
        PruefungStammdatenGeaendertV1::class,
    ),
    PRUEFUNG_ENTFERNT_1("PruefungEntfernt", 1, PruefungEntferntV1::class),
    BEWERTUNG_EINGETRAGEN_1("BewertungEingetragen", 1, BewertungEingetragenV1::class),
    BEWERTUNG_GEAENDERT_1("BewertungGeaendert", 1, BewertungGeaendertV1::class),
    BEWERTUNG_GELOESCHT_1("BewertungGeloescht", 1, BewertungGeloeschtV1::class),
    ABWEICHENDER_NAME_BESTAETIGT_1(
        "AbweichenderNameBestaetigt",
        1,
        AbweichenderNameBestaetigtV1::class,
    ),
    PRUEFUNG_ABGESCHLOSSEN_1("PruefungAbgeschlossen", 1, PruefungAbgeschlossenV1::class),
    PRUEFUNG_ABSCHLUSS_AUFGEHOBEN_1(
        "PruefungAbschlussAufgehoben",
        1,
        PruefungAbschlussAufgehobenV1::class,
    ),
}

/** An event as it is stored. */
internal class EventJson(
    val typ: String,
    val version: Int,
    val daten: JSONB,
)

private val mapper = jacksonMapperBuilder().build()

internal fun toJson(event: PruefungEvent): EventJson {
    val data = data(event)
    val format = EventFormat.entries.single { it.type == data::class }
    return EventJson(format.typ, format.version, JSONB.valueOf(mapper.writeValueAsString(data)))
}

/**
 * Reads an event from the stream of the [pruefung]. Most formats do not repeat the ID of the stream.
 *
 * Fails if the type or version is unknown, or if the data does not have exactly the expected format.
 * The message does not contain the data, because logs must not contain personal data.
 */
internal fun fromJson(
    pruefung: PruefungId,
    json: EventJson,
): PruefungEvent {
    val format =
        EventFormat.entries.find { it.typ == json.typ && it.version == json.version }
            ?: error("Unknown event ${json.typ} version ${json.version}")
    return try {
        val tree = mapper.readTree(json.daten.data())
        val data = mapper.treeToValue(tree, format.type.java)
        // Jackson converts some wrong types silently, for example numbers into texts.
        check(mapper.valueToTree<JsonNode>(data) == tree) { "The format differs" }
        event(pruefung, data)
    } catch (_: Exception) {
        // Without the cause, because its message can contain the data.
        error("Invalid data in event ${json.typ} version ${json.version}")
    }
}

/** The data of an event in its JSON format, independent of the classes in `domain`. */
internal sealed interface EventData

internal data class StammdatenV1(
    val datum: String,
    val name: String,
    val pruefer: List<String>,
    val art: String,
    val studiengaenge: List<String>,
)

internal data class PruefungAngelegtV1(
    val semester: String,
    val pruefungsnummer: String,
    val stammdaten: StammdatenV1,
) : EventData

internal data class PruefungStammdatenGeaendertV1(
    val alt: StammdatenV1,
    val neu: StammdatenV1,
) : EventData

internal data class PruefungEntferntV1(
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

internal data class PruefungAbgeschlossenV1(
    val anzahlBewertungen: Int,
) : EventData

internal class PruefungAbschlussAufgehobenV1 : EventData

private fun data(event: PruefungEvent): EventData =
    when (event) {
        is PruefungAngelegt -> {
            val id = event.stammdaten.id
            PruefungAngelegtV1(id.semester.toString(), id.nummer.value, data(event.stammdaten))
        }
        is PruefungStammdatenGeaendert ->
            PruefungStammdatenGeaendertV1(data(event.alt), data(event.neu))
        is PruefungEntfernt -> PruefungEntferntV1(data(event.stammdaten))
        is BewertungEingetragen ->
            BewertungEingetragenV1(event.matrikelnummer.value, name(event.bewertung))
        is BewertungGeaendert ->
            BewertungGeaendertV1(event.matrikelnummer.value, name(event.alt), name(event.neu))
        is BewertungGeloescht ->
            BewertungGeloeschtV1(event.matrikelnummer.value, name(event.bewertung))
        is AbweichenderNameBestaetigt ->
            AbweichenderNameBestaetigtV1(event.matrikelnummer.value, event.vorname, event.nachname)
        is PruefungAbgeschlossen -> PruefungAbgeschlossenV1(event.anzahlBewertungen)
        PruefungAbschlussAufgehoben -> PruefungAbschlussAufgehobenV1()
    }

private fun event(
    pruefung: PruefungId,
    data: EventData,
): PruefungEvent =
    when (data) {
        is PruefungAngelegtV1 ->
            PruefungAngelegt(
                stammdaten(pruefungId(data.semester, data.pruefungsnummer), data.stammdaten),
            )
        is PruefungStammdatenGeaendertV1 ->
            PruefungStammdatenGeaendert(
                stammdaten(pruefung, data.alt),
                stammdaten(pruefung, data.neu),
            )
        is PruefungEntferntV1 -> PruefungEntfernt(stammdaten(pruefung, data.stammdaten))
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
        is PruefungAbgeschlossenV1 -> PruefungAbgeschlossen(data.anzahlBewertungen)
        is PruefungAbschlussAufgehobenV1 -> PruefungAbschlussAufgehoben
    }

private fun data(stammdaten: PruefungStammdaten) =
    StammdatenV1(
        datum = stammdaten.datum.toString(),
        name = stammdaten.name,
        pruefer = stammdaten.pruefer.map { it.value }.sorted(),
        art = name(stammdaten.art),
        studiengaenge = stammdaten.studiengaenge.map { it.value }.sorted(),
    )

private fun stammdaten(
    id: PruefungId,
    data: StammdatenV1,
) = PruefungStammdaten(
    id = id,
    datum = LocalDate.parse(data.datum),
    name = data.name,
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

private fun <T> List<T>.distinctSet(): Set<T> =
    toSet().also { check(it.size == size) { "Duplicate value" } }

private fun pruefungId(
    semester: String,
    pruefungsnummer: String,
) = PruefungId(
    checkNotNull(Semester.of(semester)),
    exact(pruefungsnummer, Pruefungsnummer::of, Pruefungsnummer::value),
)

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
