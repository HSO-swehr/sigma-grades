package sigma.main

import sigma.adapter.persistence.UmgebungMarking
import sigma.adapter.persistence.benutzerdatenbank.CsvBenutzerSource
import sigma.adapter.persistence.benutzerdatenbank.JooqBenutzerRepository
import sigma.adapter.persistence.benutzerdatenbank.UpdateBenutzerdatenbank
import sigma.adapter.persistence.benutzerdatenbank.UpdateBenutzerdatenbank.Result
import sigma.adapter.persistence.maintenanceDataSource
import sigma.domain.Umgebung
import java.nio.file.Path
import kotlin.io.path.inputStream

fun updateBenutzerdatenbank(
    file: Path,
    database: MaintenanceDatabase,
): Result {
    val source = CsvBenutzerSource(studiengaenge()) { file.inputStream() }
    val dataSource = maintenanceDataSource(database.url, database.user, database.password)
    return UpdateBenutzerdatenbank(source, JooqBenutzerRepository(dataSource)).run()
}

fun markDatabase(
    umgebung: Umgebung,
    database: MaintenanceDatabase,
) = UmgebungMarking(maintenanceDataSource(database.url, database.user, database.password))
    .mark(umgebung)

/** Access to the database for maintenance commands. */
class MaintenanceDatabase(
    val url: String,
    val user: String,
    val password: String,
)
