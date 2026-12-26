package sigma.adapter.persistence

import org.jooq.DSLContext
import org.jooq.impl.DSL
import sigma.adapter.persistence.jooq.tables.records.EventsRecord
import sigma.adapter.persistence.jooq.tables.references.EVENTS
import sigma.domain.BenutzerRolle
import sigma.domain.Benutzerkennung
import sigma.domain.EventNr
import sigma.domain.PruefungsblockEvent
import sigma.domain.PruefungsblockId
import sigma.domain.Vorgang
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

/** The first number of the key that locks imports. */
private const val IMPORT_LOCK = 1

/** From 32768 parameters on, jOOQ would write the values into the SQL text, which gets logged. */
internal const val ROWS_PER_STATEMENT = 1000

/**
 * An event with all details of architecture, section 5.2.2. The [nr] counts within the events of
 * the [pruefungsblock].
 */
internal data class StoredEvent(
    val id: Long,
    val pruefungsblock: PruefungsblockId,
    val nr: EventNr,
    val zeitpunkt: Instant,
    val vorgang: Vorgang,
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
            .selectFrom(EVENTS)
            .where(EVENTS.PRUEFUNGSBLOCK_ID.eq(pruefungsblock.value))
            .orderBy(EVENTS.NR)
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
            .selectFrom(EVENTS)
            .where(EVENTS.PRUEFUNGSBLOCK_ID.eq(DSL.any(*ids.map { it.value }.toTypedArray())))
            .orderBy(EVENTS.PRUEFUNGSBLOCK_ID, EVENTS.NR)
            .fetch { record ->
                storedEvent(PruefungsblockId(checkNotNull(record.pruefungsblockId)), record)
            }.groupBy { it.pruefungsblock }

    /**
     * Adds the [events] with their numbers. All events of a Vorgang have the same [zeitpunkt] and
     * the same [vorgangId], also if they belong to several Pruefungsbloecke.
     */
    fun append(
        pruefungsblock: PruefungsblockId,
        zeitpunkt: Instant,
        vorgang: Vorgang,
        vorgangId: UUID,
        events: List<Pair<EventNr, PruefungsblockEvent>>,
    ) {
        val records =
            events.map { (nr, event) ->
                val json = toJson(event)
                EventsRecord().apply {
                    pruefungsblockId = pruefungsblock.value
                    this.nr = nr.value
                    typ = json.typ
                    version = json.version
                    this.zeitpunkt = zeitpunkt.atOffset(ZoneOffset.UTC)
                    kennung = vorgang.kennung.value
                    rolle = name(vorgang.rolle)
                    begruendung = vorgang.begruendung
                    this.vorgangId = vorgangId
                    daten = json.daten
                }
            }
        // Everything except the ID, which the database assigns.
        val fields = EVENTS.fields().filter { it != EVENTS.ID }
        records.chunked(ROWS_PER_STATEMENT).forEach { chunk ->
            db
                .insertInto(EVENTS, fields)
                .valuesOfRecords(
                    chunk.map {
                        it.into(*fields.toTypedArray())
                    },
                ).execute()
        }
    }

    private fun storedEvent(
        pruefungsblock: PruefungsblockId,
        record: EventsRecord,
    ): StoredEvent {
        val nr = EventNr(checkNotNull(record.nr))
        return withContext(pruefungsblock, nr) {
            StoredEvent(
                id = checkNotNull(record.id),
                pruefungsblock = pruefungsblock,
                nr = nr,
                zeitpunkt = checkNotNull(record.zeitpunkt).toInstant(),
                vorgang = vorgang(record),
                vorgangId = checkNotNull(record.vorgangId),
                event =
                    fromJson(
                        EventJson(
                            checkNotNull(record.typ),
                            checkNotNull(record.version),
                            checkNotNull(record.daten),
                        ),
                    ),
            )
        }
    }

    private fun vorgang(record: EventsRecord) =
        Vorgang(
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
