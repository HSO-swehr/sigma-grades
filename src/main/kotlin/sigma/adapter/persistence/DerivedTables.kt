package sigma.adapter.persistence

import org.jooq.DSLContext
import org.jooq.impl.DSL.excluded
import sigma.adapter.persistence.jooq.tables.records.BewertungRecord
import sigma.adapter.persistence.jooq.tables.records.PruefungPrueferRecord
import sigma.adapter.persistence.jooq.tables.records.PruefungRecord
import sigma.adapter.persistence.jooq.tables.records.PruefungStudiengangRecord
import sigma.adapter.persistence.jooq.tables.references.BEWERTUNG
import sigma.adapter.persistence.jooq.tables.references.PRUEFUNG
import sigma.adapter.persistence.jooq.tables.references.PRUEFUNG_PRUEFER
import sigma.adapter.persistence.jooq.tables.references.PRUEFUNG_STUDIENGANG
import sigma.domain.AbweichenderNameBestaetigt
import sigma.domain.Bewertung
import sigma.domain.BewertungEingetragen
import sigma.domain.BewertungGeaendert
import sigma.domain.BewertungGeloescht
import sigma.domain.EventNr
import sigma.domain.Matrikelnummer
import sigma.domain.PruefungAbgeschlossen
import sigma.domain.PruefungAbschlussAufgehoben
import sigma.domain.PruefungAngelegt
import sigma.domain.PruefungBewertungen
import sigma.domain.PruefungEntfernt
import sigma.domain.PruefungEvent
import sigma.domain.PruefungId
import sigma.domain.PruefungStammdatenGeaendert

/** Writes the tables with the current state, which can always be computed from the events. */
internal class DerivedTables(
    private val db: DSLContext,
) {
    /** The [events] with their numbers have led to the state [after]. */
    fun update(
        id: PruefungId,
        after: PruefungBewertungen?,
        events: List<Pair<EventNr, PruefungEvent>>,
    ) {
        // A Pruefung with a Bewertung cannot be removed, so the last table is not affected.
        deletePrueferAndStudiengaenge(id)
        if (after == null) {
            db
                .deleteFrom(PRUEFUNG)
                .where(PRUEFUNG.SEMESTER.eq(id.semester.toString()))
                .and(PRUEFUNG.PRUEFUNGSNUMMER.eq(id.nummer.value))
                .execute()
            return
        }
        writePruefung(after)
        writeBewertungen(id, events)
    }

    private fun deletePrueferAndStudiengaenge(id: PruefungId) {
        db
            .deleteFrom(PRUEFUNG_PRUEFER)
            .where(PRUEFUNG_PRUEFER.SEMESTER.eq(id.semester.toString()))
            .and(PRUEFUNG_PRUEFER.PRUEFUNGSNUMMER.eq(id.nummer.value))
            .execute()
        db
            .deleteFrom(PRUEFUNG_STUDIENGANG)
            .where(PRUEFUNG_STUDIENGANG.SEMESTER.eq(id.semester.toString()))
            .and(PRUEFUNG_STUDIENGANG.PRUEFUNGSNUMMER.eq(id.nummer.value))
            .execute()
    }

    private fun writePruefung(pruefung: PruefungBewertungen) {
        val semester = pruefung.id.semester.toString()
        val nummer = pruefung.id.nummer.value
        val stammdaten = pruefung.stammdaten
        db
            .insertInto(PRUEFUNG)
            .set(
                PruefungRecord(
                    semester = semester,
                    pruefungsnummer = nummer,
                    datum = stammdaten.datum,
                    name = stammdaten.name,
                    art = name(stammdaten.art),
                    abgeschlossen = pruefung.abgeschlossen,
                    version = pruefung.version.value,
                ),
            ).onConflict(PRUEFUNG.SEMESTER, PRUEFUNG.PRUEFUNGSNUMMER)
            .doUpdate()
            .setAllToExcluded()
            .execute()
        stammdaten.pruefer.forEach {
            db
                .insertInto(PRUEFUNG_PRUEFER)
                .set(PruefungPrueferRecord(semester, nummer, it.value))
                .execute()
        }
        stammdaten.studiengaenge.forEach {
            db
                .insertInto(PRUEFUNG_STUDIENGANG)
                .set(PruefungStudiengangRecord(semester, nummer, it.value))
                .execute()
        }
    }

    private fun writeBewertungen(
        id: PruefungId,
        events: List<Pair<EventNr, PruefungEvent>>,
    ) {
        // Only the last event of a Matrikelnummer counts, the later entry replaces the earlier one.
        val records =
            events
                .mapNotNull { (nr, event) -> bewertungRecord(id, nr, event) }
                .associateBy { it.matrikelnummer }
                .values
        records.chunked(ROWS_PER_STATEMENT).forEach { chunk ->
            db
                .insertInto(BEWERTUNG, *BEWERTUNG.fields())
                .valuesOfRecords(chunk)
                .onConflict(BEWERTUNG.SEMESTER, BEWERTUNG.PRUEFUNGSNUMMER, BEWERTUNG.MATRIKELNUMMER)
                .doUpdate()
                .set(BEWERTUNG.BEWERTUNG_, excluded(BEWERTUNG.BEWERTUNG_))
                .set(BEWERTUNG.GELOESCHT, excluded(BEWERTUNG.GELOESCHT))
                .set(BEWERTUNG.LAST_EVENT, excluded(BEWERTUNG.LAST_EVENT))
                .execute()
        }
    }

    private fun bewertungRecord(
        id: PruefungId,
        nr: EventNr,
        event: PruefungEvent,
    ): BewertungRecord? {
        fun record(
            matrikelnummer: Matrikelnummer,
            bewertung: Bewertung,
            geloescht: Boolean,
        ) = BewertungRecord(
            semester = id.semester.toString(),
            pruefungsnummer = id.nummer.value,
            matrikelnummer = matrikelnummer.value,
            bewertung = name(bewertung),
            geloescht = geloescht,
            lastEvent = nr.value,
        )
        return when (event) {
            is BewertungEingetragen ->
                record(event.matrikelnummer, event.bewertung, geloescht = false)
            is BewertungGeaendert -> record(event.matrikelnummer, event.neu, geloescht = false)
            is BewertungGeloescht -> record(event.matrikelnummer, event.bewertung, geloescht = true)
            is PruefungAngelegt,
            is PruefungStammdatenGeaendert,
            is PruefungEntfernt,
            is AbweichenderNameBestaetigt,
            is PruefungAbgeschlossen,
            PruefungAbschlussAufgehoben,
            -> null
        }
    }
}
