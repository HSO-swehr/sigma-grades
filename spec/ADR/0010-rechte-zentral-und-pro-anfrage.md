# ADR 10: Rechte an einer Stelle prüfen und bei jeder Anfrage lesen

Status: angenommen (22.12.2026)

## Kontext

Das System enthält sensible Daten. Studierende und Dozenten dürfen nur ihre Noten sehen. Wird
jemandem eine Rolle entzogen, soll das nicht erst nach dem nächsten Login wirken.

## Entscheidung

- Alle Rechte stehen im Code an einer Stelle in `application`. Jeder Anwendungsfall verlangt den
  angemeldeten Benutzer als Parameter.
- Die Sitzung enthält nur die Kennung und die beim Login geprüfte Matrikelnummer. Rollen,
  Aktivstatus, Sperre und die Zuordnung zur Prüfung werden bei jeder Anfrage gelesen.
- In der Anwendung lassen sich keine Rollen vergeben. Sie kommen aus der Benutzerdatenbank, die
  Rolle Prüfungsamt notfalls aus der Konfiguration auf der VM (A6).
- Es gibt keine Rolle Admin. Technische Einstellungen werden auf der VM vorgenommen (A7).

**Nicht gewählt:** eine Version der Berechtigungen in der Sitzung. Sie ist nicht nötig, weil ohnehin
bei jeder Anfrage gelesen wird.

## Folgen

- Ein Rechteentzug wirkt sofort, auch bei offenen Formularen.
- Jede Anfrage liest zusätzlich aus der Benutzerdatenbank.
- Tests prüfen jede Zelle der Rechtetabelle, auch die verbotenen.
