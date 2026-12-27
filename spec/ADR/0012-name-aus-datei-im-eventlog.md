# ADR 12: Name aus der Datei bei bestätigter Abweichung im Eventlog

Status: angenommen (22.12.2026), geändert (27.12.2026)

## Kontext

Von Studenten wird nur die Matrikelnummer gespeichert, Namen kommen bei jeder Anzeige aus dem
Benutzerverzeichnis. Passt der Name in einer Datei nicht zur Matrikelnummer, kann der Prüfer das
bestätigen. Landet eine Note dadurch bei der falschen Person, fehlt ein Hinweis darauf, wer gemeint
war.

## Entscheidung

Bei einer bestätigten Abweichung wird der Name aus der Datei in einem eigenen Event
`AbweichenderNameBestaetigt` gespeichert, auch wenn die Bewertung gleich bleibt. Das ist die
einzige Ausnahme von der Regel, keine Namen zu speichern.

## Folgen

- Die Historie der Bewertung zeigt den Namen an.
- Jeder Upload fragt erneut nach den abweichenden Namen und protokolliert sie erneut, auch wenn
  derselbe Name schon bestätigt wurde.
- Ein Name steht dauerhaft im Eventlog. Der Datenschutzbeauftragte hat bestätigt, dass das
  zulässig ist ([requirements.md, Abschnitt 7.4](../requirements.md#74-datenschutzbeauftragter)).
