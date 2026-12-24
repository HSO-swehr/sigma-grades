# ADR 11: Vorschau vollständig im Formular, ohne Signatur

Status: angenommen (22.12.2026), geändert (24.12.2026)

## Kontext

Vor dem Speichern eines Uploads oder Imports bestätigt der Benutzer eine Vorschau. Der Server muss
danach wissen, was bestätigt wurde.

## Entscheidung

Die Vorschau steht vollständig im Bestätigungsformular, der Server merkt sich nichts. Die Zeilen
stehen als ein einziges JSON-Feld im Formular. Bei der Bestätigung prüft der Server alles
erneut. Kommt etwas anderes heraus als angezeigt, wird nicht gespeichert, sondern eine neue
Vorschau gezeigt.

**Nicht gewählt:** die Vorschau zu signieren oder auf dem Server zu speichern. Wer das Formular
verändert, gewinnt nichts, denn er dürfte dieselben Noten auch als Datei hochladen.

## Folgen

- Mehrere Tabs stören sich nicht.
- Noten können gespeichert werden, die so nicht in der Vorschau standen, wenn jemand das Formular
  mit technischen Mitteln verändert. Regeln und Rechte gelten trotzdem, und die Events zeigen, was
  von wem gespeichert wurde.
- Die Grenzen von Tomcat für Anzahl und Größe der Formularfelder müssen ausreichen. Tests prüfen das
  mit 2000 Zeilen und mit einem ganzen Prüfungsplan.
