package sigma.adapter.persistence

import org.jooq.SQLDialect
import org.jooq.impl.DSL
import sigma.domain.Outcome
import sigma.domain.Pruefung
import sigma.domain.PruefungAngelegt
import sigma.domain.PruefungEvent
import sigma.domain.PruefungId
import sigma.domain.Vorgang
import sigma.domain.evolve
import sigma.ports.PruefungRepository
import java.time.Clock
import java.time.temporal.ChronoUnit
import javax.sql.DataSource

class JooqPruefungRepository(
    dataSource: DataSource,
    private val clock: Clock,
) : PruefungRepository {
    private val db = DSL.using(dataSource, SQLDialect.POSTGRES)

    override fun find(id: PruefungId): Pruefung? = replay(id, EventLog(db).load(id))

    override fun change(
        id: PruefungId,
        vorgang: Vorgang,
        decide: (Pruefung?) -> Outcome<List<PruefungEvent>>,
    ): Outcome<Pruefung?> =
        db.transactionResult { transaction ->
            val db = transaction.dsl()
            val eventLog = EventLog(db)
            // A statement of its own, so that loading sees the changes of whoever had the lock.
            eventLog.lock(id)
            val old = eventLog.load(id)
            val before = replay(id, old)
            when (val outcome = decide(before)) {
                is Outcome.Rejected -> outcome
                is Outcome.Accepted -> {
                    val events = outcome.value
                    val firstNr = old.size + 1
                    val numbered = events.mapIndexed { index, event -> firstNr + index to event }
                    val after = numbered.fold(before) { state, (nr, e) -> next(id, state, nr, e) }
                    if (events.isNotEmpty()) {
                        // As precise as the database.
                        val now = clock.instant().truncatedTo(ChronoUnit.MICROS)
                        eventLog.append(id, firstNr, now, vorgang, events)
                        DerivedTables(db).update(id, after, numbered)
                    }
                    Outcome.Accepted(after)
                }
            }
        }

    private fun replay(
        id: PruefungId,
        events: List<StoredEvent>,
    ): Pruefung? =
        events.foldIndexed(null as Pruefung?) { index, state, stored ->
            check(stored.nr == index + 1) { "Pruefung $id: event ${index + 1} is missing" }
            next(id, state, stored.nr, stored.event)
        }

    private fun next(
        id: PruefungId,
        state: Pruefung?,
        nr: Int,
        event: PruefungEvent,
    ): Pruefung? =
        withContext(id, nr) {
            check(event !is PruefungAngelegt || event.id == id) { "It belongs to another Pruefung" }
            evolve(state, event, nr)
        }
}

/** Adds to errors which event is affected. */
internal fun <T> withContext(
    pruefung: PruefungId,
    nr: Int,
    action: () -> T,
): T =
    try {
        action()
    } catch (e: RuntimeException) {
        throw IllegalStateException("Pruefung $pruefung, event $nr: ${e.message}", e)
    }
