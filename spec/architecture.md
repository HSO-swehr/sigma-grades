# Architektur der Notenverwaltung

Stand: 23.12.2026. Gegliedert nach [arc42](https://arc42.org), dem Template zur Dokumentation von
Softwarearchitekturen von Dr. Peter Hruschka, Dr. Gernot Starke und Mitwirkenden.

- [summary.md](summary.md): fachliche Anforderungen, also was das System tut
- dieses Dokument: wie es gebaut und betrieben wird
- [ADR/](ADR/): einzelne Architekturentscheidungen mit Begründung
- [user-stories.md](user-stories.md): Aufgaben mit Akzeptanzkriterien und Reihenfolge der Umsetzung
- [docker-plan.md](docker-plan.md): Arbeitsauftrag für Images und Container

Mit **(A1)** usw. markierte Stellen verweisen auf die Festlegungen in Abschnitt 9.2.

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
- **Prüfer (ca. 400):** Bewertungen mit wenig Aufwand hochladen, Verwechslungen vorher erkennen
- **Prüfungsamt (ca. 50):** alle Bewertungen einsehen und korrigieren, Änderungen nachvollziehen
- **Entwickler:** übernimmt zunächst auch die Wartung, gibt Versionen für die Produktion frei
- **Coding Agenten:** eindeutige Regeln und Tests, mit denen sie ihre Arbeit selbst prüfen können
- **Vertretung des Entwicklers (noch zu benennen):** System neu starten und ein Backup einspielen
- **Campus IT:** übernimmt später die Wartung, braucht eine Betriebsanleitung
- **Rechenzentrum:** klare Anforderungen an LDAP, Personendaten, VM und Netz
- **Datenschutzbeauftragter:** wird eingebunden, legt Aufbewahrungs- und Löschfristen fest

## 2. Randbedingungen

### 2.1 Technische Randbedingungen

- **Browserbasierte Lösung:** keine Installation bei den Benutzern
- **Betrieb auf einer x86-VM der Hochschule:** erreichbar nur über das VPN der Hochschule (mit 2FA)
- **LDAP der Hochschule für den Login:** ein normales Konto kann damit nur den Login prüfen, keine
  Personenlisten lesen
- **LDAP sperrt Konten nach mehreren Fehlversuchen:** die Anwendung muss Fehlversuche selbst
  begrenzen (Abschnitt 6.4)
- **Prüfer liefern Bewertungen als Excel-Datei:** mit Name, Matrikelnummer und Bewertung
- **Prüfungsplan nennt Prüfer nur mit Nachnamen:** Zuordnung zu Kennungen muss bestätigt werden
  (Abschnitt 6.6)
- **Postgres als Datenbank, statisch typisierte Sprache:** Vorgabe des Entwicklers, siehe
  [ADR 1](ADR/0001-eine-anwendung-mit-postgres.md) und
  [ADR 2](ADR/0002-typgepruefter-technologiestapel.md)

### 2.2 Organisatorische Randbedingungen

- **Produktivbetrieb ab 20.1.2027:** Der Funktionsumfang soll so früh wie möglich fertig sein,
  danach folgt ein Pilot mit Prüfungsamt und einigen Prüfern **(A14)**
- **Entwicklung hauptsächlich mit Coding Agenten:** Der Workflow ist darauf optimiert: ein Befehl
  für alle Prüfungen, Tests auch für Datenbank und Oberfläche
- **Coding Agenten haben keinen Zugriff auf das Produktivsystem, dessen Daten und Zugangsdaten:**
  Das gilt auch für echte Daten im Piloten
- **Nur erfundene Testdaten:** auf dem Testsystem, in Tests und in der Entwicklung
- **Barrierefreiheit ist Pflicht:** Abschnitt 8.7
- **Wartung zunächst durch den Entwickler, später durch die Campus IT:** Abschnitt 8.12

**Zusammenarbeit im Repository:**

- Das Repository liegt auf GitHub. Bis auf weiteres wird direkt auf `main` committet, ohne Pull
  Requests (Stand 22.12.2026). Auf die Produktion kommt ein Stand nur nach Freigabe durch den
  Entwickler.
- Später soll `main` in GitHub geschützt werden (kein direkter Push, Prüfungen müssen bestehen). Der
  aktuelle Tarif der Organisation erlaubt das für private Repositories nicht. Noch zu tun, wird
  zurzeit bewusst nicht weiterverfolgt (Stand 22.12.2026).
- Der Entwickler prüft selbst, spätestens vor der Freigabe für die Produktion: Login, Rechte,
  Eventlog, Migrationen, Zuordnung von Login zu Matrikelnummer sowie Änderungen an bestehenden
  Tests. Für alles andere genügen die automatischen Prüfungen, ein Review durch einen zweiten
  Agenten und Stichproben.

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

- **Browser zum Webserver**
  - Protokoll und Format: HTTPS, nur aus dem VPN
  - Fachlicher Inhalt: alle Ein- und Ausgaben der Benutzer, Dateien als `.xlsx`
- **Anwendung zum LDAP**
  - Protokoll und Format: LDAPS mit geprüftem Zertifikat
  - Fachlicher Inhalt: nur Login (Abschnitt 6.4)
- **Datei auf der VM**
  - Protokoll und Format: CSV (Abschnitt 5.2.7)
  - Fachlicher Inhalt: Personendaten für die Benutzerdatenbank. Später eventuell LDAP mit
    Dienstkonto
- **VM zum Backupsystem**
  - Protokoll und Format: alle 30 Minuten, verschlüsselt
  - Fachlicher Inhalt: Inhalt der Datenbank (Abschnitt 8.10)
- **VM zur GitHub Container Registry**
  - Protokoll und Format: HTTPS, ausgehend
  - Fachlicher Inhalt: Images der Anwendung
- **VM zum Mailserver**
  - Protokoll und Format: E-Mail
  - Fachlicher Inhalt: Benachrichtigungen (Abschnitt 8.11)

## 4. Lösungsstrategie

Das System ist eine einzige Spring-Boot-Anwendung mit einer Postgres-Datenbank. Sie liefert fertige
HTML-Seiten aus. Es läuft genau eine Instanz, für ca. 4500 Benutzer genügt das.

- **Datenschutz und Sicherheit**
  - Rechte werden an genau einer Stelle geprüft, vor jeder Aktion und jeder Abfrage. Rollen und
    Sperren werden bei jeder Anfrage gelesen. Mehr dazu: 8.4, 8.5,
    [ADR 10](ADR/0010-rechte-zentral-und-pro-anfrage.md)
  - Das LDAP dient nur dem Login. Alle anderen Personendaten kommen aus einer lokalen
    Benutzerdatenbank, die regelmäßig aktualisiert wird. Mehr dazu: 5.2.7, 6.5,
    [ADR 8](ADR/0008-ldap-nur-fuer-login.md)
- **Korrektheit**
  - Die Fachlogik besteht aus reinen Funktionen ohne Datenbank, Web und LDAP. Formulare und
    Excel-Upload verwenden dieselbe Fachlogik, ein späterer interaktiver Editor könnte sie ebenfalls
    nutzen. Mehr dazu: 5.1, 5.2.4, [ADR 4](ADR/0004-hexagonale-architektur.md)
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

Der Code folgt der **hexagonalen Architektur** (Ports and Adapters): Fachlogik und Abläufe liegen
innen und kennen weder Datenbank noch Web noch LDAP. Was sie von außen brauchen, beschreiben sie als
Interfaces (Ports). Adapter implementieren diese Interfaces oder rufen die Anwendung auf.
Abhängigkeiten zeigen immer nach innen.

- **`domain`**
  - Inhalt: Datenmodell, Events, fachliche Regeln als reine Funktionen
  - Darf aus dem Projekt importieren: nichts
- **`ports`**
  - Inhalt: nur Interfaces, z. B. `PruefungRepository`, `PersonDirectory`
  - Darf aus dem Projekt importieren: `domain`
- **`application`**
  - Inhalt: Anwendungsfälle: Rechte prüfen, laden, Regel aufrufen, speichern
  - Darf aus dem Projekt importieren: `domain`, `ports`
- **`adapter.persistence`**
  - Inhalt: Eventlog, Tabellen mit aktuellem Stand, Benutzerdatenbank (jOOQ)
  - Darf aus dem Projekt importieren: `domain`, `ports`
- **`adapter.directory`**
  - Inhalt: Login (LDAP oder Testbenutzer), Quelle für die Benutzerdatenbank (Datei)
  - Darf aus dem Projekt importieren: `domain`, `ports`
- **`adapter.excel`**
  - Inhalt: Lesen und Schreiben von Excel (Apache POI)
  - Darf aus dem Projekt importieren: `domain`, `ports`
- **`adapter.web`**
  - Inhalt: Controller, JTE-Vorlagen, htmx
  - Darf aus dem Projekt importieren: `domain`, `application`
- **`main`**
  - Inhalt: erzeugt alle Teile und verbindet sie, Einstellungen, keine Logik
  - Darf aus dem Projekt importieren: alles

Regeln dazu:

- `domain` verwendet außer der Kotlin-Standardbibliothek keine Bibliotheken.
- Adapter importieren sich nicht gegenseitig.
- `adapter.web` ruft die Anwendung auf, die übrigen Adapter werden von ihr über Ports aufgerufen.
- ArchUnit prüft diese Regeln. Ein Verstoß lässt die Tests fehlschlagen.

Abgrenzung von `domain` und `application`:

- `domain` enthält Regeln der Hochschule über Prüfungen und Noten. Beispiel: Eine unbenotete Prüfung
  kann keine 1,3 haben.
- `application` enthält die Schritte, mit denen das System eine Aktion ausführt. Beispiel: Rechte
  des angemeldeten Benutzers prüfen, Prüfung laden, Regel aus `domain` aufrufen, Events speichern.

Es ist ein einziges Gradle-Projekt.

### 5.2 Ebene 2

#### 5.2.1 `domain`: Datenmodell

```kotlin
// User name for the login, the uid attribute in LDAP
@JvmInline value class Benutzerkennung(val value: String)
@JvmInline value class Matrikelnummer(val value: String)
@JvmInline value class Studiengang(val kuerzel: String)

data class Semester(val jahr: Int, val art: Semesterart)            // WINTER, SOMMER
data class PruefungId(val semester: Semester, val nummer: String)   // (A1)

enum class Bewertungsart { BENOTET, UNBENOTET }

sealed interface Bewertung {
    data class Benotet(val note: Note) : Bewertung                  // Note: 1.0 to 5.0
    data object Bestanden : Bewertung
    data object NichtBestanden : Bewertung
    data object Krank : Bewertung       // did not take part because of illness
    data object Fehlt : Bewertung       // did not show up, no reason known
    data object Taeuschung : Bewertung  // attempted cheating
}

// Aggregate: a Pruefung includes its Bewertungen because some rules concern both
data class Pruefung(
    val id: PruefungId,
    val stammdaten: PruefungStammdaten,
    val eintraege: Map<Matrikelnummer, Eintrag>,
    val abgeschlossen: Boolean,
    val jeBewertet: Boolean,          // ever had a Bewertung, blocks removal
    val version: Int,                 // number of the last event in the stream
)

data class PruefungStammdaten(
    val name: String,
    val datum: LocalDate,
    val pruefer: Set<Benutzerkennung>,    // may still be empty after the import
    val bewertungsart: Bewertungsart,
    val studiengaenge: Set<Studiengang>,
)

data class Eintrag(
    val bewertung: Bewertung,
    val lastEvent: Int,               // detects concurrent changes of the same Bewertung
)
```

- Wertklassen prüfen ihr Format beim Erzeugen. Ungültige Werte können nicht entstehen.
- Der Zustand einer Prüfung wird berechnet: *abgeschlossen*, sonst *Bewertungen eingetragen*
  (mindestens ein Eintrag), sonst *ohne Bewertungen*.
- Von Studenten wird nur die Matrikelnummer gespeichert, von Prüfern nur die Benutzerkennung.
  Namen kommen bei jeder Anzeige aus der lokalen Benutzerdatenbank (Abschnitt 5.2.7). Einzige
  Ausnahme ist der Name aus der Datei bei einer bestätigten Abweichung (Abschnitt 5.2.5).
- `Matrikelnummer` vereinheitlicht ihre Schreibweise ebenfalls beim Erzeugen, zunächst nur
  Leerzeichen am Rand. Falls führende Nullen vorkommen, wird das nur hier ergänzt und gilt dann für
  Upload, Login und Benutzerdatenbank gleichermaßen.
- `Benutzerkennung` wird beim Erzeugen in Kleinbuchstaben umgewandelt, damit dieselbe Person nie in
  zwei Schreibweisen vorkommt.
- `Pruefung` wird mit allen Einträgen nur geladen, um eine Änderung zu prüfen. Listen, Suche und
  Übersichten lesen direkt aus den Tabellen mit dem aktuellen Stand.
- Voriges und kommendes Semester werden aus dem aktuellen berechnet.

#### 5.2.2 `domain`: Events

Jede Prüfung hat genau einen Stream mit Katalogdaten, Bewertungen und Abschluss. Andere Streams gibt
es nicht.

Keine Events sind:

- **Aktuelles Semester:** eine Einstellung auf der VM. Sie bestimmt nur, was die Ansichten zuerst
  zeigen. Keine Regel hängt davon ab. Ein zugeordneter Prüfer darf auch eine ältere Prüfung über
  einen gespeicherten Link lesen, hochladen und abschließen **(A15)**. Ein Test prüft alle drei
  Aktionen nach einem Semesterwechsel.
- **Benutzerdatenbank:** eine Kopie fremder Daten. Ihre Aktualisierung wird geloggt.

### Events einer Prüfung

| Event                         | Daten                                               |
|-------------------------------|-----------------------------------------------------|
| `PruefungAngelegt`            | ID, alle Stammdaten                                 |
| `PruefungStammdatenGeaendert` | alte und neue Stammdaten                            |
| `PruefungEntfernt`            | alte Stammdaten **(A2)**                            |
| `BewertungEingetragen`        | Matrikelnummer, Bewertung                           |
| `BewertungGeaendert`          | Matrikelnummer, alte und neue Bewertung             |
| `BewertungGeloescht`          | Matrikelnummer, alte Bewertung                      |
| `AbweichenderNameBestaetigt`  | Matrikelnummer, Name aus der Datei **(A9)**         |
| `PruefungAbgeschlossen`       | Anzahl der Bewertungen                              |
| `PruefungAbschlussAufgehoben` | keine weiteren, die Begründung ist Pflicht **(A8)** |

Jedes Event enthält außerdem: globale ID, Stream und Nummer im Stream, Zeitpunkt (vom Server),
Kennung und Rolle des Benutzers, Begründung und eine Vorgangs-ID.

**Ein Upload erzeugt ein Event pro geänderter Bewertung**, nicht eines für die ganze Datei. Die
Datei wird mit dem aktuellen Stand verglichen: Neue Zeilen werden eingetragen, abweichende geändert,
fehlende gelöscht, gleiche ignoriert. Dazu kommt ein `AbweichenderNameBestaetigt` pro bestätigter
Abweichung, auch wenn die Bewertung gleich bleibt. Alle Events eines Uploads haben dieselbe
Vorgangs-ID. Dadurch ist die Historie jeder Bewertung direkt ablesbar.

#### 5.2.3 `domain`: Befehle

Ein Befehl beschreibt, was jemand tun möchte. Er kann abgelehnt werden. Ein Event beschreibt, was
passiert ist, und wird nie zurückgenommen.

```kotlin
sealed interface Command {
    data class PruefungAnlegen(val id: PruefungId, val stammdaten: PruefungStammdaten) : Command
    data class StammdatenAendern(
        val stammdaten: PruefungStammdaten,
        val expectedVersion: Int,                    // version the user has seen
    ) : Command
    data class PruefungEntfernen(val expectedVersion: Int) : Command
    data class BewertungenHochladen(
        val rows: Map<Matrikelnummer, UploadRow>,
        val expectedVersion: Int,                    // version the preview was based on
    ) : Command
    data class PruefungAbschliessen(val expectedVersion: Int) : Command
    data class AbschlussAufheben(
        val begruendung: Begruendung, val expectedVersion: Int,
    ) : Command
    data class BewertungHinzufuegen(
        val nummer: Matrikelnummer, val bewertung: Bewertung, val begruendung: Begruendung,
        val expectedVersion: Int,
    ) : Command
    data class BewertungAendern(
        val nummer: Matrikelnummer, val bewertung: Bewertung, val begruendung: Begruendung,
        val expectedEvent: Int,
    ) : Command
    data class BewertungLoeschen(
        val nummer: Matrikelnummer, val begruendung: Begruendung, val expectedEvent: Int,
        val aufhebungAngekuendigt: Boolean,          // the dialog warned about A13
    ) : Command
}

data class UploadRow(
    val nameInFile: Personenname,
    val nameInDirectory: Personenname,               // from the Benutzerdatenbank
    val abweichungBestaetigt: Boolean,
    val bewertung: Bewertung,
)
```

- `expected...` enthält jeweils den Stand, den der Benutzer beim Auslösen vor sich hatte. Hat er
  sich inzwischen geändert, wird der Befehl abgelehnt. So schließt niemand eine Prüfung ab, in die
  kurz zuvor andere Bewertungen hochgeladen wurden.
- Die Version zählt auch nach Entfernen und Neuanlegen weiter **(A10)**. Ein altes Formular trifft
  deshalb nie eine neu angelegte Prüfung, auch wenn alle Stammdaten gleich sind. Ebenso trägt ein
  altes Formular keine Note erneut ein, die inzwischen hinzugefügt und gelöscht wurde. Tests decken
  beides ab.
- Beim Upload enthält jede Zeile beide Namen. `decide` vergleicht sie selbst und lehnt den Upload
  ab, wenn eine Abweichung nicht bestätigt ist.
- Für welche Prüfung ein Befehl gilt und wer ihn auslöst, übergibt `application` getrennt davon.

#### 5.2.4 `domain`: Fachliche Regeln

```kotlin
fun decide(state: Pruefung?, command: Command): Outcome<List<PruefungEvent>>
fun evolve(state: Pruefung?, event: PruefungEvent, nr: Int): Pruefung?
```

`decide` prüft die Regeln und liefert ein `Outcome`: entweder neue Events oder einen fachlichen
Fehler. `evolve` berechnet den nächsten Stand. `state` ist `null`, solange es die Prüfung noch nicht
gibt. Beide Funktionen sind ohne Datenbank testbar.

- Bewertung passt zur Bewertungsart
  - Gilt für: alle Änderungen an Bewertungen
- Bewertungsart ist gesperrt, solange Bewertungen vorhanden sind
  - Gilt für: Stammdaten
- Upload nur vor dem Abschluss und nur mit mindestens einer Bewertung
  - Gilt für: Prüfer, Prüfungsamt
- Name in der Datei passt zur Benutzerdatenbank oder die Abweichung ist bestätigt
  - Gilt für: Upload
- Der gesehene Stand ist noch aktuell
  - Gilt für: alle Befehle mit `expected...`
- Einzelne Bewertungen nur nach dem Abschluss hinzufügen, ändern, löschen **(A3)**
  - Gilt für: Prüfungsamt
- Hinzufügen nur, wenn die Matrikelnummer noch keine gültige Bewertung hat
  - Gilt für: Prüfungsamt
- Begründung ist Pflicht und nicht nur aus Leerzeichen (bei Upload und Abschluss automatisch)
  - Gilt für: alle Änderungen an Bewertungen
- Abschluss nur mit mindestens einer Bewertung **(A4)** und nur, solange die Prüfung nicht
  abgeschlossen ist. Nach dem Aufheben geht es erneut
  - Gilt für: Prüfer, Prüfungsamt
- Aufheben des Abschlusses nur bei abgeschlossenen Prüfungen, mit Begründung
  - Gilt für: Prüfungsamt
- Löschen der letzten Bewertung hebt den Abschluss im selben Vorgang auf **(A13)**
  - Gilt für: Prüfungsamt
- Entfernen nur, wenn es nie eine Bewertung gab **(A2)**
  - Gilt für: Prüfungsamt

Zwei Regeln prüft `application` vorher, weil sie die Benutzerdatenbank brauchen: Zugeordnet werden
nur Personen mit der Rolle Prüfer, und jede Matrikelnummer, für die eine Bewertung eingetragen oder
geändert wird, muss bekannt sein. Löschen geht auch bei einer abgelösten Nummer (Abschnitt 6.5).

Vor dem Abschluss korrigiert auch das Prüfungsamt per Upload. Sonst würde der nächste Upload des
Prüfers Einzeländerungen unbemerkt überschreiben. Das Prüfungsamt kann eine Prüfung selbst
abschließen und danach einzelne Bewertungen ändern.

Was beim Aufheben des Abschlusses und beim Löschen der letzten Bewertung geschieht, steht in
Abschnitt 6.3.

#### 5.2.5 `domain`: Namensabgleich

Der Abgleich soll eine falsche Matrikelnummer erkennen, nicht jede andere Schreibweise. Meldet er zu
viel, geht der echte Zahlendreher unter. Keine Abweichung sind deshalb:

- Groß- und Kleinschreibung, zusätzliche Leerzeichen, Bindestrich statt Leerzeichen
- Umlaute und Akzente: Müller und Mueller, René und Rene
- ein Teil der Vornamen, wenn mindestens einer übereinstimmt
- vertauschter Vor- und Nachname

Die Testdaten bilden diese Schreibweisen mit erfundenen Personen nach. Ob die Regel zu viel oder zu
wenig meldet, zeigt sich im Piloten an echten Dateien **(A14)**.

Der Name aus der Datei wird nur bei einer bestätigten Abweichung gespeichert, im Event
`AbweichenderNameBestaetigt`. Landet eine Note bei der falschen Person, ist er der einzige Hinweis
darauf, wer gemeint war **(A9)**. Die Historie der Bewertung zeigt ihn an. `lastEvent` ändert sich
dadurch nicht. Ein Test lädt zweimal dieselbe Note hoch, beim zweiten Mal mit abweichendem
Nachnamen.

#### 5.2.6 `adapter.persistence`: Tabellen und Datenbankrechte

`events` ist die einzige Quelle der Wahrheit:

| Spalte                         | Typ                                                |
|--------------------------------|----------------------------------------------------|
| `global_id`                    | `bigint`, automatisch, Primärschlüssel             |
| `stream_id`, `stream_nr`       | Prüfung und Nummer des Events, gemeinsam eindeutig |
| `event_type`, `event_version`  | Art und Formatversion des Events                   |
| `occurred_at`                  | `timestamptz`                                      |
| `actor_kennung`, `actor_rolle` | Kennung und genutzte Rolle                         |
| `vorgang_id`                   | `uuid`                                             |
| `begruendung`                  | `text`                                             |
| `data`                         | `jsonb`                                            |

Daraus abgeleitet und jederzeit neu berechenbar: `pruefung`, `pruefung_pruefer`,
`pruefung_studiengang`, `bewertung`. Gelöschte Bewertungen bleiben in `bewertung` mit einer
Markierung stehen, damit das Prüfungsamt ihre Historie öffnen kann.

Nicht aus Events: `benutzer` mit der lokalen Benutzerdatenbank und `benutzer_abgeloest` mit früheren
Kennungen und Matrikelnummern (Abschnitt 6.5).

**Zugriffsrechte in der Datenbank** ([ADR 13](ADR/0013-zwei-datenbankbenutzer.md)):

| Benutzer  | `events`       | übrige Tabellen  | Schema ändern |
|-----------|----------------|------------------|---------------|
| Anwendung | lesen, anlegen | lesen, schreiben | nein          |
| Migration | alles          | alles            | ja            |

- Migrationen laufen nur über den Wartungsbefehl, in einem eigenen kurzlebigen Container. Die
  laufende Anwendung startet Flyway nicht und kennt die Zugangsdaten des Migrationsbenutzers nicht.
- Ein Test prüft, dass die Anwendung `UPDATE`, `DELETE` und `TRUNCATE` auf `events` nicht ausführen
  kann.

#### 5.2.7 `adapter.directory`: Login und Benutzerdatenbank

Das LDAP dient nur dem Login. Ohne LDAP gibt es keinen Login. Alle anderen Personendaten kommen aus
der lokalen Benutzerdatenbank.

```kotlin
interface Authenticator {             // LDAP or test users
    fun authenticate(input: String, password: Password): LoginResult
}

interface PersonDirectory {           // reads only the local Benutzerdatenbank
    fun findPerson(kennung: Benutzerkennung): Person?
    fun findStudenten(nummern: Set<Matrikelnummer>): Map<Matrikelnummer, Person>
    fun searchStudenten(query: String): List<Person>
    fun searchPruefer(query: String): List<Person>
}

interface PersonSource {              // only a file for now
    fun loadAll(): List<Person>
}
```

| Umgebung          | Anmeldung    | Quelle der Benutzerdatenbank                     |
|-------------------|--------------|--------------------------------------------------|
| Produktion        | LDAP         | Datei, später eventuell LDAP mit Dienstkonto     |
| Testsystem, lokal | Testbenutzer | Datei mit erfundenen Personen aus dem Repository |

Die Tabelle `benutzer` enthält pro Person Kennung, Vorname, Nachname, Rollen, bei Studenten
Matrikelnummer und Studiengang (falls vorhanden), ob sie aktiv ist, ob sie wegen eines Konflikts
gesperrt ist, und den Zeitpunkt der letzten Aktualisierung.

- **Quelle:** zunächst nur eine Datei. Die Testdaten haben dasselbe Format, der Import wird dadurch
  ständig mitgetestet. Format: CSV in UTF-8 mit Semikolon und den Spalten `kennung`, `vorname`,
  `nachname`, `rollen` (mehrere durch Komma getrennt), `matrikelnummer`, `studiengang`. Die Quelle
  LDAP entsteht erst, wenn es ein Dienstkonto gibt.
  - Die erste Zeile enthält die Spaltennamen. Eine Byte Order Mark am Dateianfang wird überlesen.
  - Erlaubte Rollen sind `student`, `pruefer` und `pruefungsamt`. Das Feld darf leer sein, zum
    Beispiel wenn die Rolle Prüfungsamt aus der Konfiguration kommt. Pflicht sind Kennung, Vor- und
    Nachname.
  - Der Pfad der Datei ist eine Einstellung. Nach erfolgreicher Übernahme löscht der Befehl die
    Datei, weil sie die Daten aller Personen enthält. Die Datei mit Testdaten bleibt davon
    ausgenommen.

Wie eine Aktualisierung abläuft, steht in Abschnitt 6.5.

#### 5.2.8 `adapter.excel`: Format der Excel-Datei

Gelesen wird das erste Tabellenblatt. Zusätzliche Spalten werden ignoriert und nicht gespeichert.

Überschriften stehen in der ersten Zeile. Erlaubt sind, ohne Rücksicht auf Groß- und
Kleinschreibung:

| Spalte         | Überschriften                          |
|----------------|----------------------------------------|
| Matrikelnummer | Matrikelnummer, Matrikelnr., Matr.-Nr. |
| Vorname        | Vorname                                |
| Nachname       | Nachname, Name                         |
| Bewertung      | Bewertung, Note                        |

Fehlt eine Spalte oder kommt sie doppelt vor (auch "Note" neben "Bewertung"), ist das ein Fehler mit
Verweis auf die Vorlage.

Besonderheiten beim Lesen:

- **Note als Zahl (1.3, auch 2 für 2,0) oder Text ("1,3", "1.3"):** wird akzeptiert
- **Matrikelnummer als Text oder ganze Zahl:** wird akzeptiert, andere Zahlen sind ein Fehler
- **Zelle als Datum formatiert (aus "1.3" wurde der 1. März):** Fehler mit Hinweis auf die Ursache
- **Zahl mit weiteren Nachkommastellen (1,34):** Fehler, keine Rundung. Verglichen wird als
  Dezimalzahl, winzige Rechenfehler von Excel (1,2999999999999998) werden vorher entfernt
- **Formel:** der in der Datei gespeicherte Wert wird verwendet, fehlt er: Fehler
- **Groß- und Kleinschreibung, "täuschung" statt "taeuschung":** wird akzeptiert
- **leere Zeilen:** werden ignoriert
- **keine einzige Zeile mit einer Bewertung:** Fehler
- **unbekannte Matrikelnummer:** Fehler. Die Meldung nennt den Ausweg: Zeile weglassen und
  hochladen, das Prüfungsamt ergänzt die Bewertung nach dem Abschluss, sobald die Person in der
  Benutzerdatenbank steht. Bleibt sonst keine Zeile übrig: erst die Benutzerdatenbank aktualisieren
  lassen, dann hochladen
- **`.xls` oder `.csv`:** Fehler mit Hinweis auf das richtige Format
- **Datei größer als 5 MB, mehr als 2000 Zeilen, mit Passwort geschützt:** Fehler

Die Anwendung bietet eine leere Vorlage zum Herunterladen an, in der die Notenspalte als Text
formatiert ist.

#### 5.2.9 `adapter.web`: Seiten

Hinter jeder Seite steht, für wen sie ist.

- **Login:** alle
- **Meine Noten:** Student
- **Prüfungen nach Semester, mit Filter und Suche:** Prüfer (eigene, nur voriges, aktuelles und
  kommendes Semester), Prüfungsamt
- **Prüfung mit Bewertungen, Upload und Abschluss:** Prüfer, Prüfungsamt (dort auch gelöschte
  Bewertungen, getrennt aufgeführt, und Aufheben des Abschlusses)
- **Vorschau des Uploads:** Prüfer, Prüfungsamt
- **Studenten suchen, Übersicht pro Person und Semester:** Prüfungsamt
- **Historie einer Bewertung:** Prüfungsamt
- **Katalog: Prüfung anlegen, ändern, entfernen:** Prüfungsamt
- **Katalogimport mit Vorschau und Liste der offenen Zuordnungen:** Prüfungsamt
- **Datenschutzhinweise, Impressum, Erklärung zur Barrierefreiheit:** alle, auch ohne Login

Gemeinsame Regeln für alle Seiten stehen in Abschnitt 8.7.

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
    A->>D: Events mit nächster Nummer anlegen, aktuellen Stand aktualisieren
    A->>W: gespeichert
  else abgelehnt
    A->>W: fachlicher Fehler, aktueller Stand
  end
```

- Alles geschieht in einer Transaktion. Die Sperre gilt nur für diese eine Prüfung
  (`pg_advisory_xact_lock`) und endet mit der Transaktion. Gleichzeitige Änderungen derselben
  Prüfung laufen dadurch nacheinander, die zweite sieht das Ergebnis der ersten.
- Dass Prüfung und Event-Nummer zusammen eindeutig sind, bleibt als Absicherung in der Datenbank.
- Entscheidungen beruhen immer auf den Events, nie auf den Tabellen mit dem aktuellen Stand.
- **Bewertung ändern oder löschen:** Das Formular enthält die Nummer des letzten Events der
  angezeigten Bewertung. Hat sie sich geändert, wird abgelehnt und der neue Wert angezeigt.
- **Bewertung hinzufügen, Stammdaten ändern, Prüfung entfernen:** Das Formular enthält die Version
  der Prüfung. Bei einer Ablehnung bleiben die Eingaben erhalten.
- **Upload:** Hat sich die Prüfung seit der Vorschau geändert, wird nicht gespeichert, sondern eine
  neue Vorschau gezeigt.

### 6.2 Bewertungen hochladen

1. Der Prüfer wählt eine Prüfung und lädt eine `.xlsx`-Datei hoch.
2. Die Anwendung liest das erste Tabellenblatt. Zusätzliche Spalten werden ignoriert und nicht
   gespeichert.
3. Sie prüft alle Zeilen und schlägt die Matrikelnummern in der Benutzerdatenbank nach.
4. **Bei Fehlern** wird die Datei abgelehnt. Alle Fehler werden mit Zeilennummer angezeigt.
5. **Sonst** erscheint eine Vorschau. Oben stehen Name, ID und Datum der Prüfung, darunter Anzahl
   der Einträge, alle Bewertungen, neue, geänderte und wegfallende Einträge sowie abweichende Namen
   im Vergleich.
6. Die Liste der abweichenden Namen und die der wegfallenden Einträge muss jeweils einmal
   ausdrücklich bestätigt werden.
7. Erst mit der Bestätigung wird gespeichert.

**Die Vorschau steht vollständig im Bestätigungsformular**, der Server merkt sich nichts. Mehrere
Tabs stören sich dadurch nicht. Die Zeilen stehen als ein einziges JSON-Feld im Formular, weil
Tomcat die Anzahl der Formularfelder und die Größe (Standard 2 MB) begrenzt. Der Server vertraut den
Daten nicht und führt bei der Bestätigung alle Prüfungen erneut aus. Kommt dabei etwas anderes
heraus als angezeigt, wird nicht gespeichert, sondern eine neue Vorschau gezeigt.

Das Formular ist nicht signiert. Wer es mit technischen Mitteln verändert, kann Noten einreichen,
die so nicht in der Vorschau standen. Damit gewinnt er nichts, denn er dürfte dieselben Noten auch
als Datei hochladen. Alle Regeln und Rechte gelten trotzdem, und die Events zeigen, was gespeichert
wurde und von wem.

Woran der Server erkennt, was angezeigt und bestätigt wurde:

- **Prüfung:** Das Formular enthält Semester und ID. Passen sie nicht zur aufgerufenen Seite, wird
  abgelehnt.
- **Stand der Prüfung**, also auch wegfallende Einträge: `expectedVersion`
- **Doppelte Matrikelnummern** werden gesucht, bevor aus den Zeilen eine `Map` entsteht, beim Lesen
  der Datei und beim Lesen des Formulars. Sonst ginge eine Zeile unbemerkt verloren.
- **Abweichende Namen:** Das Formular enthält zu jeder angezeigten Abweichung die Matrikelnummer und
  den angezeigten Namen aus der Benutzerdatenbank. Nur wenn beides noch stimmt, setzt der Server
  `abweichungBestaetigt`. Alle anderen Abweichungen gelten als nicht bestätigt, `decide` lehnt den
  Upload dann ab. Ein Test deckt das ab.

Das Format der Datei steht in Abschnitt 5.2.8, der Verzicht auf eine Signatur ist in
[ADR 11](ADR/0011-vorschau-im-formular.md) begründet.

### 6.3 Abschluss aufheben und letzte Bewertung löschen

**Irrtümlich abgeschlossen:** Das Prüfungsamt kann den Abschluss aufheben. Die Prüfung hat dann
wieder den Zustand *Bewertungen eingetragen*, Studenten sehen sie nicht mehr, und ein neuer Upload
ist möglich.

**Letzte Bewertung gelöscht (A13):** Löscht das Prüfungsamt nach dem Abschluss die einzige
Bewertung, entstehen `BewertungGeloescht` und `PruefungAbschlussAufgehoben` mit derselben
Vorgangs-ID und Begründung. Der Dialog kündigt das an. Ist die Bewertung erst nach dem Öffnen des
Dialogs zur letzten geworden, wird nichts gelöscht, sondern der Dialog mit der Warnung neu gezeigt.
Die Begründung bleibt dabei erhalten. Die Prüfung ist danach *ohne Bewertungen*, ein neuer Upload
ist möglich, und die Bewertungsart lässt sich wieder ändern. Entfernen lässt sie sich nicht mehr,
damit die Historie erreichbar bleibt. Ein Test spielt den Ablauf durch und berechnet den Stand
danach neu aus den Events.

### 6.4 Login

- Ablauf wie bei Praktomat: DN zur Kennung suchen (Eingabe für den LDAP-Filter maskiert), genau ein
  Treffer, dann mit DN und Passwort anmelden. Leere Passwörter werden vorher abgelehnt. Das
  Zertifikat wird immer geprüft.
- Die Kennung wird aus dem gefundenen LDAP-Eintrag übernommen, nicht aus der Eingabe.
- Ist das LDAP nicht erreichbar, lautet die Meldung "Anmeldung zurzeit nicht möglich" und nicht
  "Kennung oder Passwort falsch".
- Fehlt die Person in der Benutzerdatenbank oder bleibt ihr keine Rolle, gibt es keinen Zugang. Die
  Meldung sagt das. Der Login legt nie Einträge an.
- **Matrikelnummer:** Bei Studenten vergleicht die Anwendung die Matrikelnummer aus dem LDAP mit
  der aus der Benutzerdatenbank. Nur wenn beide übereinstimmen, entsteht eine Sitzung. Liefert das
  LDAP keine, eine ungültige, mehrere oder eine andere Matrikelnummer, wird der Login mit einer
  klaren Meldung abgelehnt und der Betrieb benachrichtigt.
- **Begrenzung:** Das LDAP sperrt Konten nach mehreren Fehlversuchen. Die Anwendung reicht pro
  Kennung weniger Fehlversuche durch, als diese Sperre erlaubt. Die Grenze ist eine Einstellung,
  vorläufig drei Fehlversuche in 15 Minuten. Danach lehnt sie weitere Versuche für eine wachsende
  Wartezeit ab, ohne das LDAP zu fragen. Die Wartezeit beträgt höchstens 15 Minuten, eine dauerhafte
  Sperre gibt es nicht. Gezählt wird die vereinheitlichte Kennung.
- **Auffälligkeiten beim Login** lösen eine Benachrichtigung aus, sperren aber nichts: wenn dieselbe
  Kennung an einem Tag dreimal gesperrt wird, und wenn es insgesamt mehr als 200 Fehlversuche pro
  Stunde gibt (jemand probiert ein häufiges Passwort bei vielen Kennungen). Beide Schwellen sind
  Einstellungen und vorläufig.

### 6.5 Benutzerdatenbank aktualisieren

- **Aktualisierung:** ein Wartungsbefehl, der zeitgesteuert auf der VM läuft. Er übernimmt alles in
  einer Transaktion oder nichts.
- **Prüfung vorher:** Kennungen und Matrikelnummern sind jeweils eindeutig, Pflichtfelder gefüllt,
  Rollen bekannt. Eine Matrikelnummer steht genau dann da, wenn die Person die Rolle `student` hat.
  Fallen mehr als 5 % der aktiven Personen weg (Einstellung), bricht die Aktualisierung ab und
  benachrichtigt den Betrieb. Nach Prüfung von Hand lässt sie sich mit einem Schalter trotzdem
  ausführen. Zum Semesterwechsel ist das zu erwarten und steht in der Betriebsanleitung. Der
  Schalter hebt nur diese Schwelle auf, nicht die folgende Konfliktprüfung.
- **Konflikte mit früheren Personen (A16):** Noten hängen an der Matrikelnummer, Prüfungen an der
  Kennung des Prüfers. Wird eine davon neu vergeben, bekäme die neue Person fremde Noten oder
  Rechte. Verglichen wird deshalb mit allen bekannten Personen, auch inaktiven, und mit abgelösten
  Kennungen und Matrikelnummern. Ein Konflikt liegt vor, wenn
  - eine Matrikelnummer schon zu einer anderen Kennung gehört,
  - eine Kennung eine andere Matrikelnummer bekommt,
  - bei einer Kennung Vor- und Nachname beide anders sind (nach der Vereinheitlichung aus Abschnitt
    5.2.5),
  - eine Kennung oder Matrikelnummer bereits abgelöst ist.
- **Folge eines Konflikts:** Die neuen Daten dieser Person werden nicht übernommen, alle anderen
  schon. Eine bestehende Kennung aus dem Konflikt wird gesperrt: kein Login, keine Rechte, laufende
  Sitzungen enden. Gehört nur die Matrikelnummer schon einer anderen Kennung, wird allein die neue
  Kennung nicht angelegt. Der Betrieb wird benachrichtigt. Eine Sperre bleibt bestehen, bis der
  Betrieb sie auflöst, auch wenn eine spätere Datei wieder zu den alten Daten passt.
- **Auflösen:** Ein eigener Wartungsbefehl bestätigt für eine einzelne Person, dass es dieselbe ist,
  zum Beispiel bei neuer Kennung nach einer Heirat. Die alte Kennung oder Matrikelnummer gilt danach
  als abgelöst und wird nie wieder angenommen. War die Lieferung falsch, hebt derselbe Befehl die
  Sperre auf, und die bisherigen Daten gelten weiter.
  - Neue Kennung, gleiche Matrikelnummer: Die Noten bleiben sichtbar. Prüfungen eines Prüfers
    ordnet das Prüfungsamt der neuen Kennung zu.
  - Neue Matrikelnummer: Noten wandern nicht automatisch mit. Der Befehl nennt die betroffenen
    Prüfungen, das Prüfungsamt trägt die Noten unter der neuen Nummer ein. Bei abgeschlossenen
    Prüfungen legt es **zuerst** die neue Bewertung an und löscht dann die alte. Umgekehrt würde bei
    einer einzigen Bewertung der Abschluss aufgehoben (A13). Bei offenen Prüfungen genügt ein neuer
    Upload. Bewertungen unter der alten Nummer bleiben auffindbar.
  - Ist es eine andere Person, bleibt sie gesperrt. Dafür gibt es bewusst noch keine Lösung, solange
    unklar ist, ob so etwas vorkommt (Abschnitt 11.2).
- **Test:** A fehlt in der neuen Datei, B hat As bisherige Matrikelnummer. B bekommt weder mit noch
  ohne Schalter Zugriff auf As Noten. Dasselbe wird für eine neu vergebene Prüferkennung geprüft.
- **Markieren statt löschen:** Wer in der Quelle fehlt, wird als nicht mehr aktiv markiert. Ihr Name
  bleibt sichtbar. Von ihren Rollen gilt nur noch Student: Sie kann ihre eigenen Noten weiter
  ansehen, solange das LDAP sie anmeldet, aber nichts mehr als Prüfer oder Prüfungsamt tun und
  keiner Prüfung neu zugeordnet werden **(A12)**. Noten für sie können weiter hochgeladen werden,
  weil sie die Prüfung vor der Exmatrikulation abgelegt haben kann **(A11)**.
- **Überwachung:** Ist die letzte erfolgreiche Aktualisierung zu alt, gibt es eine Benachrichtigung.

### 6.6 Prüfungsplan importieren

Der Prüfungsplan enthält Prüfungen mit IDs, Prüfer aber nur mit Nachnamen. Er wird einmal pro
Semester importiert.

- Jeder Nachname wird unter den aktiven Personen mit der Rolle Prüfer gesucht, mit derselben
  Vereinheitlichung wie beim Namensabgleich (Umlaute, Groß- und Kleinschreibung). Bei genau einem
  Treffer wird er vorgeschlagen.
- **Vorschau vor dem Import (A17):** Eine Zuordnung verleiht sofort Rechte, und der Vorschlag kann
  falsch sein, wenn von zwei Personen gleichen Namens nur eine bekannt ist. Das Prüfungsamt sieht
  deshalb vorher alle Prüfungen mit vorgeschlagenen Prüfern (Vorname, Nachname, Kennung) und
  Bewertungsart. Es kann Vorschläge abwählen und die Bewertungsart ändern. Erst mit der Bestätigung
  entstehen Prüfungen und Rechte.
- Wie beim Upload steht die Vorschau im Formular, und der Server prüft bei der Bestätigung alles
  erneut. Die Grenzen von Tomcat für Anzahl und Größe der Felder müssen für einen ganzen
  Prüfungsplan reichen. Ein Test prüft das.
- Nicht eindeutige und abgewählte Zuordnungen bleiben leer. Am Ende steht eine Liste davon mit
  Prüfung und Nachname, auch zum Herunterladen. Das Prüfungsamt ordnet dann über die Suche zu.
  Prüfungen ohne Prüfer lassen sich in der Liste filtern.
- Hat ein Prüfer aus der Vorschau bei der Bestätigung keine Rolle Prüfer mehr oder ist sein Nachname
  nicht mehr eindeutig, wird nichts importiert, sondern eine neue Vorschau gezeigt.
- Wurden Prüfungen des Semesters schon von Hand angelegt, entfernt das Prüfungsamt sie vor dem
  Import aus der Datei.
- Existiert eine ID im Semester schon, bricht der Import ab. Entfernte Prüfungen (A2) zählen nicht
  als vorhanden. Gespeichert wird alles oder nichts.
- Das Semester wird beim Import ausgewählt, vorbelegt ist das aktuelle.
- Enthält der Plan keine Art der Bewertung, ist in der Vorschau überall benotet vorbelegt, mit dem
  Hinweis, unbenotete Prüfungen umzustellen.
- **Noch festzulegen, bevor der Import gebaut wird:** Dateiformat, Spalten für ID, Datum, Name,
  Prüfer und Studiengänge, Trennzeichen bei mehreren Prüfern oder Studiengängen, ob die Art der
  Bewertung enthalten ist. Dafür kommt eine Beispieldatei mit erfundenen Namen als Testdatei ins
  Repository.

### 6.7 Produktion aktualisieren und zurückkehren

Updates der Produktion laufen außerhalb der Arbeitszeit, weil sie alle abmelden.

1. Der Webserver zeigt eine Wartungsseite, niemand kann etwas ändern.
2. Backup, Migration, neue Version starten.
3. Prüfen: Vergleich mit dem Eventlog, Login, Anzeige einer Prüfung. Schlägt etwas fehl, wird das
   Backup eingespielt und die vorige Version gestartet. Dabei geht nichts verloren.
4. Wartungsseite abschalten.

Danach ist eine Rückkehr nur möglich, wenn die neue Version keine neuen Eventtypen oder
Eventversionen schreibt. Andernfalls werden Fehler nur noch mit einer weiteren neuen Version
behoben. Die Notizen zu jedem Release sagen, welcher Fall gilt. Ein Test in der CI meldet, wenn
Eventtypen oder Eventversionen hinzukommen.

Migrationen bleiben mit der vorigen Version verträglich. Die Gründe für diesen Ablauf stehen in
[ADR 15](ADR/0015-update-hinter-wartungsseite.md).

## 7. Verteilungssicht

### 7.1 Umgebungen

- **Entwicklung**
  - Ort: Devcontainer auf dem Rechner des Entwicklers
  - Aufbau: alles in einem Container, auch Postgres und Browser
  - Login: Testbenutzer
  - Daten: erfundene
  - Neue Version: aktueller Arbeitsstand
  - Zugriff für Coding Agenten: ja
- **Testsystem**
  - Ort: eigene x86-VM der Hochschule, vorerst ein anderer Rechner mit Docker
  - Aufbau: wie die Produktion
  - Login: Testbenutzer, "TESTSYSTEM" auf jeder Seite
  - Daten: erfundene, bleiben beim Deployment erhalten
  - Neue Version: automatisch
  - Zugriff für Coding Agenten: nur im Browser, wie ein Benutzer
- **Produktion**
  - Ort: Produktiv-VM der Hochschule, hinter dem VPN
  - Aufbau: Anwendung, Postgres und Webserver in getrennten Containern
  - Login: LDAP
  - Daten: echte
  - Neue Version: von Hand, nach Freigabe durch den Entwickler
  - Zugriff für Coding Agenten: nein

Ein eigenes Stagingsystem gibt es nicht, diese Aufgabe übernimmt das Testsystem.

- Das Testsystem ist vom Produktivsystem getrennt, mit eigener Datenbank und eigenen Zugangsdaten.
- Es hat eigene, erfundene Benutzer für alle Rollen mit eigenem Login und ist nicht mit dem LDAP der
  Hochschule verbunden.
- Jede Seite zeigt dort "TESTSYSTEM" und den Commit. Die Kennzeichnung hängt fest am Testlogin
  (Abschnitt 8.4).

### 7.2 Container auf Test-VM und Produktiv-VM

Beide VMs sind gleich aufgebaut. Sie unterscheiden sich nur durch eine Datei mit Einstellungen, die
nicht im Repository liegt.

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

- **`web`**
  - Image: `caddy:2`
  - Erreichbar: von außen, einziger veröffentlichter Port
  - Aufgabe: HTTPS, Wartungsseite
- **`app`**
  - Image: `notenverwaltung:<commit>`
  - Erreichbar: nur intern
  - Aufgabe: Anwendung, mit dem Datenbankbenutzer der Anwendung
- **`db`**
  - Image: `postgres:18`
  - Erreichbar: nur intern
  - Aufgabe: Datenbank, Daten in einem benannten Volume
- **`wartung`**
  - Image: `notenverwaltung:<commit>`
  - Erreichbar: nicht
  - Aufgabe: Wartungsbefehle (Abschnitt 8.9), mit dem Datenbankbenutzer für Migrationen
- **`backup`**
  - Image: `notenverwaltung-backup`
  - Erreichbar: nicht
  - Aufgabe: Backup (Abschnitt 8.10)

Umgesetzt wird das mit U2, U23 und U24. Einzelheiten stehen in [docker-plan.md](docker-plan.md),
Abschnitt 5.

### 7.3 Images

- **`notenverwaltung-ci`**
  - Basis: Temurin JDK
  - Inhalt: was `./gradlew check` braucht: JDK, Postgres-Programme, Chromium
  - Stand: vorhanden
- **`notenverwaltung-dev`**
  - Basis: `notenverwaltung-ci`
  - Inhalt: zusätzlich git, gh, Node, Claude Code, Codex
  - Stand: vorhanden
- **`notenverwaltung`**
  - Basis: Temurin JRE
  - Inhalt: die Anwendung mit Wartungsbefehlen
  - Stand: mit U1 und U2
- **`notenverwaltung-backup`**
  - Basis: `postgres`
  - Inhalt: zusätzlich age und das Backup-Skript
  - Stand: mit U24

`dev` baut auf `ci` auf, damit lokal dieselbe Umgebung läuft wie in der CI. Die Anwendung baut nicht
darauf auf, weil sie weder JDK noch Postgres noch Browser braucht. Weitere Begründungen stehen in
[docker-plan.md](docker-plan.md), Abschnitt 2.

### 7.4 Entwicklungsumgebung

Die Entwicklungsumgebung ist ein eigener Devcontainer nur für diese Anwendung. Er liegt im
Repository und enthält alle nötigen Werkzeuge, auch Postgres (gleiche Hauptversion wie in
Produktion) und den Browser für die UI-Tests.

- Coding Agenten arbeiten dort ohne Rückfragen. Der Container bekommt vom Host deshalb nur das
  Repository und ein Verzeichnis eigens für dieses Projekt (`~/.notenverwaltung-devcontainer`) mit
  den Einstellungen für Claude Code, `gh` und git. Einrichtung und Regeln für den Zugriff auf die
  VMs stehen in [.devcontainer/README.md](../.devcontainer/README.md).
- Tests starten eine eigene, leere Postgres-Instanz und spielen alle Migrationen ein.

### 7.5 Vom Commit zur Produktion

1. Commits gehen bis auf weiteres direkt auf `main`. Jeder Push durchläuft in GitHub Actions alle
   Prüfungen.
2. Sind sie erfolgreich, baut die CI ein Image für x86 und legt es, benannt nach dem
   Commit, in der GitHub Container Registry ab.
3. Die Test-VM holt neue Images alle 15 Minuten.
4. Produktion erhält nur Versionen, die auf dem Testsystem liefen, und nur nach Freigabe von Hand.

Für das Testsystem gilt außerdem:

- Vor dem Start der neuen Version laufen die Migrationen. Gelingt das Deployment nicht, gibt es eine
  sichtbare Fehlermeldung und eine Benachrichtigung. Automatisch zurückgewechselt wird nicht.
- Die Daten bleiben beim Deployment erhalten, damit Migrationen und alte Events mitgetestet werden.
  Ein Befehl setzt sie auf die Ausgangsdaten zurück.

Wie die Produktion aktualisiert wird, steht in Abschnitt 6.7.

## 8. Querschnittliche Konzepte

### 8.1 Event Sourcing

Alle fachlichen Daten werden als Events gespeichert, also Prüfungskatalog und Bewertungen
([ADR 5](ADR/0005-event-sourcing.md)).

- Nicht im Eventlog stehen Login-Sitzungen, das aktuelle Semester (Einstellung auf der VM) und die
  lokale Benutzerdatenbank.
- Die Wahrheit liegt immer im Eventlog. Für Abfragen gibt es Tabellen mit dem aktuellen Stand. Sie
  werden in derselben Transaktion wie das Eventlog aktualisiert und können jederzeit gelöscht und
  neu berechnet werden. Tests prüfen, dass die Neuberechnung denselben Stand ergibt.
- Events werden nie geändert. Ändert sich ihr Format, muss die Anwendung alte Events weiterhin lesen
  können (Abschnitt 8.3).
- Ein Wartungsbefehl berechnet die abgeleiteten Tabellen neu. Ein zweiter vergleicht sie mit dem
  Eventlog, ohne etwas zu ändern. Der Vergleich läuft jede Nacht und nach jedem Update. Eine
  Abweichung löst eine Benachrichtigung aus.

### 8.2 Gleichzeitige Änderungen

Gleichzeitige Änderungen dürfen sich nicht unbemerkt überschreiben (Optimistic Concurrency Control,
[ADR 7](ADR/0007-gleichzeitige-aenderungen.md)).

- Jede Prüfung ist ein Aggregate mit eigenem Stream. Ihre Events sind fortlaufend nummeriert (1, 2,
  3, ...).
- Eine Änderung enthält den Stand, den der Benutzer gesehen hat (Expected Version), soweit er für
  sie wichtig ist.
- Haben zwei Personen dieselbe Bewertung geändert oder wäre eine Regel verletzt, wird das Speichern
  abgelehnt und der neue Stand angezeigt.

Den Ablauf mit Sperre und Transaktion beschreibt Abschnitt 6.1.

### 8.3 Konvertierung und Eventversionen

- Das Datenmodell der Anwendung ist unabhängig vom Datenbankschema, das nur der Speicherung dient.
  Die von jOOQ erzeugten Typen werden nur in `adapter.persistence` verwendet. ArchUnit prüft das.
- `adapter.persistence` konvertiert explizit zwischen Datenbanktypen und Datenmodell, in beide
  Richtungen. Ungültige Daten führen dabei zu einem Fehler und werden nicht stillschweigend
  übernommen. Tests decken die Konvertierung ab.
- Jedes Event hat in `adapter.persistence` eine eigene Klasse für das JSON-Format. Die Klassen aus
  `domain` werden nie direkt in JSON umgewandelt.
- Ändert sich ein Format, steigt `event_version`. Beim Lesen werden alte Versionen umgewandelt.
- Für jede Version liegt ein Beispiel als Datei im Repository. Ein Test prüft, dass sie lesbar
  bleibt.
- Unbekannte oder ungültige Events führen zu einem Fehler. Eine ältere Version der Anwendung kann
  deshalb keine Prüfung mehr laden, in der ein neuer Eventtyp oder eine neue `event_version` steht.
  Was das für Updates bedeutet, steht in Abschnitt 6.7.

### 8.4 Rollen und Sitzungen

- Es gibt Student, Prüfer und Prüfungsamt.
- **Rechteentzug wirkt sofort:** Die Sitzung enthält nur die Kennung und die beim Login geprüfte
  Matrikelnummer. Rollen, Aktivstatus und Sperre liest die Anwendung bei jeder Anfrage aus der
  Benutzerdatenbank, ebenso die Zuordnung eines Prüfers zur Prüfung. Bleibt keine Rolle oder ist
  die Matrikelnummer dort eine andere, endet die Sitzung. Ein Test öffnet ein Änderungsformular,
  entzieht die Rolle und schickt es ab: Es entsteht kein Event.
- **Rolle Prüfungsamt:** Liefert die Quelle der Benutzerdatenbank sie nicht, stehen die Kennungen
  der Mitarbeiter in der Konfiguration auf der VM. Die Konfiguration vergibt nur die Rolle. Die
  Person muss trotzdem in der Benutzerdatenbank stehen und aktiv sein. In der Anwendung lassen sich
  keine Rollen vergeben **(A6)**.
- **Keine Rolle Admin:** Technische Einstellungen werden auf der VM vorgenommen.
- Ein Benutzer kann mehrere Rollen haben, zum Beispiel Prüfer und Prüfungsamt. Wer an der
  Hochschule arbeitet und studiert, hat dafür getrennte Benutzer **(A5)**.
- Sitzungen enden nach 30 Minuten ohne Aktivität, spätestens nach 8 Stunden. Kurz vor Ablauf
  erscheint ein Hinweis, bei Inaktivität mit einem Knopf zum Verlängern. Sitzungen liegen im
  Speicher der Anwendung, ein Neustart meldet also alle ab.
- **Testlogin:** Ein einziger Schalter wählt LDAP oder Testbenutzer. Mit Testbenutzern zeigt jede
  Seite zwingend "TESTSYSTEM". Mit LDAP existiert kein Testbenutzer. Ein Test prüft beides.

### 8.5 Rechte

Rechte werden zentral auf dem Server geprüft.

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

- Die Tabelle steht im Code an einer Stelle in `application`. Die Tests prüfen jede Zelle, auch die
  verbotenen.
- Jeder Anwendungsfall verlangt den angemeldeten Benutzer als Parameter. Es gibt
  keinen Weg an der Rechteprüfung vorbei.
- Die Matrikelnummer für die Notenansicht der Studenten stammt immer aus der Sitzung,
  nie aus der Anfrage. Wie sie dorthin kommt und geprüft wird, steht in Abschnitt 6.4.
- Fehlt das Recht, ist die Antwort dieselbe wie bei einer nicht vorhandenen Prüfung.

### 8.6 Sicherheit

Gefahren und die Maßnahmen dagegen:

- **Zugriff auf fremde Noten:** zentrale Rechteprüfung, Tests für jede verbotene Aktion, Abgleich
  der Matrikelnummer beim Login
- **Weiterarbeiten nach Rechteentzug:** Rollen und Sperren werden bei jeder Anfrage gelesen
- **Neu vergebene Kennung oder Matrikelnummer:** Konfliktprüfung bei der Aktualisierung der
  Benutzerdatenbank, Sperre bis zur Klärung
- **Erraten von Passwörtern:** Begrenzung der Versuche pro Kennung, Benachrichtigung bei
  Auffälligkeiten. Keine Grenze pro IP-Adresse, weil sich VPN-Nutzer Adressen teilen können
- **Sperren fremder Hochschulkonten durch Fehlversuche:** Begrenzung strenger als die Kontosperre
  des LDAP
- **Testbenutzer in Produktion:** ein Schalter für Login und Kennzeichnung "TESTSYSTEM"
- **Fremde Seiten lösen Aktionen aus (CSRF):** Token in jedem Formular, Cookies mit `SameSite`,
  `Secure`, `HttpOnly`
- **Eingeschleuste Skripte (XSS):** JTE maskiert Ausgaben, strenge Content Security Policy, htmx
  wird selbst ausgeliefert
- **Präparierte Excel-Dateien:** Größenlimits, Schutz vor Zip-Bomben, keine Makros, keine externen
  Verweise
- **Note bei falscher Person:** Namensabgleich mit ausdrücklicher Bestätigung
- **Nachträgliches Fälschen:** Anwendung kann Events weder ändern noch löschen
- **Personenbezogene Daten in Logs:** nur Kennung, Aktion, Fehlernummer

Das bekannte Restrisiko beim Namensabgleich steht in Abschnitt 11.1.

### 8.7 Oberfläche und Barrierefreiheit

- Alle Seiten funktionieren als normale HTML-Seiten. htmx ergänzt nur Suche und Filter. Einzelne
  Bewertungen werden in einem normalen Formular geändert.
- Ziel für die Barrierefreiheit ist WCAG 2.1 AA: echte Tabellen, beschriftete Felder, Bedienung per
  Tastatur, Fehler als Text und nicht nur als Farbe.
- In der Übersicht pro Person stehen gelöschte Bewertungen getrennt von den gültigen.
- Namen, Matrikelnummern und Suchbegriffe stehen nie in der URL, damit sie nicht in Logdateien
  landen. Matrikelnummern und Suchbegriffe werden im Formular per POST übertragen.
- Die UI-Tests prüfen mit axe automatisch die Barrierefreiheit. Das findet nur einen Teil der
  Probleme und ersetzt keine manuelle Prüfung (Abschnitt 8.8).

### 8.8 Tests

Qualitätskontrolle erfolgt vor allem mit Unit-Tests. Tests mit Datenbank und Oberfläche sind
ebenfalls wichtig, damit Coding Agenten weitestgehend selbstständig arbeiten können.

- **Unit-Tests**
  - Prüft: Regeln, Events, Rechte, Excel
  - Benötigt: nichts
- **Datenbanktests**
  - Prüft: Konvertierung, Konflikte, Datenbankrechte, Neuberechnung
  - Benötigt: Postgres
- **Tests der Benutzerdatenbank**
  - Prüft: Aktualisierung, Konflikte mit früheren Personen, Rechteentzug bei offener Sitzung
  - Benötigt: Postgres
- **LDAP-Tests**
  - Prüft: Login, Abgleich der Matrikelnummer, Begrenzung, nicht erreichbares LDAP
  - Benötigt: Test-LDAP-Server im Testprozess
- **UI-Tests**
  - Prüft: ganze Abläufe pro Rolle, Barrierefreiheit, Vorschauen in zwei Tabs, Vorschau mit 2000
    Zeilen
  - Benötigt: Browser, Postgres

Regeln für die Tests:

- `./gradlew check` führt alles aus, lokal und in der CI. Die Datenbanktests starten selbst eine
  leere Postgres-Instanz.
- Playwright wird über seine Java-Bibliothek aus Kotlin genutzt. Eine zweite Sprache ist nicht
  nötig.
- UI-Tests finden Elemente über Rolle und Beschriftung, nie über CSS-Klassen.
- Die manuelle Prüfung der Barrierefreiheit geschieht vor dem Piloten auf dem Testsystem: jede Rolle
  einmal nur mit Tastatur und einmal mit Screenreader.
- jOOQ erzeugt seinen Code beim Bauen aus den Migrationen. Er wird nicht eingecheckt.
- UI-Tests prüfen auf relativ hoher Abstraktionsebene, damit sie bei kleineren Änderungen am Layout
  stabil bleiben.
- Für jede Rolle gibt es auch Tests für Zugriffe, die nicht erlaubt sind.

### 8.9 Wartungsbefehle und Export

Dasselbe Image enthält Befehle für: Migration, Neuberechnung, Vergleich mit dem Eventlog,
Aktualisierung der Benutzerdatenbank, Auflösen eines Konflikts darin, vollständiger Export und
Zurücksetzen der Testdaten (nur im Testsystem).

Der **vollständige Export** für die Rückkehr zum Hauptsystem enthält alle Events als JSON und alle
aktuellen Bewertungen als Excel-Datei, dort mit den Namen aus der Benutzerdatenbank.

### 8.10 Backup und Wiederherstellung

- Bei einem Ausfall gehen höchstens die Änderungen der letzten Stunde verloren. Dafür wird alle 30
  Minuten ein verschlüsseltes Backup auf ein anderes System geschrieben, auf dem die VM alte Backups
  nicht löschen kann.
- Die Wiederherstellung wird vor dem Produktivstart geprobt, auf einem anderen Rechner als der VM.
  Zur Probe gehört auch eine Probe der Benachrichtigung.
- Verschlüsselt wird mit einem öffentlichen Schlüssel. Den privaten Schlüssel haben nur der
  Entwickler und die Vertretung, er liegt nicht auf der VM. Eine zweite Kopie liegt an einem
  sicheren Ort.
- Vor jedem Update der Produktion wird zusätzlich ein Backup erstellt.

### 8.11 Logs, Überwachung und Benachrichtigung

Logdateien enthalten keine Noten, Namen oder Matrikelnummern.

Überwacht werden Ausfall, Festplatte, Backups, Ablauf des Zertifikats, Alter der Benutzerdatenbank
und Abweichungen zwischen Eventlog und abgeleiteten Tabellen. Vorläufige Grenzen, alle einstellbar:

| Überwacht         | Benachrichtigung bei             |
|-------------------|----------------------------------|
| Festplatte        | zu 80 % belegt                   |
| letztes Backup    | älter als 40 Minuten             |
| Zertifikat        | nur noch 21 Tage gültig          |
| Benutzerdatenbank | seit 14 Tagen nicht aktualisiert |

- Gemeldet werden auch ein fehlgeschlagenes Deployment des Testsystems, eine abgebrochene
  Aktualisierung der Benutzerdatenbank, Konflikte darin (Abschnitt 6.5) sowie Auffälligkeiten und
  abgelehnte Matrikelnummern beim Login (Abschnitt 6.4).
- Alle Benachrichtigungen gehen per E-Mail an eine einstellbare Adresse. Sie enthalten keine Noten,
  Namen oder Matrikelnummern, nur Kennung, Anlass und Zeitpunkt.
- Abgelehnte Logins wegen der Matrikelnummer werden pro Kennung höchstens einmal am Tag gemeldet.
- Den Ausfall der VM muss ein anderes System melden, weil sie es selbst nicht mehr kann.

### 8.12 Wartung und Betriebsanleitung

Die Wartung übernimmt zunächst der Entwickler, später die Campus IT. Im Repository gibt es eine
kurze Betriebsanleitung mit diesen Punkten:

- starten, aktualisieren, Backup einspielen
- Semester umstellen
- Zugangsdaten erneuern
- Benutzerdatenbank aktualisieren, auch zum Semesterwechsel, wenn viele Personen wegfallen
- Konflikte bei Kennungen auflösen
- Vorgehen bei unbekannter Matrikelnummer

## 9. Architekturentscheidungen

### 9.1 ADRs

Jede Entscheidung mit Wirkung auf die Architektur steht in einer eigenen Datei in [ADR/](ADR/). Eine
angenommene Entscheidung wird nicht umgeschrieben. Ändert sie sich, entsteht ein neues ADR, und das
alte verweist darauf.

- [ADR 1](ADR/0001-eine-anwendung-mit-postgres.md): Eine einzige Anwendung mit Postgres (angenommen)
- [ADR 2](ADR/0002-typgepruefter-technologiestapel.md): Kotlin, Spring Boot, jOOQ, Flyway und JTE
  (angenommen)
- [ADR 3](ADR/0003-html-vom-server.md): Fertige HTML-Seiten vom Server, htmx nur als Ergänzung
  (angenommen)
- [ADR 4](ADR/0004-hexagonale-architektur.md): Hexagonale Architektur mit reiner Fachlogik
  (angenommen)
- [ADR 5](ADR/0005-event-sourcing.md): Event Sourcing für alle fachlichen Daten (angenommen)
- [ADR 6](ADR/0006-eine-pruefung-ein-stream.md): Eine Prüfung ist ein Stream, ein Event pro
  geänderter Bewertung (angenommen)
- [ADR 7](ADR/0007-gleichzeitige-aenderungen.md): Sperre pro Prüfung und Vergleich mit dem gesehenen
  Stand (angenommen)
- [ADR 8](ADR/0008-ldap-nur-fuer-login.md): LDAP nur für den Login, Personendaten aus einer lokalen
  Benutzerdatenbank (angenommen)
- [ADR 9](ADR/0009-konflikte-bei-kennungen-sperren.md): Bei neu vergebenen Kennungen oder
  Matrikelnummern sperren (angenommen)
- [ADR 10](ADR/0010-rechte-zentral-und-pro-anfrage.md): Rechte an einer Stelle prüfen und bei jeder
  Anfrage lesen (angenommen)
- [ADR 11](ADR/0011-vorschau-im-formular.md): Vorschau vollständig im Formular, ohne Signatur
  (angenommen)
- [ADR 12](ADR/0012-name-aus-datei-im-eventlog.md): Name aus der Datei bei bestätigter Abweichung im
  Eventlog (angenommen)
- [ADR 13](ADR/0013-zwei-datenbankbenutzer.md): Zwei Datenbankbenutzer, Migrationen nur per
  Wartungsbefehl (angenommen)
- [ADR 14](ADR/0014-ein-image-fuer-test-und-produktion.md): Ein Image für Testsystem und Produktion
  (angenommen)
- [ADR 15](ADR/0015-update-hinter-wartungsseite.md): Update hinter einer Wartungsseite, danach
  eingeschränkte Rückkehr (angenommen)

### 9.2 Festlegungen A1 bis A17

Überwiegend fachliche Regeln. Die Kürzel werden in diesem Dokument und in den
[User Stories](user-stories.md) verwendet. Hat eine Festlegung Wirkung auf die Architektur, steht
die Begründung im genannten ADR: A6 und A7 in [ADR 10](ADR/0010-rechte-zentral-und-pro-anfrage.md),
A9 in [ADR 12](ADR/0012-name-aus-datei-im-eventlog.md), A10 in
[ADR 6](ADR/0006-eine-pruefung-ein-stream.md), A16 in
[ADR 9](ADR/0009-konflikte-bei-kennungen-sperren.md).

**Bestätigt am 22.12.2026:**

- **A1:** Die ID aus dem Prüfungsplan ist nur innerhalb eines Semesters eindeutig. Eine Prüfung wird
  deshalb durch Semester und ID bestimmt, beides ist nachträglich nicht änderbar.
- **A2:** Eine irrtümlich angelegte Prüfung kann entfernt werden, solange sie keine
  Bewertungen hat. Die Events bleiben erhalten. *Verschärft, siehe unten.*
- **A3:** Das Prüfungsamt ändert, ergänzt und löscht einzelne Bewertungen erst nach dem Abschluss.
  Es kann die Prüfung dafür auch selbst abschließen.
- **A4:** Eine Prüfung ohne Bewertungen kann nicht abgeschlossen werden. Eine Prüfung ohne
  Teilnehmer bleibt "ohne Bewertungen".
- **A5:** Wer an der Hochschule arbeitet und studiert, hat dafür getrennte Benutzer. Das System kann
  deshalb nicht erkennen, wenn jemand seine eigene Bewertung ändert. Nachvollziehbar bleibt es über
  das Eventlog.
- **A6:** Rollen kommen aus der lokalen Benutzerdatenbank. Liefert deren Quelle das Prüfungsamt
  nicht, stehen die Kennungen seiner Mitarbeiter in der Konfiguration auf der VM. Sie vergibt nur
  die Rolle, die Person muss trotzdem in der Benutzerdatenbank stehen und aktiv sein. In der
  Anwendung lassen sich keine Rollen vergeben.
- **A7:** Die Rolle Admin entfällt. Das aktuelle Semester ist eine Einstellung auf der VM.
- **A8:** Das Prüfungsamt kann einen Abschluss mit Begründung aufheben.
- **A9:** Bei einer bestätigten Namensabweichung wird der Name aus der Datei gespeichert. *Ergänzt,
  siehe unten.*
- **A10:** Nach dem Entfernen (A2) kann eine Prüfung mit derselben ID neu angelegt werden. Ihre
  Events setzen den bisherigen Stream fort.
- **A11:** Für nicht mehr aktive Studenten können weiterhin Bewertungen eingetragen werden.
- **A12:** Nicht mehr aktive Studenten können ihre Noten weiter ansehen, solange das LDAP sie
  anmeldet und die Matrikelnummer übereinstimmt.

**Ergänzungen aus dem Codex-Review, bestätigt am 22.12.2026:**

- **A2, verschärft:** Entfernen geht nur, wenn die Prüfung nie eine Bewertung hatte.
- **A9, ergänzt:** Der Name wird in einem eigenen Event gespeichert, auch wenn die Bewertung gleich
  bleibt.
- **A13:** Das Löschen der letzten Bewertung hebt den Abschluss auf. Uploads ohne Bewertungen werden
  abgelehnt.
- **A14:** Der Pilot läuft auf dem Produktivsystem mit ausgewählten echten Prüfungen und echten
  Noten. Probebuchungen gibt es dort nicht, weil Events dauerhaft sind.
- **A15:** Das Semesterfenster begrenzt nur die Listen der Prüfer, nicht ihre Rechte.
- **A16:** Bei einem Konflikt mit einer früheren Kennung oder Matrikelnummer bleibt die Person
  gesperrt, bis der Betrieb ihn auflöst.
- **A17:** Das Prüfungsamt bestätigt Zuordnungen und Bewertungsarten vor dem Katalogimport.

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

Die Szenarien fassen Vorgaben aus diesem Dokument zusammen. Die prüfbaren Kriterien stehen in den
genannten [User Stories](user-stories.md).

- **Q1** (U11): Ein Student ändert die Matrikelnummer in einer Anfrage
  - Erwartete Reaktion: Er sieht weiterhin nur seine eigenen Noten
- **Q2** (U7): Ein Prüfer ruft eine fremde Prüfung auf
  - Erwartete Reaktion: Die Antwort ist dieselbe wie bei einer nicht vorhandenen Prüfung
- **Q3** (U4, U15): Einer Person wird die Rolle entzogen, während ein Formular offen ist
  - Erwartete Reaktion: Ab der nächsten Anfrage fehlt das Recht, es entsteht kein Event
- **Q4** (U21): Eine frühere Matrikelnummer taucht bei einer anderen Person auf
  - Erwartete Reaktion: Die neue Person bekommt keinen Zugang und sieht keine fremden Noten
- **Q5** (U8, U9): Eine Datei enthält einen Namen, der nicht zur Matrikelnummer passt
  - Erwartete Reaktion: Der Upload wird erst nach ausdrücklicher Bestätigung gespeichert
- **Q6** (U15): Zwei Personen ändern gleichzeitig dieselbe Bewertung
  - Erwartete Reaktion: Die zweite Änderung wird abgelehnt und der neue Wert gezeigt
- **Q7** (U5): Die Anwendung versucht, ein Event zu ändern oder zu löschen
  - Erwartete Reaktion: Die Datenbank verweigert es
- **Q8** (U22): Eine abgeleitete Tabelle weicht vom Eventlog ab
  - Erwartete Reaktion: Der Vergleich in der nächsten Nacht meldet es, die Neuberechnung behebt es
- **Q9** (U8, U9): Ein Prüfer lädt 2000 Bewertungen hoch
  - Erwartete Reaktion: Vorschau und Bestätigung gelingen in einem Schritt
- **Q10** (U26): Jede Rolle nutzt das System nur mit Tastatur oder Screenreader
  - Erwartete Reaktion: Die Kernfunktionen sind vollständig bedienbar
- **Q11** (U24): Die VM fällt aus
  - Erwartete Reaktion: Auf einem anderen Rechner lässt sich ein Stand herstellen, der höchstens
    eine Stunde alt ist
- **Q12** (U23): Ein Update schlägt vor der Freigabe fehl
  - Erwartete Reaktion: Backup und vorige Version stellen den Stand ohne Datenverlust wieder her
- **Q13** (U5): Ein Eventformat ändert sich
  - Erwartete Reaktion: Alle Beispiele älterer Versionen bleiben lesbar
- **Q14** (U2): Ein Commit auf `main` besteht alle Prüfungen
  - Erwartete Reaktion: Die Test-VM fragt alle 15 Minuten nach dem neuen Image und startet es

## 11. Risiken und technische Schulden

### 11.1 Risiken

- VS Code reicht den SSH-Agenten des Hosts in den Devcontainer, das lässt sich dort nicht
  abschalten. Coding Agenten könnten jeden geladenen Schlüssel benutzen
  - Umgang damit: Schlüssel für die VMs werden nie in den Agenten geladen, siehe
    [.devcontainer/README.md](../.devcontainer/README.md)
- Es steht nicht fest, wer die Datei für die Benutzerdatenbank liefert. Ohne sie gibt es keinen
  Produktivbetrieb
  - Umgang damit: extern offen (11.2)
- Matrikelnummern oder Kennungen werden neu vergeben
  - Umgang damit: Die neue Person bleibt gesperrt **(A16)**. Eine Lösung fehlt bewusst, solange
    unklar ist, ob das vorkommt
- Beim Namensabgleich sieht ein Prüfer zu einer Matrikelnummer den Namen aus der Benutzerdatenbank.
  Er könnte so Namen zu beliebigen Nummern abfragen
  - Umgang damit: bekanntes Restrisiko
- Das System kann nicht erkennen, wenn jemand seine eigene Bewertung ändert **(A5)**
  - Umgang damit: über das Eventlog nachvollziehbar
- Nach einem Update mit neuen Eventformaten ist keine Rückkehr zur vorigen Version möglich
  - Umgang damit: Prüfung hinter der Wartungsseite, Angabe pro Release (6.7)
- Der Namensabgleich meldet zu viel oder zu wenig
  - Umgang damit: wird im Piloten an echten Dateien geprüft **(A14)**
- Es gibt nur eine Instanz und zunächst nur eine Person für die Wartung
  - Umgang damit: Vertretung benennen (11.2), Betriebsanleitung, geprobte Wiederherstellung

### 11.2 Offene externe Fragen

Wird zurzeit bewusst nicht weiterverfolgt (Stand 22.12.2026). Die vollständige Liste der Fragen an
die Hochschule steht in [summary.md](summary.md). Hier stehen die mit Wirkung auf Architektur und
Betrieb.

- Wer liefert die Datei für die Benutzerdatenbank und wie oft, oder gibt es ein Dienstkonto?
  - Auswirkung: Aktualisierung, und wie schnell neue Personen bekannt sind
- Schwelle und Zeitfenster der Kontosperre im LDAP
  - Auswirkung: Begrenzung der Loginversuche
- Werden Matrikelnummern oder Kennungen (auch von Beschäftigten) jemals neu vergeben?
  - Auswirkung: Falls ja, braucht es eine dauerhafte Personenreferenz. Bis dahin bleibt die neue
    Person gesperrt (A16)
- Wann werden nicht mehr aktive Personen gelöscht?
  - Auswirkung: danach zeigt das System nur noch die Matrikelnummer
- Name aus der Datei im Eventlog (A9) zulässig?
  - Auswirkung: Inhalt der Events
- Schreibweise der Matrikelnummern, z. B. führende Nullen
  - Auswirkung: Vergleich beim Upload
- Löschfristen im Eventlog
  - Auswirkung: Verfahren zum Löschen ganzer Streams
- Müssen auch lesende Zugriffe protokolliert werden?
  - Auswirkung: zusätzliches Zugriffsprotokoll
- Auf welchem System liegen die Backups?
  - Auswirkung: Einrichtung des Backups (Abschnitt 8.10)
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
- **Konflikt:** Kennung oder Matrikelnummer passt nicht zu den bekannten Personen (Abschnitt 6.5)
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
