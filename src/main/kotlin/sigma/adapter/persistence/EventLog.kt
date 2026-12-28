package sigma.adapter.persistence

import org.jooq.DSLContext
import org.jooq.impl.DSL
import sigma.adapter.persistence.jooq.tables.records.PruefungsblockEventsRecord
import sigma.adapter.persistence.jooq.tables.references.PRUEFUNGSBLOCK_EVENTS
import sigma.domain.Aenderungsvorgang
import sigma.domain.BenutzerRolle
import sigma.domain.Benutzerkennung
import sigma.domain.EventNummer
import sigma.domain.PruefungsblockEvent
import sigma.domain.PruefungsblockId
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

/** The first number of the key that locks imports. */
private const val IMPORT_LOCK = 1

/** From 32768 parameters on, jOOQ would write the values into the SQL text, which gets logged. */
internal const val ROWS_PER_STATEMENT = 1000

/**
 * An event with all details of architecture, section 5.2.2. The [nummer] counts within the events
 * of the [pruefungsblock].
 */
internal data class StoredEvent(
    val id: Long,
    val pruefungsblock: PruefungsblockId,
    val nummer: EventNummer,
    val zeitpunkt: Instant,
    val aenderungsvorgang: Aenderungsvorgang,
    val vorgangId: UUID,
    val event: PruefungsblockEvent,
)

/** The only code that accesses the table with the events. */
internal class EventLog(
    private val db: DSLContext,
) {
    /** Until the end of the transaction, nobody else can lock the same Pruefungsblock (ADR 7). */
    fun lock(pruefungsblock: PruefungsblockId) {
        db.fetch(
            "SELECT pg_advisory_xact_lock(hashtextextended(?, 0))",
            pruefungsblock.toString(),
        )
    }

    /**
     * All events of the Pruefungsblock in their order. Fails if one of them is unknown or invalid.
     */
    fun load(pruefungsblock: PruefungsblockId): List<StoredEvent> =
        db
            .selectFrom(PRUEFUNGSBLOCK_EVENTS)
            .where(PRUEFUNGSBLOCK_EVENTS.PRUEFUNGSBLOCK_ID.eq(pruefungsblock.value))
            .orderBy(PRUEFUNGSBLOCK_EVENTS.NUMMER)
            .fetch { storedEvent(pruefungsblock, it) }

    /**
     * Until the end of the transaction, nobody else can run an import. The key with two numbers
     * never meets the key of a Pruefungsblock, which is one number (ADR 5).
     */
    fun lockImports() {
        db.fetch("SELECT pg_advisory_xact_lock(?, 0)", IMPORT_LOCK)
    }

    /** The events of many Pruefungsbloecke with one statement, each list in its order. */
    fun loadMany(ids: Set<PruefungsblockId>): Map<PruefungsblockId, List<StoredEvent>> =
        db
            .selectFrom(PRUEFUNGSBLOCK_EVENTS)
            .where(
                PRUEFUNGSBLOCK_EVENTS.PRUEFUNGSBLOCK_ID.eq(
                    DSL.any(*ids.map { it.value }.toTypedArray()),
                ),
            ).orderBy(PRUEFUNGSBLOCK_EVENTS.PRUEFUNGSBLOCK_ID, PRUEFUNGSBLOCK_EVENTS.NUMMER)
            .fetch { record ->
                storedEvent(PruefungsblockId(checkNotNull(record.pruefungsblockId)), record)
            }.groupBy { it.pruefungsblock }

    /**
     * Adds the [events] with their numbers. All events of an Aenderungsvorgang have the same
     * [zeitpunkt] and the same [vorgangId], also if they belong to several Pruefungsbloecke.
     */
    fun append(
        pruefungsblock: PruefungsblockId,
        zeitpunkt: Instant,
        aenderungsvorgang: Aenderungsvorgang,
        vorgangId: UUID,
        events: List<Pair<EventNummer, PruefungsblockEvent>>,
    ) {
        val records =
            events.map { (nummer, event) ->
                val json = toJson(event)
                PruefungsblockEventsRecord().apply {
                    pruefungsblockId = pruefungsblock.value
                    this.nummer = nummer.value
                    typ = json.typ
                    datenVersion = json.version
                    this.zeitpunkt = zeitpunkt.atOffset(ZoneOffset.UTC)
                    kennung = aenderungsvorgang.kennung.value
                    rolle = name(aenderungsvorgang.rolle)
                    begruendung = aenderungsvorgang.begruendung
                    this.vorgangId = vorgangId
                    daten = json.daten
                }
            }
        // Everything except the ID, which the database assigns.
        val fields = PRUEFUNGSBLOCK_EVENTS.fields().filter { it != PRUEFUNGSBLOCK_EVENTS.ID }
        records.chunked(ROWS_PER_STATEMENT).forEach { chunk ->
            db
                .insertInto(PRUEFUNGSBLOCK_EVENTS, fields)
                .valuesOfRecords(
                    chunk.map {
                        it.into(*fields.toTypedArray())
                    },
                ).execute()
        }
    }

    private fun storedEvent(
        pruefungsblock: PruefungsblockId,
        record: PruefungsblockEventsRecord,
    ): StoredEvent {
        val nummer = EventNummer(checkNotNull(record.nummer))
        return withContext(pruefungsblock, nummer) {
            StoredEvent(
                id = checkNotNull(record.id),
                pruefungsblock = pruefungsblock,
                nummer = nummer,
                zeitpunkt = checkNotNull(record.zeitpunkt).toInstant(),
                aenderungsvorgang = aenderungsvorgang(record),
                vorgangId = checkNotNull(record.vorgangId),
                event =
                    fromJson(
                        EventJson(
                            checkNotNull(record.typ),
                            checkNotNull(record.datenVersion),
                            checkNotNull(record.daten),
                        ),
                    ),
            )
        }
    }

    private fun aenderungsvorgang(record: PruefungsblockEventsRecord) =
        Aenderungsvorgang(
            kennung =
                exact(
                    checkNotNull(record.kennung),
                    Benutzerkennung::of,
                    Benutzerkennung::value,
                ),
            rolle =
                when (record.rolle) {
                    PRUEFER -> BenutzerRolle.Pruefer
                    PRUEFUNGSAMT -> BenutzerRolle.Pruefungsamt
                    else -> error("Unknown Rolle")
                },
            begruendung = checkNotNull(record.begruendung),
        )

    private fun name(rolle: BenutzerRolle) =
        when (rolle) {
            is BenutzerRolle.Student -> error("Students cannot change a Pruefungsblock")
            BenutzerRolle.Pruefer -> PRUEFER
            BenutzerRolle.Pruefungsamt -> PRUEFUNGSAMT
        }
}
