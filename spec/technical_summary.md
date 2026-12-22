- Wir realisieren das System als eine browserbasierte Lösung
- Die Entwicklung soll hauptsächlich mittels Coding Agenten erfolgen, daraufhin
  soll der Workflow optimiert werden.
- Als Datenbank kommt postgres zum Einsatz.
- Programmiersprache und Frameworks: Statische Typen sind wichtig, daher
  - Kotlin mit Spring Boot
  - jOOQ für typgeprüfte Datenbankabfragen, Flyway für Migrationen
  - JTE für typgeprüfte HTML-Vorlagen. Der Server liefert fertige HTML-Seiten, htmx ergänzt
    Interaktivität, wo sie nötig ist. Es gibt kein getrenntes Frontend.
  - JUnit für Tests, Playwright für UI-Tests
- Qualitätskontrolle soll vor allem mittels Unit-Tests erfolgen. Tests unter Einbeziehung
  der Datenbank und der UI sind aber ebenfalls wichtig, damit Coding Agenten weitestgehend
  selbstständig arbeiten können. UI-Tests sollen auf relativ hoher Abstraktionsebene
  erfolgen, so dass Tests gegen kleinere Änderungen am Layout stabil sind.
  - Die UI-Tests prüfen mit axe automatisch die Barrierefreiheit. Das findet nur einen Teil der
    Probleme und ersetzt keine manuelle Prüfung.
  - Ein einziger Befehl führt alle Prüfungen aus (Build, Typen, Tests), lokal und in der CI gleich.
- Es soll laufend ein Testsystem mit Testdaten deployt werden, um die
  aktuelle Entwicklung einsehen zu können
  - Das Testsystem läuft auf einer eigenen VM (x86) der Hochschule, aufgebaut wie die
    Produktiv-VM. Bis sie verfügbar ist, genügt ein anderer Rechner mit Docker.
  - Nach jedem Push auf `main` prüft und baut die CI ein Image für x86 und legt es, benannt nach
    dem Commit, in der GitHub Container Registry ab. Die VM schaut alle 15 Minuten nach einem neuen
    Image, führt die Migrationen aus und startet es. Gelingt das nicht, gibt es eine sichtbare
    Fehlermeldung und eine Benachrichtigung. Automatisch zurückgewechselt wird nicht.
  - Die Daten bleiben beim Deployment erhalten, damit Migrationen und alte Events mitgetestet werden.
    Ein Befehl setzt sie auf die Ausgangsdaten zurück.
  - Jede Seite zeigt "TESTSYSTEM" und den Commit. Die Kennzeichnung hängt fest am Testlogin: Ein
    einziger Schalter wählt LDAP oder Testbenutzer.
  - Die Produktion nutzt dasselbe Image und dieselben Skripte, wird aber nur von Hand aktualisiert,
    mit einer Version, die auf dem Testsystem lief.
  - Es werden nur erfundene Testdaten verwendet.
  - Das Testsystem hat eigene, erfundene Benutzer für alle Rollen (Student, Dozent,
    Prüfungsamtmitarbeiter) mit eigenem Login. Es ist nicht mit dem LDAP der Hochschule
    verbunden.
  - Coding Agenten haben keinen Zugriff auf das Produktivsystem, dessen Daten und Zugangsdaten.
- Zeitplan: Der Funktionsumfang soll so früh wie möglich fertig sein, danach folgt ein Pilot mit
  Prüfungsamt und einigen Dozenten. Er läuft auf dem Produktivsystem mit ausgewählten echten Prüfungen
  und echten Noten. Coding Agenten sehen diese Daten nicht.

Architektur:

- Das Datenmodell der Anwendung ist unabhängig vom Datenbankschema.
  - Das Datenbankschema dient nur der Speicherung. Die von jOOQ erzeugten Typen werden nur in der
    Datenbankschicht verwendet.
  - Die Datenbankschicht konvertiert explizit zwischen Datenbanktypen und Datenmodell, in beide
    Richtungen. Ungültige Daten führen dabei zu einem Fehler und werden nicht stillschweigend
    übernommen.
  - Die Konvertierung wird durch Tests abgedeckt.
  - ArchUnit prüft die Trennung automatisch: Ein Test schlägt fehl, sobald jOOQ-Typen außerhalb
    der Datenbankschicht verwendet werden.
