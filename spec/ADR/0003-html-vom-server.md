# ADR 3: Fertige HTML-Seiten vom Server, htmx nur als Ergänzung

Status: angenommen (22.12.2026)

## Kontext

Das System muss barrierefrei sein (Ziel WCAG 2.1 AA) und soll einfach bleiben.

## Entscheidung

Der Server liefert fertige HTML-Seiten. Alle Seiten funktionieren als normale HTML-Seiten, auch ohne
JavaScript. htmx ergänzt nur Suche und Filter. Einzelne Bewertungen werden in einem normalen Formular
geändert.

## Folgen

- Es gibt kein getrenntes Frontend und keine Schnittstelle dafür.
- htmx wird selbst ausgeliefert, die Content Security Policy erlaubt nur eigene Skripte.
- Eine interaktive Eingabe von Bewertungen im Browser gehört nicht zum ersten Umfang (S6).
