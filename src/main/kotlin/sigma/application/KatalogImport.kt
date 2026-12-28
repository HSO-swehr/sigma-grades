package sigma.application

import sigma.domain.Aenderungsvorgang
import sigma.domain.Benutzer
import sigma.domain.Benutzerkennung
import sigma.domain.BewertungArt
import sigma.domain.ImportFile
import sigma.domain.ImportFileError
import sigma.domain.ImportRow
import sigma.domain.MAX_IMPORT_ROWS
import sigma.domain.MAX_IMPORT_TEXT
import sigma.domain.PruefungsblockId
import sigma.domain.PruefungsblockScope
import sigma.domain.PruefungsblockStammdaten
import sigma.domain.Studiengang
import sigma.domain.StudiengangId
import sigma.ports.BenutzerDirectory
import sigma.ports.ImportFileReader
import sigma.ports.PruefungsblockRepository
import sigma.ports.StudiengangDirectory
import java.time.LocalDate
import java.time.LocalTime

/** The first row of a file has the headers. */
private const val FIRST_ROW = 2

/**
 * Imports a list of Pruefungsbloecke (user story U20): a row with the ID of a Pruefungsblock
 * replaces its Stammdaten, every other row creates one. Only allowed with
 * [Aktion.KATALOG_BEARBEITEN]. Without it, no file is read.
 *
 * Nothing is saved before somebody has seen what will happen. The confirmation decides again, and
 * saves only if every row gives the result that the preview has shown (ADR 11).
 */
class KatalogImport(
    private val files: ImportFileReader,
    private val repository: PruefungsblockRepository,
    private val directory: BenutzerDirectory,
    private val studiengaenge: StudiengangDirectory,
    rules: StammdatenRules,
) {
    private val planner = ImportPlanner(rules)

    fun allowed(benutzer: AngemeldeterBenutzer): Boolean = scope(benutzer) != null

    /** Reads the [file] and says what its import would do. Saves nothing. */
    fun check(
        benutzer: AngemeldeterBenutzer,
        file: ByteArray,
    ): ImportCheck {
        val scope = scope(benutzer) ?: return ImportCheck.NotAllowed
        return when (val read = files.read(file)) {
            is ImportFile.Unreadable -> ImportCheck.Unreadable(read.error)
            is ImportFile.Rows -> {
                val rows = read.rows.map(::ParsedRow)
                val people = people(rows)
                val reader = repository.reader(scope)
                val planned = planner.plan(rows, people, reader)
                ImportCheck.Checked(preview(planned, people, reader.count()))
            }
        }
    }

    /**
     * Imports the rows if every one still gives the result that its preview has [shown].
     * Otherwise nothing is saved, and the answer is the preview of today.
     *
     * Imports run one after the other, each with the Pruefungsbloecke of its list locked (ADR 5,
     * ADR 7). So the same confirmation twice creates nothing twice: the second one finds what the
     * first has saved.
     */
    fun confirm(
        benutzer: AngemeldeterBenutzer,
        shown: List<ShownRow>,
    ): ImportConfirmation {
        val scope = scope(benutzer) ?: return ImportConfirmation.NotAllowed
        if (!valid(shown)) return ImportConfirmation.Invalid
        val rows = shown.map { ParsedRow(it.row) }
        // Before the transaction, so that whoever holds the lock for imports needs no second
        // connection to the database.
        val people = people(rows)
        val newIds =
            rows
                .filter { it.id == null && !it.idInvalid }
                .associate { it.row.number to PruefungsblockId.create() }
        val ids = rows.mapNotNull { it.id }.toSet() + newIds.values
        val aenderungsvorgang =
            Aenderungsvorgang(benutzer.kennung, benutzer.rolle, "Prüfungsblöcke importiert")
        var planned = emptyList<PlannedRow>()
        var existing = 0
        var same = false
        var imported = false
        repository.changeMany(aenderungsvorgang, scope, ids) { reader ->
            planned = planner.plan(rows, people, reader)
            existing = reader.count()
            same = planned.map { it.outcome.shown } == shown.map { it.shown }
            val writing = if (same) planned.filter { it.events.isNotEmpty() } else emptyList()
            imported = writing.isNotEmpty()
            writing.associate { (it.id ?: newIds.getValue(it.row.number)) to it.events }
        }
        return if (imported) {
            ImportConfirmation.Imported(ImportNumbers.of(planned.map { it.outcome }, existing))
        } else {
            ImportConfirmation.NotImported(preview(planned, people, existing), differs = !same)
        }
    }

    private fun scope(benutzer: AngemeldeterBenutzer): PruefungsblockScope.All? =
        Rechte.scope(benutzer, Aktion.KATALOG_BEARBEITEN) as? PruefungsblockScope.All

    /** One request for all rows, not one per row. */
    private fun people(rows: List<ParsedRow>): Map<Benutzerkennung, Benutzer> =
        findMany(rows.flatMap { it.pruefer }.mapNotNull(Benutzerkennung::of).toSet())

    private fun findMany(kennungen: Set<Benutzerkennung>): Map<Benutzerkennung, Benutzer> =
        if (kennungen.isEmpty()) emptyMap() else directory.findMany(kennungen)

    /** Adds the names that the page shows. The names are not compared at the confirmation. */
    private fun preview(
        planned: List<PlannedRow>,
        people: Map<Benutzerkennung, Benutzer>,
        existing: Int,
    ): ImportPreview {
        val changes = planned.mapNotNull { it.outcome as? RowOutcome.Changed }
        val pruefer = changes.flatMap { it.addedPruefer + it.removedPruefer }.toSet()
        val known = people.filterKeys { it in pruefer }
        return ImportPreview(
            rows = planned.map { PreviewRow(it.row, it.outcome) },
            // Those who go are not named in the file.
            pruefer = known + findMany(pruefer - known.keys),
            studiengaenge =
                changes
                    .flatMap { it.addedStudiengaenge + it.removedStudiengaenge }
                    .toSet()
                    .mapNotNull(studiengaenge::find)
                    .associateBy { it.id },
            existing = existing,
        )
    }

    /** What a preview can have sent: the rows of one file, within its limits. */
    private fun valid(rows: List<ShownRow>): Boolean {
        val numbers = rows.map { it.row.number }
        val ascending = numbers.zipWithNext().all { (earlier, later) -> earlier < later }
        val text = rows.sumOf { it.row.textLength.toLong() }
        return rows.size in 1..MAX_IMPORT_ROWS &&
            numbers.first() >= FIRST_ROW &&
            ascending &&
            text <= MAX_IMPORT_TEXT
    }
}