- Die Fachlogik ist unabhängig von HTML-Seiten, Datenbank und LDAP. Formulare und Excel-Upload
  verwenden dieselbe Fachlogik, ein späterer interaktiver Editor könnte sie ebenfalls nutzen.
- Das LDAP dient nur dem Login. Alle anderen Personendaten kommen aus einer lokalen
  Benutzerdatenbank, die regelmäßig aus einer austauschbaren Quelle aktualisiert wird. Zunächst gibt
  es nur die Quelle Datei, auch für die Testdaten. LDAP mit Dienstkonto kann später dazukommen.
- Rechte werden zentral auf dem Server geprüft. Für jede Rolle gibt es auch Tests für Zugriffe, die
  nicht erlaubt sind.
- Die Persistenz aller fachlichen Daten erfolgt mittels Event Sourcing, also Prüfungskatalog und
  Bewertungen.
  - Nicht im Eventlog stehen Login-Sitzungen, das aktuelle Semester (Einstellung auf der VM) und die
    lokale Benutzerdatenbank. Sie ist nur eine Kopie fremder Daten. Ihre Aktualisierung wird geloggt.
  - Die Wahrheit liegt immer im Eventlog. Der aktuelle Stand kann jederzeit daraus berechnet werden.
  - Für Abfragen gibt es Tabellen mit dem aktuellen Stand. Sie werden in derselben Transaktion wie
    das Eventlog aktualisiert und können jederzeit gelöscht und neu berechnet werden.
  - Tests prüfen, dass die Neuberechnung denselben Stand ergibt.
  - Events werden nie geändert. Ändert sich ihr Format, muss die Anwendung alte Events weiterhin
    lesen können.
  - Es gibt zwei Datenbankbenutzer. Der Benutzer der Anwendung darf Events nur lesen und anlegen,
    aber nicht ändern oder löschen. Migrationen laufen über den zweiten Benutzer, nur per
    Wartungsbefehl. Die laufende Anwendung kennt dessen Zugangsdaten nicht.
  - Jede Nacht und nach jedem Update werden die abgeleiteten Tabellen mit dem Eventlog verglichen.
- Gleichzeitige Änderungen dürfen sich nicht unbemerkt überschreiben (Optimistic Concurrency
  Control).
  - Jede Prüfung ist ein Aggregate mit eigenem Stream. Der Stream enthält alle Events der Prüfung:
    Katalogdaten, Bewertungen und Abschluss.
  - Jedes Event hat eine eindeutige globale ID und eine fortlaufende Nummer in seinem Stream (1, 2,
    3, ...). Die Kombination aus Stream und Nummer ist in der Datenbank eindeutig.
  - Beim Speichern wird die Prüfung für die Dauer der Transaktion gesperrt. Gleichzeitige Änderungen
    derselben Prüfung laufen dadurch nacheinander, jede wird gegen den neuesten Stand geprüft.
  - Eine Änderung enthält den Stand, den der Benutzer gesehen hat (Expected Version), soweit er für
    sie wichtig ist.
  - Haben zwei Personen dieselbe Bewertung geändert oder wäre eine Regel verletzt, wird das Speichern
    abgelehnt und der neue Stand angezeigt.

Entwicklung:

- Die Entwicklungsumgebung ist ein eigener Devcontainer nur für diese Anwendung. Er liegt im
  Repository und enthält alle nötigen Werkzeuge, auch Postgres (gleiche Hauptversion wie in
  Produktion) und die Browser für die UI-Tests.
  - Vom Host werden `~/.claude`, `~/.ssh-devcontainer` (nur lesend) und `~/.config/gh-devcontainer`
    eingebunden.
- Tests starten eine eigene, leere Postgres-Instanz und spielen alle Migrationen ein.
- Das Repository liegt auf GitHub. Bis auf weiteres wird direkt auf `main` committet, ohne Pull
  Requests (Stand 22.12.2026). Auf die Produktion kommt ein Stand nur nach Freigabe durch den Entwickler.
  - Später soll `main` in GitHub geschützt werden (kein direkter Push, Prüfungen müssen bestehen). Der
    aktuelle Tarif der Organisation erlaubt das für private Repositories nicht. Noch zu tun, wird
    zurzeit bewusst nicht weiterverfolgt (Stand 22.12.2026).
