package sigma.application

import sigma.domain.ActionOutcome
import sigma.domain.Benutzer
import sigma.domain.Benutzerkennung
import sigma.domain.BewertungArt
import sigma.domain.CommandRejection
import sigma.domain.ImportRow
import sigma.domain.PruefungsblockAendern
import sigma.domain.PruefungsblockAnlegen
import sigma.domain.PruefungsblockBewertungen
import sigma.domain.PruefungsblockEvent
import sigma.domain.PruefungsblockId
import sigma.domain.PruefungsblockKey
import sigma.domain.decide
import sigma.domain.key
import sigma.ports.KatalogReader
import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalTime

/** For example `26.01.2027` or `26.1.2027`. The four digits exclude years like 0026. */
private val DATUM = Regex("([0-9]{1,2})\\.([0-9]{1,2})\\.([1-9][0-9]{3})")

/** For example `08:00` or `8:00`, without seconds. */
private val BEGINN = Regex("([0-9]{1,2}):([0-9]{2})")

/** A row of a list of Pruefungsbloecke whose cells have been read, not checked yet. */
internal class ParsedRow(
    val row: ImportRow,
) {
    /** `null` without an ID and with an invalid one, see [idInvalid]. Any case is accepted. */
    val id: PruefungsblockId? = PruefungsblockId.of(row.id.lowercase())
    val idInvalid: Boolean = row.id.isNotEmpty() && id == null

    /** Kennungen as the cell names them. */
    val pruefer: Set<String> = parts(row.pruefer)

    /** A value that cannot be read is missing, so the rules report its field. */
    val input =
        PruefungsblockInput(
            datum = parseDatum(row.datum),
            beginn = parseBeginn(row.beginn),
            namen = row.namen.split('|'),
            art =
                when (row.art.lowercase()) {
                    "benotet" -> BewertungArt.BENOTET
                    "unbenotet" -> BewertungArt.UNBENOTET
                    else -> null
                },
            pruefer = pruefer,
            studiengaenge = parts(row.studiengaenge),
        )

    private fun parts(cell: String): Set<String> =
        cell
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()

    private fun parseDatum(text: String): LocalDate? {
        val (day, month, year) = DATUM.matchEntire(text)?.destructured ?: return null
        return try {
            LocalDate.of(year.toInt(), month.toInt(), day.toInt())
        } catch (_: DateTimeException) {
            null
        }
    }

    private fun parseBeginn(text: String): LocalTime? {
        val (hour, minute) = BEGINN.matchEntire(text)?.destructured ?: return null
        return try {
            LocalTime.of(hour.toInt(), minute.toInt())
        } catch (_: DateTimeException) {
            null
        }
    }
}

/** What the import does with one row. */
internal class PlannedRow(
    val row: ImportRow,
    /** The Pruefungsblock that the row names, `null` without a valid ID. */
    val id: PruefungsblockId?,
    val outcome: RowOutcome,
    /** Only a row that creates or changes has events. */
    val events: List<PruefungsblockEvent>,
)

/**
 * Decides what an import does with its rows, for the preview and for the confirmation alike. The
 * rows are checked from top to bottom, each one against the Katalog as the earlier rows leave it,
 * like entering them one after the other.
 */
internal class ImportPlanner(
    private val rules: StammdatenRules,
) {
    /** [people] are those with the Kennungen of the rows, as far as they are known. */
    fun plan(
        rows: List<ParsedRow>,
        people: Map<Benutzerkennung, Benutzer>,
        reader: KatalogReader,
    ): List<PlannedRow> {
        val checked = rows.map { rules.check(it.input, people::get) }
        val states = reader.load(rows.mapNotNull { it.id }.toSet())
        val sameDays = reader.withDatum(checked.mapNotNull { it.datum }.toSet())
        val plan = Plan(states, PlannedKatalog(sameDays, states))
        return rows.zip(checked, plan::next)
    }
}

