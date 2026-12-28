package sigma.adapter.persistence

import org.jooq.DSLContext
import org.jooq.impl.DSL.excluded
import sigma.adapter.persistence.jooq.tables.records.BewertungRecord
import sigma.adapter.persistence.jooq.tables.records.PruefungsblockPrueferRecord
import sigma.adapter.persistence.jooq.tables.records.PruefungsblockRecord
import sigma.adapter.persistence.jooq.tables.records.PruefungsblockStudiengangRecord
import sigma.adapter.persistence.jooq.tables.references.BEWERTUNG
import sigma.adapter.persistence.jooq.tables.references.PRUEFUNGSBLOCK
import sigma.adapter.persistence.jooq.tables.references.PRUEFUNGSBLOCK_PRUEFER
import sigma.adapter.persistence.jooq.tables.references.PRUEFUNGSBLOCK_STUDIENGANG
import sigma.domain.AbweichenderNameBestaetigt
import sigma.domain.Bewertung
import sigma.domain.BewertungEingetragen
import sigma.domain.BewertungGeaendert
import sigma.domain.BewertungGeloescht
import sigma.domain.EventNummer
import sigma.domain.Matrikelnummer
import sigma.domain.PruefungsblockAbgeschlossen
import sigma.domain.PruefungsblockAbschlussAufgehoben
import sigma.domain.PruefungsblockAngelegt
import sigma.domain.PruefungsblockBewertungen
import sigma.domain.PruefungsblockEntfernt
import sigma.domain.PruefungsblockEvent
import sigma.domain.PruefungsblockId
import sigma.domain.PruefungsblockStammdatenGeaendert

/** Writes the tables with the current state, which can always be computed from the events. */
internal class DerivedTables(
    private val db: DSLContext,
) {
    /** The [events] with their numbers have led to the state [after]. */
    fun update(
        id: PruefungsblockId,
        after: PruefungsblockBewertungen,
        events: List<Pair<EventNummer, PruefungsblockEvent>>,
    ) {
        // A Pruefungsblock with a Bewertung cannot be removed, so the last table is not affected.
        deletePrueferAndStudiengaenge(id)
        if (after.entfernt) {
            db.deleteFrom(PRUEFUNGSBLOCK).where(PRUEFUNGSBLOCK.ID.eq(id.value)).execute()
            return
        }
        writePruefungsblock(id, after)
        writeBewertungen(id, events)
    }

    private fun deletePrueferAndStudiengaenge(id: PruefungsblockId) {
        db
            .deleteFrom(PRUEFUNGSBLOCK_PRUEFER)
            .where(PRUEFUNGSBLOCK_PRUEFER.PRUEFUNGSBLOCK_ID.eq(id.value))
            .execute()
        db
            .deleteFrom(PRUEFUNGSBLOCK_STUDIENGANG)
            .where(PRUEFUNGSBLOCK_STUDIENGANG.PRUEFUNGSBLOCK_ID.eq(id.value))
            .execute()
    }

    private fun writePruefungsblock(
        id: PruefungsblockId,
        pruefungsblock: PruefungsblockBewertungen,
    ) {
        val stammdaten = pruefungsblock.stammdaten
        db
            .insertInto(PRUEFUNGSBLOCK)
            .set(
                PruefungsblockRecord(
                    id = id.value,
                    datum = stammdaten.datum,
                    beginn = stammdaten.beginn,
                    namen = stammdaten.namen.toTypedArray(),
                    art = name(stammdaten.art),
                    abgeschlossen = pruefungsblock.abgeschlossen,
                    letzteEventNummer = pruefungsblock.letzteEventNummer.value,
                ),
            ).onConflict(PRUEFUNGSBLOCK.ID)
            .doUpdate()
            .setAllToExcluded()
            .execute()
        stammdaten.pruefer.forEach {
            db
                .insertInto(PRUEFUNGSBLOCK_PRUEFER)
                .set(PruefungsblockPrueferRecord(id.value, it.value))
                .execute()
        }
        stammdaten.studiengaenge.forEach {
            db
                .insertInto(PRUEFUNGSBLOCK_STUDIENGANG)
                .set(PruefungsblockStudiengangRecord(id.value, it.value))
                .execute()
        }
    }

    private fun writeBewertungen(
        id: PruefungsblockId,
        events: List<Pair<EventNummer, PruefungsblockEvent>>,
    ) {
        // Only the last event of a Matrikelnummer counts, the later entry replaces the earlier one.
        val records =
            events
                .mapNotNull { (nummer, event) -> bewertungRecord(id, nummer, event) }
                .associateBy { it.matrikelnummer }
                .values
        records.chunked(ROWS_PER_STATEMENT).forEach { chunk ->
            db
                .insertInto(BEWERTUNG, *BEWERTUNG.fields())
                .valuesOfRecords(chunk)
                .onConflict(BEWERTUNG.PRUEFUNGSBLOCK_ID, BEWERTUNG.MATRIKELNUMMER)
                .doUpdate()
                .set(BEWERTUNG.BEWERTUNG_, excluded(BEWERTUNG.BEWERTUNG_))
                .set(BEWERTUNG.GELOESCHT, excluded(BEWERTUNG.GELOESCHT))
                .set(BEWERTUNG.LETZTE_EVENT_NUMMER, excluded(BEWERTUNG.LETZTE_EVENT_NUMMER))
                .execute()
        }
    }

    private fun bewertungRecord(
        id: PruefungsblockId,
        nummer: EventNummer,
        event: PruefungsblockEvent,
    ): BewertungRecord? {
        fun record(
            matrikelnummer: Matrikelnummer,
            bewertung: Bewertung,
            geloescht: Boolean,
        ) = BewertungRecord(
            pruefungsblockId = id.value,
            matrikelnummer = matrikelnummer.value,
            bewertung = name(bewertung),
            geloescht = geloescht,
            letzteEventNummer = nummer.value,
        )
        return when (event) {
            is BewertungEingetragen ->
                record(event.matrikelnummer, event.bewertung, geloescht = false)
            is BewertungGeaendert -> record(event.matrikelnummer, event.neu, geloescht = false)
            is BewertungGeloescht -> record(event.matrikelnummer, event.bewertung, geloescht = true)
            is PruefungsblockAngelegt,
            is PruefungsblockStammdatenGeaendert,
            is PruefungsblockEntfernt,
            is AbweichenderNameBestaetigt,
            is PruefungsblockAbgeschlossen,
            PruefungsblockAbschlussAufgehoben,
            -> null
        }
    }
}
