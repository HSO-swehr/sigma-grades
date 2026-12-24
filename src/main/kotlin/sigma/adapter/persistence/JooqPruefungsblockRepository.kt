package sigma.adapter.persistence

import org.jooq.SQLDialect
import org.jooq.impl.DSL
import sigma.adapter.persistence.jooq.tables.references.PRUEFUNGSBLOCK
import sigma.adapter.persistence.jooq.tables.references.PRUEFUNGSBLOCK_PRUEFER
import sigma.domain.ActionOutcome
import sigma.domain.Benutzerkennung
import sigma.domain.EventNr
import sigma.domain.PruefungsblockBewertungen
import sigma.domain.PruefungsblockEvent
import sigma.domain.PruefungsblockId
import sigma.domain.Semester
import sigma.domain.Vorgang
import sigma.domain.evolve
import sigma.ports.PruefungsblockRepository
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit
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
        vorgang: Vorgang,
        decide: (PruefungsblockBewertungen?) -> ActionOutcome<List<PruefungsblockEvent>>,
    ): ActionOutcome<PruefungsblockBewertungen> =
        db.transactionResult { transaction ->
            val db = transaction.dsl()
            val eventLog = EventLog(db)
            // A statement of its own, so that loading sees the changes of whoever had the lock.
            eventLog.lock(id)
            val old = eventLog.load(id)
            val before = replay(id, old)
            when (val outcome = decide(before)) {
                is ActionOutcome.Rejected -> outcome
                is ActionOutcome.Accepted -> {
                    val events = outcome.value
                    val firstNr = old.size + 1
                    val numbered =
                        events.mapIndexed { index, event -> EventNr(firstNr + index) to event }
                    val after = numbered.fold(before) { state, (nr, e) -> next(id, state, nr, e) }
                    checkNotNull(after) { "Pruefungsblock $id: there is no event" }
                    if (events.isNotEmpty()) {
                        // As precise as the database.
                        val now = clock.instant().truncatedTo(ChronoUnit.MICROS)
                        eventLog.append(id, now, vorgang, numbered)
                        DerivedTables(db).update(id, after, numbered)
                    }
                    ActionOutcome.Accepted(after)
                }
            }
        }

    override fun findSame(
        semester: Semester,
        datum: LocalDate,
        beginn: LocalTime,
        pruefer: Set<Benutzerkennung>,
    ): PruefungsblockId? =
        db
            .select(PRUEFUNGSBLOCK.ID, PRUEFUNGSBLOCK_PRUEFER.KENNUNG)
            .from(PRUEFUNGSBLOCK)
            .leftJoin(PRUEFUNGSBLOCK_PRUEFER)
            .on(PRUEFUNGSBLOCK_PRUEFER.PRUEFUNGSBLOCK_ID.eq(PRUEFUNGSBLOCK.ID))
            .where(PRUEFUNGSBLOCK.SEMESTER.eq(semester.toString()))
            .and(PRUEFUNGSBLOCK.DATUM.eq(datum))
            .and(PRUEFUNGSBLOCK.BEGINN.eq(beginn))
            .fetchGroups(PRUEFUNGSBLOCK.ID, PRUEFUNGSBLOCK_PRUEFER.KENNUNG)
            // The group of a Pruefungsblock without Pruefer contains one `null`.
            .filterValues { kennungen -> kennungen.filterNotNull().toSet() == pruefer.values() }
            .keys
            .filterNotNull()
            // Always the same one if there are several.
            .minOrNull()
            ?.let(::PruefungsblockId)

    private fun Set<Benutzerkennung>.values(): Set<String> = map { it.value }.toSet()

    private fun replay(
        id: PruefungsblockId,
        events: List<StoredEvent>,
    ): PruefungsblockBewertungen? =
        events.foldIndexed(null as PruefungsblockBewertungen?) { index, state, stored ->
            check(stored.nr == EventNr(index + 1)) {
                "Pruefungsblock $id: event ${index + 1} is missing"
            }
            next(id, state, stored.nr, stored.event)
        }

    private fun next(
        id: PruefungsblockId,
        state: PruefungsblockBewertungen?,
        nr: EventNr,
        event: PruefungsblockEvent,
    ): PruefungsblockBewertungen = withContext(id, nr) { evolve(state, event, nr) }
}

/** Adds to errors which event is affected. */
internal fun <T> withContext(
    pruefungsblock: PruefungsblockId,
    nr: EventNr,
    action: () -> T,
): T =
    try {
        action()
    } catch (e: RuntimeException) {
        throw IllegalStateException("Pruefungsblock $pruefungsblock, event $nr: ${e.message}", e)
    }
