# ADR 9: Bei neu vergebenen Kennungen oder Matrikelnummern sperren

Status: angenommen (22.12.2026), geändert (24.12.2026)

## Kontext

Noten hängen an der Matrikelnummer, Prüfungsblöcke an der Kennung des Prüfers. Wird eine davon
neu vergeben, bekäme die neue Person fremde Noten oder Rechte.

Annahme: Eine vergebene Kennung wird nie an eine andere Person vergeben. Die Hochschule hat das
noch nicht bestätigt. Für Matrikelnummern hat das Rechenzentrum es bestätigt
([requirements.md, Abschnitt 7.1](../requirements.md#71-rechenzentrum-ldap)).

Diese Entscheidung gilt nur, falls das Produktivsystem die Benutzerdatenbank verwendet
([ADR 8](0008-benutzerverzeichnis.md)). Nur sie kennt frühere Personen.

## Entscheidung

Jede Aktualisierung der Benutzerdatenbank wird mit allen bekannten Personen verglichen, auch mit
inaktiven und mit abgelösten Kennungen und Matrikelnummern. Bei einem Konflikt werden die neuen
Daten dieser Person nicht übernommen, und eine bestehende Kennung wird gesperrt, bis der Betrieb den
Fall auflöst.

**Nicht gewählt:** eine dauerhafte Personenreferenz, die unabhängig von Kennung und Matrikelnummer
ist. Sie kommt nur, falls die Hochschule Kennungen oder Nummern tatsächlich neu vergibt.

## Folgen

- Niemand sieht durch eine Neuvergabe fremde Noten.
- Auch harmlose Fälle, etwa eine neue Kennung nach einer Heirat, muss der Betrieb von Hand auflösen.
- Bei einer neuen Matrikelnummer wandern Noten nicht automatisch mit.
- Ist es wirklich eine andere Person, bleibt sie gesperrt. Dafür gibt es bewusst noch keine Lösung.
