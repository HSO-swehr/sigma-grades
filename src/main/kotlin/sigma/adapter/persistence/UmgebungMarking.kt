package sigma.adapter.persistence

import org.jooq.SQLDialect
import org.jooq.exception.DataAccessException
import org.jooq.impl.DSL
import sigma.adapter.persistence.jooq.tables.references.UMGEBUNG
import sigma.domain.Umgebung
import javax.sql.DataSource

/** The marking of the database as test or production. */
class UmgebungMarking(
    dataSource: DataSource,
) {
    private val db = DSL.using(dataSource, SQLDialect.POSTGRES)

    /** Fails if the marking is missing or different. */
    fun require(expected: Umgebung) {
        val actual = read()
        checkNotNull(actual) {
            "The database is not marked as test or production. Run the maintenance command " +
                "\"mark-database\" first."
        }
        check(actual == expected) {
            "The database is marked as $actual, but the settings expect $expected"
        }
    }

    /** Marks a database without a marking. Never changes an existing one, but fails instead. */
    fun mark(umgebung: Umgebung) {
        db
            .insertInto(UMGEBUNG)
            .set(UMGEBUNG.UMGEBUNG_, name(umgebung))
            .onConflictDoNothing()
            .execute()
        require(umgebung)
    }

    private fun read(): Umgebung? =
        try {
            db.selectFrom(UMGEBUNG).fetchOne()?.let { record ->
                Umgebung.entries.single { name(it) == record.umgebung }
            }
        } catch (e: DataAccessException) {
            // The migrations have not been applied yet.
            if (e.sqlState() == UNDEFINED_TABLE) null else throw e
        }

    private fun name(umgebung: Umgebung) =
        when (umgebung) {
            Umgebung.TEST -> "test"
            Umgebung.PRODUKTION -> "produktion"
        }
}
