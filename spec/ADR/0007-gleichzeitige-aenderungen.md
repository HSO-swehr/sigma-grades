# ADR 7: Sperre pro Prüfungsblock und Vergleich mit dem gesehenen Stand

Status: angenommen (22.12.2026), geändert (24.12.2026)

## Kontext

Prüfer und Prüfungsamt können denselben Prüfungsblock gleichzeitig bearbeiten. Änderungen dürfen
sich nicht unbemerkt überschreiben.

## Entscheidung

- Beim Speichern wird der Prüfungsblock über seine ID für die Dauer der Transaktion gesperrt
  (`pg_advisory_xact_lock`). Gleichzeitige Änderungen laufen nacheinander, jede wird gegen den
  neuesten Stand geprüft.
- Jeder Befehl enthält den Stand, den der Benutzer gesehen hat, soweit er wichtig ist. Beim Ändern
  und Löschen einer Bewertung ist das deren letztes Event, sonst die Version des Prüfungsblocks.
- Hat sich dieser Stand geändert, wird abgelehnt und der neue gezeigt.
- Die ID des Prüfungsblocks und die Nummer des Events sind zusätzlich in der Datenbank gemeinsam
  eindeutig.

## Folgen

- Niemand schließt einen Prüfungsblock ab, in den kurz zuvor andere Bewertungen hochgeladen wurden.
- Änderungen an verschiedenen Bewertungen desselben Prüfungsblocks stören sich nicht.
- Benutzer müssen eine abgelehnte Eingabe wiederholen. Beim Hinzufügen von Bewertungen und bei
  Stammdaten bleiben die Eingaben erhalten.
