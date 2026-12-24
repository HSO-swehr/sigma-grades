package sigma.adapter.persistence.benutzerdatenbank

import org.jooq.DSLContext
import org.jooq.SQLDialect
import org.jooq.impl.DSL
import sigma.adapter.persistence.PRUEFER
import sigma.adapter.persistence.PRUEFUNGSAMT
import sigma.adapter.persistence.STUDENT
import sigma.adapter.persistence.jooq.tables.records.BenutzerRecord
import sigma.adapter.persistence.jooq.tables.references.BENUTZER
import sigma.domain.Benutzer
import sigma.domain.BenutzerRolle
import sigma.domain.Benutzerkennung
import javax.sql.DataSource

/** The Matrikelnummer of [kennung] cannot be saved, because it already belongs to [owner]. */
data class MatrikelnummerTaken(
    val kennung: Benutzerkennung,
    val owner: Benutzerkennung,
)

/** Writes the Benutzerdatenbank. */
class JooqBenutzerRepository(
    dataSource: DataSource,
) {
    private val db = DSL.using(dataSource, SQLDialect.POSTGRES)

    /**
     * Adds the Benutzer, or updates them if their Kennung is known. All others stay unchanged.
     * Changes nothing if a Matrikelnummer already belongs to one of the others, and returns all
     * these cases.
     */
    fun addOrUpdate(benutzer: List<Benutzer>): List<MatrikelnummerTaken> =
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
            studiengang = benutzer.studium?.studiengang?.value,
            fachsemester = benutzer.studium?.fachsemester,
            aktiv = true,
        )

    private val Benutzer.student get() = rolle as? BenutzerRolle.Student

    private val Benutzer.studium get() = student?.studium

    private fun name(rolle: BenutzerRolle): String =
        when (rolle) {
            is BenutzerRolle.Student -> STUDENT
            BenutzerRolle.Pruefer -> PRUEFER
            BenutzerRolle.Pruefungsamt -> PRUEFUNGSAMT
        }
}
