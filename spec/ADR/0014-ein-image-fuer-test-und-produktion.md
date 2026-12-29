# ADR 14: Ein Image für Testsystem und Produktion

Status: angenommen (22.12.2026), geändert (29.12.2026)

## Kontext

Die aktuelle Entwicklung soll laufend auf einem Testsystem einsehbar sein. Auf die Produktion soll
nur, was dort gelaufen ist. Coding Agenten haben keinen Zugriff auf das Produktivsystem.

Wer ein Image veröffentlichen kann, bestimmt seinen Inhalt und seine Labels. Die Skripte für das
Deployment laufen als root auf der VM. Die übrigen Dateien in `deploy/` sind genauso mächtig, zum
Beispiel kann `compose.yaml` das Dateisystem der VM in einen Container einbinden.

## Entscheidung

- Die CI baut nach jedem erfolgreichen Push auf `main` ein Image für x86, benannt nach dem Commit,
  und legt es in der GitHub Container Registry ab. Dasselbe Image enthält die Wartungsbefehle.
- Das Testsystem ist aufgebaut wie die Produktion. Es holt neue Images alle 15 Minuten selbst.
- Dateien für das Deployment werden nie unbeaufsichtigt aus einem Image installiert oder ausgeführt.
  Ändert eine neue Version sie, wartet sie, bis der Betrieb auf der VM den Unterschied gesehen und
  freigegeben hat. Die alte Version läuft weiter. Alle anderen Versionen werden ohne Freigabe
  deployt, mit den installierten Skripten.
- Prüfung, Freigabe und Deployment verwenden dasselbe Image: Der Tag wird nur einmal gelesen, danach
  zählt der Digest.
- Die Produktion nutzt dasselbe Image und dieselben Skripte, wird aber nur von Hand aktualisiert,
  nach Freigabe durch den Entwickler. Das gilt auch für Versionen, die keine Datei für das
  Deployment ändern (U23).
- Anwendung, Postgres und Webserver (Caddy) laufen in getrennten Containern.
- Ein einziger Schalter wählt LDAP oder Testbenutzer. An ihm hängt auch die Kennzeichnung
  "TESTSYSTEM".

**Nicht gewählt:**

- **Neue Anwendung mit den alten Skripten deployen, nur die Skripte warten:** Anwendung und Skripte
  passen dann nicht zusammen. Eine Version, die eine neue Einstellung braucht, würde scheitern.
- **Nur die Rechte der CI einschränken:** Pakete schreiben dürfen nur Jobs, die auf `main` laufen.
  Das verhindert Versehen. Wer einen Branch pushen kann, kann den Workflow darin aber ändern und
  sich das Recht selbst geben. Der eigentliche Schutz ist deshalb die Freigabe auf der VM.
- **Signierte Herkunftsnachweise von GitHub (Attestierungen):** Die VM könnte damit prüfen, ob ein
  Image aus diesem Repository, diesem Workflow und `refs/heads/main` stammt. Das würde auch Images
  aufhalten, die nur die Anwendung manipulieren. Dafür bräuchte die VM ein weiteres Werkzeug (`gh`
  oder `cosign`), das als root läuft und aktuell gehalten werden muss. Auf dem Testsystem sind nur
  erfundene Daten zu schützen, und in Produktion gibt der Entwickler jede Version mit ihrem Digest
  frei. Vor schädlichem Code, der über `main` in das Image kommt, schützt der Nachweis nicht. Mit
  U23 wird neu entschieden, ob der Entwickler ihn vor der Freigabe prüft, ohne Werkzeug auf der VM.

## Folgen

- Ein eigenes Stagingsystem gibt es nicht.
- Ein Image ohne Freigabe kann höchstens die Container `app` und `wartung` und die Daten von sigma
  kontrollieren, nicht die VM.
- Die Migrationen werden bei jedem Deployment auf dem Testsystem mitgetestet, geänderte Skripte erst
  nach der Freigabe. Das Testsystem kann deshalb hinter `main` zurückbleiben.
- Auch wer nur die README in `deploy/` oder `versions.env` ändert, löst eine Freigabe aus.
- Schlägt das Deployment des Testsystems fehl, wird nicht automatisch zurückgewechselt.
- Beide VMs brauchen ausgehenden Zugriff auf die GitHub Container Registry.
