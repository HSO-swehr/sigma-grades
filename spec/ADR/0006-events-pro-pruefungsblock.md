# ADR 6: Events pro Prüfungsblock, ein Event pro geänderter Bewertung

Status: angenommen (22.12.2026), geändert (24.12.2026)

## Kontext

Fachliche Regeln betreffen Prüfungsblock und Bewertungen zusammen, zum Beispiel "Abschluss nur mit
mindestens einer Bewertung". Ein Upload ändert viele Bewertungen auf einmal, die Historie wird aber
pro Bewertung angezeigt.

Der Prüfungsplan enthält keine IDs, weder für die Prüfungen des Hauptsystems noch für die
Prüfungsblöcke. Alle Stammdaten können sich ändern, auch das Semester.

## Entscheidung

- Jeder Prüfungsblock ist ein Aggregate. Seine Events für Stammdaten, Bewertungen und Abschluss
  bilden genau eine fortlaufend nummerierte Folge, seine Historie. Andere Events gibt es nicht.
- Die ID eines Prüfungsblocks ist eine UUID, die sigma beim Anlegen erzeugt. Eine ID von außen gibt
  es nicht. Sie ändert sich nie und ist der Schlüssel, unter dem die Events gespeichert sind.
- Ein Upload erzeugt ein Event pro geänderter Bewertung, nicht eines für die ganze Datei. Alle
  Events eines Uploads haben dieselbe Vorgangs-ID.
- Ein entfernter Prüfungsblock bleibt entfernt. Wer ihn noch einmal anlegt, legt einen neuen mit
  neuer ID an.

## Folgen

- Die Historie einer Bewertung ist ohne Auswertung ganzer Dateien ablesbar.
- Ein altes Formular trifft nie einen neu angelegten Prüfungsblock, weil es die alte ID enthält.
- Menschen finden einen Prüfungsblock über seine Namen, sein Datum und seine Prüfer, nicht über die
  ID.
- Um eine Änderung zu prüfen, wird der Prüfungsblock mit allen Einträgen geladen. Listen, Suche und
  Übersichten lesen direkt aus den abgeleiteten Tabellen.
