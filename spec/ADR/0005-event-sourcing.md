# ADR 5: Event Sourcing für alle fachlichen Daten

Status: angenommen (22.12.2026), geändert (26.12.2026)

## Kontext

Bewertungen müssen revisionssicher abgelegt werden: Jede Änderung wird mit Zeitpunkt, altem und
neuem Wert, Benutzer und Begründung gesichert. Änderungen am Prüfungskatalog werden ebenfalls
protokolliert.

## Entscheidung

Prüfungskatalog und Bewertungen werden als Events gespeichert. Das Eventlog ist die einzige Quelle
der Wahrheit. Für Abfragen gibt es Tabellen mit dem aktuellen Stand, die in derselben Transaktion
aktualisiert werden. Entscheidungen beruhen auf den Events, nicht auf diesen Tabellen.

Die einzige Ausnahme: Ob es einen Prüfungsblock schon gibt
([requirements.md, Abschnitt 4.1](../requirements.md#41-prüfungskatalog)), wird beim Anlegen, beim
Ändern und beim Import in den abgeleiteten Tabellen nachgesehen. Die Frage betrifft alle
Prüfungsblöcke und ist keine Regel der Events eines einzelnen.

Nicht im Eventlog stehen Sitzungen, das aktuelle Semester und die Personendaten aus dem
Benutzerverzeichnis ([ADR 8](0008-benutzerverzeichnis.md)). Sie gehören der Hochschule.

## Folgen

- Die Historie jeder Bewertung ist direkt ablesbar.
- Die Tabellen mit dem aktuellen Stand sind jederzeit neu berechenbar. Ein Vergleich mit dem
  Eventlog läuft jede Nacht und nach jedem Update.
- Alte Events müssen dauerhaft lesbar bleiben. Jede Version hat ein Beispiel als Testdatei.
- **Strengere Regeln:** Beim Lesen entstehen die Werte eines Events mit den heutigen Typen, zum
  Beispiel Kennung, Matrikelnummer und ID eines Studiengangs. Wird dort eine Regel strenger, ist ein
  altes Event nicht mehr lesbar, und ein einziges unlesbares Event sperrt seinen ganzen
  Prüfungsblock. Deshalb werden diese Typen nur großzügiger, oder das Format bekommt eine eigene
  Funktion zum Lesen. Eine neue Einschränkung für Eingaben gehört in `decide` oder in den
  Anwendungsfall.
- **Großzügigere Regeln:** Ein neuer Wert einer Bewertung oder eine gelockerte Regel ändert, was
  die vorige Version lesen kann, obwohl Typ und Version des Formats gleich bleiben. Immer wenn sich
  ändert, welche Werte sigma annimmt, wird deshalb die Rückkehr zur vorigen Version bewertet
  ([ADR 15](0015-update-hinter-wartungsseite.md)). Das Ergebnis steht in den
  [Notizen zu den Releases](../../deploy/RELEASES.md).
- **Unlesbares Event in Produktion:** Die Zeile wird nie korrigiert. Eine neue Version von sigma
  bekommt eine Funktion, die sie liest. Bis dahin meldet jede Seite des betroffenen Prüfungsblocks
  einen technischen Fehler.
- Bis zum ersten Event in Produktion, das im Piloten entsteht (U27), dürfen ein Format und sein
  Beispiel an Ort und Stelle geändert werden. Das Testsystem wird nach einer solchen Änderung
  zurückgesetzt.
- Schreibt eine neue Version der Anwendung neue Eventformate, ist die Rückkehr zur vorigen
  eingeschränkt ([ADR 15](0015-update-hinter-wartungsseite.md)).
- Das Löschen personenbezogener Daten nach Ablauf der Fristen braucht ein eigenes Verfahren. Es ist
  noch offen.
- Probebuchungen im Produktivsystem gibt es nicht, weil Events dauerhaft sind.
- Legen zwei Personen gleichzeitig denselben Prüfungsblock an, kann er doppelt entstehen. Das
  schadet nicht: Das Prüfungsamt entfernt den zweiten, solange er keine Bewertungen hat. Deshalb
  gibt es dafür weder einen eindeutigen Index noch eine Sperre. Dasselbe gilt, wenn zwei
  gleichzeitige Änderungen zwei Prüfungsblöcke gleich machen. Das Prüfungsamt ändert dann einen von
  beiden noch einmal.
- Die Ausnahme davon sind Importe: Sie laufen nacheinander, mit einer Sperre für alle Importe.
  Sonst könnte derselbe Import, zweimal bestätigt, bis zu 2000 Prüfungsblöcke doppelt erstellen.
  Wer genau während eines Imports von Hand einen Prüfungsblock anlegt oder ändert, kann weiterhin
  einen doppelten erzeugen.
