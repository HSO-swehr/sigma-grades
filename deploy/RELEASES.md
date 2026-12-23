# Releases

What the operators need to know about each version. The newest one comes first.

Every section lists the event formats that the version writes for the first time, one per line, or
says that there are none. After the approval of an update, returning to the previous version is only
possible if there are none, because the previous version cannot read new formats
([ADR 15](../spec/ADR/0015-update-hinter-wartungsseite.md)).

A test compares the lines with the formats in the code, so every format appears exactly once.

## Unreleased

This will be the first version in production, so there is no previous one to return to.

New event formats:

- `PruefungAngelegt` version 1
- `PruefungStammdatenGeaendert` version 1
- `PruefungEntfernt` version 1
- `BewertungEingetragen` version 1
- `BewertungGeaendert` version 1
- `BewertungGeloescht` version 1
- `AbweichenderNameBestaetigt` version 1
- `PruefungAbgeschlossen` version 1
- `PruefungAbschlussAufgehoben` version 1
