# ADR 6: Eine Prüfung ist ein Stream, ein Event pro geänderter Bewertung

Status: angenommen (22.12.2026)

## Kontext

Fachliche Regeln betreffen Prüfung und Bewertungen zusammen, zum Beispiel "Abschluss nur mit mindestens
einer Bewertung". Ein Upload ändert viele Bewertungen auf einmal, die Historie wird aber pro Bewertung
angezeigt.

## Entscheidung

- Jede Prüfung ist ein Aggregate mit genau einem Stream für Katalogdaten, Bewertungen und Abschluss.
  Andere Streams gibt es nicht.
- Ein Upload erzeugt ein Event pro geänderter Bewertung, nicht eines für die ganze Datei. Alle Events
  eines Uploads haben dieselbe Vorgangs-ID.
- Wird eine entfernte Prüfung mit derselben ID neu angelegt, setzen ihre Events den bisherigen Stream
  fort (A10).

## Folgen

- Die Historie einer Bewertung ist ohne Auswertung ganzer Dateien ablesbar.
- Die Version zählt auch nach Entfernen und Neuanlegen weiter. Ein altes Formular trifft deshalb nie eine
  neu angelegte Prüfung.
- Um eine Änderung zu prüfen, wird die Prüfung mit allen Einträgen geladen. Listen, Suche und Übersichten
  lesen direkt aus den abgeleiteten Tabellen.
