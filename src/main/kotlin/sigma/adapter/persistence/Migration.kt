package sigma.adapter.persistence

import org.flywaydb.core.Flyway

/** Runs all migrations. Only for the maintenance command, never for the server (ADR 13). */
fun migrate(
    url: String,
    user: String,
    password: String,
) {
    Flyway
        .configure()
        .dataSource(url, user, password)
        .locations("classpath:db/migration")
        .load()
        .migrate()
}