/** The rows so far. [states] are the Pruefungsbloecke that the rows name, as they are stored. */
private class Plan(
    private val states: Map<PruefungsblockId, PruefungsblockBewertungen>,
    private val katalog: PlannedKatalog,
) {
    /** The first row with each ID, whatever became of it. */
    private val firstRows = mutableMapOf<PruefungsblockId, Int>()

    /** Collects all reasons against the row. Without one, the row changes the planned Katalog. */
    fun next(
        parsed: ParsedRow,
        checked: CheckedInput,
    ): PlannedRow {
        val row = parsed.row
        val id = parsed.id
        // No row is accepted twice for the same ID, so the stored state is the planned one.
        val state = id?.let(states::get)
        val reasons = idReasons(parsed, state).toMutableList()
        val idFits = reasons.isEmpty()
        reasons += inputReasons(row, checked)

        val holder = if (id == null) Holder.NewRow(row.number) else Holder.Stored(id)
        val key = key(checked)
        // Like a change by hand: whoever keeps the three values is not compared with others, so
        // that one of two equal Pruefungsbloecke can still be changed (ADR 5).
        val takesKey = key != null && key != state?.stammdaten?.key
        if (idFits && key != null && takesKey) {
            val others = katalog.others(key, holder)
            if (others.isNotEmpty()) {
                reasons += RowReason(RowReasonKind.EXISTS, row = others.filterNotNull().minOrNull())
            }
        }

        val stammdaten = checked.stammdaten
        var events = emptyList<PruefungsblockEvent>()
        if (idFits && stammdaten != null) {
            val command =
                if (state == null) {
                    PruefungsblockAnlegen(stammdaten)
                } else {
                    // The state under the lock is the seen one. What stands in for the version
                    // of a form is the comparison with the preview (ADR 7).
                    PruefungsblockAendern(state.letzteEventNummer, stammdaten)
                }
            when (val outcome = decide(state, command)) {
                is ActionOutcome.Accepted -> events = outcome.value
                is ActionOutcome.Rejected -> {
                    check(outcome.reason == CommandRejection.STAMMDATEN_LOCKED) {
                        "Unexpected rejection: ${outcome.reason}"
                    }
                    reasons += RowReason(RowReasonKind.LOCKED)
                }
            }
        }

        if (reasons.isNotEmpty()) {
            return PlannedRow(
                row,
                id,
                RowOutcome.Rejected(reasons),
                emptyList(),
            )
        }
        checkNotNull(stammdaten) { "Row ${row.number} has an error without a reason" }
        if (events.isEmpty()) return PlannedRow(row, id, RowOutcome.Unchanged, emptyList())
        if (key != null && takesKey) katalog.put(holder, key, madeBy = row.number)
        val outcome =
            if (state ==
                null
            ) {
                RowOutcome.Created
            } else {
                RowOutcome.Changed(state.stammdaten, stammdaten)
            }
        return PlannedRow(row, id, outcome, events)
    }

    private fun idReasons(
        parsed: ParsedRow,
        state: PruefungsblockBewertungen?,
    ): List<RowReason> =
        buildList {
            if (parsed.idInvalid) add(RowReason(RowReasonKind.ID_INVALID, parsed.row.id))
            val id = parsed.id ?: return@buildList
            val first = firstRows.putIfAbsent(id, parsed.row.number)
            if (first != null) add(RowReason(RowReasonKind.ID_TWICE, row = first))
            if (state?.entfernt == true) add(RowReason(RowReasonKind.REMOVED))
        }

    /** One reason for every error of the rules, with the value as the cell contains it. */
    private fun inputReasons(
        row: ImportRow,
        checked: CheckedInput,
    ): List<RowReason> =
        buildList {
            if (InputError.DATUM in checked.errors) add(RowReason(RowReasonKind.DATUM, row.datum))
            if (InputError.BEGINN in
                checked.errors
            ) {
                add(RowReason(RowReasonKind.BEGINN, row.beginn))
            }
            if (InputError.NAMEN in checked.errors) add(RowReason(RowReasonKind.NAMEN))
            if (InputError.ART in checked.errors) add(RowReason(RowReasonKind.ART, row.art))
            checked.unknownPruefer.forEach { add(RowReason(RowReasonKind.PRUEFER_UNKNOWN, it)) }
            checked.notPruefer.forEach { add(RowReason(RowReasonKind.PRUEFER_WITHOUT_ROLLE, it)) }
            checked.unknownStudiengaenge.forEach {
                add(RowReason(RowReasonKind.STUDIENGANG_UNKNOWN, it))
            }
        }

    /** `null` unless Datum, Beginn and names are all valid, also if other values have errors. */
    private fun key(checked: CheckedInput): PruefungsblockKey? {
        val datum = checked.datum ?: return null
        val beginn = checked.beginn ?: return null
        val namen = checked.namen ?: return null
        return PruefungsblockKey(datum, beginn, namen.toSet())
    }
}

/** Who has Datum, Beginn and names: a stored Pruefungsblock, or a row that creates a new one. */
private sealed interface Holder {
    data class Stored(
        val id: PruefungsblockId,
    ) : Holder

    data class NewRow(
        val number: Int,
    ) : Holder
}

/**
 * Datum, Beginn and names of the Pruefungsbloecke on the days of the rows, as the rows so far leave
 * them. A rejected row leaves nothing here.
 */
private class PlannedKatalog(
    sameDays: Map<PruefungsblockId, PruefungsblockKey>,
    states: Map<PruefungsblockId, PruefungsblockBewertungen>,
) {
    private val keys = mutableMapOf<Holder, PruefungsblockKey>()

    /** With the number of the row that gave the holder this key, `null` for a stored one. */
    private val holders = mutableMapOf<PruefungsblockKey, MutableMap<Holder, Int?>>()

    init {
        // The loaded states count for the Pruefungsbloecke of the rows, also if somebody has
        // saved between the two queries of a preview.
        sameDays.filterKeys { it !in states }.forEach { (id, key) -> put(Holder.Stored(id), key) }
        states.filterValues { !it.entfernt }.forEach { (id, state) ->
            put(Holder.Stored(id), state.stammdaten.key)
        }
    }

    /**
     * Everybody else with this [key]: one entry each, the number of the row that made it so or
     * `null` for a stored Pruefungsblock.
     */
    fun others(
        key: PruefungsblockKey,
        holder: Holder,
    ): Collection<Int?> = holders[key].orEmpty().filterKeys { it != holder }.values

    /** The [holder] gives up what it had, so that a later row may take it. */
    fun put(
        holder: Holder,
        key: PruefungsblockKey,
        madeBy: Int? = null,
    ) {
        keys.put(holder, key)?.let { holders[it]?.remove(holder) }
        holders.getOrPut(key, ::mutableMapOf)[holder] = madeBy
    }
}
