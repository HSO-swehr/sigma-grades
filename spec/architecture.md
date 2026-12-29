# Architektur von sigma

Stand: 28.12.2026. Gegliedert nach [arc42](https://arc42.org)

Welches Dokument was enthält, steht in [CONTRIBUTING.md](../CONTRIBUTING.md#documents).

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

sigma ist die Notfalllösung für das ausgefallene Hauptsystem der Hochschule. Ziel,
Termin, Personengruppen und alle fachlichen Anforderungen stehen in
[requirements.md](requirements.md).

### 1.2 Qualitätsziele

Die Anforderungen hinter diesen Zielen stehen in
[requirements.md, Abschnitt 3](requirements.md#3-randbedingungen).

1. **Datenschutz und Sicherheit**
2. **Korrektheit:** Noten landen bei der richtigen Person, gleichzeitige Änderungen überschreiben
   sich nicht unbemerkt
3. **Revisionssicherheit**
4. **Barrierefreiheit**
5. **Einfachheit:** Das System ist zum Termin fertig und lässt sich von wenigen Personen betreiben

Weitere Ziele und Szenarien stehen in Abschnitt 10.

### 1.3 Stakeholder

Rollen und ihre Erwartungen:

- **Studenten:** eigene Noten zuverlässig und vertraulich einsehen
- **Prüfer:** Bewertungen mit wenig Aufwand hochladen
- **Prüfungsamt:** alle Bewertungen einsehen und korrigieren, Änderungen nachvollziehen
- **Entwickler:** übernimmt zunächst auch die Wartung, gibt Versionen für die Produktion frei
- **Campus IT:** übernimmt später möglicherweise die Wartung, braucht eine Betriebsanleitung
- **Rechenzentrum:** klare Anforderungen an LDAP, Personendaten, VM und Netz
- **Datenschutzbeauftragter:** wird eingebunden, legt Aufbewahrungs- und Löschfristen fest

## 2. Randbedingungen

### 2.1 Technische Randbedingungen

- **Betrieb und Erreichbarkeit:** [requirements.md, Abschnitt 3](requirements.md#3-randbedingungen)
- **Excel-Dateien der Prüfer:**
  [requirements.md, Abschnitt 4.3](requirements.md#43-bewertungen-hochladen)
- **Prüfungsplan ohne eindeutige Prüfer:**
  [requirements.md, Abschnitt 4.1](requirements.md#41-prüfungskatalog)
- **LDAP der Hochschule für den Login:** [ADR 8](ADR/0008-benutzerverzeichnis.md)
- **LDAP sperrt Konten nach mehreren Fehlversuchen:** Das gilt auch für den Login bei
  sigma. Das System zählt Fehlversuche nicht selbst
- **Postgres als Datenbank, statisch typisierte Sprache:** Vorgabe des Entwicklers, siehe
  [ADR 1](ADR/0001-eine-anwendung-mit-postgres.md) und
  [ADR 2](ADR/0002-typgepruefter-technologiestapel.md)

### 2.2 Organisatorische Randbedingungen

- **Termin:** [requirements.md, Abschnitt 1](requirements.md#1-ziel)
- **Entwicklung hauptsächlich mit Coding Agenten:** Der Technologiestapel
  ([ADR 2](ADR/0002-typgepruefter-technologiestapel.md)) und die Tests (Abschnitt 8.8) sind darauf
  ausgelegt. Was Agenten nicht dürfen, steht in
  [CONTRIBUTING.md](../CONTRIBUTING.md#production-and-credentials)
- **Wartung durch wenige Personen:** Abschnitt 1.3

### 2.3 Konventionen

Arbeitsweise, Definition of Done, Sprache und Regeln für Markdown stehen in
[CONTRIBUTING.md](../CONTRIBUTING.md).

## 3. Kontextabgrenzung

### 3.1 Fachlicher Kontext

- **Student**
  - Eingabe in das System: Login
  - Ausgabe des Systems: eigene Bewertungen abgeschlossener Prüfungsblöcke
- **Prüfer**
  - Eingabe in das System: Excel-Datei mit Bewertungen, Bestätigungen, Abschluss
  - Ausgabe des Systems: eigene Prüfungsblöcke mit Zustand und Bewertungen, Fehlerliste, Vorschau,
    leere Vorlage
- **Prüfungsamt**
  - Eingabe in das System: Prüfungsplan, Liste von Prüfungsblöcken, Angaben zu Prüfungsblöcken,
    Excel-Dateien, Korrekturen mit Begründung, Abschluss und dessen Aufhebung
  - Ausgabe des Systems: alle Prüfungsblöcke und Bewertungen, Übersicht pro Person, Historie, Liste
    offener Zuordnungen
- **LDAP der Hochschule**
  - Eingabe in das System: Ergebnis der Anmeldung, Kennung, bei Studenten die Matrikelnummer
  - Ausgabe des Systems: Kennung und Passwort beim Login
- **Quelle der Personendaten**
  - Eingabe in das System: Kennung, Name, Rolle, Matrikelnummer, Studiengang
  - Ausgabe des Systems: keine
- **Betrieb**
  - Eingabe in das System: Einstellungen auf der VM, Wartungsbefehle
  - Ausgabe des Systems: Benachrichtigungen per E-Mail, vollständiger Export

Was das System nicht verwaltet, steht in
[requirements.md, Abschnitt 3](requirements.md#3-randbedingungen).

### 3.2 Technischer Kontext

```mermaid
flowchart LR
  B[Browser im VPN] -->|HTTPS| P[Webserver]
  P --> A[Anwendung]
  A --> D[(Postgres)]
  A -->|nur Login, LDAPS| L[LDAP der Hochschule]
  Q[Quelle der Personendaten] -->|noch offen| A
  D -->|Backup| S[Backupsystem]
```

- **Browser zum Webserver:** HTTPS, nur aus dem VPN
- **Anwendung zum LDAP:** LDAPS mit geprüftem Zertifikat, nur für den Login
- **Quelle der Personendaten:** noch offen, bisher eine Datei auf der VM
  ([ADR 8](ADR/0008-benutzerverzeichnis.md))
- **VM zum Backupsystem:** Abschnitt 8.10
- **VM zu GitHub und Docker Hub:** HTTPS, ausgehend, für die Skripte und die Images
- **VM zum Mailserver:** Benachrichtigungen per E-Mail

## 4. Lösungsstrategie

Die wichtigsten Entscheidungen pro Qualitätsziel. Begründung und Einzelheiten stehen in den ADRs.

- **Datenschutz und Sicherheit**
  - Rechte an einer Stelle prüfen, bei jeder Anfrage:
    [ADR 10](ADR/0010-rechte-zentral-und-pro-anfrage.md)
  - Matrikelnummer beim Login abgleichen: [ADR 8](ADR/0008-benutzerverzeichnis.md)
  - Sperre bei neu vergebenen Kennungen: [ADR 9](ADR/0009-konflikte-bei-kennungen-sperren.md)
- **Korrektheit**
  - Reine Fachlogik ohne Datenbank und Web: [ADR 4](ADR/0004-hexagonale-architektur.md)
  - Vergleich mit dem gesehenen Stand: [ADR 7](ADR/0007-gleichzeitige-aenderungen.md)
  - Vorschau vor dem Speichern: [ADR 11](ADR/0011-vorschau-im-formular.md)
- **Revisionssicherheit**
  - Event Sourcing: [ADR 5](ADR/0005-event-sourcing.md)
  - Zwei Datenbankbenutzer: [ADR 13](ADR/0013-zwei-datenbankbenutzer.md)
- **Barrierefreiheit**
  - Fertige HTML-Seiten vom Server: [ADR 3](ADR/0003-html-vom-server.md)
- **Einfachheit**
  - Eine einzige Anwendung: [ADR 1](ADR/0001-eine-anwendung-mit-postgres.md)
  - Typgeprüfter Technologiestapel: [ADR 2](ADR/0002-typgepruefter-technologiestapel.md)
  - Ein Image für Testsystem und Produktion:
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

Der Code folgt der **hexagonalen Architektur** ([ADR 4](ADR/0004-hexagonale-architektur.md)). Es
ist ein einziges Gradle-Projekt.

- **`domain`:** Datenmodell, Events und die Regeln der Hochschule über Prüfungsblöcke und Noten.
  Importiert nichts aus dem Projekt.
- **`ports`:** nur Interfaces, z. B. `PruefungsblockRepository`, `BenutzerDirectory`. Importiert
  `domain`.
- **`application`:** Anwendungsfälle, also die Schritte einer Aktion: Rechte prüfen, laden, Regel
  aufrufen, speichern. Importiert `domain` und `ports`.
- **`adapter.persistence`:** Eventlog, abgeleitete Tabellen, Benutzerdatenbank mit ihrem Import
  (jOOQ). Importiert `domain` und `ports`.
- **`adapter.directory`:** Login (LDAP oder Testbenutzer) und Liste der Studiengänge. Importiert
  `domain` und `ports`.
- **`adapter.excel`:** Lesen und Schreiben von Excel. Importiert `domain` und `ports`.
- **`adapter.web`:** Controller, JTE-Vorlagen, htmx. Importiert `domain` und `application`.
- **`main`:** erzeugt alle Teile, verbindet sie und liest die Einstellungen. Importiert alles.

Adapter importieren sich nicht gegenseitig.

### 5.2 Ebene 2

#### 5.2.1 `domain`: Datenmodell

- **PruefungsblockBewertungen** ist das Aggregate: Stammdaten, Bewertungen, Abschluss und Version.
  Die Version ist die Nummer des letzten Events.
- Die **ID** eines Prüfungsblocks ist eine UUID. sigma erzeugt sie beim Anlegen, oder die
  importierte Liste bringt sie mit ([ADR 6](ADR/0006-events-pro-pruefungsblock.md)). Sie gehört
  nicht zu den Stammdaten, sondern ist der Schlüssel, unter dem seine Events gespeichert sind.
- Die **Stammdaten** sind die Angaben aus
  [requirements.md, Abschnitt 4.1](requirements.md#41-prüfungskatalog). Dort steht auch, wann sie
  sich ändern lassen. Ein Semester gehört nicht dazu, es folgt aus dem Datum.
- Pro Matrikelnummer gibt es höchstens eine gültige **Bewertung**. Die möglichen Werte sind als
  geschlossener Typ modelliert.
- Der Zustand eines Prüfungsblocks wird berechnet
  ([requirements.md, Abschnitt 4.2](requirements.md#42-zustände-eines-prüfungsblocks)).
- Wertklassen wie `Matrikelnummer` und `Benutzerkennung` prüfen und vereinheitlichen ihre
  Schreibweise beim Erzeugen. Ungültige Werte können nicht entstehen, und Upload, Login und
  Benutzerverzeichnis verwenden dieselbe Schreibweise.
- Prüfer werden nur mit ihrer Benutzerkennung gespeichert, Studenten nur mit ihrer Matrikelnummer
  ([ADR 12](ADR/0012-name-aus-datei-im-eventlog.md)).
- Die Vereinheitlichung von Namen und der Namensabgleich sind reine Funktionen. Welche Schreibweisen
  als gleich gelten, steht in U8.

#### 5.2.2 `domain`: Events

Jedes Event gehört zu genau einem Prüfungsblock
([ADR 6](ADR/0006-events-pro-pruefungsblock.md)).

| Event                               | Daten                                   |
|-------------------------------------|-----------------------------------------|
| `PruefungsblockAngelegt`            | alle Stammdaten                         |
| `PruefungsblockStammdatenGeaendert` | alte und neue Stammdaten                |
| `PruefungsblockEntfernt`            | alte Stammdaten                         |
| `BewertungEingetragen`              | Matrikelnummer, Bewertung               |
| `BewertungGeaendert`                | Matrikelnummer, alte und neue Bewertung |
| `BewertungGeloescht`                | Matrikelnummer, alte Bewertung          |
| `AbweichenderNameBestaetigt`        | Matrikelnummer, Name aus der Datei      |
| `PruefungsblockAbgeschlossen`       | Anzahl der Bewertungen                  |
| `PruefungsblockAbschlussAufgehoben` | keine weiteren                          |

Jedes Event enthält außerdem: globale ID, ID des Prüfungsblocks und Nummer innerhalb seiner Events,
Zeitpunkt (vom Server), Kennung und Rolle des Benutzers, Begründung und die ID des
Änderungsvorgangs. Sie ist bei allen Events einer Aktion dieselbe.

#### 5.2.3 `domain`: Befehle und Regeln

```kotlin
fun decide(state: PruefungsblockBewertungen?, command: PruefungsblockCommand):
    ActionOutcome<List<PruefungsblockEvent>>
fun evolve(state: PruefungsblockBewertungen?, event: PruefungsblockEvent, nummer: EventNummer):
    PruefungsblockBewertungen
```

- Ein Befehl beschreibt, was jemand tun möchte, und kann abgelehnt werden. Ein Event beschreibt, was
  passiert ist, und wird nie zurückgenommen.
- `decide` prüft alle Regeln und liefert neue Events oder einen fachlichen Fehler. `evolve`
  berechnet den nächsten Stand. `state` ist `null`, solange es den Prüfungsblock noch nicht gibt.
- Ein entfernter Prüfungsblock bleibt entfernt: Sein Stand sagt das, und danach ist kein Befehl und
  kein Event mehr gültig.
- Regeln, die das Benutzerverzeichnis oder die Liste der Studiengänge brauchen, prüft `application`
  vorher: Zugeordnete Personen haben die Rolle Prüfer, und Bewertungen werden nur für bekannte
  Matrikelnummern eingetragen und geändert. Löschen geht auch bei unbekannten. Den Namensabgleich
  macht `decide` selbst. Die Namen aus dem Benutzerverzeichnis gibt `application` mit.
- Auch ob es einen Prüfungsblock schon gibt, prüft `application` vorher, und zwar als einzige Regel
  mit den abgeleiteten Tabellen ([ADR 5](ADR/0005-event-sourcing.md)).
- Welche Regeln gelten, steht in [requirements.md](requirements.md).

#### 5.2.4 `adapter.persistence`: Tabellen

- **`pruefungsblock_events`** enthält alle Events, ihre fachlichen Daten als `jsonb`. Die ID des
  Prüfungsblocks und die Nummer des Events (`nummer`) sind zusammen eindeutig.
- **Abgeleitet** sind `pruefungsblock`, `pruefungsblock_pruefer`, `pruefungsblock_studiengang` und
  `bewertung`. Die Namen eines Prüfungsblocks stehen als Liste in `pruefungsblock`. Gelöschte
  Bewertungen bleiben mit einer Markierung stehen.
- **Nicht aus Events** stammt `benutzer` (die Benutzerdatenbank). Die Anwendung darf sie nur
  lesen, geändert wird sie per Wartungsbefehl.
- **`umgebung`** enthält die Markierung der Datenbank als Test oder Produktion (U4). Die Anwendung
  darf sie nur lesen.

Die Zugriffsrechte in der Datenbank regelt [ADR 13](ADR/0013-zwei-datenbankbenutzer.md). Lesen und
schreiben darf die Anwendung nur die abgeleiteten Tabellen.

#### 5.2.5 Login und Benutzerverzeichnis

Zwei Ports bilden das Benutzerverzeichnis ([ADR 8](ADR/0008-benutzerverzeichnis.md)):

- **`Authenticator`** prüft Kennung und Passwort, mit dem LDAP oder mit Testbenutzern. Implementiert
  in `adapter.directory`.
- **`BenutzerDirectory`** schlägt Benutzer nach und sucht sie. Implementiert bisher nur mit der
  Benutzerdatenbank, in `adapter.persistence.benutzerdatenbank`. Dort liegt auch ihr Import, den
  sonst niemand kennt.

Die feste Liste der Studiengänge liefert der Port **`StudiengangDirectory`**. Sie ist eine CSV-Datei
im Repository, ändert sich also nur mit einer neuen Version.

#### 5.2.6 `adapter.excel` und `adapter.web`

`adapter.excel` übersetzt eine Datei in Zeilen oder in Fehler: beim Upload in Zeilen aus Name,
Matrikelnummer und Bewertung, beim Import in die Zeilen einer Liste von Prüfungsblöcken als Text.
Regeln zu Prüfungsblöcken kennt es nicht. Eine einzige Funktion öffnet jede Datei, mit den Grenzen
für präparierte Dateien (Abschnitt 8.6). Sie liest die Datei selbst, ohne das Modell einer
Bibliothek, damit der Aufwand nur von der Größe der Datei abhängt
([ADR 16](ADR/0016-eigener-leser-fuer-excel-dateien.md)). `adapter.web` enthält die Seiten,
gemeinsame Regeln dafür stehen in Abschnitt 8.7, und schreibt das Zugriffslog (Abschnitt 8.11).
Dateiformat und Inhalt der Seiten stehen in den User Stories.

## 6. Laufzeitsicht

### 6.1 Änderung speichern

```mermaid
sequenceDiagram
  participant W as Web
  participant A as Anwendungsfall
  participant D as Datenbank
  W->>A: Befehl und Benutzer
  A->>D: Prüfungsblock sperren, Events laden
  A->>A: Stand berechnen, Rechte prüfen, decide()
  alt erlaubt
    A->>D: Events mit nächster Nummer anlegen, abgeleitete Tabellen aktualisieren
    A->>W: gespeichert
  else abgelehnt
    A->>W: fachlicher Fehler, aktueller Stand
  end
```

Alles geschieht in einer Transaktion. Zu Sperre und gesehenem Stand siehe Abschnitt 8.2.

### 6.2 Upload und Import mit Vorschau

Der Upload von Bewertungen und der Import einer Liste von Prüfungsblöcken laufen gleich ab:

1. Der Server liest und prüft die Datei.
2. Er zeigt eine Vorschau ([ADR 11](ADR/0011-vorschau-im-formular.md)).
3. Der Benutzer bestätigt.
4. Der Server prüft erneut und speichert alles oder nichts.

Was der Benutzer bestätigen muss, steht in requirements.md, für den Upload in
[Abschnitt 4.3](requirements.md#43-bewertungen-hochladen), für den Import in
[Abschnitt 4.1](requirements.md#41-prüfungskatalog).

Der Import speichert einen Änderungsvorgang über viele Prüfungsblöcke: eine Transaktion, ein
Zeitpunkt und eine ID des Änderungsvorgangs für alle, oder nichts. Importe laufen nacheinander
([ADR 5](ADR/0005-event-sourcing.md)), und jeder sperrt die Prüfungsblöcke seiner Liste in fester
Reihenfolge ([ADR 7](ADR/0007-gleichzeitige-aenderungen.md)).

## 7. Verteilungssicht

### 7.1 Umgebungen

- **Entwicklung:** Devcontainer, Login mit Testbenutzern
- **Testsystem:** eigene x86-VM, Login mit Testbenutzern
- **Produktion:** Produktiv-VM, Login über LDAP

Testsystem und Produktion sind gleich aufgebaut
([ADR 14](ADR/0014-ein-image-fuer-test-und-produktion.md)), aber getrennt, mit eigener Datenbank und
eigenen Zugangsdaten.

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

- **`web`:** HTTPS und Wartungsseite (U23). Der einzige Container, der von außen erreichbar ist.
  Zeigt unter `/deployment` das Ergebnis des letzten Deployments, auf allen Seiten, solange die
  Anwendung nicht läuft
- **`app`:** die Anwendung, mit dem Datenbankbenutzer der Anwendung. Schreiben kann sie nur nach
  `/tmp` und in ein benanntes Volume mit dem Zugriffslog (Abschnitt 8.11)
- **`db`:** Postgres, Daten in einem benannten Volume
- **`wartung`:** dasselbe Image wie `app`, führt Wartungsbefehle aus (Abschnitt 8.9), mit dem
  Datenbankbenutzer für Migrationen
- **`backup`:** Backup der Datenbank (Abschnitt 8.10), entsteht mit U24

Das Image der Anwendung kann manipuliert sein (Abschnitt 8.6). Deshalb legt `compose.yaml` den
Benutzer und die Rechte in den Containern fest, nicht das Image, und jeder Container erreicht nur,
was er braucht. Dafür gibt es drei Netzwerke:

- **`edge`:** nur `web`, mit dem Port nach außen
- **`web-app`:** `web` und `app`
- **`database`:** `app`, `wartung` und `db`

Aus `web-app` und `database` sind weder die VM noch ihre Umgebung oder das Internet erreichbar. In
Produktion braucht `app` zusätzlich das LDAP. Dafür kommt mit U12 ein weiteres Netzwerk hinzu, nur
in Produktion und nur für `app`, aus dem die Firewall der VM nur LDAPS zum LDAP der Hochschule
zulässt.

Arbeitsspeicher und Prozesse aller Container sind begrenzt, damit sigma andere Dienste auf der VM
nicht verdrängt.

Die Container und die Skripte für das Deployment stehen in [deploy/](../deploy/README.md). Jede VM
hat dafür einen Checkout des Repositorys. Neue Versionen werden von Hand veröffentlicht und
installiert ([ADR 14](ADR/0014-ein-image-fuer-test-und-produktion.md)).

### 7.3 Images

- **`sigma-ci`** (Basis Temurin JDK): was `./gradlew check` braucht
- **`sigma-dev`** (Basis `sigma-ci`): zusätzlich die Werkzeuge für die
  Entwicklung. Lokal läuft damit dieselbe Umgebung wie in der CI. Mehr dazu:
  [.devcontainer/README.md](../.devcontainer/README.md)
- **`sigma`** (Basis Temurin JRE): die Anwendung mit Wartungsbefehlen
- **`sigma-backup`** (Basis `postgres`): zusätzlich das Backup-Skript, entsteht mit U24

## 8. Querschnittliche Konzepte

### 8.1 Event Sourcing

Alle fachlichen Daten werden als Events gespeichert. Wie Eventlog und abgeleitete Tabellen
zusammenspielen, beschreibt [ADR 5](ADR/0005-event-sourcing.md), welche Events zusammengehören,
[ADR 6](ADR/0006-events-pro-pruefungsblock.md).

Das aktuelle Semester ist nur eine Einstellung und kein Event, weil keine Regel davon abhängt.

### 8.2 Gleichzeitige Änderungen

Jeder Befehl enthält den Stand, den der Benutzer gesehen hat, und wird abgelehnt, wenn er veraltet
ist (Optimistic Concurrency Control, [ADR 7](ADR/0007-gleichzeitige-aenderungen.md)).

### 8.3 Konvertierung und Eventversionen

- Typen von jOOQ kommen nur in `adapter.persistence` vor. Dort wird explizit in beide Richtungen
  konvertiert.
- Events haben für das JSON-Format eigene Klassen. Klassen aus `domain` werden nie direkt in JSON
  umgewandelt.
- Ändert sich das Format eines Events, steigt dessen Version. In welcher Version der Anwendung ein
  Format hinzukam, steht in den [Notizen zu den Releases](../deploy/RELEASES.md).
- Jedes gespeicherte Event bleibt lesbar, auch wenn sich später ändert, welche Werte sigma annimmt
  ([ADR 5](ADR/0005-event-sourcing.md)).
- Ungültige Daten und unbekannte Events führen zu einem Fehler und werden nie stillschweigend
  übernommen.

### 8.4 Rollen und Sitzungen

- **Rollen:** [requirements.md, Abschnitt 2.1](requirements.md#21-personengruppen)
- **Inhalt der Sitzung und Entzug von Rechten:**
  [ADR 10](ADR/0010-rechte-zentral-und-pro-anfrage.md)
- **Speicherort der Sitzungen:** [ADR 1](ADR/0001-eine-anwendung-mit-postgres.md)
- **Dauer der Sitzungen:** U4
- **Vor dem Login** legt eine Anfrage auf dem Server nichts an, sonst könnte jeder im VPN ohne
  Passwort den Speicher füllen. Deshalb hat das Login-Formular kein CSRF-Token und wird an seiner
  Herkunft geprüft, und die angeforderte Seite steht in der Adresse der Login-Seite und wird erst
  bei der Verwendung geprüft. Einzelheiten in U4.
- **Testlogin:** [ADR 14](ADR/0014-ein-image-fuer-test-und-produktion.md)

### 8.5 Rechte

Wer was darf, steht in der Rechtetabelle in
[requirements.md, Abschnitt 2.2](requirements.md#22-rechte), wo und wann das geprüft wird, in
[ADR 10](ADR/0010-rechte-zentral-und-pro-anfrage.md). Außerdem gilt:

- Die Matrikelnummer für die Notenansicht stammt immer aus der Sitzung, nie aus der Anfrage.
- Fehlt das Recht, ist die Antwort dieselbe wie bei einem nicht vorhandenen Prüfungsblock.
- Eine Abfrage über mehrere Prüfungsblöcke verlangt als Parameter, welche sie liefern darf
  ([ADR 10](ADR/0010-rechte-zentral-und-pro-anfrage.md)).

### 8.6 Sicherheit

Gefahren und wo die Maßnahme dagegen beschrieben ist:

- **Zugriff auf fremde Noten:** Abschnitt 8.5, Abgleich der Matrikelnummer beim Login
  ([ADR 8](ADR/0008-benutzerverzeichnis.md))
- **Weiterarbeiten nach Rechteentzug:** [ADR 10](ADR/0010-rechte-zentral-und-pro-anfrage.md)
- **Neu vergebene Kennung oder Matrikelnummer:**
  [ADR 9](ADR/0009-konflikte-bei-kennungen-sperren.md)
- **Erraten von Passwörtern:** Kontosperre des LDAP (Abschnitt 2.1)
- **Testbenutzer in Produktion:** [ADR 14](ADR/0014-ein-image-fuer-test-und-produktion.md),
  Markierung der Datenbank (U4)
- **Fremde Seiten lösen Aktionen aus (CSRF):** U4
- **Eingeschleuste Skripte (XSS):** JTE maskiert Ausgaben, dazu eine Content Security Policy
  ([ADR 3](ADR/0003-html-vom-server.md))
- **Präparierte Excel-Dateien:** Nur eine Funktion in `adapter.excel` öffnet Excel-Dateien
  (Abschnitt 5.2.6, [ADR 16](ADR/0016-eigener-leser-fuer-excel-dateien.md)), Kriterien in U8 und
  U20
- **Note bei falscher Person:** Namensabgleich
  ([requirements.md, Abschnitt 4.3](requirements.md#43-bewertungen-hochladen))
- **Nachträgliches Fälschen:** [ADR 13](ADR/0013-zwei-datenbankbenutzer.md)
- **Manipuliertes Image:** keine Skripte aus dem Image
  ([ADR 14](ADR/0014-ein-image-fuer-test-und-produktion.md)), eingeschränkte Container und
  Netzwerke (Abschnitt 7.2), Restrisiko in Abschnitt 11.1
- **Personenbezogene Daten in Logs:** Abschnitt 8.11

### 8.7 Oberfläche und Barrierefreiheit

- Technik der Seiten und Ziel für die Barrierefreiheit: [ADR 3](ADR/0003-html-vom-server.md)
- Jede Seite verwendet echte Tabellen und beschriftete Felder, ist mit der Tastatur bedienbar und
  zeigt Fehler als Text und nicht nur als Farbe.
- Alle Seiten bestehen aus denselben Bausteinen: dem Rahmen mit Leiste und Navigation, Meldungen,
  Links zu Aktionen, der Marke für den Zustand und Tabellen, die auf schmalen Bildschirmen in ihrem
  eigenen Bereich scrollen. Neue Seiten verwenden sie. Ihr Aussehen steht nur in `sigma.css`.
- Ein Test öffnet jede Seite in ihren wichtigen Zuständen. Er schlägt fehl, wenn eine Seite in
  seiner Liste fehlt.
- Namen, Matrikelnummern und Suchbegriffe stehen nie in der URL, damit sie nicht in Logdateien
  landen. Sie werden per POST übertragen. Die Kennung darf in der URL stehen, weil auch Logdateien
  sie enthalten dürfen (Abschnitt 8.11).

### 8.8 Tests

`./gradlew check` führt alle automatischen Kontrollen aus, lokal und in der CI gleich. Coding
Agenten sollen damit weitestgehend selbstständig arbeiten können.

- **Unit-Tests** prüfen vor allem Regeln, Events, Rechte und Excel, ohne weitere Voraussetzungen.
- **Datenbanktests** starten selbst eine leere Postgres-Instanz und spielen alle Migrationen ein.
- **LDAP-Tests** verwenden einen LDAP-Server im Testprozess.
- **UI-Tests** spielen mit Playwright ganze Abläufe pro Rolle durch und prüfen mit axe die
  Barrierefreiheit. Sie finden Elemente über Rolle und Beschriftung, nie über CSS-Klassen, damit sie
  Änderungen am Layout überstehen.

Außerdem prüft der Befehl mit ArchUnit die Regeln aus Abschnitt 5.1, mit ktlint die
[Formatierung](../CONTRIBUTING.md#kotlin) und mit einer eigenen Aufgabe die Länge der Zeilen in
Kotlin und Markdown.

axe findet nur einen Teil der Probleme. Deshalb kommt eine Kontrolle von Hand dazu (U26).

Welche Tests eine User Story braucht, steht in der Definition of Done in
[CONTRIBUTING.md](../CONTRIBUTING.md#definition-of-done).

### 8.9 Wartungsbefehle

Wartungsbefehle laufen im Container `wartung` (Abschnitt 7.2). Einzelheiten stehen in den Stories:

- Migration (U1)
- Markierung der Datenbank als Test oder Produktion (U4)
- Aktualisierung der Benutzerdatenbank (U3, U21) und Auflösen eines Konflikts (U21)
- Neuberechnung der abgeleiteten Tabellen und Vergleich mit dem Eventlog (U22)
- Zurücksetzen der Testdaten (U2)
- vollständiger Export (S1)

### 8.10 Backup und Wiederherstellung

- Bei einem Ausfall geht höchstens die letzte Stunde verloren. Dafür entsteht alle 30 Minuten ein
  Backup auf einem anderen System, auf dem die VM alte Backups nicht löschen kann.
- Verschlüsselt wird mit einem öffentlichen Schlüssel. Der private liegt nicht auf der VM.

### 8.11 Logs, Überwachung und Benachrichtigung

Logdateien und Benachrichtigungen enthalten keine Noten, Namen oder Matrikelnummern, nur die
Kennung. Was überwacht wird und wer davon erfährt, steht in U25.

Das Zugriffslog hält fest, wann ein angemeldeter Benutzer welche Seite aufgerufen hat, zusätzlich
mit IP-Adresse und User Agent. Nach einer Woche werden die Einträge gelöscht. Anfragen ohne Login
fehlen darin, sonst könnte jeder im VPN ohne Passwort die Festplatte füllen. Einzelheiten in U34.

## 9. Architekturentscheidungen

Jede Entscheidung mit Wirkung auf die Architektur steht in einer eigenen Datei in [ADR/](ADR/).
Bis zum Produktivstart darf sie dort geändert werden, das Datum steht dann im Status. Danach wird
eine angenommene Entscheidung nicht mehr umgeschrieben: Ändert sie sich, entsteht ein neues ADR, und
das alte verweist darauf.

## 10. Qualitätsanforderungen

### 10.1 Übersicht

Die wichtigsten Ziele stehen in Abschnitt 1.2. Dazu kommen:

- **Wiederherstellbarkeit:** Abschnitt 8.10
- **Wartbarkeit:** testbare Fachlogik ([ADR 4](ADR/0004-hexagonale-architektur.md)), dauerhaft
  lesbare Events ([ADR 5](ADR/0005-event-sourcing.md))
- **Austauschbarkeit** der Quelle der Personendaten: [ADR 8](ADR/0008-benutzerverzeichnis.md)
- **Rückkehr zum Hauptsystem:** vollständiger Export
  ([requirements.md, Abschnitt 3](requirements.md#3-randbedingungen))

Zu Antwortzeiten und zur Verfügbarkeit gibt es bisher keine Anforderungen.

### 10.2 Qualitätsszenarien

Prüfbare Szenarien sind die Kriterien der [User Stories](user-stories.md). Die wichtigsten:

- **Datenschutz und Sicherheit:** Entzug einer Rolle bei offenem Formular (U15), neu vergebene
  Matrikelnummer (U21)
- **Korrektheit:** gleichzeitige Änderung derselben Bewertung (U15)
- **Revisionssicherheit:** Versuch, ein Event zu ändern oder zu löschen (U5)
- **Barrierefreiheit:** Bedienung nur mit Tastatur oder Screenreader (U26)
- **Wiederherstellbarkeit:** Ausfall der VM (U24), fehlgeschlagenes Update (U23)

## 11. Risiken und technische Schulden

### 11.1 Risiken

- Ohne eine Quelle für die Personendaten gibt es keinen Produktivbetrieb
  - Umgang damit: Die Quelle ist austauschbar ([ADR 8](ADR/0008-benutzerverzeichnis.md)), aber noch
    offen ([requirements.md, Abschnitt 7.1](requirements.md#71-rechenzentrum-ldap))
- Matrikelnummern oder Kennungen werden neu vergeben
  - Umgang damit: [ADR 9](ADR/0009-konflikte-bei-kennungen-sperren.md), aber nur mit einer eigenen
    Benutzerdatenbank
  - Lücke: Bekommt ein Beschäftigter die Kennung eines früheren mit gleichem Vor- oder Nachnamen,
    fällt das nicht auf, und er erhält dessen Prüfungsblöcke
  - Annahme: Eine vergebene Kennung wird nie an eine andere Person vergeben
    ([requirements.md, Abschnitt 7.1](requirements.md#71-rechenzentrum-ldap)). Events und Rechte
    beruhen darauf. Vor dem Piloten ist sie bestätigt, oder das Risiko wird dort schriftlich in
    Kauf genommen (U27)
- Beim Namensabgleich sieht ein Prüfer zu einer Matrikelnummer den Namen aus dem
  Benutzerverzeichnis. Er könnte so Namen zu beliebigen Nummern abfragen
  - Umgang damit: bekanntes Restrisiko
- Jemand ändert seine eigene Bewertung
  - Umgang damit: [requirements.md, Abschnitt 2.1](requirements.md#21-personengruppen)
- Wer im VPN ist, kann mit falschen Passwörtern ein fremdes Hochschulkonto sperren lassen
  - Umgang damit: bewusst in Kauf genommen, damit das System einfach bleibt
- Nach manchen Updates ist keine Rückkehr zur vorigen Version möglich
  - Umgang damit: [ADR 15](ADR/0015-update-hinter-wartungsseite.md)
- Der Namensabgleich meldet zu viel oder zu wenig
  - Umgang damit: wird im Piloten geprüft (U27)
- Ein manipuliertes Image kann die Daten von sigma lesen und ändern und die Festplatte der VM füllen
  - Umgang damit: [ADR 14](ADR/0014-ein-image-fuer-test-und-produktion.md) schützt nur die VM
    selbst. Das Testsystem enthält nur erfundene Daten, und in Produktion läuft nur eine Version,
    die der Entwickler mit ihrem Digest freigegeben hat (U23)
- Es gibt nur eine Instanz und zunächst nur eine Person für die Wartung
  - Umgang damit: Betriebsanleitung (U23), geprobte Wiederherstellung (U24), Vertretung (U28)

Weitere offene Fragen an die Hochschule stehen in
[requirements.md, Abschnitt 7](requirements.md#7-extern-zu-klären).

### 11.2 Technische Schulden

Bewusst zurückgestellt sind:

- LDAP als Benutzerverzeichnis (S3)
- Löschen personenbezogener Daten nach Ablauf der Fristen (S4)

## 12. Glossar

- **Abgeleitete Tabellen:** Tabellen mit dem aktuellen Stand, berechnet aus dem Eventlog
- **Abgelöst:** frühere Kennung oder Matrikelnummer derselben Person
- **Abschluss:** beendet die Eingabe der Bewertungen eines Prüfungsblocks
  ([requirements.md, Abschnitt 4.4](requirements.md#44-prüfungsblock-abschließen))
- **Abweichender Name:** Name in einer Datei, der nach dem Namensabgleich nicht zur Matrikelnummer
  passt ([ADR 12](ADR/0012-name-aus-datei-im-eventlog.md))
- **Adapter:** Baustein, der die Anwendung mit Datenbank, LDAP, Excel oder Browser verbindet
- **Aggregate:** Prüfungsblock mit allen seinen Bewertungen. Wird als Ganzes geprüft und
  gespeichert. Im Code `PruefungsblockBewertungen`
- **Änderungsvorgang:** alle Events, die durch eine Aktion entstanden sind, verbunden durch eine
  gemeinsame ID in der Spalte `vorgang_id`. Im Code enthält `Aenderungsvorgang` die Angaben dazu:
  Kennung, Rolle und Begründung
- **Art der Bewertung:** benotet oder unbenotet. Im Code `BewertungArt`
- **Befehl:** beschreibt, was jemand tun möchte. Kann abgelehnt werden. Im Code
  `PruefungsblockCommand`
- **Beginn:** Uhrzeit, zu der ein Prüfungsblock anfängt, auf die Minute genau
- **Benutzer:** Person aus dem Benutzerverzeichnis, mit Kennung, Name und höchstens einer Rolle
- **Benutzerdatenbank:** eigene Tabelle mit Personendaten, eine mögliche Umsetzung des
  Benutzerverzeichnisses
- **Benutzerkennung:** Benutzername für den Login, im LDAP das Feld `uid`
- **Benutzerverzeichnis:** beantwortet Fragen nach einzelnen Personen, liefert aber nie alle
  ([ADR 8](ADR/0008-benutzerverzeichnis.md)). Im Code `BenutzerDirectory`
- **Betrieb:** Personen, die VM und Anwendung betreuen. Wer das ist, steht noch nicht endgültig fest
- **Bewertung:** Ergebnis eines Studenten in einem Prüfungsblock, nicht immer eine Note
  ([requirements.md, Abschnitt 5](requirements.md#5-art-der-bewertung))
- **Event:** beschreibt, was passiert ist
- **Eventlog:** alle Events
- **Gesperrt:** Zustand einer Person mit ungeklärtem Konflikt
- **Fachsemester:** wie lange ein Student schon in seinem Studiengang ist, zum Beispiel 3 bei
  AI-B3
- **Hauptsystem:** das ausgefallene System der Hochschule für Prüfungen und Noten, in das die Daten
  später zurückkehren ([requirements.md, Abschnitt 1](requirements.md#1-ziel))
- **Historie eines Prüfungsblocks:** alle seine Events, fortlaufend nummeriert. Die Nummer heißt im
  Code `EventNummer`. Die Historie einer Bewertung ist der Teil davon, der sie betrifft
- **Inaktiv:** Person in der Benutzerdatenbank, die in deren Quelle fehlt. Im Benutzerverzeichnis
  kommen davon nur Studenten vor
- **Katalog:** alle Prüfungsblöcke mit ihren Stammdaten
- **Kohorte:** Studiengang eines Studenten und, falls bekannt, sein Fachsemester
- **Konflikt:** Kennung oder Matrikelnummer passt nicht zu den bekannten Personen
  ([ADR 9](ADR/0009-konflikte-bei-kennungen-sperren.md))
- **Korrektur:** Hinzufügen, Ändern oder Löschen einer einzelnen Bewertung nach dem Abschluss, durch
  das Prüfungsamt und mit Begründung
  ([requirements.md, Abschnitt 4.6](requirements.md#46-prüfungsamt)). Im Code `Korrekturen`
- **Liste von Prüfungsblöcken:** Excel-Datei mit einem Prüfungsblock pro Zeile, die das
  Prüfungsamt importiert ([requirements.md, Abschnitt 4.1](requirements.md#41-prüfungskatalog)).
  Im Code `ImportFile`
- **Markierung:** legt für eine Datenbank dauerhaft fest, ob sie zum Test oder zur Produktion
  gehört. Im Code `Umgebung`
- **Namensabgleich:** Vergleich von Vorname und Nachname aus einer Datei mit dem
  Benutzerverzeichnis
  ([requirements.md, Abschnitt 4.3](requirements.md#43-bewertungen-hochladen))
- **Port:** Interface, mit dem die Anwendung beschreibt, was sie von außen braucht
- **Prüfer:** Rolle, siehe [Rechtetabelle](requirements.md#22-rechte)
- **Prüfung:** eine Prüfung des Hauptsystems, mit eigener ID dort. sigma kennt sie nicht, sondern
  nur Prüfungsblöcke
- **Prüfungsamt:** Rolle, siehe [Rechtetabelle](requirements.md#22-rechte). Bezeichnet auch die
  einzelne Person mit dieser Rolle
- **Prüfungsblock:** Was am selben Tag zur selben Uhrzeit unter denselben Namen geprüft wird. Wann
  es einen Prüfungsblock schon gibt, regelt
  [requirements.md, Abschnitt 4.1](requirements.md#41-prüfungskatalog). Jeder Block des
  Prüfungsplans wird ein Prüfungsblock. Er hat einen oder mehrere Namen, weil das Hauptsystem dafür
  oft mehrere Prüfungen führt, je Studiengang eine oder mehr. Diese einzelnen Prüfungen kennt sigma
  nicht, weil es keine Prüfungsanmeldungen verwaltet. Seine ID heißt im Code `PruefungsblockId`
- **Prüfungsplan:** Datei der Hochschule, aus der der Katalog importiert wird
- **Rolle:** Student, Prüfer oder Prüfungsamt, siehe [Rechtetabelle](requirements.md#22-rechte). Im
  Code `BenutzerRolle`
- **Semester:** Sommer- oder Wintersemester eines Jahres, geschrieben `2026-SS` oder `2026-WS`. Beim
  Wintersemester zählt das Jahr, in dem es beginnt. Ein Prüfungsblock gehört zu dem Semester, in dem
  sein Datum liegt ([requirements.md, Abschnitt 4.1](requirements.md#41-prüfungskatalog))
- **Sitzung:** Zeit vom Login bis zum Abmelden oder bis zum automatischen Ende (U4)
- **Stammdaten:** alle Angaben zu einem Prüfungsblock
  ([requirements.md, Abschnitt 4.1](requirements.md#41-prüfungskatalog)). Im Code
  `PruefungsblockStammdaten`
- **Student:** Rolle, siehe [Rechtetabelle](requirements.md#22-rechte)
- **Studiengang:** Eintrag einer festen Liste mit ID und Name
  ([requirements.md, Abschnitt 4.1](requirements.md#41-prüfungskatalog)). Die ID heißt im Code
  `StudiengangId`
- **Übersicht pro Person:** alle gültigen Bewertungen eines Studenten mit dem Zustand ihrer
  Prüfungsblöcke, nur für das Prüfungsamt
  ([requirements.md, Abschnitt 4.6](requirements.md#46-prüfungsamt)). Im Code `StudentUebersicht`
- **Upload:** Excel-Datei mit den Bewertungen eines Prüfungsblocks, die ein Prüfer oder das
  Prüfungsamt hochlädt
  ([requirements.md, Abschnitt 4.3](requirements.md#43-bewertungen-hochladen)). Im Code
  `UploadFile`
- **Vorlage:** leere Excel-Datei mit den Spalten eines Uploads
- **Vorschau:** zeigt vor dem Speichern eines Uploads oder Imports, was sich ändert
  ([ADR 11](ADR/0011-vorschau-im-formular.md)). Im Code `UploadPreview` und `ImportPreview`
- **Wartungsbefehl:** Befehl aus dem Image der Anwendung, der auf der VM gestartet wird
- **Wegfallende Bewertung:** gespeicherte Bewertung, die in einer neu hochgeladenen Datei fehlt. Sie
  wird beim Speichern gelöscht
- **Zustand eines Prüfungsblocks:** ohne Bewertungen, Bewertungen eingetragen oder abgeschlossen
  ([requirements.md, Abschnitt 4.2](requirements.md#42-zustände-eines-prüfungsblocks)). Im Code
  `ZustandPruefungsblock`
