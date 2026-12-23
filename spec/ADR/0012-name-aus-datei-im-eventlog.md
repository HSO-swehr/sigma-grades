# ADR 12: Name aus der Datei bei bestätigter Abweichung im Eventlog

Status: angenommen (22.12.2026)

## Kontext

Von Studierenden wird nur die Matrikelnummer gespeichert, Namen kommen bei jeder Anzeige aus der
Benutzerdatenbank. Passt der Name in einer Datei nicht zur Matrikelnummer, kann der Dozent das
bestätigen. Landet eine Note dadurch bei der falschen Person, fehlt ein Hinweis darauf, wer gemeint
war.

## Entscheidung

Bei einer bestätigten Abweichung wird der Name aus der Datei in einem eigenen Event
`AbweichenderNameBestaetigt` gespeichert, auch wenn die Bewertung gleich bleibt (A9). Das ist die
einzige Ausnahme von der Regel, keine Namen zu speichern.

## Folgen

- Die Historie der Bewertung zeigt den Namen an.
- Ein Name steht dauerhaft im Eventlog. Ob das zulässig ist, klärt der Datenschutzbeauftragte noch.
