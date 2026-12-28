package sigma.adapter.persistence

import org.assertj.core.api.Assertions.assertThat
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import sigma.TestDatabase
import sigma.benutzer
import sigma.execute

private const val ID = "'00000000-0000-0000-0000-000000000001'"

/** Migrations that change or delete existing data. */
class MigrationTest {
    private val database = TestDatabase()

    /** The test system has events of the earlier model, which no format reads any more. */
    @Test
    fun `V9 deletes all events and derived rows and removes the Semester`() {
        migrateTo("8")
        listOf(
            """
            INSERT INTO pruefungsblock_events (pruefungsblock_id, nummer, typ, daten_version,
                    zeitpunkt, kennung, rolle, begruendung, vorgang_id, daten)
                VALUES ($ID, 1, 'PruefungsblockAngelegt', 1, now(), 'amt', 'pruefungsamt',
                    'Prüfungsblock angelegt', $ID, '{"stammdaten": {"semester": "2026-WS"}}')
            """,
            """
            INSERT INTO pruefungsblock
                VALUES ($ID, '2026-WS', '2027-02-01', '08:00', '{Informatik 1}', 'benotet',
                    false, 2)
            """,
            "INSERT INTO pruefungsblock_pruefer VALUES ($ID, 'pmeier')",
            "INSERT INTO pruefungsblock_studiengang VALUES ($ID, 'AI-B')",
            "INSERT INTO bewertung VALUES ($ID, '1111', '1,3', false, 2)",
            "INSERT INTO benutzer VALUES ('pmeier', 'Petra', 'Meier', 'pruefer', NULL, NULL)",
        ).forEach { execute(database.asMigration(), it) }

        database.migrated()

        listOf(
            "pruefungsblock_events",
            "pruefungsblock",
            "pruefungsblock_pruefer",
            "pruefungsblock_studiengang",
            "bewertung",
        ).forEach {
            assertThat(query("SELECT count(*) FROM $it")).describedAs(it).containsExactly("0")
        }
        assertThat(
            query(
                "SELECT column_name FROM information_schema.columns " +
                    "WHERE table_name = 'pruefungsblock' ORDER BY ordinal_position",
            ),
        ).containsExactly(
            "id",
            "datum",
            "beginn",
            "namen",
            "art",
            "abgeschlossen",
            "letzte_event_nummer",
        )
        // The Benutzerdatenbank is not affected.
        assertThat(database.benutzer()).containsExactly("pmeier|Petra|Meier|pruefer|null|null")
    }

    private fun migrateTo(version: String) {
        Flyway
            .configure()
            .dataSource(database.url, TestDatabase.MIGRATION, "")
            .locations("classpath:db/migration")
            .target(version)
            .load()
            .migrate()
    }

    private fun query(sql: String): List<String> =
        database.asMigration().connection.use { connection ->
            connection.createStatement().executeQuery(sql).use {
                generateSequence { if (it.next()) it.getString(1) else null }.toList()
            }
        }
}
