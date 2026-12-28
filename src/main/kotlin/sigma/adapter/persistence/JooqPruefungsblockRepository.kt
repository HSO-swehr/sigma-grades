package sigma.adapter.persistence

import org.jooq.DSLContext
import org.jooq.SQLDialect
import org.jooq.impl.DSL
import sigma.adapter.persistence.jooq.tables.references.PRUEFUNGSBLOCK
import sigma.domain.ActionOutcome
import sigma.domain.Aenderungsvorgang
import sigma.domain.EventNummer
import sigma.domain.PruefungsblockBewertungen
import sigma.domain.PruefungsblockEvent
import sigma.domain.PruefungsblockId
import sigma.domain.PruefungsblockKey
import sigma.domain.PruefungsblockScope
import sigma.domain.evolve
import sigma.ports.KatalogReader
import sigma.ports.PruefungsblockRepository
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.util.UUID
import javax.sql.DataSource

class JooqPruefungsblockRepository(
    dataSource: DataSource,
    private val clock: Clock,
) : PruefungsblockRepository {
    private val db = DSL.using(dataSource, SQLDialect.POSTGRES)

    override fun find(id: PruefungsblockId): PruefungsblockBewertungen? =
        replay(id, EventLog(db).load(id))?.takeUnless { it.entfernt }

    override fun change(
        id: PruefungsblockId,
        aenderungsvorgang: Aenderungsvorgang,
        decide: (PruefungsblockBewertungen?) -> ActionOutcome<List<PruefungsblockEvent>>,
    ): ActionOutcome<PruefungsblockBewertungen> =
        db.transactionResult { transaction ->
            val db = transaction.dsl()
            val eventLog = EventLog(db)
            // A statement of its own, so that loading sees the changes of whoever had the lock.
            eventLog.lock(id)
            val before = replay(id, eventLog.load(id))
            when (val outcome = decide(before)) {
                is ActionOutcome.Rejected -> outcome
                is ActionOutcome.Accepted -> {
                    val after =
                        VorgangWriter(
                            db,
                            aenderungsvorgang,
                        ).write(id, before, outcome.value)
                    ActionOutcome.Accepted(
                        checkNotNull(after) { "Pruefungsblock $id: there is no event" },
                    )
                }
            }
        }

    override fun reader(scope: PruefungsblockScope.All): KatalogReader =
        object : KatalogReader {
            override fun load(ids: Set<PruefungsblockId>) = states(EventLog(db).loadMany(ids))

            override fun withDatum(daten: Set<LocalDate>) = keys(db, daten)

            override fun count() = db.fetchCount(PRUEFUNGSBLOCK)
        }

    override fun changeMany(
        aenderungsvorgang: Aenderungsvorgang,
        scope: PruefungsblockScope.All,
        ids: Set<PruefungsblockId>,
        decide: (KatalogReader) -> Map<PruefungsblockId, List<PruefungsblockEvent>>,
    ) {
        db.transaction { transaction ->
            val db = transaction.dsl()
            val eventLog = EventLog(db)
            // Only this function locks more than one Pruefungsblock, and never two calls at the
            // same time. So no two transactions can wait for each other.
            eventLog.lockImports()
            // One statement each, so that the database takes the locks in exactly this order.
            ids.sortedBy { "$it" }.forEach(eventLog::lock)
            val before = states(eventLog.loadMany(ids))
            val events = decide(LockedKatalog(db, ids, before))
            val writer = VorgangWriter(db, aenderungsvorgang)
            events.forEach { (id, new) ->
                check(id in ids) { "Pruefungsblock $id is not locked" }
                if (new.isNotEmpty()) writer.write(id, before[id], new)
            }
        }
    }

    override fun findSame(
        datum: LocalDate,
        beginn: LocalTime,
        namen: Set<String>,
    ): PruefungsblockId? =
        db
            .select(PRUEFUNGSBLOCK.ID, PRUEFUNGSBLOCK.NAMEN)
            .from(PRUEFUNGSBLOCK)
            .where(PRUEFUNGSBLOCK.DATUM.eq(datum))
            .and(PRUEFUNGSBLOCK.BEGINN.eq(beginn))
            .fetch()
            // Compared here, so that no collation of the database decides which names are equal.
            .filter { it[PRUEFUNGSBLOCK.NAMEN].orEmpty().toSet() == namen }
            .mapNotNull { it[PRUEFUNGSBLOCK.ID] }
            // Always the same one if there are several.
            .minOrNull()
            ?.let(::PruefungsblockId)

    /** What an import sees while it holds the locks of the Pruefungsbloecke [locked]. */
    private inner class LockedKatalog(
        private val db: DSLContext,
        private val locked: Set<PruefungsblockId>,
        private val states: Map<PruefungsblockId, PruefungsblockBewertungen>,
    ) : KatalogReader {
        override fun load(
            ids: Set<PruefungsblockId>,
        ): Map<PruefungsblockId, PruefungsblockBewertungen> {
            check(locked.containsAll(ids)) { "A Pruefungsblock is not locked" }
            return states.filterKeys { it in ids }
        }

        override fun withDatum(daten: Set<LocalDate>) = keys(db, daten)

        override fun count() = db.fetchCount(PRUEFUNGSBLOCK)
    }

    /** Writes the events of one Aenderungsvorgang, which all get one time and one Vorgangs-ID. */
    private inner class VorgangWriter(
        db: DSLContext,
        private val aenderungsvorgang: Aenderungsvorgang,
    ) {
        private val eventLog = EventLog(db)
        private val derivedTables = DerivedTables(db)

        // As precise as the database.
        private val now = clock.instant().truncatedTo(ChronoUnit.MICROS)
        private val vorgangId = UUID.randomUUID()

        /**
         * Adds the [events] to those that have led to the state [before], and returns the new
         * state. It is `null` if the Pruefungsblock has no events and gets none.
         */
        fun write(
            id: PruefungsblockId,
            before: PruefungsblockBewertungen?,
            events: List<PruefungsblockEvent>,
        ): PruefungsblockBewertungen? {
            val firstNr = (before?.letzteEventNummer?.value ?: 0) + 1
            val numbered =
                events.mapIndexed {
                    index,
                    event,
                    ->
                    EventNummer(firstNr + index) to event
                }
            val after = numbered.fold(before) { state, (nummer, e) -> next(id, state, nummer, e) }
            if (after != null && numbered.isNotEmpty()) {
                eventLog.append(id, now, aenderungsvorgang, vorgangId, numbered)
                derivedTables.update(id, after, numbered)
            }
            return after
        }
    }

    /** Every Pruefungsblock with events has a state. */
    private fun states(
        events: Map<PruefungsblockId, List<StoredEvent>>,
    ): Map<PruefungsblockId, PruefungsblockBewertungen> =
        events.mapValues { (id, stored) -> checkNotNull(replay(id, stored)) }

    private fun keys(
        db: DSLContext,
        daten: Set<LocalDate>,
    ): Map<PruefungsblockId, PruefungsblockKey> =
        db
            .select(
                PRUEFUNGSBLOCK.ID,
                PRUEFUNGSBLOCK.DATUM,
                PRUEFUNGSBLOCK.BEGINN,
                PRUEFUNGSBLOCK.NAMEN,
            ).from(PRUEFUNGSBLOCK)
            .where(PRUEFUNGSBLOCK.DATUM.eq(DSL.any(*daten.toTypedArray())))
            .fetch()
            .associate {
                PruefungsblockId(checkNotNull(it[PRUEFUNGSBLOCK.ID])) to
                    PruefungsblockKey(
                        datum = checkNotNull(it[PRUEFUNGSBLOCK.DATUM]),
                        beginn = checkNotNull(it[PRUEFUNGSBLOCK.BEGINN]),
                        namen =
                            checkNotNull(
                                it[PRUEFUNGSBLOCK.NAMEN],
                            ).map { checkNotNull(it) }.toSet(),
                    )
            }

    private fun replay(
        id: PruefungsblockId,
        events: List<StoredEvent>,
    ): PruefungsblockBewertungen? =
        events.foldIndexed(null as PruefungsblockBewertungen?) { index, state, stored ->
            check(stored.nummer == EventNummer(index + 1)) {
                "Pruefungsblock $id: event ${index + 1} is missing"
            }
            next(id, state, stored.nummer, stored.event)
        }

    private fun next(
        id: PruefungsblockId,
        state: PruefungsblockBewertungen?,
        nummer: EventNummer,
        event: PruefungsblockEvent,
    ): PruefungsblockBewertungen = withContext(id, nummer) { evolve(state, event, nummer) }
}

/** Adds to errors which event is affected. */
internal fun <T> withContext(
    pruefungsblock: PruefungsblockId,
    nummer: EventNummer,
    action: () -> T,
): T =
    try {
        action()
    } catch (e: RuntimeException) {
        throw IllegalStateException(
            "Pruefungsblock $pruefungsblock, event $nummer: ${e.message}",
            e,
        )
    }
