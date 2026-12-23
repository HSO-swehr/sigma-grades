package sigma.main

import sigma.adapter.directory.CsvBenutzerSource
import sigma.adapter.persistence.JooqBenutzerRepository
import sigma.adapter.persistence.UmgebungMarking
import sigma.adapter.persistence.maintenanceDataSource
import sigma.adapter.persistence.resetTestData
import sigma.application.UpdateBenutzerdatenbank
import sigma.application.UpdateBenutzerdatenbank.Result
import sigma.domain.Umgebung
import sigma.ports.BenutzerSource
import java.nio.file.Path
import kotlin.io.path.inputStream

/** The invented people of the test system and of local instances. */
fun testdaten(): BenutzerSource =
    CsvBenutzerSource {
        checkNotNull(SigmaApplication::class.java.getResourceAsStream("/sigma/testdaten.csv")) {
            "testdaten.csv is missing"
        }
    }

fun updateBenutzerdatenbank(
    file: Path,
    database: MaintenanceDatabase,
): Result = update(CsvBenutzerSource { file.inputStream() }, database)

fun markDatabase(
    umgebung: Umgebung,
    database: MaintenanceDatabase,
) = UmgebungMarking(maintenanceDataSource(database.url, database.user, database.password))
    .mark(umgebung)

/** Deletes all data and restores the initial state of the test system. */
fun resetToTestdaten(database: MaintenanceDatabase) {
    resetTestData(database.url, database.user, database.password)
    val result = update(testdaten(), database)
    check(result is Result.Updated) { "The test data is invalid: $result" }
}

private fun update(
    source: BenutzerSource,
    database: MaintenanceDatabase,
): Result {
    val dataSource = maintenanceDataSource(database.url, database.user, database.password)
    return UpdateBenutzerdatenbank(source, JooqBenutzerRepository(dataSource)).run()
}

/** Access to the database for maintenance commands. */
class MaintenanceDatabase(
    val url: String,
    val user: String,
    val password: String,
)
