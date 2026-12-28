package sigma

import org.jooq.SQLDialect
import org.jooq.impl.DSL
import sigma.adapter.persistence.DerivedTables
import sigma.adapter.persistence.EventLog
import sigma.domain.PruefungsblockBewertungen
import sigma.domain.PruefungsblockId
import sigma.domain.evolve
import java.util.UUID

/**
 * Empties the derived tables and writes them again, for each Pruefungsblock from all of its events
 * at once. A test compares the result with what the application has written event by event.
 */
fun TestDatabase.recalculateDerivedTables() {
    execute(
        asMigration(),
        "TRUNCATE pruefungsblock, pruefungsblock_pruefer, pruefungsblock_studiengang, bewertung",
    )
    val db = DSL.using(asApplication(), SQLDialect.POSTGRES)
    val ids =
        db
            .fetch("SELECT DISTINCT pruefungsblock_id FROM pruefungsblock_events")
            .map { PruefungsblockId(it.get(0, UUID::class.java)) }
            .toSet()
    EventLog(db).loadMany(ids).forEach { (id, stored) ->
        val events = stored.map { it.nummer to it.event }
        val state =
            events.fold(null as PruefungsblockBewertungen?) { before, (nummer, event) ->
                evolve(before, event, nummer)
            }
        DerivedTables(db).update(id, checkNotNull(state), events)
    }
}
