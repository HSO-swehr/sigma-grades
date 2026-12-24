package sigma.adapter.persistence

import org.jooq.SQLDialect
import org.jooq.impl.DSL
import sigma.adapter.persistence.jooq.tables.references.BENUTZER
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
            .and(DSL.and(words.map(text::containsIgnoreCase)))
            .orderBy(BENUTZER.NACHNAME, BENUTZER.VORNAME, BENUTZER.KENNUNG)
            .limit(limit)
            .fetch(::benutzer)
    }
}