- Der Entwickler prüft selbst, spätestens vor der Freigabe für die Produktion: Login, Rechte, Eventlog, Migrationen, Zuordnung von Login zu
  Matrikelnummer sowie Änderungen an bestehenden Tests. Für alles andere genügen die automatischen
  Prüfungen, ein Review durch einen zweiten Agenten und Stichproben.

Betrieb:

- Auf der VM laufen Anwendung, Postgres und ein Webserver für HTTPS in getrennten Containern. Nur
  der Webserver ist von außen erreichbar.
- Das Testsystem ist vom Produktivsystem getrennt, mit eigener Datenbank und eigenen Zugangsdaten.
- Bei einem Ausfall gehen höchstens die Änderungen der letzten Stunde verloren. Dafür wird alle 30
  Minuten ein verschlüsseltes Backup auf ein anderes System geschrieben, auf dem die VM alte Backups
  nicht löschen kann. Die Wiederherstellung wird vor dem Produktivstart geprobt, auf einem anderen
  Rechner als der VM.
  - Verschlüsselt wird mit einem öffentlichen Schlüssel. Den privaten Schlüssel haben nur der
    Entwickler und die Vertretung, er liegt nicht auf der VM. Eine zweite Kopie liegt an einem
    sicheren Ort.
- Vor jedem Update wird ein Backup erstellt. Während des Updates zeigt der Webserver eine Wartungsseite.
  Erst nach einer Prüfung der neuen Version wird sie abgeschaltet. Bis dahin ist eine Rückkehr zur
  vorigen Version ohne Datenverlust möglich.
  - Danach geht das nur, wenn die neue Version keine neuen Arten oder Formate von Events schreibt.
    Sonst werden Fehler mit einer weiteren neuen Version behoben. Jedes Release gibt an, welcher Fall
    gilt.
  - Migrationen bleiben mit der vorigen Version verträglich.
- Überwacht werden Ausfall, Festplatte, Backups, Ablauf des Zertifikats, Alter der Benutzerdatenbank
  und Abweichungen zwischen Eventlog und abgeleiteten Tabellen.
  - Vorläufige Grenzen, alle einstellbar: Festplatte zu 80 % belegt, letztes Backup älter als 40
    Minuten, Zertifikat noch 21 Tage gültig, Benutzerdatenbank seit 14 Tagen nicht aktualisiert.
  - Gemeldet werden auch ein fehlgeschlagenes Deployment des Testsystems und eine abgebrochene
    Aktualisierung der Benutzerdatenbank.
- Alle Benachrichtigungen gehen per E-Mail an eine einstellbare Adresse.
  - Sie enthalten keine Noten, Namen oder Matrikelnummern, nur Kennung, Anlass und Zeitpunkt.
  - Abgelehnte Logins wegen der Matrikelnummer werden pro Kennung höchstens einmal am Tag gemeldet.
  - Den Ausfall der VM muss ein anderes System melden, weil sie es selbst nicht mehr kann.
  - Zur Probe der Wiederherstellung gehört auch eine Probe der Benachrichtigung.
- Updates der Produktion laufen außerhalb der Arbeitszeit, weil sie alle abmelden.
- Zugangsdaten liegen nur auf der VM, nie im Repository.
- Logdateien enthalten keine Noten, Namen oder Matrikelnummern.
- Zu klären: Auf welchem System liegen die Backups?
- Zu klären (Datenschutzbeauftragter): Muss das Eventlog zusätzlich extern gesichert werden? Wie
  werden personenbezogene Daten nach Ablauf der Fristen aus dem Eventlog gelöscht?

Wartung:

- Die Wartung übernimmt zunächst der Entwickler, später die Campus IT.
- Im Repository gibt es eine kurze Betriebsanleitung: starten, aktualisieren, Backup einspielen,
  Semester umstellen, Zugangsdaten erneuern, Benutzerdatenbank aktualisieren (auch zum
  Semesterwechsel, wenn viele Personen wegfallen), Konflikte bei Kennungen auflösen, Vorgehen bei unbekannter Matrikelnummer.
- Zu klären: Kann die Campus IT mit Spring Boot, Postgres und Containern arbeiten?
- Zu klären: Wer kann ab dem Produktivstart als Vertretung das System neu starten und ein Backup
  einspielen?
