package sigma.adapter.persistence

import org.jooq.SQLDialect
import org.jooq.exception.DataAccessException
import org.jooq.impl.DSL
import org.springframework.core.io.support.PathMatchingResourcePatternResolver
import sigma.adapter.persistence.jooq.tables.references.FLYWAY_SCHEMA_HISTORY
import javax.sql.DataSource

internal const val UNDEFINED_TABLE = "42P01"

/** Compares the migrations of this version of the application with those in the database. */
class SchemaCheck(
    dataSource: DataSource,
) {
    private val db = DSL.using(dataSource, SQLDialect.POSTGRES)

    /**
     * Fails if a migration is missing. Additional ones are allowed: after an update it must be
     * possible to return to the previous version (ADR 15).
     */
    fun requireAllMigrations() {
        val missing = migrationsOfApplication() - appliedMigrations()
        check(missing.isEmpty()) {
            "Migrations are missing in the database: ${missing.sorted().joinToString()}. " +
                "Run the maintenance command \"migrate\" first."
        }
    }

    fun appliedMigrations(): Set<String> =
        try {
            db
                .select(FLYWAY_SCHEMA_HISTORY.SCRIPT)
                .from(FLYWAY_SCHEMA_HISTORY)
                .where(FLYWAY_SCHEMA_HISTORY.SUCCESS)
                .fetchSet(FLYWAY_SCHEMA_HISTORY.SCRIPT)
                .filterNotNull()
                .toSet()
        } catch (e: DataAccessException) {
            if (e.sqlState() == UNDEFINED_TABLE) emptySet() else throw e
        }

    private fun migrationsOfApplication(): Set<String> =
        PathMatchingResourcePatternResolver()
            .getResources("classpath:db/migration/*.sql")
            .map { checkNotNull(it.filename) }
            .toSet()
            .also { check(it.isNotEmpty()) { "The application contains no migrations" } }
}
