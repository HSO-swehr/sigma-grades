# Releases

What the operators need to know about each version. The newest one comes first.

Every section lists the event formats that the version writes for the first time, one per line, or
says that there are none. After the approval of an update, returning to the previous version is only
possible if there are none, because the previous version cannot read new formats
([ADR 15](../spec/ADR/0015-update-hinter-wartungsseite.md)).

A test compares the lines with the formats in the code, so every format appears exactly once.

A section also says if its version changes which values an existing format accepts, for example a
new Bewertung. The list of formats stays the same then, but the previous version may not be able to
read such a value ([ADR 5](../spec/ADR/0005-event-sourcing.md)).

## Unreleased

This will be the first version in production, so there is no previous one to return to.

New event formats:

- `PruefungsblockAngelegt` version 1
- `PruefungsblockStammdatenGeaendert` version 1
- `PruefungsblockEntfernt` version 1
- `BewertungEingetragen` version 1
- `BewertungGeaendert` version 1
- `BewertungGeloescht` version 1
- `AbweichenderNameBestaetigt` version 1
- `PruefungsblockAbgeschlossen` version 1
- `PruefungsblockAbschlussAufgehoben` version 1
