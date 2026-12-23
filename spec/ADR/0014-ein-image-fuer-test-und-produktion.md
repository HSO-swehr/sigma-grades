# ADR 14: Ein Image für Testsystem und Produktion

Status: angenommen (22.12.2026)

## Kontext

Die aktuelle Entwicklung soll laufend auf einem Testsystem einsehbar sein. Auf die Produktion soll
nur, was dort gelaufen ist. Coding Agenten haben keinen Zugriff auf das Produktivsystem.

## Entscheidung

- Die CI baut nach jedem erfolgreichen Push auf `main` ein Image für x86, benannt nach dem Commit,
  und legt es in der GitHub Container Registry ab. Dasselbe Image enthält die Wartungsbefehle.
- Das Testsystem ist aufgebaut wie die Produktion. Es holt neue Images alle 15 Minuten selbst.
- Die Produktion nutzt dasselbe Image und dieselben Skripte, wird aber nur von Hand aktualisiert,
  nach Freigabe durch den Entwickler.
- Anwendung, Postgres und Webserver (Caddy) laufen in getrennten Containern.
- Ein einziger Schalter wählt LDAP oder Testbenutzer. An ihm hängt auch die Kennzeichnung
  "TESTSYSTEM".

## Folgen

- Ein eigenes Stagingsystem gibt es nicht.
- Die Skripte und Migrationen werden bei jedem Deployment auf dem Testsystem mitgetestet.
- Schlägt das Deployment des Testsystems fehl, wird nicht automatisch zurückgewechselt.
- Beide VMs brauchen ausgehenden Zugriff auf die GitHub Container Registry.
