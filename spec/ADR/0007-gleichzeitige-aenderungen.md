# ADR 7: Sperre pro Prüfungsblock und Vergleich mit dem gesehenen Stand

Status: angenommen (22.12.2026), geändert (26.12.2026)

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
- Der Import einer Liste von Prüfungsblöcken sperrt alle Prüfungsblöcke seiner Liste, in
  aufsteigender Reihenfolge der IDs. Vorher wartet er auf andere Importe
  ([ADR 5](0005-event-sourcing.md)), deshalb können zwei Transaktionen nie gegenseitig aufeinander
  warten. Sein Formular enthält keine Version. Stattdessen vergleicht der Server, ob jede Zeile
  dasselbe Ergebnis liefert wie in der Vorschau ([ADR 11](0011-vorschau-im-formular.md)).

## Folgen

- Niemand schließt einen Prüfungsblock ab, in den kurz zuvor andere Bewertungen hochgeladen wurden.
- Änderungen an verschiedenen Bewertungen desselben Prüfungsblocks stören sich nicht.
- Benutzer müssen eine abgelehnte Eingabe wiederholen. Beim Hinzufügen von Bewertungen und bei
  Stammdaten bleiben die Eingaben erhalten.
