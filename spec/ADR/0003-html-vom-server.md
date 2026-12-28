# ADR 3: Fertige HTML-Seiten vom Server, htmx nur als Ergänzung

Status: angenommen (28.12.2026)

## Kontext

Das System muss barrierefrei sein (Ziel WCAG 2.1 AA) und soll einfach bleiben.

## Entscheidung

Der Server liefert fertige HTML-Seiten. Alle Seiten funktionieren als normale HTML-Seiten, auch ohne
JavaScript. htmx ergänzt nur Suche und Filter. Einzelne Bewertungen werden in einem normalen
Formular geändert.

htmx sendet dieselbe Anfrage wie das normale Formular und übernimmt aus der fertigen Seite nur das
Ergebnis. Der Server unterscheidet beides nicht. Verwendet wird htmx 2, als unveränderte Datei mit
ihrer Lizenz im Repository.

Grundlage für das Aussehen ist Pico CSS 2. Die Datei liegt unverändert und mit ihrer Lizenz im
Repository, alle eigenen Regeln stehen in `sigma.css`. Pico gestaltet die normalen HTML-Elemente
zugänglich und braucht keinen Build-Schritt.

## Folgen

- Es gibt kein getrenntes Frontend und keine Schnittstelle dafür.
- htmx wird selbst ausgeliefert, die Content Security Policy erlaubt nur eigene Skripte.
- htmx fügt von sich aus Stile in die Seite ein, die die Content Security Policy blockiert. Eine
  Einstellung in der Seite schaltet das ab. Ebenso abgeschaltet ist, was sigma nicht braucht: Code
  aus Texten auszuführen, Skripte aus Antworten zu übernehmen und Seiten im Browser zu speichern.
- Ein eigenes Skript (`liste.js`) lässt Screenreader das Ergebnis vorlesen. Jede andere Antwort als
  die Liste zeigt der Browser als ganze Seite, zum Beispiel die Anmeldung.
- Ein zweites eigenes Skript (`suche.js`) lässt die Eingabetaste in einem Suchfeld die Schaltfläche
  daneben auslösen. Der Browser nimmt sonst immer die erste Schaltfläche des Formulars.
- Die Content Security Policy blockiert die Symbole, die in Pico als `data:`-Adressen stehen.
  `sigma.css` ersetzt sie durch eigene Dateien. Es lädt Pico selbst, damit Pico nie ohne diese
  Ersetzung gilt.
- Eine interaktive Eingabe von Bewertungen im Browser gehört nicht zum ersten Umfang (S6).
