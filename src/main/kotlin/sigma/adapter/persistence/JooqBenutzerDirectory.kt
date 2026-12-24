package sigma.adapter.persistence

import org.jooq.SQLDialect
import org.jooq.impl.DSL
import sigma.adapter.persistence.jooq.tables.records.BenutzerRecord
import sigma.adapter.persistence.jooq.tables.references.BENUTZER
import sigma.domain.Benutzer
import sigma.domain.Benutzerkennung
import sigma.domain.Matrikelnummer
import sigma.domain.Rolle
import sigma.domain.StudiengangId
import sigma.ports.BenutzerDirectory
import javax.sql.DataSource

class JooqBenutzerDirectory(
    dataSource: DataSource,
) : BenutzerDirectory {
    private val db = DSL.using(dataSource, SQLDialect.POSTGRES)

    override fun find(kennung: Benutzerkennung): Benutzer? =
        db
            .selectFrom(BENUTZER)
            .where(BENUTZER.KENNUNG.eq(kennung.value))
            .fetchOne()
            ?.let(::benutzer)
}

/** The messages do not contain the values, because logs must not contain personal data. */
internal fun benutzer(record: BenutzerRecord) =
    Benutzer(
        kennung = checkNotNull(record.kennung?.let(Benutzerkennung::of)) { "Invalid Kennung" },
        vorname = checkNotNull(record.vorname),
        nachname = checkNotNull(record.nachname),
        rolle = record.rolle?.let { rolle(it, record) },
        aktiv = checkNotNull(record.aktiv),
    )

private fun rolle(
    name: String,
    record: BenutzerRecord,
): Rolle =
    when (name) {
        STUDENT -> {
            val nummer = record.matrikelnummer?.let(Matrikelnummer::of)
            Rolle.Student(
                checkNotNull(nummer) { "Invalid Matrikelnummer" },
                record.studiengang?.let {
                    checkNotNull(StudiengangId.of(it)) { "Invalid Studiengang" }
                },
                record.fachsemester,
            )
        }
        PRUEFER -> Rolle.Pruefer
        PRUEFUNGSAMT -> Rolle.Pruefungsamt
        else -> error("Unknown Rolle in the Benutzerdatenbank")
    }
