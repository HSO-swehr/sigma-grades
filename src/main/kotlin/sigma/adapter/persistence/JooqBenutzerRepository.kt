package sigma.adapter.persistence

import org.jooq.DSLContext
import org.jooq.SQLDialect
import org.jooq.impl.DSL
import org.springframework.jdbc.datasource.DriverManagerDataSource
import sigma.adapter.persistence.jooq.tables.records.BenutzerRecord
import sigma.adapter.persistence.jooq.tables.references.BENUTZER
import sigma.domain.Benutzer
import sigma.domain.Benutzerkennung
import sigma.domain.MatrikelnummerTaken
import sigma.domain.Rolle
import sigma.ports.BenutzerRepository
import java.util.Properties
import javax.sql.DataSource

// The names of the Rollen in the database.
internal const val STUDENT = "student"
internal const val PRUEFER = "pruefer"
internal const val PRUEFUNGSAMT = "pruefungsamt"

class JooqBenutzerRepository(
    dataSource: DataSource,
) : BenutzerRepository {
    private val db = DSL.using(dataSource, SQLDialect.POSTGRES)

    override fun addOrUpdate(benutzer: List<Benutzer>): List<MatrikelnummerTaken> =
        db.transactionResult { transaction ->
            val db = transaction.dsl()
            // Nobody else may write between the check and the changes. Reading is still possible.
            db.execute("LOCK TABLE benutzer IN SHARE ROW EXCLUSIVE MODE")
            taken(db, benutzer).also { if (it.isEmpty()) write(db, benutzer) }
        }

    private fun taken(
        db: DSLContext,
        benutzer: List<Benutzer>,
    ): List<MatrikelnummerTaken> {
        val kennungen = benutzer.map { it.kennung.value }.toSet()
        val owners =
            db
                .select(BENUTZER.MATRIKELNUMMER, BENUTZER.KENNUNG)
                .from(BENUTZER)
                .where(BENUTZER.MATRIKELNUMMER.isNotNull)
                .fetch { (nummer, kennung) -> checkNotNull(nummer) to checkNotNull(kennung) }
                .filter { (_, kennung) -> kennung !in kennungen }
                .toMap()
        return benutzer.mapNotNull { new ->
            owners[new.student?.matrikelnummer?.value]?.let {
                MatrikelnummerTaken(new.kennung, checkNotNull(Benutzerkennung.of(it)))
            }
        }
    }

    private fun write(
        db: DSLContext,
        benutzer: List<Benutzer>,
    ) {
        // Two Benutzer may swap their Matrikelnummern.
        db.execute("SET CONSTRAINTS benutzer_matrikelnummer_key DEFERRED")
        // Not as a batch of queries: jOOQ would write the values into the SQL text, which Postgres
        // logs in case of an error.
        benutzer.forEach {
            db
                .insertInto(BENUTZER)
                .set(record(it))
                .onConflict(BENUTZER.KENNUNG)
                .doUpdate()
                .setAllToExcluded()
                .execute()
        }
    }

    private fun record(benutzer: Benutzer) =
        BenutzerRecord(
            kennung = benutzer.kennung.value,
            vorname = benutzer.vorname,
            nachname = benutzer.nachname,
            rolle = benutzer.rolle?.let(::name),
            matrikelnummer = benutzer.student?.matrikelnummer?.value,
            studiengang = benutzer.student?.studiengang?.value,
            fachsemester = benutzer.student?.fachsemester,
            aktiv = benutzer.aktiv,
        )

    private val Benutzer.student get() = rolle as? Rolle.Student

    private fun name(rolle: Rolle): String =
        when (rolle) {
            is Rolle.Student -> STUDENT
            Rolle.Pruefer -> PRUEFER
            Rolle.Pruefungsamt -> PRUEFUNGSAMT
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
