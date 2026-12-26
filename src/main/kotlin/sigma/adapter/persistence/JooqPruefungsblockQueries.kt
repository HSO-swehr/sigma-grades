package sigma.adapter.persistence

import org.jooq.Condition
import org.jooq.Field
import org.jooq.Record
import org.jooq.SQLDialect
import org.jooq.impl.DSL
import sigma.adapter.persistence.jooq.tables.references.BEWERTUNG
import sigma.adapter.persistence.jooq.tables.references.PRUEFUNGSBLOCK
import sigma.adapter.persistence.jooq.tables.references.PRUEFUNGSBLOCK_PRUEFER
import sigma.adapter.persistence.jooq.tables.references.PRUEFUNGSBLOCK_STUDIENGANG
import sigma.domain.Benutzerkennung
import sigma.domain.BewertungArt
import sigma.domain.PruefungsblockId
import sigma.domain.PruefungsblockScope
import sigma.domain.PruefungsblockStammdaten
import sigma.domain.PruefungsblockSummary
import sigma.domain.Semester
import sigma.domain.StudiengangId
import sigma.domain.ZustandPruefungsblock
import sigma.ports.PruefungsblockQueries
import javax.sql.DataSource

/** The Kennungen of the Pruefer of a row of `pruefungsblock`, `NULL` without Pruefer. */
private val PRUEFER_OF_ROW: Field<Array<String?>> =
    DSL
        .field(
            DSL
                .select(
                    DSL
                        .arrayAgg(PRUEFUNGSBLOCK_PRUEFER.KENNUNG)
                        .orderBy(PRUEFUNGSBLOCK_PRUEFER.KENNUNG),
                ).from(PRUEFUNGSBLOCK_PRUEFER)
                .where(PRUEFUNGSBLOCK_PRUEFER.PRUEFUNGSBLOCK_ID.eq(PRUEFUNGSBLOCK.ID)),
        ).`as`("pruefer")

private val STUDIENGAENGE_OF_ROW: Field<Array<String?>> =
    DSL
        .field(
            DSL
                .select(
                    DSL
                        .arrayAgg(PRUEFUNGSBLOCK_STUDIENGANG.STUDIENGANG)
                        .orderBy(PRUEFUNGSBLOCK_STUDIENGANG.STUDIENGANG),
                ).from(PRUEFUNGSBLOCK_STUDIENGANG)
                .where(PRUEFUNGSBLOCK_STUDIENGANG.PRUEFUNGSBLOCK_ID.eq(PRUEFUNGSBLOCK.ID)),
        ).`as`("studiengaenge")

/** Deleted Bewertungen do not count (requirements, section 4.2). */
private val HAT_BEWERTUNGEN: Field<Boolean> =
    DSL
        .field(
            DSL.exists(
                DSL
                    .selectOne()
                    .from(BEWERTUNG)
                    .where(BEWERTUNG.PRUEFUNGSBLOCK_ID.eq(PRUEFUNGSBLOCK.ID))
                    .and(BEWERTUNG.GELOESCHT.isFalse),
            ),
        ).`as`("hat_bewertungen")

/** Reads the derived tables, which contain no removed Pruefungsblock. */
class JooqPruefungsblockQueries(
    dataSource: DataSource,
) : PruefungsblockQueries {
    private val db = DSL.using(dataSource, SQLDialect.POSTGRES)

    override fun list(
        scope: PruefungsblockScope,
        semester: Semester,
    ): List<PruefungsblockSummary> =
        db
            .select(
                PRUEFUNGSBLOCK.ID,
                PRUEFUNGSBLOCK.DATUM,
                PRUEFUNGSBLOCK.BEGINN,
                PRUEFUNGSBLOCK.NAMEN,
                PRUEFUNGSBLOCK.ART,
                PRUEFUNGSBLOCK.ABGESCHLOSSEN,
                PRUEFER_OF_ROW,
                STUDIENGAENGE_OF_ROW,
                HAT_BEWERTUNGEN,
            ).from(PRUEFUNGSBLOCK)
            .where(PRUEFUNGSBLOCK.DATUM.between(semester.firstDay, semester.lastDay))
            .and(within(scope))
            // The names are sorted like German text, as the database is set up.
            .orderBy(
                PRUEFUNGSBLOCK.DATUM,
                PRUEFUNGSBLOCK.BEGINN,
                PRUEFUNGSBLOCK.NAMEN,
                PRUEFUNGSBLOCK.ID,
            ).fetch(::summary)

    /** Part of the statement, so that rows outside the scope never leave the database. */
    private fun within(scope: PruefungsblockScope): Condition =
        when (scope) {
            is PruefungsblockScope.All -> DSL.noCondition()
            is PruefungsblockScope.AssignedTo ->
                DSL.exists(
                    DSL
                        .selectOne()
                        .from(PRUEFUNGSBLOCK_PRUEFER)
                        .where(PRUEFUNGSBLOCK_PRUEFER.PRUEFUNGSBLOCK_ID.eq(PRUEFUNGSBLOCK.ID))
                        .and(PRUEFUNGSBLOCK_PRUEFER.KENNUNG.eq(scope.pruefer.value)),
                )
        }
}

/**
 * An invalid value is an error and never skipped (architecture, section 8.3). The messages do not
 * contain the values, because logs must not contain names.
 */
private fun summary(record: Record): PruefungsblockSummary {
    val id = PruefungsblockId(checkNotNull(record[PRUEFUNGSBLOCK.ID]))
    try {
        val stammdaten =
            PruefungsblockStammdaten(
                datum = checkNotNull(record[PRUEFUNGSBLOCK.DATUM]),
                beginn = checkNotNull(record[PRUEFUNGSBLOCK.BEGINN]),
                namen = checkNotNull(record[PRUEFUNGSBLOCK.NAMEN]).map { checkNotNull(it) },
                pruefer = record[PRUEFER_OF_ROW].orEmpty().map(::kennung).toSet(),
                art = art(checkNotNull(record[PRUEFUNGSBLOCK.ART])),
                studiengaenge = record[STUDIENGAENGE_OF_ROW].orEmpty().map(::studiengang).toSet(),
            )
        val zustand =
            ZustandPruefungsblock.of(
                abgeschlossen = checkNotNull(record[PRUEFUNGSBLOCK.ABGESCHLOSSEN]),
                hatBewertungen = checkNotNull(record[HAT_BEWERTUNGEN]),
            )
        return PruefungsblockSummary(id, stammdaten, zustand)
    } catch (e: RuntimeException) {
        throw IllegalStateException("Pruefungsblock $id in the derived tables: ${e.message}", e)
    }
}

private fun kennung(text: String?): Benutzerkennung =
    exact(checkNotNull(text), Benutzerkennung::of, Benutzerkennung::value)

private fun studiengang(text: String?): StudiengangId =
    exact(checkNotNull(text), StudiengangId::of, StudiengangId::value)

private fun art(name: String): BewertungArt =
    checkNotNull(BewertungArt.entries.find { name(it) == name }) { "Invalid Art der Bewertung" }
