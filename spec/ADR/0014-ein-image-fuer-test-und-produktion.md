# ADR 14: Ein Image für Testsystem und Produktion

Status: angenommen (22.12.2026), geändert (29.12.2026)

## Kontext

Die aktuelle Entwicklung soll auf einem Testsystem einsehbar sein. Auf die Produktion soll nur, was
dort gelaufen ist. Coding Agenten haben keinen Zugriff auf das Produktivsystem.

Die Skripte für das Deployment steuern Docker auf der VM und sind damit so mächtig wie root. Für die
übrigen Dateien in `deploy/` gilt dasselbe, zum Beispiel kann `compose.yaml` das Dateisystem der VM
in einen Container einbinden. Wer ein Image veröffentlichen kann, soll deshalb nicht auch diese
Dateien bestimmen.

## Entscheidung

- Der Entwickler baut das Image für x86 mit einem Skript auf seinem Rechner, aus dem letzten Commit
  und benannt nach ihm, und legt es auf Docker Hub ab. Dasselbe Image enthält die Wartungsbefehle.
- Die CI prüft nur. Sie baut und veröffentlicht kein Image der Anwendung.
- Das Testsystem ist aufgebaut wie die Produktion. Beide werden nur von Hand aktualisiert, mit
  demselben Image und denselben Skripten. In der Produktion gibt der Entwickler die Version vorher
  frei.
- Jede VM hat einen Checkout des Repositorys mit den Dateien für das Deployment. `update` lädt nur
  das Image und startet es: auf dem Testsystem das neueste, in Produktion die freigegebene Version.
  Den Checkout aktualisiert der Betrieb selbst mit `git pull`.
- Anwendung, Postgres und Webserver (Caddy) laufen in getrennten Containern.
- Ein einziger Schalter wählt Test oder Produktion. An ihm hängen der Login mit Testbenutzern oder
  über LDAP und die Kennzeichnung "TESTSYSTEM".

**Nicht gewählt:**

- **Automatisches Deployment nach jedem Push:** Die CI bräuchte Rechte an der Registry und die VM
  einen Timer. Für ein Testsystem mit einem Entwickler ist das zu viel Technik.
- **Skripte im Image:** Die VM bräuchte keinen Checkout. Wer ein Image veröffentlichen kann, wäre
  damit aber root auf der VM, oder jemand müsste jede Änderung der Skripte dort bestätigen.
- **Checkout in `update` aktualisieren:** Skripte und Anwendung würden immer zusammenpassen, der
  Befehl wäre aber deutlich komplizierter. Die Skripte ändern sich selten.

## Folgen

- Ein eigenes Stagingsystem gibt es nicht.
- Das Testsystem zeigt nicht immer den Stand von `main`.
- Dass `check` für den Commit erfolgreich war, stellt der Entwickler vor dem Veröffentlichen sicher.
- Das Image und die Skripte werden erst auf dem Testsystem mit echten Containern ausprobiert.
- Ein manipuliertes Image kontrolliert höchstens die Container `app` und `wartung` und die Daten von
  sigma, nicht die VM.
- Ändert eine Version die Dateien für das Deployment, ist vor `update` ein `git pull` nötig.
- Wer auf `main` pushen kann, bestimmt nach dem nächsten `git pull` die Dateien für das Deployment.
  Der Betrieb sieht sich deshalb vorher an, was sich an ihnen geändert hat.
- Schlägt das Deployment fehl, wird nicht automatisch zurückgewechselt.
- Beide VMs brauchen ausgehenden Zugriff auf GitHub und Docker Hub.
