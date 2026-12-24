package sigma.main

import sigma.adapter.persistence.UmgebungMarking
import sigma.adapter.persistence.benutzerdatenbank.CsvBenutzerSource
import sigma.adapter.persistence.benutzerdatenbank.JooqBenutzerRepository
import sigma.adapter.persistence.benutzerdatenbank.UpdateBenutzerdatenbank
import sigma.adapter.persistence.benutzerdatenbank.UpdateBenutzerdatenbank.Result
import sigma.adapter.persistence.maintenanceDataSource
import sigma.adapter.persistence.resetTestData
import sigma.domain.Umgebung
import java.nio.file.Path
import kotlin.io.path.inputStream

/** The invented people of the test system and of local instances. */
fun testdaten(): CsvBenutzerSource =
    CsvBenutzerSource(studiengaenge()) { resource("/sigma/testdaten.csv") }

fun updateBenutzerdatenbank(
    file: Path,
    database: MaintenanceDatabase,
): Result = update(CsvBenutzerSource(studiengaenge()) { file.inputStream() }, database)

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
    source: CsvBenutzerSource,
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
