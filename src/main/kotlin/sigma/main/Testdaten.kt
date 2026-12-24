package sigma.main

import org.apache.commons.csv.CSVFormat
import org.apache.commons.csv.CSVParser
import org.apache.commons.csv.CSVRecord
import sigma.adapter.persistence.JooqPruefungsblockRepository
import sigma.adapter.persistence.benutzerdatenbank.BenutzerSourceResult
import sigma.adapter.persistence.benutzerdatenbank.CsvBenutzerSource
import sigma.adapter.persistence.benutzerdatenbank.JooqBenutzerDirectory
import sigma.adapter.persistence.benutzerdatenbank.JooqBenutzerRepository
import sigma.adapter.persistence.maintenanceDataSource
import sigma.adapter.persistence.resetTestData
import sigma.application.AngemeldeterBenutzer
import sigma.application.CreateResult
import sigma.application.Katalog
import sigma.application.PruefungsblockInput
import sigma.domain.Benutzer
import sigma.domain.BenutzerRolle
import sigma.domain.BewertungArt
import sigma.domain.Semester
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import javax.sql.DataSource

private val FORMAT =
    CSVFormat.DEFAULT
        .builder()
        .setDelimiter(';')
        .setHeader() // Takes the names of the columns from the first line.
        .setSkipHeaderRecord(true)
        .get()

/** Deletes all data and restores the initial state of the test system and of local instances. */
fun resetToTestdaten(database: MaintenanceDatabase) {
    resetTestData(database.url, database.user, database.password)
    val dataSource = maintenanceDataSource(database.url, database.user, database.password)
    val benutzer = testusers()
    val taken = JooqBenutzerRepository(dataSource).addOrUpdate(benutzer)
    check(taken.isEmpty()) { "The test users are invalid: $taken" }
    createTestpruefungsbloecke(
        benutzer.first { it.rolle == BenutzerRolle.Pruefungsamt },
        dataSource,
    )
}

/** The invented people of the test data. */
internal fun testusers(): List<Benutzer> {
    val source = CsvBenutzerSource(studiengaenge()) { resource("/sigma/test_users.csv") }
    val result = source.read()
    check(result is BenutzerSourceResult.Valid) { "The test users are invalid: $result" }
    return result.benutzer
}

/** The Pruefungsbloecke of the test data, which refer to the [testusers]. */
internal fun testpruefungsbloecke(): List<PruefungsblockInput> =
    resource("/sigma/test_pruefungsbloecke.csv").bufferedReader().use { reader ->
        CSVParser.parse(reader, FORMAT).map(::pruefungsblockInput)
    }

/** Several names are separated by a vertical bar. */
private fun pruefungsblockInput(record: CSVRecord) =
    PruefungsblockInput(
        semester = Semester.of(record["semester"]),
        datum = LocalDate.parse(record["datum"]),
        beginn = LocalTime.parse(record["beginn"]),
        namen = record["namen"].split("|"),
        art = BewertungArt.valueOf(record["art"].uppercase()),
        pruefer = record["pruefer"].split(",").toSet(),
        studiengaenge = record["studiengaenge"].split(",").toSet(),
    )

/** In the same way as with the form, so all rules apply and the events are complete. */
private fun createTestpruefungsbloecke(
    member: Benutzer,
    dataSource: DataSource,
) {
    val repository = JooqPruefungsblockRepository(dataSource, Clock.systemUTC())
    val directory = JooqBenutzerDirectory(dataSource)
    val creator =
        AngemeldeterBenutzer(
            member.kennung,
            member.vorname,
            member.nachname,
            BenutzerRolle.Pruefungsamt,
        )
    testpruefungsbloecke().forEachIndexed { index, input ->
        val row = index + 1
        val semester = checkNotNull(input.semester) { "Row $row: invalid Semester" }
        // Independent of the setting for the current Semester, so that the reset always works.
        val result =
            Katalog(repository, directory, studiengaenge(), semester).create(creator, input)
        check(result is CreateResult.Created) { "Test Pruefungsblock of row $row: $result" }
    }
}
