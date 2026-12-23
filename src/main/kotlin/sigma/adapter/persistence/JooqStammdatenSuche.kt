package sigma.adapter.persistence

import org.jooq.Condition
import org.jooq.Field
import org.jooq.SQLDialect
import org.jooq.impl.DSL
import sigma.adapter.persistence.jooq.tables.references.BENUTZER
import sigma.adapter.persistence.jooq.tables.references.PRUEFUNG_STUDIENGANG
import sigma.domain.Benutzer
import sigma.domain.Benutzerkennung
import sigma.ports.StammdatenSuche
import javax.sql.DataSource

class JooqStammdatenSuche(
    dataSource: DataSource,
) : StammdatenSuche {
    private val db = DSL.using(dataSource, SQLDialect.POSTGRES)

    override fun pruefer(
        words: List<String>,
        without: Set<Benutzerkennung>,
        limit: Int,
    ): List<Benutzer> {
        val space = DSL.inline(" ")
        val text =
            DSL.concat(BENUTZER.VORNAME, space, BENUTZER.NACHNAME, space, BENUTZER.KENNUNG)
        return db
            .selectFrom(BENUTZER)
            .where(BENUTZER.ROLLE.eq(PRUEFER))
            .and(BENUTZER.AKTIV)
            .and(BENUTZER.KENNUNG.notIn(without.map { it.value }))
            .and(containsAll(text, words))
            .orderBy(BENUTZER.NACHNAME, BENUTZER.VORNAME, BENUTZER.KENNUNG)
            .limit(limit)
            .fetch(::benutzer)
    }

    override fun studiengaenge(
        words: List<String>,
        without: Set<String>,
        limit: Int,
    ): List<String> {
        val known =
            DSL
                .select(BENUTZER.STUDIENGANG)
                .from(BENUTZER)
                .union(DSL.select(PRUEFUNG_STUDIENGANG.STUDIENGANG).from(PRUEFUNG_STUDIENGANG))
                .asTable("known")
        val studiengang = checkNotNull(known.field(BENUTZER.STUDIENGANG))
        return db
            .select(studiengang)
            .from(known)
            .where(studiengang.isNotNull)
            .and(studiengang.notIn(without))
            .and(containsAll(studiengang, words))
            .orderBy(studiengang)
            .limit(limit)
            .fetch { checkNotNull(it.value1()) }
    }

    private fun containsAll(
        text: Field<String?>,
        words: List<String>,
    ): Condition = DSL.and(words.map(text::containsIgnoreCase))
}