/** A row with everything that its preview has said about it, see [RowOutcome.shown]. */
class ShownRow(
    val row: ImportRow,
    val shown: List<String>,
)

sealed interface ImportCheck {
    data class Checked(
        val preview: ImportPreview,
    ) : ImportCheck

    /** The file is no list of Pruefungsbloecke. */
    data class Unreadable(
        val error: ImportFileError,
    ) : ImportCheck

    data object NotAllowed : ImportCheck
}

sealed interface ImportConfirmation {
    data class Imported(
        val numbers: ImportNumbers,
    ) : ImportConfirmation

    /**
     * Nothing was saved. [differs] says that a row gives another result than its preview has
     * shown. Without it, there was nothing to create or change.
     */
    data class NotImported(
        val preview: ImportPreview,
        val differs: Boolean,
    ) : ImportConfirmation

    /** No preview has sent these rows. Nothing was saved. */
    data object Invalid : ImportConfirmation

    data object NotAllowed : ImportConfirmation
}

/** What the import of a list would do. */
class ImportPreview(
    /** All rows, in the order of the file. */
    val rows: List<PreviewRow>,
    /** The Pruefer that come and go, without those who are missing in the Benutzerverzeichnis. */
    val pruefer: Map<Benutzerkennung, Benutzer>,
    /** The Studiengaenge that come and go, without those that are not in the list any more. */
    val studiengaenge: Map<StudiengangId, Studiengang>,
    /** The number of Pruefungsbloecke before the import. */
    val existing: Int,
) {
    val numbers = ImportNumbers.of(rows.map { it.outcome }, existing)
}

class PreviewRow(
    val row: ImportRow,
    val outcome: RowOutcome,
)

/** How many rows have which outcome, and how many Pruefungsbloecke stay as they are. */
data class ImportNumbers(
    val created: Int,
    val changed: Int,
    val rejected: Int,
    /** The Pruefungsbloecke before the import, of which the import changes [changed]. */
    val existing: Int,
) {
    /** All existing Pruefungsbloecke that the import does not change, also if a row refuses them. */
    val unchanged: Int get() = existing - changed

    companion object {
        fun of(
            outcomes: List<RowOutcome>,
            existing: Int,
        ) = ImportNumbers(
            created = outcomes.count { it is RowOutcome.Created },
            changed = outcomes.count { it is RowOutcome.Changed },
            rejected = outcomes.count { it is RowOutcome.Rejected },
            existing = existing,
        )
    }
}

