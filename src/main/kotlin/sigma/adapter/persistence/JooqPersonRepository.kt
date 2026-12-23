package sigma.adapter.persistence

import org.jooq.DSLContext
import org.jooq.SQLDialect
import org.jooq.impl.DSL
import org.springframework.jdbc.datasource.DriverManagerDataSource
import sigma.adapter.persistence.jooq.tables.records.BenutzerRecord
import sigma.adapter.persistence.jooq.tables.references.BENUTZER
import sigma.domain.Benutzerkennung
import sigma.domain.MatrikelnummerTaken
import sigma.domain.Person
import sigma.domain.Rolle
import sigma.ports.PersonRepository
import java.util.Properties
import javax.sql.DataSource

class JooqPersonRepository(
    dataSource: DataSource,
) : PersonRepository {
    private val db = DSL.using(dataSource, SQLDialect.POSTGRES)

    override fun addOrUpdate(people: List<Person>): List<MatrikelnummerTaken> =
        db.transactionResult { transaction ->
            val db = transaction.dsl()
            // Nobody else may write between the check and the changes. Reading is still possible.
            db.execute("LOCK TABLE benutzer IN SHARE ROW EXCLUSIVE MODE")
            taken(db, people).also { if (it.isEmpty()) write(db, people) }
        }

    private fun taken(
        db: DSLContext,
        people: List<Person>,
    ): List<MatrikelnummerTaken> {
        val kennungen = people.map { it.kennung.value }.toSet()
        val owners =
            db
                .select(BENUTZER.MATRIKELNUMMER, BENUTZER.KENNUNG)
                .from(BENUTZER)
                .where(BENUTZER.MATRIKELNUMMER.isNotNull)
                .fetch { (nummer, kennung) -> checkNotNull(nummer) to checkNotNull(kennung) }
                .filter { (_, kennung) -> kennung !in kennungen }
                .toMap()
        return people.mapNotNull { person ->
            owners[person.matrikelnummer?.value]?.let {
                MatrikelnummerTaken(person.kennung, checkNotNull(Benutzerkennung.of(it)))
            }
        }
    }

    private fun write(
        db: DSLContext,
        people: List<Person>,
    ) {
        // Two people may swap their Matrikelnummern.
        db.execute("SET CONSTRAINTS benutzer_matrikelnummer_key DEFERRED")
        // Not as a batch of queries: jOOQ would write the values into the SQL text, which Postgres
        // logs in case of an error.
        people.forEach {
            db
                .insertInto(BENUTZER)
                .set(record(it))
                .onConflict(BENUTZER.KENNUNG)
                .doUpdate()
                .setAllToExcluded()
                .execute()
        }
    }

    private fun record(person: Person) =
        BenutzerRecord(
            kennung = person.kennung.value,
            vorname = person.vorname,
            nachname = person.nachname,
            rollen =
                person.rollen
                    .sorted()
                    .map(::name)
                    .toTypedArray(),
            matrikelnummer = person.matrikelnummer?.value,
            studiengang = person.studiengang,
        )

    private fun name(rolle: Rolle): String =
        when (rolle) {
            Rolle.STUDENT -> "student"
            Rolle.PRUEFER -> "pruefer"
            Rolle.PRUEFUNGSAMT -> "pruefungsamt"
        }
}

/** Connects maintenance commands. Error messages do not contain the affected data. */
fun maintenanceDataSource(
    url: String,
    user: String,
    password: String,
): DataSource =
    DriverManagerDataSource(url, user, password).apply {
        connectionProperties = Properties().apply { setProperty("logServerErrorDetail", "false") }
    }
