# ADR 10: Rechte an einer Stelle prüfen und bei jeder Anfrage lesen

Status: angenommen (22.12.2026), geändert (28.12.2026)

## Kontext

Das System enthält sensible Daten. Studenten und Prüfer dürfen nur ihre Noten sehen. Wird
jemandem eine Rolle entzogen, soll das nicht erst nach dem nächsten Login wirken.

## Entscheidung

- Alle Rechte stehen im Code an einer Stelle in `application`. Jeder Anwendungsfall verlangt den
  angemeldeten Benutzer als Parameter.
- Die Sitzung enthält von den Angaben zur Person nur die Kennung und die beim Login geprüfte
  Matrikelnummer. Die Rolle und die Zuordnung zum Prüfungsblock werden bei jeder Anfrage gelesen.
- Daneben merkt sich die Sitzung, was der Benutzer zuletzt für die Liste des Prüfungsamts ausgewählt
  und gesucht hat (U14), und seine letzte Suche nach Studenten (U17). Davon hängt kein Recht ab, und
  ohne die Rolle Prüfungsamt wirkt es nicht.
- In der Anwendung lassen sich keine Rollen vergeben. Sie kommen aus dem Benutzerverzeichnis
  ([ADR 8](0008-benutzerverzeichnis.md)), die Rolle Prüfungsamt notfalls aus der Konfiguration auf
  der VM.
- Es gibt keine Rolle Admin. Technische Einstellungen werden auf der VM vorgenommen.
- Eine Abfrage über mehrere Prüfungsblöcke verlangt als Parameter, was sie liefern darf: alle
  Prüfungsblöcke, die einer Kennung oder, für die eigenen Bewertungen eines Studenten, die
  Bewertungen seiner Matrikelnummer. Nur die Stelle mit den Rechten erzeugt diesen Wert, anderer
  Code lässt sich nicht übersetzen. So entsteht keine Abfrage ohne Einschränkung aus Versehen.

**Nicht gewählt:** eine Version der Berechtigungen in der Sitzung. Sie ist nicht nötig, weil ohnehin
bei jeder Anfrage gelesen wird.

## Folgen

- Ein Rechteentzug wirkt sofort, auch bei offenen Formularen.
- Jede Anfrage liest zusätzlich aus dem Benutzerverzeichnis. Liegt es nicht in der eigenen
  Datenbank, hängt jede Seite davon ab, dass es erreichbar und schnell ist.
- Tests prüfen jede Zelle der Rechtetabelle, auch die verbotenen.