/** What the import does with a row. */
sealed interface RowOutcome {
    /** The row has no ID, or one that no Pruefungsblock has yet. */
    data object Created : RowOutcome

    /** The row replaces the Stammdaten [before] of the Pruefungsblock with its ID. */
    data class Changed(
        val before: PruefungsblockStammdaten,
        val after: PruefungsblockStammdaten,
    ) : RowOutcome {
        /** The new values, each `null` if it stays. */
        val datum: LocalDate? get() = after.datum.takeIf { it != before.datum }
        val beginn: LocalTime? get() = after.beginn.takeIf { it != before.beginn }

        /** Another order is a change as well. */
        val namen: List<String>? get() = after.namen.takeIf { it != before.namen }
        val art: BewertungArt? get() = after.art.takeIf { it != before.art }
        val addedPruefer get() = (after.pruefer - before.pruefer).sortedBy { it.value }
        val removedPruefer get() = (before.pruefer - after.pruefer).sortedBy { it.value }
        val addedStudiengaenge
            get() = (after.studiengaenge - before.studiengaenge).sortedBy { it.value }
        val removedStudiengaenge
            get() = (before.studiengaenge - after.studiengaenge).sortedBy { it.value }

        /** Without the data, because logs must not contain names. */
        override fun toString() = "Changed"
    }

    /** The row equals the Pruefungsblock with its ID. */
    data object Unchanged : RowOutcome

    /** With all reasons at once. Nothing happens to the Pruefungsblock of the row. */
    data class Rejected(
        val reasons: List<RowReason>,
    ) : RowOutcome
}

/**
 * Everything that the preview says about a row, in a fixed notation. It travels in the form of the
 * confirmation, which saves only if every row still gives the same texts (ADR 11). The page is
 * drawn from the same outcome, so the texts cover what the page shows.
 *
 * People appear with the Kennung and Studiengaenge with the ID. Somebody who got another name
 * meanwhile is no other result.
 */
val RowOutcome.shown: List<String>
    get() =
        when (this) {
            RowOutcome.Created -> listOf("created")
            RowOutcome.Unchanged -> listOf("unchanged")
            is RowOutcome.Rejected ->
                listOf("rejected") + reasons.map { "${it.kind} ${it.row ?: "-"} ${it.text}" }
            is RowOutcome.Changed ->
                listOf("changed", "old Datum ${before.datum}", "old Beginn ${before.beginn}") +
                    before.namen.map { "old Name $it" } +
                    listOfNotNull(
                        datum?.let { "new Datum $it" },
                        beginn?.let { "new Beginn $it" },
                    ) +
                    namen.orEmpty().map { "new Name $it" } +
                    listOfNotNull(art?.let { "new Art $it" }) +
                    addedPruefer.map { "added Pruefer ${it.value}" } +
                    removedPruefer.map { "removed Pruefer ${it.value}" } +
                    addedStudiengaenge.map { "added Studiengang ${it.value}" } +
                    removedStudiengaenge.map { "removed Studiengang ${it.value}" }
        }

/** In the order in which a row lists its reasons. */
enum class RowReasonKind {
    /** The cell is not empty and contains no ID. */
    ID_INVALID,

    /** An earlier row has the same ID, whatever became of that row. */
    ID_TWICE,

    /** The ID belongs to a removed Pruefungsblock, which stays removed (ADR 6). */
    REMOVED,
    DATUM,
    BEGINN,
    NAMEN,
    ART,

    /** Nobody has this Kennung. */
    PRUEFER_UNKNOWN,
    PRUEFER_WITHOUT_ROLLE,
    STUDIENGANG_UNKNOWN,

    /** Another Pruefungsblock has the same Datum, Beginn and names (requirements, section 4.1). */
    EXISTS,

    /** Datum, Beginn, Namen or Art would change while there are Bewertungen. */
    LOCKED,
}

/** Why a row is rejected, with the value that it is about (user story U20). */
data class RowReason(
    val kind: RowReasonKind,
    /** As the cell contains it. Empty if the value is missing or the reason names none. */
    val text: String = "",
    /**
     * The earlier row that has the same ID, or that has made another Pruefungsblock the same.
     * `null` for all other reasons, and if a stored Pruefungsblock is the same.
     */
    val row: Int? = null,
) {
    /** Without the text, because logs must not contain names. */
    override fun toString() = "RowReason($kind)"
}
