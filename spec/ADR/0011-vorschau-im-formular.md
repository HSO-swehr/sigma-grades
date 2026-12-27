# ADR 11: Vorschau vollständig im Formular, ohne Signatur

Status: angenommen (22.12.2026), geändert (27.12.2026)

## Kontext

Vor dem Speichern eines Uploads oder Imports bestätigt der Benutzer eine Vorschau. Der Server muss
danach wissen, was bestätigt wurde.

## Entscheidung

Die Vorschau steht vollständig im Bestätigungsformular, der Server merkt sich nichts. Die Zeilen
stehen als ein einziges JSON-Feld im Formular. Bei der Bestätigung prüft der Server alles
erneut. Kommt etwas anderes heraus als angezeigt, wird nicht gespeichert, sondern eine neue
Vorschau gezeigt.

Beide Formulare, das des Uploads und das des Imports, werden wie die Datei als
`multipart/form-data` gesendet, damit für alle Anfragen dieselben Grenzen gelten. Eine Vorschau,
die nicht in das Formular passt, wird schon beim Hochladen abgelehnt.

Das Formular des Uploads enthält die Version des Prüfungsblocks und die angezeigten Namen aus dem
Benutzerverzeichnis. Hat sich davon etwas geändert, erscheint eine neue Vorschau. Beim Import (U20)
ist ein geänderter Name kein anderes Ergebnis, denn dort stehen Personen mit ihrer Kennung.

**Nicht gewählt:** die Vorschau zu signieren oder auf dem Server zu speichern. Wer das Formular
verändert, gewinnt nichts, denn er dürfte dieselben Noten auch als Datei hochladen.

## Folgen

- Mehrere Tabs stören sich nicht.
- Noten können gespeichert werden, die so nicht in der Vorschau standen, wenn jemand das Formular
  mit technischen Mitteln verändert. Regeln und Rechte gelten trotzdem, und die Events zeigen, was
  von wem gespeichert wurde.
- Die Grenzen von Tomcat für Anzahl und Größe der Formularfelder müssen ausreichen. Tests prüfen das
  mit 2000 Zeilen und mit einer Liste von 2000 Prüfungsblöcken.
