package sigma.adapter.persistence.benutzerdatenbank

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
import sigma.domain.Matrikelnummer
import sigma.domain.NameWord
import sigma.domain.PersonName
import sigma.domain.StudiengangId
import sigma.domain.Studium
import sigma.ports.BenutzerDirectory
import javax.sql.DataSource

/** Reads the Benutzerdatenbank. */
class JooqBenutzerDirectory(
    dataSource: DataSource,
) : BenutzerDirectory {
    private val db = DSL.using(dataSource, SQLDialect.POSTGRES)

    /** Inactive people have left the university. The port only allows students among them. */
    private val known = BENUTZER.AKTIV.isTrue.or(BENUTZER.ROLLE.eq(STUDENT))

    override fun find(kennung: Benutzerkennung): Benutzer? =
        db
            .selectFrom(BENUTZER)
            .where(BENUTZER.KENNUNG.eq(kennung.value))
            .and(known)
            .fetchOne()
            ?.let(::benutzer)

    override fun findMany(kennungen: Set<Benutzerkennung>): Map<Benutzerkennung, Benutzer> {
        val values = kennungen.map { it.value }.toTypedArray()
        return db
            .selectFrom(BENUTZER)
            // Only one parameter, however many there are.
            .where(BENUTZER.KENNUNG.eq(DSL.any(*values)))
            .and(known)
            .fetch(::benutzer)
            .associateBy { it.kennung }
    }

    override fun findStudenten(
        matrikelnummern: Set<Matrikelnummer>,
    ): Map<Matrikelnummer, Benutzer> {
        val nummern = matrikelnummern.map { it.value }.toTypedArray()
        return db
            .selectFrom(BENUTZER)
            // Only one parameter, however many there are.
            .where(BENUTZER.MATRIKELNUMMER.eq(DSL.any(*nummern)))
            .fetch(::benutzer)
            .associateBy { (it.rolle as BenutzerRolle.Student).matrikelnummer }
    }

    override fun searchPruefer(
        words: List<String>,
        without: Set<Benutzerkennung>,
        limit: Int,
    ): List<Benutzer> {
        val space = DSL.inline(" ")
        val text =
            DSL.concat(BENUTZER.VORNAME, space, BENUTZER.NACHNAME, space, BENUTZER.KENNUNG)
        return db
            .selectFrom(BENUTZER)
            .where(BENUTZER.ROLLE.eq(PRUEFER))
            .and(BENUTZER.AKTIV)
            .and(BENUTZER.KENNUNG.notIn(without.map { it.value }))
            .and(DSL.and(words.map(text::containsIgnoreCase)))
            .orderBy(BENUTZER.NACHNAME, BENUTZER.VORNAME, BENUTZER.KENNUNG)
            .limit(limit)
            .fetch(::benutzer)
    }

    /**
     * Compares the names here, because the database does not know their other spellings. There are
     * only a few thousand students.
     */
    override fun searchStudenten(
        words: List<String>,
        limit: Int,
    ): List<Benutzer> {
        val nameWords = words.associateWith(::NameWord)
        return db
            .selectFrom(BENUTZER)
            .where(BENUTZER.ROLLE.eq(STUDENT))
            .orderBy(BENUTZER.NACHNAME, BENUTZER.VORNAME, BENUTZER.MATRIKELNUMMER)
            .fetch()
            .asSequence()
            .filter { record ->
                val name =
                    PersonName(checkNotNull(record.vorname), checkNotNull(record.nachname))
                val matrikelnummer = checkNotNull(record.matrikelnummer)
                nameWords.all { (word, nameWord) ->
                    word in matrikelnummer || nameWord.isPartOf(name)
                }
            }.take(limit)
            .map(::benutzer)
            .toList()
    }
}

/** The messages do not contain the values, because logs must not contain personal data. */
private fun benutzer(record: BenutzerRecord) =
    Benutzer(
        kennung = checkNotNull(record.kennung?.let(Benutzerkennung::of)) { "Invalid Kennung" },
        vorname = checkNotNull(record.vorname),
        nachname = checkNotNull(record.nachname),
        rolle = record.rolle?.let { rolle(it, record) },
    )

private fun rolle(
    name: String,
    record: BenutzerRecord,
): BenutzerRolle =
    when (name) {
        STUDENT -> {
            val nummer = record.matrikelnummer?.let(Matrikelnummer::of)
            BenutzerRolle.Student(
                checkNotNull(nummer) { "Invalid Matrikelnummer" },
                record.studiengang?.let {
                    val id = checkNotNull(StudiengangId.of(it)) { "Invalid Studiengang" }
                    Studium(id, record.fachsemester)
                },
            )
        }
        PRUEFER -> BenutzerRolle.Pruefer
        PRUEFUNGSAMT -> BenutzerRolle.Pruefungsamt
        else -> error("Unknown Rolle in the Benutzerdatenbank")
    }
