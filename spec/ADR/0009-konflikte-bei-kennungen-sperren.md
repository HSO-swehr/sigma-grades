# ADR 9: Bei neu vergebenen Kennungen oder Matrikelnummern sperren

Status: angenommen (22.12.2026)

## Kontext

Noten hängen an der Matrikelnummer, Prüfungen an der Kennung des Dozenten. Wird eine davon neu vergeben,
bekäme die neue Person fremde Noten oder Rechte. Ob die Hochschule das jemals tut, ist nicht geklärt.

## Entscheidung

Jede Aktualisierung der Benutzerdatenbank wird mit allen bekannten Personen verglichen, auch mit
inaktiven und mit abgelösten Kennungen und Matrikelnummern. Bei einem Konflikt werden die neuen Daten
dieser Person nicht übernommen, und eine bestehende Kennung wird gesperrt, bis der Betrieb den Fall
auflöst (A16).

**Nicht gewählt:** eine dauerhafte Personenreferenz, die unabhängig von Kennung und Matrikelnummer ist.
Sie kommt nur, falls die Hochschule Kennungen oder Nummern tatsächlich neu vergibt.

## Folgen

- Niemand sieht durch eine Neuvergabe fremde Noten.
- Auch harmlose Fälle, etwa eine neue Kennung nach einer Heirat, muss der Betrieb von Hand auflösen.
- Bei einer neuen Matrikelnummer wandern Noten nicht automatisch mit.
- Ist es wirklich eine andere Person, bleibt sie gesperrt. Dafür gibt es bewusst noch keine Lösung.
