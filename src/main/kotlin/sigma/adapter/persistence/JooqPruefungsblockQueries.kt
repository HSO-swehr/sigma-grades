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
import sigma.domain.Bewertung
import sigma.domain.BewertungArt
import sigma.domain.EigeneBewertung
import sigma.domain.EigeneBewertungenScope
import sigma.domain.PruefungsblockFilter
import sigma.domain.PruefungsblockId
import sigma.domain.PruefungsblockScope
import sigma.domain.PruefungsblockStammdaten
import sigma.domain.PruefungsblockSummary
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

/** The names are sorted like German text, as the database is set up. */
private val ORDER: List<Field<*>> =
    listOf(
        PRUEFUNGSBLOCK.DATUM,
        PRUEFUNGSBLOCK.BEGINN,
        PRUEFUNGSBLOCK.NAMEN,
        PRUEFUNGSBLOCK.ID,
    )

/** Reads the derived tables, which contain no removed Pruefungsblock. */
class JooqPruefungsblockQueries(
    dataSource: DataSource,
) : PruefungsblockQueries {
    private val db = DSL.using(dataSource, SQLDialect.POSTGRES)

    override fun list(
        scope: PruefungsblockScope,
        filter: PruefungsblockFilter,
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
            .where(within(scope))
            .and(DSL.and(conditions(filter)))
            .orderBy(ORDER)
            .fetch(::summary)

    /** All conditions are part of the statement, for the same reason as in [within]. */
    override fun eigeneBewertungen(scope: EigeneBewertungenScope): List<EigeneBewertung> =
        db
            .select(
                PRUEFUNGSBLOCK.ID,
                PRUEFUNGSBLOCK.NAMEN,
                PRUEFUNGSBLOCK.DATUM,
                PRUEFUNGSBLOCK.ART,
                BEWERTUNG.BEWERTUNG_,
            ).from(BEWERTUNG)
            .join(PRUEFUNGSBLOCK)
            .on(PRUEFUNGSBLOCK.ID.eq(BEWERTUNG.PRUEFUNGSBLOCK_ID))
            .where(BEWERTUNG.MATRIKELNUMMER.eq(scope.matrikelnummer.value))
            .and(BEWERTUNG.GELOESCHT.isFalse)
            .and(PRUEFUNGSBLOCK.ABGESCHLOSSEN.isTrue)
            .orderBy(ORDER)
            .fetch(::eigeneBewertung)

    /** Part of the statement, so that rows outside the scope never leave the database. */
    private fun within(scope: PruefungsblockScope): Condition =
        when (scope) {
            is PruefungsblockScope.All -> DSL.noCondition()
            is PruefungsblockScope.AssignedTo ->
                DSL.exists(
                    prueferOfRow().and(PRUEFUNGSBLOCK_PRUEFER.KENNUNG.eq(scope.pruefer.value)),
                )
        }

    /** One for every part of the [filter] that is set. */
    private fun conditions(filter: PruefungsblockFilter): List<Condition> =
        buildList {
            filter.semester?.let {
                add(PRUEFUNGSBLOCK.DATUM.between(it.firstDay, it.lastDay))
            }
            filter.studiengang?.let { add(DSL.exists(studiengangOfRow(it))) }
            if (filter.onlyWithoutPruefer) add(DSL.notExists(prueferOfRow()))
            // A word contains no space, so none matches the end of a name and the next one.
            val namen = DSL.arrayToString(PRUEFUNGSBLOCK.NAMEN, DSL.inline(" "))
            addAll(filter.words.map(namen::containsIgnoreCase))
        }

    private fun prueferOfRow() =
        DSL
            .selectOne()
            .from(PRUEFUNGSBLOCK_PRUEFER)
            .where(PRUEFUNGSBLOCK_PRUEFER.PRUEFUNGSBLOCK_ID.eq(PRUEFUNGSBLOCK.ID))

    private fun studiengangOfRow(id: StudiengangId) =
        DSL
            .selectOne()
            .from(PRUEFUNGSBLOCK_STUDIENGANG)
            .where(PRUEFUNGSBLOCK_STUDIENGANG.PRUEFUNGSBLOCK_ID.eq(PRUEFUNGSBLOCK.ID))
            .and(PRUEFUNGSBLOCK_STUDIENGANG.STUDIENGANG.eq(id.value))
}

private fun summary(record: Record): PruefungsblockSummary =
    read(record) { id ->
        val stammdaten =
            PruefungsblockStammdaten(
                datum = checkNotNull(record[PRUEFUNGSBLOCK.DATUM]),
                beginn = checkNotNull(record[PRUEFUNGSBLOCK.BEGINN]),
                namen = namen(record),
                pruefer = record[PRUEFER_OF_ROW].orEmpty().map(::kennung).toSet(),
                art = art(checkNotNull(record[PRUEFUNGSBLOCK.ART])),
                studiengaenge = record[STUDIENGAENGE_OF_ROW].orEmpty().map(::studiengang).toSet(),
            )
        val zustand =
            ZustandPruefungsblock.of(
                abgeschlossen = checkNotNull(record[PRUEFUNGSBLOCK.ABGESCHLOSSEN]),
                hatBewertungen = checkNotNull(record[HAT_BEWERTUNGEN]),
            )
        PruefungsblockSummary(id, stammdaten, zustand)
    }

private fun eigeneBewertung(record: Record): EigeneBewertung =
    read(record) {
        val bewertung = bewertung(checkNotNull(record[BEWERTUNG.BEWERTUNG_]))
        val allowed = art(checkNotNull(record[PRUEFUNGSBLOCK.ART])) in bewertung.arten
        check(allowed) { "The Art der Bewertung does not allow the value" }
        EigeneBewertung(
            namen = namen(record),
            datum = checkNotNull(record[PRUEFUNGSBLOCK.DATUM]),
            bewertung = bewertung,
        )
    }

/**
 * An invalid value is an error and never skipped (architecture, section 8.3). The messages do not
 * contain the values, because logs must not contain names or Bewertungen.
 */
private fun <T> read(
    record: Record,
    convert: (PruefungsblockId) -> T,
): T {
    val id = PruefungsblockId(checkNotNull(record[PRUEFUNGSBLOCK.ID]))
    try {
        return convert(id)
    } catch (e: RuntimeException) {
        throw IllegalStateException("Pruefungsblock $id in the derived tables: ${e.message}", e)
    }
}

private fun namen(record: Record): List<String> =
    checkNotNull(record[PRUEFUNGSBLOCK.NAMEN]).map { checkNotNull(it) }

private fun kennung(text: String?): Benutzerkennung =
    exact(checkNotNull(text), Benutzerkennung::of, Benutzerkennung::value)

private fun studiengang(text: String?): StudiengangId =
    exact(checkNotNull(text), StudiengangId::of, StudiengangId::value)

private fun art(name: String): BewertungArt =
    checkNotNull(BewertungArt.entries.find { name(it) == name }) { "Invalid Art der Bewertung" }

private fun bewertung(name: String): Bewertung =
    checkNotNull(Bewertung.entries.find { name(it) == name }) { "Invalid Bewertung" }
