package sigma.adapter.persistence

import org.flywaydb.core.Flyway
import org.flywaydb.core.api.configuration.FluentConfiguration
import sigma.domain.Umgebung

/** Runs all migrations. Only for the maintenance command, never for the server (ADR 13). */
fun migrate(
    url: String,
    user: String,
    password: String,
) {
    flyway(url, user, password).load().migrate()
}

/**
 * Deletes everything in the database and runs all migrations again. Only for the maintenance command
 * on the test system, so it refuses if the database is not marked as test. The server must not be
 * running.
 */
fun resetTestData(
    url: String,
    user: String,
    password: String,
) {
    val marking = UmgebungMarking(maintenanceDataSource(url, user, password))
    marking.require(Umgebung.TEST)
    val flyway = flyway(url, user, password).cleanDisabled(false).load()
    flyway.clean()
    flyway.migrate()
    marking.mark(Umgebung.TEST)
}

private fun flyway(
    url: String,
    user: String,
    password: String,
): FluentConfiguration =
    Flyway
        .configure()
        .dataSource(url, user, password)
        .locations("classpath:db/migration")
