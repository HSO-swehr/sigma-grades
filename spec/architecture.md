# Architektur der Notenverwaltung

Stand: 23.12.2026. Gegliedert nach [arc42](https://arc42.org)

- [summary.md](summary.md): fachliche Anforderungen, also was das System tut
- dieses Dokument: wie es gebaut und betrieben wird
- [ADR/](ADR/): einzelne Architekturentscheidungen mit Begründung
- [user-stories.md](user-stories.md): Aufgaben in der Reihenfolge der Umsetzung, mit allen Details
  zu einzelnen Funktionen

**Inhalt:** [1 Einführung und Ziele](#1-einführung-und-ziele) ·
[2 Randbedingungen](#2-randbedingungen) ·
[3 Kontextabgrenzung](#3-kontextabgrenzung) ·
[4 Lösungsstrategie](#4-lösungsstrategie) ·
[5 Bausteinsicht](#5-bausteinsicht) ·
[6 Laufzeitsicht](#6-laufzeitsicht) ·
[7 Verteilungssicht](#7-verteilungssicht) ·
[8 Querschnittliche Konzepte](#8-querschnittliche-konzepte) ·
[9 Architekturentscheidungen](#9-architekturentscheidungen) ·
[10 Qualitätsanforderungen](#10-qualitätsanforderungen) ·
[11 Risiken und technische Schulden](#11-risiken-und-technische-schulden) ·
[12 Glossar](#12-glossar)

## 1. Einführung und Ziele

### 1.1 Aufgabenstellung

Das Hauptsystem der Hochschule ist nach einem Cyberangriff auf einen externen Dienstleister
ausgefallen. Die Notenverwaltung ist die Notfalllösung dafür und soll möglichst schnell und einfach
entstehen. Am 20.1.2027 geht sie in Produktion.

Aus Gründen der Lesbarkeit verwendet dieses Dokument die männliche Form. Gemeint sind immer alle
Geschlechter.

- **Studenten** sehen ihre Noten, sobald eine Prüfung abgeschlossen ist.
- **Prüfer** laden die Bewertungen ihrer Prüfungen als Excel-Datei hoch und schließen die Prüfung
  ab.
- **Das Prüfungsamt** pflegt den Katalog der Prüfungen, sieht alle Bewertungen, korrigiert sie mit
  Begründung und erhält Übersichten pro Person.

Alte Noten werden nicht übernommen. Für die Rückkehr zum Hauptsystem gibt es einen vollständigen
Export. Die vollständigen Anforderungen stehen in [summary.md](summary.md).

### 1.2 Qualitätsziele

1. **Datenschutz und Sicherheit:** Studenten sehen nur ihre eigenen Noten, Prüfer nur die ihrer
   Prüfungen
2. **Korrektheit:** Noten landen bei der richtigen Person, gleichzeitige Änderungen überschreiben
   sich nicht unbemerkt
3. **Revisionssicherheit:** Jede Änderung ist mit Zeitpunkt, Benutzer, altem und neuem Wert und
   Begründung festgehalten und nicht nachträglich änderbar
4. **Barrierefreiheit:** Alle Rollen können das System unabhängig von einer Behinderung nutzen (WCAG
   2.1 AA)
5. **Einfachheit:** Das System ist zum 20.1.2027 fertig, wird hauptsächlich von Coding Agenten
   entwickelt und lässt sich von wenigen Personen betreiben

Messbare Szenarien dazu stehen in Abschnitt 10.

### 1.3 Stakeholder

Rollen und ihre Erwartungen:

- **Studenten (ca. 4000):** eigene Noten zuverlässig und vertraulich einsehen
- **Prüfer (ca. 400):** Bewertungen mit wenig Aufwand hochladen
- **Prüfungsamt (ca. 50):** alle Bewertungen einsehen und korrigieren, Änderungen nachvollziehen
- **Entwickler:** übernimmt zunächst auch die Wartung, gibt Versionen für die Produktion frei
- **Campus IT:** übernimmt später möglicherweise die Wartung, braucht eine Betriebsanleitung
- **Rechenzentrum:** klare Anforderungen an LDAP, Personendaten, VM und Netz
- **Datenschutzbeauftragter:** wird eingebunden, legt Aufbewahrungs- und Löschfristen fest

## 2. Randbedingungen

### 2.1 Technische Randbedingungen

- **Browserbasierte Lösung:** keine Installation bei den Benutzern
- **Betrieb auf einer x86-VM der Hochschule:** erreichbar nur über das VPN der Hochschule (mit 2FA)
- **LDAP der Hochschule für den Login:** ein normales Konto kann damit nur den Login prüfen, keine
  Personenlisten lesen
- **LDAP sperrt Konten nach mehreren Fehlversuchen:** das gilt auch für den Login der
  Notenverwaltung. Sie zählt Fehlversuche nicht selbst
- **Prüfer liefern Bewertungen als Excel-Datei:** mit Name, Matrikelnummer und Bewertung
- **Prüfungsplan nennt Prüfer nur mit Nachnamen:** Zuordnung zu Kennungen muss bestätigt werden
  (Abschnitt 6.2)
- **Postgres als Datenbank, statisch typisierte Sprache:** Vorgabe des Entwicklers, siehe
  [ADR 1](ADR/0001-eine-anwendung-mit-postgres.md) und
  [ADR 2](ADR/0002-typgepruefter-technologiestapel.md)

### 2.2 Organisatorische Randbedingungen

- **Produktivbetrieb ab 20.1.2027:** Der Funktionsumfang soll so früh wie möglich fertig sein,
  danach folgt ein Pilot mit Prüfungsamt und einigen Prüfern
- **Entwicklung hauptsächlich mit Coding Agenten:** Der Workflow ist darauf optimiert: ein Befehl
  für alle Prüfungen, Tests auch für Datenbank und Oberfläche
- **Coding Agenten haben keinen Zugriff auf das Produktivsystem, dessen Daten und Zugangsdaten:**
  Das gilt auch für echte Daten im Piloten
- **Nur erfundene Testdaten:** auf dem Testsystem, in Tests und in der Entwicklung
- **Barrierefreiheit ist Pflicht:** Abschnitt 8.7
- **Wartung zunächst durch den Entwickler, später durch die Campus IT:** mit einer kurzen
  Betriebsanleitung (U23)

**Zusammenarbeit im Repository:**

- Das Repository liegt auf GitHub. Initial wird direkt auf `main` committet, ohne Pull
  Requests (Stand 22.12.2026). Auf die Produktion kommt ein Stand nur nach Freigabe durch den
  Entwickler.
- Später soll `main` in GitHub geschützt werden (kein direkter Push, Prüfungen müssen bestehen).
- Der Entwickler übernimmt Verantwortung für alles, was ein Coding Agent schreibt.

### 2.3 Konventionen

**Sprache:** Fachbegriffe sind überall deutsch, damit Hochschule, Dokumentation und Code dieselben
Wörter benutzen (Ubiquitous Language). Alles andere im Code ist englisch.

- Deutsch sind fachliche Anforderungen, Architekturdokumentation, ADRs, User Stories, die
  Betriebsanleitung und die Texte der Oberfläche.
- Personenbezeichnungen stehen in der internen Dokumentation und im Code in der männlichen Form.
- Die Oberfläche verwendet dagegen geschlechtsneutrale Begriffe ("Studierende") und, wo das nicht
  geht, den Genderstern ("Prüfer*innen"). Das gilt für alle Texte, die Benutzer sehen, auch für
  Fehlermeldungen, die Excel-Vorlage und Exporte.
- Englisch sind technische Bezeichner, Kommentare, Namen von Tests, Logmeldungen, Ausgaben von
  Skripten, Commit-Meldungen, technische Dokumentation wie READMEs und Anweisungen für Coding
  Agenten (`CLAUDE.md`).
- Fachbegriffe werden auch in englischem Text nicht übersetzt:
  `// A Bewertung may only be changed after the Abschluss.`
- Fachbegriff ist, was auch das Prüfungsamt sagen würde. Maßgeblich ist das [Glossar](#12-glossar),
  neue Fachbegriffe kommen zuerst dort hinein. Heißt ein Begriff im Code anders, steht das dabei.
- In Bezeichnern stehen Fachbegriffe ohne Umlaute und ohne Fugen-s vor einem technischen Zusatz:
  `Pruefung`, `PruefungRepository`, `BewertungController`.
- Namen von Events und fachlichen Befehlen sind ganz deutsch: `BewertungGeaendert`, nicht
  `BewertungChanged`.

**Markdown:** Alle Markdown-Dateien müssen auch als reiner Text gut lesbar sein, ohne Vorschau.

- Zeilen sind höchstens 100 Zeichen lang. Ausnahmen sind lange Links und Codebeispiele.
- Tabellen nur für kurze Zellen. Die Spalten sind mit Leerzeichen ausgerichtet, und auch
  Tabellenzeilen halten die 100 Zeichen ein.
- Passt der Inhalt nicht in eine solche Tabelle, wird er eine Liste, zum Beispiel mit dem fetten
  Begriff am Anfang jedes Punkts.
- Kein HTML zur Formatierung.

**Abgrenzung der Dokumente:** Die Architekturdokumentation beschreibt Aufbau, Prinzipien und
Entscheidungen. Details einer einzelnen Funktion stehen in ihrer User Story, zum Beispiel
Dateiformate, Schwellen, Meldungen, Sonderfälle und Tests.

**Sonstiges:**

- Zugangsdaten liegen nur auf der VM, nie im Repository.
- Versionen der Images und Werkzeuge stehen in [docker/versions.env](../docker/versions.env).

## 3. Kontextabgrenzung

### 3.1 Fachlicher Kontext

- **Student**
  - Eingabe in das System: Login
  - Ausgabe des Systems: eigene Bewertungen abgeschlossener Prüfungen
- **Prüfer**
  - Eingabe in das System: Excel-Datei mit Bewertungen, Bestätigungen, Abschluss
  - Ausgabe des Systems: eigene Prüfungen mit Zustand und Bewertungen, Fehlerliste, Vorschau, leere
    Vorlage
- **Prüfungsamt**
  - Eingabe in das System: Prüfungsplan, Angaben zu Prüfungen, Excel-Dateien, Korrekturen mit
    Begründung, Abschluss und dessen Aufhebung
  - Ausgabe des Systems: alle Prüfungen und Bewertungen, Übersicht pro Person, Historie, Liste
    offener Zuordnungen
- **LDAP der Hochschule**
  - Eingabe in das System: Ergebnis der Anmeldung, Kennung, bei Studenten die Matrikelnummer
  - Ausgabe des Systems: Kennung und Passwort beim Login
- **Quelle der Personendaten (zunächst eine Datei)**
  - Eingabe in das System: Kennung, Name, Rollen, Matrikelnummer, Studiengang
  - Ausgabe des Systems: keine
- **Betrieb**
  - Eingabe in das System: Einstellungen auf der VM, Wartungsbefehle
  - Ausgabe des Systems: Benachrichtigungen per E-Mail, vollständiger Export

Das System verwaltet **nicht**: Prüfungsanmeldungen, Benutzerkonten und Passwörter, Noten aus
zurückliegenden Semestern.

### 3.2 Technischer Kontext

```mermaid
flowchart LR
  B[Browser im VPN] -->|HTTPS| P[Webserver]
  P --> A[Anwendung]
  A --> D[(Postgres)]
  A -->|nur Login, LDAPS| L[LDAP der Hochschule]
  Q[LDAP oder Datei] -->|regelmäßige Aktualisierung| D
  D -->|alle 30 Minuten| S[Backup auf anderem System]
```

- **Browser zum Webserver:** HTTPS, nur aus dem VPN
- **Anwendung zum LDAP:** LDAPS mit geprüftem Zertifikat, nur für den Login
- **Quelle der Personendaten:** CSV-Datei auf der VM, später eventuell LDAP mit Dienstkonto
- **VM zum Backupsystem:** verschlüsselte Backups
- **VM zur GitHub Container Registry:** HTTPS, ausgehend, für die Images der Anwendung
- **VM zum Mailserver:** Benachrichtigungen per E-Mail

## 4. Lösungsstrategie

Das System ist eine einzige Spring-Boot-Anwendung mit einer Postgres-Datenbank. Sie liefert fertige
HTML-Seiten aus. Es läuft genau eine Instanz, für ca. 4500 Benutzer genügt das.

- **Datenschutz und Sicherheit**
  - Rechte werden an genau einer Stelle geprüft, vor jeder Aktion und jeder Abfrage. Rollen und
    Sperren werden bei jeder Anfrage gelesen. Mehr dazu: 8.4, 8.5,
    [ADR 10](ADR/0010-rechte-zentral-und-pro-anfrage.md)
  - Das LDAP dient nur dem Login. Alle anderen Personendaten kommen aus einer lokalen
    Benutzerdatenbank, die regelmäßig aktualisiert wird. Mehr dazu: 5.2.5,
    [ADR 8](ADR/0008-ldap-nur-fuer-login.md)
- **Korrektheit**
  - Die Fachlogik besteht aus reinen Funktionen ohne Datenbank, Web und LDAP. Formulare und
    Excel-Upload verwenden dieselbe Fachlogik, ein späterer interaktiver Editor könnte sie ebenfalls
    nutzen. Mehr dazu: 5.1, 5.2.3, [ADR 4](ADR/0004-hexagonale-architektur.md)
  - Jede Änderung enthält den Stand, den der Benutzer gesehen hat, und wird gegen den neuesten Stand
    geprüft. Mehr dazu: 6.1, 8.2, [ADR 7](ADR/0007-gleichzeitige-aenderungen.md)
- **Revisionssicherheit**
  - Alle fachlichen Änderungen werden als Events gespeichert. Der aktuelle Stand ist daraus
    abgeleitet. Mehr dazu: 8.1, [ADR 5](ADR/0005-event-sourcing.md)
- **Barrierefreiheit**
  - Normale HTML-Seiten vom Server, htmx nur als Ergänzung, automatische Prüfung mit axe und
    zusätzlich von Hand. Mehr dazu: 8.7, [ADR 3](ADR/0003-html-vom-server.md)
- **Einfachheit**
  - Statische Typen vom Datenbankzugriff bis zur HTML-Vorlage und ein Befehl für alle Prüfungen.
    Mehr dazu: 8.8, [ADR 2](ADR/0002-typgepruefter-technologiestapel.md)
  - Testsystem und Produktion nutzen dasselbe Image und dieselben Skripte. Mehr dazu: 7,
    [ADR 14](ADR/0014-ein-image-fuer-test-und-produktion.md)

## 5. Bausteinsicht

### 5.1 Whitebox Gesamtsystem

```mermaid
flowchart LR
  subgraph innen [innen]
    AP[application] --> PO[ports] --> DO[domain]
    AP --> DO
  end
  W[adapter.web] --> AP
  PE[adapter.persistence] -.->|implementiert| PO
  DI[adapter.directory] -.->|implementiert| PO
  EX[adapter.excel] -.->|implementiert| PO
```

Pfeile zeigen in Richtung der Abhängigkeit. `main` verbindet alle Teile und fehlt im Diagramm.

Der Code folgt der **hexagonalen Architektur** (Ports and Adapters,
[ADR 4](ADR/0004-hexagonale-architektur.md)): Fachlogik und Abläufe liegen innen und kennen weder
Datenbank noch Web noch LDAP. Es ist ein einziges Gradle-Projekt.

- **`domain`:** Datenmodell, Events und die Regeln der Hochschule über Prüfungen und Noten, als
  reine Funktionen. Importiert nichts aus dem Projekt und außer der Kotlin-Standardbibliothek keine
  Bibliotheken.
- **`ports`:** nur Interfaces, z. B. `PruefungRepository`, `PersonDirectory`. Importiert `domain`.
- **`application`:** Anwendungsfälle, also die Schritte einer Aktion: Rechte prüfen, laden, Regel
  aufrufen, speichern. Importiert `domain` und `ports`.
- **`adapter.persistence`:** Eventlog, abgeleitete Tabellen, Benutzerdatenbank (jOOQ). Importiert
  `domain` und `ports`.
- **`adapter.directory`:** Login (LDAP oder Testbenutzer) und Quelle der Benutzerdatenbank.
  Importiert `domain` und `ports`.
- **`adapter.excel`:** Lesen und Schreiben von Excel (Apache POI). Importiert `domain` und `ports`.
- **`adapter.web`:** Controller, JTE-Vorlagen, htmx. Importiert `domain` und `application`.
- **`main`:** erzeugt alle Teile, verbindet sie und liest die Einstellungen. Importiert alles.

Adapter importieren sich nicht gegenseitig. ArchUnit prüft alle diese Regeln, ein Verstoß lässt die
Tests fehlschlagen.

### 5.2 Ebene 2

#### 5.2.1 `domain`: Datenmodell

- **Pruefung** ist das Aggregate: Id, Stammdaten, Bewertungen, Abschluss und Version. Die Id besteht
  aus Semester und Nummer, die Version ist die Nummer des letzten Events.
- Pro Matrikelnummer gibt es höchstens eine gültige **Bewertung**. Die möglichen Werte sind als
  geschlossener Typ modelliert.
- Der Zustand einer Prüfung wird berechnet: *abgeschlossen*, sonst *Bewertungen eingetragen*
  (mindestens eine), sonst *ohne Bewertungen*.
- Wertklassen wie `Matrikelnummer` und `Benutzerkennung` prüfen und vereinheitlichen ihre
  Schreibweise beim Erzeugen. Ungültige Werte können nicht entstehen, und Upload, Login und
  Benutzerdatenbank verwenden dieselbe Schreibweise.
- Von Studenten wird nur die Matrikelnummer gespeichert, von Prüfern nur die Benutzerkennung. Namen
  kommen bei jeder Anzeige aus der Benutzerdatenbank. Die einzige Ausnahme beschreibt
  [ADR 12](ADR/0012-name-aus-datei-im-eventlog.md).

#### 5.2.2 `domain`: Events

Jede Prüfung hat genau einen Stream, andere Streams gibt es nicht
([ADR 6](ADR/0006-eine-pruefung-ein-stream.md)).

| Event                         | Daten                                   |
|-------------------------------|-----------------------------------------|
| `PruefungAngelegt`            | ID, alle Stammdaten                     |
| `PruefungStammdatenGeaendert` | alte und neue Stammdaten                |
| `PruefungEntfernt`            | alte Stammdaten                         |
| `BewertungEingetragen`        | Matrikelnummer, Bewertung               |
| `BewertungGeaendert`          | Matrikelnummer, alte und neue Bewertung |
| `BewertungGeloescht`          | Matrikelnummer, alte Bewertung          |
| `AbweichenderNameBestaetigt`  | Matrikelnummer, Name aus der Datei      |
| `PruefungAbgeschlossen`       | Anzahl der Bewertungen                  |
| `PruefungAbschlussAufgehoben` | keine weiteren                          |

Jedes Event enthält außerdem: globale ID, Stream und Nummer im Stream, Zeitpunkt (vom Server),
Kennung und Rolle des Benutzers, Begründung und eine Vorgangs-ID. Alle Events einer Aktion haben
dieselbe Vorgangs-ID.

#### 5.2.3 `domain`: Befehle und Regeln

```kotlin
fun decide(state: Pruefung?, command: Command): Outcome<List<PruefungEvent>>
fun evolve(state: Pruefung?, event: PruefungEvent, nr: Int): Pruefung?
```

- Ein Befehl beschreibt, was jemand tun möchte, und kann abgelehnt werden. Ein Event beschreibt, was
  passiert ist, und wird nie zurückgenommen.
- `decide` prüft alle Regeln und liefert neue Events oder einen fachlichen Fehler. `evolve`
  berechnet den nächsten Stand. `state` ist `null`, solange es die Prüfung noch nicht gibt.
- Regeln, die die Benutzerdatenbank brauchen, prüft `application` vorher: Zugeordnete Personen haben
  die Rolle Prüfer, und Matrikelnummern sind bekannt.
- Welche Regeln gelten, steht in [summary.md](summary.md) und bei den jeweiligen
  [User Stories](user-stories.md).

#### 5.2.4 `adapter.persistence`: Tabellen und Datenbankrechte

- **`events`** ist die einzige Quelle der Wahrheit. Die fachlichen Daten eines Events stehen als
  `jsonb` darin, Stream und Nummer sind gemeinsam eindeutig.
- **Abgeleitet** und jederzeit neu berechenbar sind `pruefung`, `pruefung_pruefer`,
  `pruefung_studiengang` und `bewertung`. Gelöschte Bewertungen bleiben mit einer Markierung stehen.
- **Nicht aus Events** stammen `benutzer` (die Benutzerdatenbank) und `benutzer_abgeloest` mit
  früheren Kennungen und Matrikelnummern.

Zugriffsrechte in der Datenbank ([ADR 13](ADR/0013-zwei-datenbankbenutzer.md)):

| Benutzer  | `events`       | übrige Tabellen  | Schema ändern |
|-----------|----------------|------------------|---------------|
| Anwendung | lesen, anlegen | lesen, schreiben | nein          |
| Migration | alles          | alles            | ja            |

#### 5.2.5 `adapter.directory`: Login und Benutzerdatenbank

Drei Ports trennen die Aufgaben ([ADR 8](ADR/0008-ldap-nur-fuer-login.md)):

- **`Authenticator`** prüft Kennung und Passwort. In Produktion ist das das LDAP, sonst sind es
  Testbenutzer.
- **`PersonDirectory`** liest Personen, nur aus der lokalen Benutzerdatenbank.
- **`PersonSource`** liefert die Personen für die Aktualisierung. Zunächst gibt es nur eine
  CSV-Datei, auch für die Testdaten. Später kann LDAP mit Dienstkonto dazukommen.

#### 5.2.6 `adapter.excel` und `adapter.web`

`adapter.excel` übersetzt eine Datei in Zeilen aus Name, Matrikelnummer und Bewertung oder in eine
Liste von Fehlern. Regeln zu Prüfungen kennt es nicht. `adapter.web` enthält die Seiten, gemeinsame
Regeln dafür stehen in Abschnitt 8.7. Dateiformat und Inhalt der Seiten stehen in den User Stories.

## 6. Laufzeitsicht

### 6.1 Änderung speichern

```mermaid
sequenceDiagram
  participant W as Web
  participant A as Anwendungsfall
  participant D as Datenbank
  W->>A: Befehl und Benutzer
  A->>D: Prüfung sperren, Events laden
  A->>A: Stand berechnen, Rechte prüfen, decide()
  alt erlaubt
    A->>D: Events mit nächster Nummer anlegen, abgeleitete Tabellen aktualisieren
    A->>W: gespeichert
  else abgelehnt
    A->>W: fachlicher Fehler, aktueller Stand
  end
```

Alles geschieht in einer Transaktion. Die Sperre gilt nur für diese eine Prüfung
(`pg_advisory_xact_lock`) und endet mit der Transaktion. Welchen Stand ein Befehl mitbringt,
beschreibt Abschnitt 8.2.

### 6.2 Upload und Import mit Vorschau

Der Upload von Bewertungen und der Import des Prüfungsplans laufen gleich ab:

1. Der Server liest die Datei und prüft alle Zeilen. Bei Fehlern wird die ganze Datei abgelehnt.
2. Sonst zeigt er eine Vorschau. Sie steht vollständig im Bestätigungsformular, der Server merkt
   sich nichts ([ADR 11](ADR/0011-vorschau-im-formular.md)).
3. Der Benutzer bestätigt. Der Server vertraut den Daten nicht und prüft alles erneut.
4. Kommt dasselbe heraus wie angezeigt, wird alles oder nichts gespeichert. Sonst gibt es eine neue
   Vorschau.

Beim Upload schützt ein Namensabgleich vor falschen Matrikelnummern: Passt der Name in der Datei
nicht zur Benutzerdatenbank, muss der Benutzer das ausdrücklich bestätigen. Beim Import bestätigt
das Prüfungsamt vorgeschlagene Prüfer, bevor sie Rechte bekommen.

## 7. Verteilungssicht

### 7.1 Umgebungen

|                     | Entwicklung  | Testsystem          | Produktion              |
|---------------------|--------------|---------------------|-------------------------|
| Ort                 | Devcontainer | eigene x86-VM       | Produktiv-VM            |
| Login               | Testbenutzer | Testbenutzer        | LDAP                    |
| Daten               | erfunden     | erfunden, dauerhaft | echt                    |
| Neue Version        | Arbeitsstand | automatisch         | von Hand, nach Freigabe |
| Zugriff für Agenten | ja           | nur im Browser      | nein                    |

- Testsystem und Produktion sind gleich aufgebaut, aber getrennt, mit eigener Datenbank und eigenen
  Zugangsdaten. Ein eigenes Stagingsystem gibt es nicht.
- Bis die Test-VM bereitsteht, genügt ein anderer Rechner mit Docker.

### 7.2 Container auf Test-VM und Produktiv-VM

Beide VMs unterscheiden sich nur durch eine Datei mit Einstellungen, die nicht im Repository liegt.

```mermaid
flowchart LR
  B[Browser im VPN] -->|HTTPS, 443| WEB
  subgraph VM [VM der Hochschule]
    WEB[web<br>Caddy] --> APP[app<br>Anwendung]
    APP --> DB[(db<br>Postgres)]
    WA[wartung<br>nur auf Aufruf] --> DB
    BA[backup] --> DB
  end
  APP -->|LDAPS, nur Produktion| L[LDAP]
  BA -->|verschlüsselt| S[Backupsystem]
```

- **`web`:** HTTPS und Wartungsseite. Der einzige Container, der von außen erreichbar ist.
- **`app`:** die Anwendung, mit dem Datenbankbenutzer der Anwendung
- **`db`:** Postgres, Daten in einem benannten Volume
- **`wartung`:** dasselbe Image wie `app`, führt Wartungsbefehle aus. Nur dieser Container kennt den
  Datenbankbenutzer für Migrationen
- **`backup`:** Backup der Datenbank (Abschnitt 8.10)

### 7.3 Images

- **`notenverwaltung-ci`** (Basis Temurin JDK): was `./gradlew check` braucht
- **`notenverwaltung-dev`** (Basis `notenverwaltung-ci`): zusätzlich die Werkzeuge für die
  Entwicklung. Lokal läuft damit dieselbe Umgebung wie in der CI
- **`notenverwaltung`** (Basis Temurin JRE): die Anwendung mit Wartungsbefehlen, entsteht mit U2
- **`notenverwaltung-backup`** (Basis `postgres`): zusätzlich das Backup-Skript, entsteht mit U24

### 7.4 Entwicklungsumgebung

Die Entwicklungsumgebung ist ein eigener Devcontainer mit allen Werkzeugen, auch Postgres und dem
Browser für die UI-Tests. Coding Agenten arbeiten dort ohne Rückfragen. Einrichtung, Einbindungen
vom Host und Regeln für Zugangsdaten stehen in
[.devcontainer/README.md](../.devcontainer/README.md).

## 8. Querschnittliche Konzepte

### 8.1 Event Sourcing

Alle fachlichen Daten werden als Events gespeichert, also Prüfungskatalog und Bewertungen
([ADR 5](ADR/0005-event-sourcing.md)).

- Entscheidungen beruhen immer auf den Events. Listen, Suche und Übersichten lesen die abgeleiteten
  Tabellen, die in derselben Transaktion aktualisiert werden.
- Die abgeleiteten Tabellen lassen sich jederzeit neu berechnen und werden regelmäßig mit dem
  Eventlog verglichen.
- Nicht im Eventlog stehen Sitzungen, das aktuelle Semester (eine Einstellung auf der VM, von der
  keine Regel abhängt) und die Benutzerdatenbank (eine Kopie fremder Daten).

### 8.2 Gleichzeitige Änderungen

Gleichzeitige Änderungen dürfen sich nicht unbemerkt überschreiben (Optimistic Concurrency Control,
[ADR 7](ADR/0007-gleichzeitige-aenderungen.md)). Jeder Befehl enthält deshalb den Stand, den der
Benutzer gesehen hat. Hat er sich geändert, wird abgelehnt und der neue Stand gezeigt.

- Beim Ändern und Löschen einer Bewertung ist das die Nummer ihres letzten Events. Änderungen an
  verschiedenen Bewertungen stören sich dadurch nicht.
- Bei allen anderen Befehlen ist es die Version der Prüfung. Sie zählt auch nach Entfernen und
  Neuanlegen weiter.

### 8.3 Konvertierung und Eventversionen

- Das Datenmodell ist unabhängig vom Datenbankschema. Typen von jOOQ kommen nur in
  `adapter.persistence` vor, das explizit in beide Richtungen konvertiert.
- Events haben für das JSON-Format eigene Klassen. Klassen aus `domain` werden nie direkt in JSON
  umgewandelt.
- Ändert sich das Format eines Events, steigt dessen Version. Alte Versionen bleiben lesbar.
- Ungültige Daten und unbekannte Events führen zu einem Fehler und werden nie stillschweigend
  übernommen.

### 8.4 Rollen und Sitzungen

- Es gibt Student, Prüfer und Prüfungsamt. Ein Benutzer kann mehrere Rollen haben.
- Rollen kommen aus der Benutzerdatenbank, das Prüfungsamt notfalls aus der Konfiguration auf der
  VM. Eine Rolle Admin gibt es nicht.
- **Rechteentzug wirkt sofort:** Die Sitzung enthält nur die Kennung und die beim Login geprüfte
  Matrikelnummer. Alles andere liest die Anwendung bei jeder Anfrage
  ([ADR 10](ADR/0010-rechte-zentral-und-pro-anfrage.md)).
- Sitzungen liegen im Speicher der Anwendung, ein Neustart meldet also alle ab.
- **Testlogin:** Ein einziger Schalter wählt LDAP oder Testbenutzer. An ihm hängt auch die
  Kennzeichnung "TESTSYSTEM" auf jeder Seite.

### 8.5 Rechte

| Aktion                                             | Student | Prüfer | Prüfungsamt |
|----------------------------------------------------|---------|--------|-------------|
| Eigene Bewertungen abgeschlossener Prüfungen sehen | ja      | nein   | nein        |
| Prüfungen mit Zustand sehen                        | nein    | eigene | alle        |
| Bewertungen einer Prüfung sehen                    | nein    | eigene | alle        |
| Datei hochladen, Prüfung abschließen               | nein    | eigene | alle        |
| Abschluss aufheben                                 | nein    | nein   | alle        |
| Einzelne Bewertung hinzufügen, ändern, löschen     | nein    | nein   | alle        |
| Gelöschte Bewertungen sehen                        | nein    | nein   | alle        |
| Historie einer Bewertung sehen                     | nein    | nein   | alle        |
| Studenten suchen, Übersicht pro Person             | nein    | nein   | alle        |
| Prüfungskatalog bearbeiten und importieren         | nein    | nein   | ja          |

"Eigene" heißt beim Prüfer: Er ist der Prüfung zugeordnet.

- Die Tabelle steht im Code an einer Stelle in `application`. Jeder Anwendungsfall verlangt den
  angemeldeten Benutzer als Parameter, es gibt keinen Weg an der Prüfung vorbei.
- Die Matrikelnummer für die Notenansicht stammt immer aus der Sitzung, nie aus der Anfrage.
- Fehlt das Recht, ist die Antwort dieselbe wie bei einer nicht vorhandenen Prüfung.

### 8.6 Sicherheit

Gefahren und die Maßnahmen dagegen:

- **Zugriff auf fremde Noten:** zentrale Rechteprüfung, Tests für jede verbotene Aktion, Abgleich
  der Matrikelnummer beim Login
- **Weiterarbeiten nach Rechteentzug:** Rollen und Sperren werden bei jeder Anfrage gelesen
- **Neu vergebene Kennung oder Matrikelnummer:** Konfliktprüfung bei der Aktualisierung der
  Benutzerdatenbank, Sperre bis zur Klärung
- **Erraten von Passwörtern:** Kontosperre des LDAP, keine eigene Begrenzung
- **Testbenutzer in Produktion:** ein Schalter für Login und Kennzeichnung "TESTSYSTEM"
- **Fremde Seiten lösen Aktionen aus (CSRF):** Token in jedem Formular, sichere Cookies
- **Eingeschleuste Skripte (XSS):** JTE maskiert Ausgaben, strenge Content Security Policy, htmx
  wird selbst ausgeliefert
- **Präparierte Excel-Dateien:** Größenlimits, Schutz vor Zip-Bomben, keine Makros, keine externen
  Verweise
- **Note bei falscher Person:** Namensabgleich mit ausdrücklicher Bestätigung
- **Nachträgliches Fälschen:** Anwendung kann Events weder ändern noch löschen
- **Personenbezogene Daten in Logs:** Abschnitt 8.11

### 8.7 Oberfläche und Barrierefreiheit

- Alle Seiten funktionieren als normale HTML-Seiten. htmx ergänzt nur Suche und Filter
  ([ADR 3](ADR/0003-html-vom-server.md)).
- Ziel für die Barrierefreiheit ist WCAG 2.1 AA: echte Tabellen, beschriftete Felder, Bedienung per
  Tastatur, Fehler als Text und nicht nur als Farbe.
- Namen, Matrikelnummern und Suchbegriffe stehen nie in der URL, damit sie nicht in Logdateien
  landen. Sie werden per POST übertragen.

### 8.8 Tests und Definition of Done

`./gradlew check` führt alle automatischen Prüfungen aus, lokal und in der CI gleich. Coding Agenten
sollen damit weitestgehend selbstständig arbeiten können.

- **Unit-Tests** prüfen vor allem Regeln, Events, Rechte und Excel, ohne weitere Voraussetzungen.
- **Datenbanktests** starten selbst eine leere Postgres-Instanz und spielen alle Migrationen ein.
- **LDAP-Tests** verwenden einen LDAP-Server im Testprozess.
- **UI-Tests** spielen mit Playwright ganze Abläufe pro Rolle durch und prüfen mit axe die
  Barrierefreiheit. Sie finden Elemente über Rolle und Beschriftung, nie über CSS-Klassen, damit sie
  Änderungen am Layout überstehen.

axe findet nur einen Teil der Probleme. Vor dem Piloten wird die Barrierefreiheit deshalb zusätzlich
von Hand geprüft.

**Definition of Done:** Eine User Story ist fertig, wenn alle Punkte erfüllt sind, die auf sie
zutreffen.

- **Kriterien:** Jedes Akzeptanzkriterium ist erfüllt und hat mindestens einen automatischen Test,
  außer es ist mit *(von Hand)* markiert. Offene Prüfungen von Hand stehen in der Übersicht der User
  Stories hinter der Story.
- **Prüfbefehl:** `./gradlew check` ist erfolgreich.
- **Rechte:** Neue Aktionen stehen in der Rechtetabelle (Abschnitt 8.5), mit Tests für alle Rollen,
  auch die verbotenen.
- **Schreibende Aktionen:** Ein Test prüft die entstandenen Events vollständig: Typ, alte und neue
  Werte, Benutzer, genutzte Rolle (auch bei zwei Rollen), Begründung und Nummer.
- **Abgelehnte Aktionen:** Ein Test prüft, dass kein Event entsteht und die Anzeige gleich bleibt.
- **Eventformate:** Für jede Kombination aus Eventtyp und Version liegt ein Beispiel als Datei im
  Repository, das nie geändert oder gelöscht wird. Ein Test liest alle Beispiele und vergleicht sie
  mit dem erwarteten Objekt.
- **Oberfläche:** Neue Seiten bestehen die Prüfung mit axe und sind mit der Tastatur bedienbar.
- **Datenschutz:** Tests und Testdaten enthalten nur erfundene Personen. Logs enthalten keine Noten,
  Namen oder Matrikelnummern, auch nicht im Fehlerfall. Für URLs gilt Abschnitt 8.7, auch bei
  Weiterleitungen und Downloads.
- **Dokumentation:** Die Konventionen aus Abschnitt 2.3 sind eingehalten, und die Dokumentation
  passt zum neuen Stand.
- **Review:** Ein zweiter Agent hat die Änderung geprüft. Betrifft sie Login, Rechte, Eventlog,
  Migrationen, die Zuordnung zur Matrikelnummer oder bestehende Tests, steht das in der
  Commit-Meldung. Der Entwickler prüft diese Commits spätestens vor der Freigabe für die Produktion.

### 8.9 Wartungsbefehle

Das Image der Anwendung enthält auch die Wartungsbefehle: Migration, Neuberechnung der abgeleiteten
Tabellen, Vergleich mit dem Eventlog, Aktualisierung der Benutzerdatenbank, Auflösen eines
Konflikts, vollständiger Export und Zurücksetzen der Testdaten.

### 8.10 Backup und Wiederherstellung

- Bei einem Ausfall geht höchstens die letzte Stunde verloren. Dafür entsteht alle 30 Minuten ein
  Backup auf einem anderen System, auf dem die VM alte Backups nicht löschen kann.
- Verschlüsselt wird mit einem öffentlichen Schlüssel. Der private liegt nicht auf der VM.
- Die Wiederherstellung wird vor dem Produktivstart auf einem anderen Rechner geprobt.

### 8.11 Logs, Überwachung und Benachrichtigung

- Logdateien und Benachrichtigungen enthalten keine Noten, Namen oder Matrikelnummern, nur die
  Kennung.
- Überwacht werden Ausfall, Festplatte, Backups, Zertifikat, Alter der Benutzerdatenbank und
  Abweichungen zwischen Eventlog und abgeleiteten Tabellen.
- Benachrichtigungen gehen per E-Mail an eine einstellbare Adresse. Den Ausfall der VM muss ein
  anderes System melden, weil sie es selbst nicht mehr kann.

## 9. Architekturentscheidungen

Jede Entscheidung mit Wirkung auf die Architektur steht in einer eigenen Datei in [ADR/](ADR/). Eine
angenommene Entscheidung wird nicht umgeschrieben. Ändert sie sich, entsteht ein neues ADR, und das
alte verweist darauf.

## 10. Qualitätsanforderungen

### 10.1 Übersicht

Die wichtigsten Ziele stehen in Abschnitt 1.2. Dazu kommen:

- **Wiederherstellbarkeit:** Bei einem Ausfall geht höchstens eine Stunde an Änderungen verloren
- **Wartbarkeit:** Die Fachlogik ist ohne Datenbank, Web und LDAP testbar. Alte Events bleiben
  dauerhaft lesbar
- **Austauschbarkeit:** Die Quelle der Benutzerdatenbank lässt sich wechseln, ohne die Fachlogik zu
  ändern
- **Rückkehr zum Hauptsystem:** Alle Daten lassen sich vollständig exportieren

Zu Antwortzeiten und zur Verfügbarkeit gibt es bisher keine Anforderungen.

### 10.2 Qualitätsszenarien

Je Qualitätsziel die wichtigsten Szenarien. Alle prüfbaren Kriterien stehen in den
[User Stories](user-stories.md).

- **Datenschutz und Sicherheit**
  - Einer Person wird die Rolle entzogen, während ein Formular offen ist. Ab der nächsten Anfrage
    fehlt das Recht, es entsteht kein Event (U15).
  - Eine frühere Matrikelnummer taucht bei einer anderen Person auf. Diese bekommt keinen Zugang und
    sieht keine fremden Noten (U21).
- **Korrektheit**
  - Zwei Personen ändern gleichzeitig dieselbe Bewertung. Die zweite Änderung wird abgelehnt und der
    neue Wert gezeigt (U15).
- **Revisionssicherheit**
  - Die Anwendung versucht, ein Event zu ändern oder zu löschen. Die Datenbank verweigert es (U5).
- **Barrierefreiheit**
  - Jede Rolle kann die Kernfunktionen nur mit Tastatur oder Screenreader vollständig bedienen
    (U26).
- **Wiederherstellbarkeit**
  - Die VM fällt aus. Auf einem anderen Rechner lässt sich ein Stand herstellen, der höchstens eine
    Stunde alt ist (U24).
  - Ein Update schlägt vor der Freigabe fehl. Backup und vorige Version stellen den Stand ohne
    Datenverlust wieder her (U23).

## 11. Risiken und technische Schulden

### 11.1 Risiken

- Es steht nicht fest, wer die Datei für die Benutzerdatenbank liefert. Ohne sie gibt es keinen
  Produktivbetrieb
  - Umgang damit: extern offen (11.2)
- Matrikelnummern oder Kennungen werden neu vergeben
  - Umgang damit: Die neue Person bleibt gesperrt. Eine Lösung fehlt bewusst, solange
    unklar ist, ob das vorkommt
- Beim Namensabgleich sieht ein Prüfer zu einer Matrikelnummer den Namen aus der Benutzerdatenbank.
  Er könnte so Namen zu beliebigen Nummern abfragen
  - Umgang damit: bekanntes Restrisiko
- Das System kann nicht erkennen, wenn jemand seine eigene Bewertung ändert
  - Umgang damit: über das Eventlog nachvollziehbar
  - Ist nur möglich, wenn jemand gleichzeitig Student und Prüfer oder Mitarbeiter im Prüfungsamt
    ist.
- Wer im VPN ist, kann mit falschen Passwörtern ein fremdes Hochschulkonto sperren lassen
  - Umgang damit: bewusst in Kauf genommen, damit das System einfach bleibt
- Nach einem Update mit neuen Eventformaten ist keine Rückkehr zur vorigen Version möglich
  - Umgang damit: Prüfung hinter der Wartungsseite, Angabe pro Release
    ([ADR 15](ADR/0015-update-hinter-wartungsseite.md))
- Der Namensabgleich meldet zu viel oder zu wenig
  - Umgang damit: wird im Piloten an echten Dateien geprüft
- Es gibt nur eine Instanz und zunächst nur eine Person für die Wartung
  - Umgang damit: Vertretung benennen (11.2), Betriebsanleitung, geprobte Wiederherstellung

### 11.2 Offene externe Fragen

Wird zurzeit bewusst nicht weiterverfolgt (Stand 22.12.2026). Die vollständige Liste der Fragen an
die Hochschule steht in [summary.md](summary.md). Hier stehen die mit Wirkung auf Architektur und
Betrieb.

- Wer liefert die Datei für die Benutzerdatenbank und wie oft, oder gibt es ein Dienstkonto?
  - Auswirkung: Aktualisierung, und wie schnell neue Personen bekannt sind
- Werden Matrikelnummern oder Kennungen (auch von Beschäftigten) jemals neu vergeben?
  - Auswirkung: Falls ja, braucht es eine dauerhafte Personenreferenz. Bis dahin bleibt die neue
    Person gesperrt
- Wann werden nicht mehr aktive Personen gelöscht?
  - Auswirkung: danach zeigt das System nur noch die Matrikelnummer
- Name aus der Datei im Eventlog zulässig?
  - Auswirkung: Inhalt der Events
- Schreibweise der Matrikelnummern, z. B. führende Nullen
  - Auswirkung: Vergleich beim Upload
- Löschfristen im Eventlog
  - Auswirkung: Verfahren zum Löschen ganzer Streams
- Müssen auch lesende Zugriffe protokolliert werden?
  - Auswirkung: zusätzliches Zugriffsprotokoll
- Auf welchem System liegen die Backups?
  - Auswirkung: Einrichtung des Backups (8.10)
- Muss das Eventlog zusätzlich extern gesichert werden? (Datenschutzbeauftragter)
  - Auswirkung: weiteres Ziel für Backups
- Kann die Campus IT mit Spring Boot, Postgres und Containern arbeiten?
  - Auswirkung: Übergabe der Wartung
- Wer kann ab dem Produktivstart als Vertretung das System neu starten und ein Backup einspielen?
  - Auswirkung: Voraussetzung für die Freigabe an alle (U28)

### 11.3 Technische Schulden

Code gibt es noch nicht. Bewusst zurückgestellt sind:

- Schutz von `main` in GitHub (Abschnitt 2.2)
- LDAP als Quelle der Benutzerdatenbank (S3)
- Löschen personenbezogener Daten nach Ablauf der Fristen (S4). Weil Events unveränderlich sind,
  braucht das ein eigenes Verfahren

## 12. Glossar

- **Abgeleitete Tabellen:** Tabellen mit dem aktuellen Stand, jederzeit aus dem Eventlog neu
  berechenbar
- **Abgelöst:** Eine frühere Kennung oder Matrikelnummer derselben Person. Sie wird nie wieder
  angenommen
- **Abschluss:** Danach können Prüfer nichts mehr ändern, und Studenten sehen ihre Bewertung
- **Adapter:** Baustein, der die Anwendung mit Datenbank, LDAP, Excel oder Browser verbindet
- **Aggregate:** Prüfung mit allen ihren Bewertungen. Wird als Ganzes geprüft und gespeichert
- **Art der Bewertung:** benotet oder unbenotet
- **Befehl:** beschreibt, was jemand tun möchte. Kann abgelehnt werden. Im Code `Command`
- **Benutzerdatenbank:** lokale Kopie der Personendaten der Hochschule
- **Benutzerkennung:** Benutzername für den Login, im LDAP das Feld `uid`
- **Betrieb:** Personen, die VM und Anwendung betreuen. Wer das ist, steht noch nicht endgültig fest
- **Bewertung:** Note oder bestanden, nicht bestanden, krank, fehlt, taeuschung
- **Event:** beschreibt, was passiert ist. Wird nie geändert oder gelöscht
- **Eventlog:** alle Events, die einzige Quelle der Wahrheit für fachliche Daten
- **Gesperrt:** Person mit ungeklärtem Konflikt: kein Login, keine Rechte
- **Inaktiv:** Person, die in der Quelle der Benutzerdatenbank fehlt
- **Katalog:** alle Prüfungen eines Semesters mit ihren Stammdaten
- **Konflikt:** Kennung oder Matrikelnummer passt nicht zu den bekannten Personen
  ([ADR 9](ADR/0009-konflikte-bei-kennungen-sperren.md))
- **Port:** Interface, mit dem die Anwendung beschreibt, was sie von außen braucht
- **Prüfer:** Rolle. Trägt Bewertungen für die ihm zugeordneten Prüfungen ein und schließt sie ab
- **Prüfungsamt:** Rolle. Pflegt den Katalog, sieht alle Bewertungen und korrigiert sie. Bezeichnet
  auch die einzelne Person mit dieser Rolle
- **Prüfungsplan:** Datei der Hochschule, aus der der Katalog importiert wird
- **Stammdaten:** Name, Datum, Prüfer, Art der Bewertung und Studiengänge einer Prüfung
- **Stream:** alle Events einer Prüfung, fortlaufend nummeriert
- **Student:** Rolle. Sieht die eigenen Bewertungen abgeschlossener Prüfungen
- **Vorgang:** alle Events, die durch eine Aktion entstanden sind, verbunden durch die Vorgangs-ID
- **Wartungsbefehl:** Befehl aus dem Image der Anwendung, der auf der VM gestartet wird
