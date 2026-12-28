# ADR 6: Events pro Prüfungsblock, ein Event pro geänderter Bewertung

Status: angenommen (22.12.2026), geändert (28.12.2026)

## Kontext

Fachliche Regeln betreffen Prüfungsblock und Bewertungen zusammen, zum Beispiel "Abschluss nur mit
mindestens einer Bewertung". Ein Upload ändert viele Bewertungen auf einmal, die Historie wird aber
pro Bewertung angezeigt.

Der Prüfungsplan enthält keine IDs, weder für die Prüfungen des Hauptsystems noch für die
Prüfungsblöcke. Alle Stammdaten können sich ändern.

## Entscheidung

- Jeder Prüfungsblock ist ein Aggregate. Seine Events für Stammdaten, Bewertungen und Abschluss
  bilden genau eine fortlaufend nummerierte Folge, seine Historie. Andere Events gibt es nicht.
- Die ID eines Prüfungsblocks ist eine UUID. sigma erzeugt sie beim Anlegen. Nur die Liste für den
  Import kann sie mitbringen, damit eine später geänderte Zeile ihren Prüfungsblock wiederfindet.
  Eine ID aus dem Hauptsystem oder dem Prüfungsplan gibt es nicht. Die ID ändert sich nie und ist
  der Schlüssel, unter dem die Events gespeichert sind.
- Ein Upload erzeugt ein Event pro geänderter Bewertung, nicht eines für die ganze Datei. Alle
  Events eines Uploads gehören zu demselben Änderungsvorgang.
- Ein entfernter Prüfungsblock bleibt entfernt. Wer ihn noch einmal anlegt, legt einen neuen mit
  neuer ID an.

## Folgen

- Die Historie einer Bewertung ist ohne Auswertung ganzer Dateien ablesbar.
- Ein altes Formular trifft nie einen neu angelegten Prüfungsblock, weil es die alte ID enthält.
- Menschen finden einen Prüfungsblock über seine Namen, sein Datum und seine Prüfer, nicht über die
  ID.
- Eine Liste findet ihre Prüfungsblöcke über die ID wieder, auch wenn sich Datum, Beginn oder Namen
  geändert haben. Wer eine Liste schreibt, erzeugt die IDs neuer Zeilen zufällig oder lässt sie
  leer. Eine UUID wird nicht aus Versehen ein zweites Mal vergeben, eine neue Liste trifft deshalb
  keinen alten Prüfungsblock.
- Um eine Änderung zu prüfen, wird der Prüfungsblock mit allen Einträgen geladen. Listen, Suche und
  Übersichten lesen direkt aus den abgeleiteten Tabellen.
