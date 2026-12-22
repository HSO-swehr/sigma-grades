# Architekturentwurf Notenverwaltung

Stand: 22.12.2026, überarbeitet nach dem [Review](review_spec.md). Grundlage sind [summary.md](summary.md) (fachlich) und
[technical_summary.md](technical_summary.md) (technische Vorgaben). Mit **(A1)** usw. markierte
Stellen verweisen auf die Festlegungen in Abschnitt 12.

## 1. Überblick

Das System ist eine einzige Spring-Boot-Anwendung mit einer Postgres-Datenbank. Sie liefert fertige
HTML-Seiten aus.

```mermaid
flowchart LR
  B[Browser im VPN] -->|HTTPS| P[Webserver]
  P --> A[Anwendung]
  A --> D[(Postgres)]
  A -->|nur Login, LDAPS| L[LDAP der Hochschule]
  Q[LDAP oder Datei] -->|regelmäßige Aktualisierung| D
  D -->|alle 30 Minuten| S[Backup auf anderem System]
```

Die wichtigsten Entscheidungen:

- Alle fachlichen Änderungen werden als Events gespeichert. Der aktuelle Stand ist daraus abgeleitet.
- Die Fachlogik besteht aus reinen Funktionen ohne Datenbank, Web und LDAP.
- Rechte werden an genau einer Stelle geprüft, vor jeder Aktion und jeder Abfrage.
- Das LDAP dient nur dem Login. Alle anderen Personendaten kommen aus einer lokalen
  Benutzerdatenbank, die regelmäßig aktualisiert wird.
- Es läuft genau eine Instanz der Anwendung. Für ca. 4500 Benutzer genügt das.

## 2. Aufbau des Codes

Der Code folgt der **hexagonalen Architektur** (Ports and Adapters): Fachlogik und Abläufe liegen
innen und kennen weder Datenbank noch Web noch LDAP. Was sie von außen brauchen, beschreiben sie als
Interfaces (Ports). Adapter implementieren diese Interfaces oder rufen die Anwendung auf.
Abhängigkeiten zeigen immer nach innen.

| Paket | Inhalt | Darf aus dem Projekt importieren |
|---|---|---|
| `domain` | Datenmodell, Events, fachliche Regeln als reine Funktionen | nichts |
| `ports` | nur Interfaces, z. B. `PruefungsRepository`, `Benutzerverzeichnis` | `domain` |
| `application` | Anwendungsfälle: Rechte prüfen, laden, Regel aufrufen, speichern | `domain`, `ports` |
| `adapter.persistence` | Eventlog, Tabellen mit aktuellem Stand, Benutzerdatenbank (jOOQ) | `domain`, `ports` |
| `adapter.directory` | Login (LDAP oder Testbenutzer), Quelle für die Benutzerdatenbank (Datei) | `domain`, `ports` |
| `adapter.excel` | Lesen und Schreiben von Excel (Apache POI) | `domain`, `ports` |
| `adapter.web` | Controller, JTE-Vorlagen, htmx | `domain`, `application` |
| `main` | erzeugt alle Teile und verbindet sie, Einstellungen, keine Logik | alles |

- `domain` verwendet außer der Kotlin-Standardbibliothek keine Bibliotheken.
- Adapter importieren sich nicht gegenseitig.
- `adapter.web` ruft die Anwendung auf, die übrigen Adapter werden von ihr über Ports aufgerufen.
- ArchUnit prüft diese Regeln. Ein Verstoß lässt die Tests fehlschlagen.

Abgrenzung von `domain` und `application`:

- `domain` enthält Regeln der Hochschule über Prüfungen und Noten. Beispiel: Eine unbenotete Prüfung
  kann keine 1,3 haben.
- `application` enthält die Schritte, mit denen das System eine Aktion ausführt. Beispiel: Rechte
  des angemeldeten Benutzers prüfen, Prüfung laden, Regel aus `domain` aufrufen, Events speichern.

Es ist ein einziges Gradle-Projekt. Fachbegriffe im Code sind deutsch und ohne Umlaute (`Pruefung`,
`Bewertung`), technische Begriffe englisch.

## 3. Datenmodell

```kotlin
// Benutzername fuer den Login, im LDAP das Feld uid
@JvmInline value class BenutzerKennung(val wert: String)
@JvmInline value class Matrikelnummer(val wert: String)
@JvmInline value class Studiengang(val kuerzel: String)

data class Semester(val jahr: Int, val art: Semesterart)            // WINTER, SOMMER
data class PruefungsId(val semester: Semester, val nummer: String)  // (A1)

enum class Bewertungsart { BENOTET, UNBENOTET }

sealed interface Bewertung {
    data class Benotet(val note: Note) : Bewertung                  // Note: 1,0 bis 5,0
    data object Bestanden : Bewertung
    data object NichtBestanden : Bewertung
    data object Krank : Bewertung       // wegen Krankheit nicht teilgenommen
    data object Fehlt : Bewertung       // nicht erschienen, kein Grund bekannt
    data object Taeuschung : Bewertung  // Taeuschungsversuch
}

// Aggregate: Pruefung und Bewertungen gehoeren zusammen, weil Regeln beides betreffen
data class Pruefung(
    val id: PruefungsId,
    val stammdaten: PruefungStammdaten,
    val eintraege: Map<Matrikelnummer, Eintrag>,
    val abgeschlossen: Boolean,
    val jeBewertet: Boolean,          // hatte schon einmal eine Bewertung, sperrt das Entfernen
    val version: Int,                 // Nummer des letzten Events im Stream
)

data class PruefungStammdaten(
    val name: String,
    val datum: LocalDate,
    val dozenten: Set<BenutzerKennung>,   // nach dem Import eventuell noch leer
    val bewertungsart: Bewertungsart,
    val studiengaenge: Set<Studiengang>,
)

data class Eintrag(
    val bewertung: Bewertung,
    val letztesEvent: Int,            // erkennt gleichzeitige Aenderungen derselben Bewertung
)
```

- Wertklassen prüfen ihr Format beim Erzeugen. Ungültige Werte können nicht entstehen.
- Der Zustand einer Prüfung wird berechnet: *abgeschlossen*, sonst *Bewertungen eingetragen*
  (mindestens ein Eintrag), sonst *ohne Bewertungen*.
- Von Studierenden wird nur die Matrikelnummer gespeichert, von Dozenten nur die Benutzerkennung.
  Namen kommen bei jeder Anzeige aus der lokalen Benutzerdatenbank (Abschnitt 6). Einzige Ausnahme
  ist der Name aus der Datei bei einer bestätigten Abweichung (Abschnitt 4).
- `Matrikelnummer` vereinheitlicht ihre Schreibweise ebenfalls beim Erzeugen, zunächst nur
  Leerzeichen am Rand. Falls führende Nullen vorkommen, wird das nur hier ergänzt und gilt dann für
  Upload, Login und Benutzerdatenbank gleichermaßen.
- `BenutzerKennung` wird beim Erzeugen in Kleinbuchstaben umgewandelt, damit dieselbe Person nie in
  zwei Schreibweisen vorkommt.
- `Pruefung` wird mit allen Einträgen nur geladen, um eine Änderung zu prüfen. Listen, Suche und
  Übersichten lesen direkt aus den Tabellen mit dem aktuellen Stand.
- Voriges und kommendes Semester werden aus dem aktuellen berechnet.

## 4. Events

### Streams

Jede Prüfung hat genau einen Stream mit Katalogdaten, Bewertungen und Abschluss. Andere Streams gibt
es nicht.

Keine Events sind:

- **Aktuelles Semester:** eine Einstellung auf der VM. Sie bestimmt nur, was die Ansichten zuerst
  zeigen. Keine Regel hängt davon ab. Ein zugeordneter Dozent darf auch eine ältere Prüfung über
  einen gespeicherten Link lesen, hochladen und abschließen **(A15)**. Ein Test prüft alle drei
  Aktionen nach einem Semesterwechsel.
- **Benutzerdatenbank:** eine Kopie fremder Daten. Ihre Aktualisierung wird geloggt.

### Events einer Prüfung

| Event | Daten |
|---|---|
| `PruefungAngelegt` | ID, alle Stammdaten |
| `PruefungStammdatenGeaendert` | alte und neue Stammdaten |
| `PruefungEntfernt` | alte Stammdaten **(A2)** |
| `BewertungEingetragen` | Matrikelnummer, Bewertung |
| `BewertungGeaendert` | Matrikelnummer, alte und neue Bewertung |
| `BewertungGeloescht` | Matrikelnummer, alte Bewertung |
| `AbweichenderNameBestaetigt` | Matrikelnummer, Name aus der Datei **(A9)** |
| `PruefungAbgeschlossen` | Anzahl der Bewertungen |
| `PruefungAbschlussAufgehoben` | keine weiteren, die Begründung ist Pflicht **(A8)** |

Jedes Event enthält außerdem: globale ID, Stream und Nummer im Stream, Zeitpunkt (vom Server),
Kennung und Rolle des Benutzers, Begründung und eine Vorgangs-ID.

**Ein Upload erzeugt ein Event pro geänderter Bewertung**, nicht eines für die ganze Datei. Die
Datei wird mit dem aktuellen Stand verglichen: Neue Zeilen werden eingetragen, abweichende geändert,
fehlende gelöscht, gleiche ignoriert. Dazu kommt ein `AbweichenderNameBestaetigt` pro bestätigter
Abweichung, auch wenn die Bewertung gleich bleibt. Alle Events eines Uploads haben dieselbe Vorgangs-ID. Dadurch
ist die Historie jeder Bewertung direkt ablesbar.

### Befehle

Ein Befehl beschreibt, was jemand tun möchte. Er kann abgelehnt werden. Ein Event beschreibt, was
passiert ist, und wird nie zurückgenommen.

```kotlin
sealed interface Befehl {
    data class PruefungAnlegen(val id: PruefungsId, val stammdaten: PruefungStammdaten) : Befehl
    data class StammdatenAendern(
        val neu: PruefungStammdaten,
        val geseheneVersion: Int,                    // Stand, den der Benutzer gesehen hat
    ) : Befehl
    data class PruefungEntfernen(val geseheneVersion: Int) : Befehl
    data class BewertungenHochladen(
        val zeilen: Map<Matrikelnummer, UploadZeile>,
        val geseheneVersion: Int,                    // Stand, auf dem die Vorschau beruhte
    ) : Befehl
    data class PruefungAbschliessen(val geseheneVersion: Int) : Befehl
    data class AbschlussAufheben(
        val begruendung: Begruendung, val geseheneVersion: Int,
    ) : Befehl
    data class BewertungHinzufuegen(
        val nummer: Matrikelnummer, val bewertung: Bewertung, val begruendung: Begruendung,
        val geseheneVersion: Int,
    ) : Befehl
    data class BewertungAendern(
        val nummer: Matrikelnummer, val neu: Bewertung, val begruendung: Begruendung,
        val gesehenesEvent: Int,
    ) : Befehl
    data class BewertungLoeschen(
        val nummer: Matrikelnummer, val begruendung: Begruendung, val gesehenesEvent: Int,
        val aufhebungAngekuendigt: Boolean,          // Dialog hat vor A13 gewarnt
    ) : Befehl
}

data class UploadZeile(
    val nameInDatei: Personenname,
    val nameImVerzeichnis: Personenname,             // aus der Benutzerdatenbank
    val abweichungBestaetigt: Boolean,
    val bewertung: Bewertung,
)
```

- `gesehen...` enthält jeweils den Stand, den der Benutzer beim Auslösen vor sich hatte. Hat er sich
  inzwischen geändert, wird der Befehl abgelehnt. So schließt niemand eine Prüfung ab, in die kurz
  zuvor andere Bewertungen hochgeladen wurden.
- Die Version zählt auch nach Entfernen und Neuanlegen weiter **(A10)**. Ein altes Formular trifft
  deshalb nie eine neu angelegte Prüfung, auch wenn alle Stammdaten gleich sind. Ebenso trägt ein altes
  Formular keine Note erneut ein, die inzwischen hinzugefügt und gelöscht wurde. Tests decken beides ab.
- Beim Upload enthält jede Zeile beide Namen. `entscheide` vergleicht sie selbst und lehnt den Upload
  ab, wenn eine Abweichung nicht bestätigt ist.
- Für welche Prüfung ein Befehl gilt und wer ihn auslöst, übergibt `application` getrennt davon.

### Namensabgleich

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
darauf, wer gemeint war **(A9)**. Die Historie der Bewertung zeigt ihn an. `letztesEvent` ändert sich
dadurch nicht. Ein Test lädt zweimal dieselbe Note hoch, beim zweiten Mal mit abweichendem Nachnamen.

### Regeln als reine Funktionen

```kotlin
fun entscheide(stand: Pruefung?, befehl: Befehl): Ergebnis<List<PruefungsEvent>>
fun anwenden(stand: Pruefung?, event: PruefungsEvent, nr: Int): Pruefung?
```

`entscheide` prüft die Regeln und liefert ein `Ergebnis`: entweder neue Events oder einen fachlichen
Fehler. `anwenden` berechnet den nächsten Stand. `stand` ist `null`, solange es die Prüfung noch nicht
gibt. Beide Funktionen sind ohne Datenbank testbar.

| Regel | gilt für |
|---|---|
| Bewertung passt zur Bewertungsart | alle Änderungen an Bewertungen |
| Bewertungsart ist gesperrt, solange Bewertungen vorhanden sind | Stammdaten |
| Upload nur vor dem Abschluss und nur mit mindestens einer Bewertung | Dozent, Prüfungsamt |
| Name in der Datei passt zur Benutzerdatenbank oder die Abweichung ist bestätigt | Upload |
| Der gesehene Stand ist noch aktuell | alle Befehle mit `gesehen...` |
| Einzelne Bewertungen nur nach dem Abschluss hinzufügen, ändern, löschen **(A3)** | Prüfungsamt |
| Hinzufügen nur, wenn die Matrikelnummer noch keine gültige Bewertung hat | Prüfungsamt |
| Begründung ist Pflicht und nicht nur aus Leerzeichen (bei Upload und Abschluss automatisch) | alle Änderungen an Bewertungen |
| Abschluss nur mit mindestens einer Bewertung **(A4)** und nur, solange die Prüfung nicht abgeschlossen ist. Nach dem Aufheben geht es erneut | Dozent, Prüfungsamt |
| Aufheben des Abschlusses nur bei abgeschlossenen Prüfungen, mit Begründung | Prüfungsamt |
| Löschen der letzten Bewertung hebt den Abschluss im selben Vorgang auf **(A13)** | Prüfungsamt |
| Entfernen nur, wenn es nie eine Bewertung gab **(A2)** | Prüfungsamt |

Zwei Regeln prüft `application` vorher, weil sie die Benutzerdatenbank brauchen: Zugeordnet werden
nur Personen mit der Rolle Dozent, und jede Matrikelnummer, für die eine Bewertung eingetragen oder
geändert wird, muss bekannt sein. Löschen geht auch bei einer abgelösten Nummer (Abschnitt 6).

Vor dem Abschluss korrigiert auch das Prüfungsamt per Upload. Sonst würde der nächste Upload des
Dozenten Einzeländerungen unbemerkt überschreiben. Das Prüfungsamt kann eine Prüfung selbst
abschließen und danach einzelne Bewertungen ändern.

**Irrtümlich abgeschlossen:** Das Prüfungsamt kann den Abschluss aufheben. Die Prüfung hat dann wieder
den Zustand *Bewertungen eingetragen*, Studierende sehen sie nicht mehr, und ein neuer Upload ist
möglich.

**Letzte Bewertung gelöscht (A13):** Löscht das Prüfungsamt nach dem Abschluss die einzige Bewertung,
entstehen `BewertungGeloescht` und `PruefungAbschlussAufgehoben` mit derselben Vorgangs-ID und
Begründung. Der Dialog kündigt das an. Ist die Bewertung erst nach dem Öffnen des Dialogs zur letzten
geworden, wird nichts gelöscht, sondern der Dialog mit der Warnung neu gezeigt. Die Begründung bleibt
dabei erhalten. Die Prüfung ist danach *ohne Bewertungen*, ein neuer Upload ist möglich, und die Bewertungsart lässt sich wieder ändern. Entfernen lässt sie sich nicht mehr, damit
die Historie erreichbar bleibt. Ein Test spielt den Ablauf durch und berechnet den Stand danach neu
aus den Events.

## 5. Speichern

```mermaid
sequenceDiagram
  participant W as Web
  participant A as Anwendungsfall
  participant D as Datenbank
  W->>A: Befehl und Benutzer
  A->>D: Prüfung sperren, Events laden
  A->>A: Stand berechnen, Rechte prüfen, entscheide()
  alt erlaubt
    A->>D: Events mit nächster Nummer anlegen, aktuellen Stand aktualisieren
    A->>W: gespeichert
  else abgelehnt
    A->>W: fachlicher Fehler, aktueller Stand
  end
```

- Alles geschieht in einer Transaktion. Die Sperre gilt nur für diese eine Prüfung
  (`pg_advisory_xact_lock`) und endet mit der Transaktion. Gleichzeitige Änderungen derselben Prüfung
  laufen dadurch nacheinander, die zweite sieht das Ergebnis der ersten.
- Dass Prüfung und Event-Nummer zusammen eindeutig sind, bleibt als Absicherung in der Datenbank.
- Entscheidungen beruhen immer auf den Events, nie auf den Tabellen mit dem aktuellen Stand.
- **Bewertung ändern oder löschen:** Das Formular enthält die Nummer des letzten Events der angezeigten
  Bewertung. Hat sie sich geändert, wird abgelehnt und der neue Wert angezeigt.
- **Bewertung hinzufügen, Stammdaten ändern, Prüfung entfernen:** Das Formular enthält die Version der
  Prüfung. Bei einer Ablehnung bleiben die Eingaben erhalten.
- **Upload:** Hat sich die Prüfung seit der Vorschau geändert, wird nicht gespeichert, sondern eine
  neue Vorschau gezeigt.

### Tabellen

`events` ist die einzige Quelle der Wahrheit:

| Spalte | Typ |
|---|---|
| `global_id` | `bigint`, automatisch, Primärschlüssel |
| `stream_id`, `stream_nr` | Prüfung und Nummer des Events, gemeinsam eindeutig |
| `event_typ`, `event_version` | Art und Formatversion des Events |
| `zeitpunkt` | `timestamptz` |
| `akteur`, `akteur_rolle` | Kennung und genutzte Rolle |
| `vorgang_id` | `uuid` |
| `begruendung` | `text` |
| `daten` | `jsonb` |

Daraus abgeleitet und jederzeit neu berechenbar: `pruefung`, `pruefung_dozent`,
`pruefung_studiengang`, `bewertung`. Gelöschte Bewertungen bleiben in `bewertung` mit einer
Markierung stehen, damit das Prüfungsamt ihre Historie öffnen kann.

Nicht aus Events: `benutzer` mit der lokalen Benutzerdatenbank und `benutzer_abgeloest` mit früheren
Kennungen und Matrikelnummern (Abschnitt 6).

### Zugriffsrechte in der Datenbank

| Benutzer | `events` | übrige Tabellen | Schema ändern |
|---|---|---|---|
| Anwendung | lesen, anlegen | lesen, schreiben | nein |
| Migration | alles | alles | ja |

- Migrationen laufen nur über den Wartungsbefehl, in einem eigenen kurzlebigen Container. Die laufende
  Anwendung startet Flyway nicht und kennt die Zugangsdaten des Migrationsbenutzers nicht.
- Ein Test prüft, dass die Anwendung `UPDATE`, `DELETE` und `TRUNCATE` auf `events` nicht ausführen
  kann.

### Konvertierung

- Jedes Event hat in `adapter.persistence` eine eigene Klasse für das JSON-Format. Die Klassen aus
  `domain` werden nie direkt in JSON umgewandelt.
- Ändert sich ein Format, steigt `event_version`. Beim Lesen werden alte Versionen umgewandelt.
- Für jede Version liegt ein Beispiel als Datei im Repository. Ein Test prüft, dass sie lesbar bleibt.
- Unbekannte oder ungültige Events führen zu einem Fehler. Eine ältere Version der Anwendung kann
  deshalb keine Prüfung mehr laden, in der ein neuer Eventtyp oder eine neue `event_version` steht. Was
  das für Updates bedeutet, steht in Abschnitt 11.
- Ein Wartungsbefehl berechnet die abgeleiteten Tabellen neu. Ein zweiter vergleicht sie mit dem
  Eventlog, ohne etwas zu ändern. Der Vergleich läuft jede Nacht und nach jedem Update. Eine
  Abweichung löst eine Benachrichtigung aus.

## 6. Benutzer und Login

Das LDAP dient nur dem Login. Ohne LDAP gibt es keinen Login. Alle anderen Personendaten kommen aus
der lokalen Benutzerdatenbank.

```kotlin
interface Anmeldung {                 // LDAP oder Testbenutzer
    fun pruefe(eingabe: String, passwort: Passwort): Anmeldeergebnis
}

interface Benutzerverzeichnis {       // liest nur die lokale Benutzerdatenbank
    fun findePerson(kennung: BenutzerKennung): Person?
    fun findeStudierende(nummern: Set<Matrikelnummer>): Map<Matrikelnummer, Person>
    fun sucheStudierende(suchtext: String): List<Person>
    fun sucheDozenten(suchtext: String): List<Person>
}

interface Personenquelle {            // zunaechst nur Datei
    fun ladeAlle(): List<Person>
}
```

| Umgebung | Anmeldung | Quelle der Benutzerdatenbank |
|---|---|---|
| Produktion | LDAP | Datei, später eventuell LDAP mit Dienstkonto |
| Testsystem, lokal | Testbenutzer | Datei mit erfundenen Personen aus dem Repository |

### Benutzerdatenbank

Die Tabelle `benutzer` enthält pro Person Kennung, Vorname, Nachname, Rollen, bei Studierenden
Matrikelnummer und Studiengang (falls vorhanden), ob sie aktiv ist, ob sie wegen eines Konflikts
gesperrt ist, und den Zeitpunkt der letzten Aktualisierung.

- **Quelle:** zunächst nur eine Datei. Die Testdaten haben dasselbe Format, der Import wird dadurch
  ständig mitgetestet. Format: CSV in UTF-8 mit Semikolon und den Spalten `kennung`, `vorname`,
  `nachname`, `rollen` (mehrere durch Komma getrennt), `matrikelnummer`, `studiengang`. Die Quelle LDAP
  entsteht erst, wenn es ein Dienstkonto gibt.
  - Die erste Zeile enthält die Spaltennamen. Eine Byte Order Mark am Dateianfang wird überlesen.
  - Erlaubte Rollen sind `student`, `dozent` und `pruefungsamt`. Das Feld darf leer sein, zum Beispiel
    wenn die Rolle Prüfungsamt aus der Konfiguration kommt. Pflicht sind Kennung, Vor- und Nachname.
  - Der Pfad der Datei ist eine Einstellung. Nach erfolgreicher Übernahme löscht der Befehl die Datei,
    weil sie die Daten aller Personen enthält. Die Datei mit Testdaten bleibt davon ausgenommen.
- **Aktualisierung:** ein Wartungsbefehl, der zeitgesteuert auf der VM läuft. Er übernimmt alles in
  einer Transaktion oder nichts.
- **Prüfung vorher:** Kennungen und Matrikelnummern sind jeweils eindeutig, Pflichtfelder gefüllt,
  Rollen bekannt. Eine Matrikelnummer steht genau dann da, wenn die Person die Rolle `student` hat.
  Fallen mehr als 5 % der aktiven Personen weg (Einstellung), bricht die Aktualisierung ab und
  benachrichtigt den Betrieb. Nach Prüfung von Hand lässt sie sich mit einem Schalter trotzdem
  ausführen. Zum Semesterwechsel ist das zu erwarten und steht in der Betriebsanleitung. Der Schalter
  hebt nur diese Schwelle auf, nicht die folgende Konfliktprüfung.
- **Konflikte mit früheren Personen (A16):** Noten hängen an der Matrikelnummer, Prüfungen an der
  Kennung des Dozenten. Wird eine davon neu vergeben, bekäme die neue Person fremde Noten oder Rechte.
  Verglichen wird deshalb mit allen bekannten Personen, auch inaktiven, und mit abgelösten Kennungen
  und Matrikelnummern. Ein Konflikt liegt vor, wenn
  - eine Matrikelnummer schon zu einer anderen Kennung gehört,
  - eine Kennung eine andere Matrikelnummer bekommt,
  - bei einer Kennung Vor- und Nachname beide anders sind (nach der Vereinheitlichung aus Abschnitt 4),
  - eine Kennung oder Matrikelnummer bereits abgelöst ist.
- **Folge eines Konflikts:** Die neuen Daten dieser Person werden nicht übernommen, alle anderen schon.
  Eine bestehende Kennung aus dem Konflikt wird gesperrt: kein Login, keine Rechte, laufende Sitzungen
  enden. Gehört nur die Matrikelnummer schon einer anderen Kennung, wird allein die neue Kennung nicht
  angelegt. Der Betrieb wird benachrichtigt. Eine Sperre bleibt bestehen, bis der Betrieb sie auflöst,
  auch wenn eine spätere Datei wieder zu den alten Daten passt.
- **Auflösen:** Ein eigener Wartungsbefehl bestätigt für eine einzelne Person, dass es dieselbe ist,
  zum Beispiel bei neuer Kennung nach einer Heirat. Die alte Kennung oder Matrikelnummer gilt danach als
  abgelöst und wird nie wieder angenommen. War die Lieferung falsch, hebt derselbe Befehl die Sperre
  auf, und die bisherigen Daten gelten weiter.
  - Neue Kennung, gleiche Matrikelnummer: Die Noten bleiben sichtbar. Prüfungen eines Dozenten ordnet
    das Prüfungsamt der neuen Kennung zu.
  - Neue Matrikelnummer: Noten wandern nicht automatisch mit. Der Befehl nennt die betroffenen
    Prüfungen, das Prüfungsamt trägt die Noten unter der neuen Nummer ein. Bei abgeschlossenen
    Prüfungen legt es **zuerst** die neue Bewertung an und löscht dann die alte. Umgekehrt würde bei
    einer einzigen Bewertung der Abschluss aufgehoben (A13). Bei offenen Prüfungen genügt ein neuer
    Upload. Bewertungen unter der alten Nummer bleiben auffindbar.
  - Ist es eine andere Person, bleibt sie gesperrt. Dafür gibt es bewusst noch keine Lösung, solange
    unklar ist, ob so etwas vorkommt (Abschnitt 12).
- **Test:** A fehlt in der neuen Datei, B hat As bisherige Matrikelnummer. B bekommt weder mit noch ohne
  Schalter Zugriff auf As Noten. Dasselbe wird für eine neu vergebene Dozentenkennung geprüft.
- **Markieren statt löschen:** Wer in der Quelle fehlt, wird als nicht mehr aktiv markiert. Ihr Name
  bleibt sichtbar. Von ihren Rollen gilt nur noch Student: Sie kann ihre eigenen Noten weiter ansehen,
  solange das LDAP sie anmeldet, aber nichts mehr als Dozent oder Prüfungsamt tun und keiner Prüfung
  neu zugeordnet werden **(A12)**. Noten für sie können weiter hochgeladen werden, weil sie die Prüfung
  vor der Exmatrikulation abgelegt haben kann **(A11)**.
- **Überwachung:** Ist die letzte erfolgreiche Aktualisierung zu alt, gibt es eine Benachrichtigung.

### Login

- Ablauf wie bei Praktomat: DN zur Kennung suchen (Eingabe für den LDAP-Filter maskiert), genau ein
  Treffer, dann mit DN und Passwort anmelden. Leere Passwörter werden vorher abgelehnt. Das Zertifikat
  wird immer geprüft.
- Die Kennung wird aus dem gefundenen LDAP-Eintrag übernommen, nicht aus der Eingabe.
- Ist das LDAP nicht erreichbar, lautet die Meldung "Anmeldung zurzeit nicht möglich" und nicht
  "Kennung oder Passwort falsch".
- Fehlt die Person in der Benutzerdatenbank oder bleibt ihr keine Rolle, gibt es keinen Zugang. Die
  Meldung sagt das. Der Login legt nie Einträge an.
- **Matrikelnummer:** Bei Studierenden vergleicht die Anwendung die Matrikelnummer aus dem LDAP mit der
  aus der Benutzerdatenbank. Nur wenn beide übereinstimmen, entsteht eine Sitzung. Liefert das LDAP
  keine, eine ungültige, mehrere oder eine andere Matrikelnummer, wird der Login mit einer klaren
  Meldung abgelehnt und der Betrieb benachrichtigt.
- **Begrenzung:** Das LDAP sperrt Konten nach mehreren Fehlversuchen. Die Anwendung reicht pro Kennung
  weniger Fehlversuche durch, als diese Sperre erlaubt. Die Grenze ist eine Einstellung, vorläufig
  drei Fehlversuche in 15 Minuten. Danach lehnt sie weitere Versuche für eine
  wachsende Wartezeit ab, ohne das LDAP zu fragen. Die Wartezeit beträgt
  höchstens 15 Minuten, eine dauerhafte Sperre gibt es nicht. Gezählt wird die vereinheitlichte
  Kennung.
- **Auffälligkeiten beim Login** lösen eine Benachrichtigung aus, sperren aber nichts: wenn dieselbe
  Kennung an einem Tag dreimal gesperrt wird, und wenn es insgesamt mehr als 200 Fehlversuche pro
  Stunde gibt (jemand probiert ein häufiges Passwort bei vielen Kennungen). Beide Schwellen sind
  Einstellungen und vorläufig.

### Rollen und Sitzungen

- Es gibt Student, Dozent und Prüfungsamt.
- **Rechteentzug wirkt sofort:** Die Sitzung enthält nur die Kennung und die beim Login geprüfte
  Matrikelnummer. Rollen, Aktivstatus und Sperre liest die Anwendung bei jeder Anfrage aus der
  Benutzerdatenbank, ebenso die Zuordnung eines Dozenten zur Prüfung. Bleibt keine Rolle oder ist die
  Matrikelnummer dort eine andere, endet die Sitzung. Ein Test öffnet ein Änderungsformular, entzieht
  die Rolle und schickt es ab: Es entsteht kein Event.
- **Rolle Prüfungsamt:** Liefert die Quelle der Benutzerdatenbank sie nicht, stehen die Kennungen der
  Mitarbeiter in der Konfiguration auf der VM. Die Konfiguration vergibt nur die Rolle. Die Person muss
  trotzdem in der Benutzerdatenbank stehen und aktiv sein. In der Anwendung lassen sich keine Rollen
  vergeben **(A6)**.
- **Keine Rolle Admin:** Technische Einstellungen werden auf der VM vorgenommen.
- Ein Benutzer kann mehrere Rollen haben, zum Beispiel Dozent und Prüfungsamt. Wer an der
  Hochschule arbeitet und studiert, hat dafür getrennte Benutzer **(A5)**.
- Sitzungen enden nach 30 Minuten ohne Aktivität, spätestens nach 8 Stunden. Kurz vor Ablauf erscheint
  ein Hinweis, bei Inaktivität mit einem Knopf zum Verlängern. Sitzungen liegen im Speicher der
  Anwendung, ein Neustart meldet also alle ab.
- **Testlogin:** Ein einziger Schalter wählt LDAP oder Testbenutzer. Mit Testbenutzern zeigt jede Seite
  zwingend "TESTSYSTEM". Mit LDAP existiert kein Testbenutzer. Ein Test prüft beides.

## 7. Rechte

| Aktion | Student | Dozent | Prüfungsamt |
|---|---|---|---|
| Eigene Bewertungen abgeschlossener Prüfungen sehen | ja | nein | nein |
| Prüfungen mit Zustand sehen | nein | eigene | alle |
| Bewertungen einer Prüfung sehen | nein | eigene | alle |
| Datei hochladen, Prüfung abschließen | nein | eigene | alle |
| Abschluss aufheben | nein | nein | alle |
| Einzelne Bewertung hinzufügen, ändern, löschen | nein | nein | alle |
| Gelöschte Bewertungen sehen | nein | nein | alle |
| Historie einer Bewertung sehen | nein | nein | alle |
| Studierende suchen, Übersicht pro Person | nein | nein | alle |
| Prüfungskatalog bearbeiten und importieren | nein | nein | ja |

"Eigene" heißt beim Dozenten: Er ist der Prüfung zugeordnet.

- Die Tabelle steht im Code an einer Stelle in `application`. Die Tests prüfen jede Zelle, auch die
  verbotenen.
- Jeder Anwendungsfall verlangt den angemeldeten Benutzer als Parameter. Es gibt
  keinen Weg an der Rechteprüfung vorbei.
- Die Matrikelnummer für die Notenansicht der Studierenden stammt immer aus der Sitzung,
  nie aus der Anfrage. Wie sie dorthin kommt und geprüft wird, steht in Abschnitt 6.
- Fehlt das Recht, ist die Antwort dieselbe wie bei einer nicht vorhandenen Prüfung.

## 8. Excel-Upload

1. Der Dozent wählt eine Prüfung und lädt eine `.xlsx`-Datei hoch.
2. Die Anwendung liest das erste Tabellenblatt. Zusätzliche Spalten werden ignoriert und nicht
   gespeichert.
3. Sie prüft alle Zeilen und schlägt die Matrikelnummern in der Benutzerdatenbank nach.
4. **Bei Fehlern** wird die Datei abgelehnt. Alle Fehler werden mit Zeilennummer angezeigt.
5. **Sonst** erscheint eine Vorschau. Oben stehen Name, ID und Datum der Prüfung, darunter Anzahl der
   Einträge, alle Bewertungen, neue, geänderte und wegfallende Einträge sowie abweichende Namen im
   Vergleich.
6. Die Liste der abweichenden Namen und die der wegfallenden Einträge muss jeweils einmal ausdrücklich
   bestätigt werden.
7. Erst mit der Bestätigung wird gespeichert.

**Die Vorschau steht vollständig im Bestätigungsformular**, der Server merkt sich nichts. Mehrere Tabs
stören sich dadurch nicht. Die Zeilen stehen als ein einziges JSON-Feld im Formular, weil Tomcat die
Anzahl der Formularfelder und die Größe (Standard 2 MB) begrenzt. Der Server vertraut den Daten nicht
und führt bei der Bestätigung alle Prüfungen erneut aus. Kommt dabei etwas anderes heraus als
angezeigt, wird nicht gespeichert, sondern eine neue Vorschau gezeigt.

Das Formular ist nicht signiert. Wer es mit technischen Mitteln verändert, kann Noten einreichen, die so
nicht in der Vorschau standen. Damit gewinnt er nichts, denn er dürfte dieselben Noten auch als Datei
hochladen. Alle Regeln und Rechte gelten trotzdem, und die Events zeigen, was gespeichert wurde und von
wem.

Woran der Server erkennt, was angezeigt und bestätigt wurde:

- **Prüfung:** Das Formular enthält Semester und ID. Passen sie nicht zur aufgerufenen Seite, wird
  abgelehnt.
- **Stand der Prüfung**, also auch wegfallende Einträge: `geseheneVersion`
- **Doppelte Matrikelnummern** werden gesucht, bevor aus den Zeilen eine `Map` entsteht, beim Lesen der
  Datei und beim Lesen des Formulars. Sonst ginge eine Zeile unbemerkt verloren.
- **Abweichende Namen:** Das Formular enthält zu jeder angezeigten Abweichung die Matrikelnummer und den
  angezeigten Namen aus der Benutzerdatenbank. Nur wenn beides noch stimmt, setzt der Server
  `abweichungBestaetigt`. Alle anderen Abweichungen gelten als nicht bestätigt, `entscheide` lehnt den
  Upload dann ab. Ein Test deckt das ab.

Überschriften stehen in der ersten Zeile. Erlaubt sind, ohne Rücksicht auf Groß- und
Kleinschreibung:

| Spalte | Überschriften |
|---|---|
| Matrikelnummer | Matrikelnummer, Matrikelnr., Matr.-Nr. |
| Vorname | Vorname |
| Nachname | Nachname, Name |
| Bewertung | Bewertung, Note |

Fehlt eine Spalte oder kommt sie doppelt vor (auch "Note" neben "Bewertung"), ist das ein Fehler mit
Verweis auf die Vorlage.

Besonderheiten beim Lesen:

| Fall | Verhalten |
|---|---|
| Note als Zahl (1.3, auch 2 für 2,0) oder Text ("1,3", "1.3") | wird akzeptiert |
| Matrikelnummer als Text oder ganze Zahl | wird akzeptiert, andere Zahlen sind ein Fehler |
| Zelle als Datum formatiert (aus "1.3" wurde der 1. März) | Fehler mit Hinweis auf die Ursache |
| Zahl mit weiteren Nachkommastellen (1,34) | Fehler, keine Rundung. Verglichen wird als Dezimalzahl, winzige Rechenfehler von Excel (1,2999999999999998) werden vorher entfernt |
| Formel | der in der Datei gespeicherte Wert wird verwendet, fehlt er: Fehler |
| Groß- und Kleinschreibung, "täuschung" statt "taeuschung" | wird akzeptiert |
| leere Zeilen | werden ignoriert |
| keine einzige Zeile mit einer Bewertung | Fehler |
| unbekannte Matrikelnummer | Fehler. Die Meldung nennt den Ausweg: Zeile weglassen und hochladen, das Prüfungsamt ergänzt die Bewertung nach dem Abschluss, sobald die Person in der Benutzerdatenbank steht. Bleibt sonst keine Zeile übrig: erst die Benutzerdatenbank aktualisieren lassen, dann hochladen |
| `.xls` oder `.csv` | Fehler mit Hinweis auf das richtige Format |
| Datei größer als 5 MB, mehr als 2000 Zeilen, mit Passwort geschützt | Fehler |

Die Anwendung bietet eine leere Vorlage zum Herunterladen an, in der die Notenspalte als Text
formatiert ist.

## 9. Oberfläche

| Seite | Für |
|---|---|
| Login | alle |
| Meine Noten | Student |
| Prüfungen nach Semester, mit Filter und Suche | Dozent (eigene, nur voriges, aktuelles und kommendes Semester), Prüfungsamt |
| Prüfung mit Bewertungen, Upload und Abschluss | Dozent, Prüfungsamt (dort auch gelöschte Bewertungen, getrennt aufgeführt, und Aufheben des Abschlusses) |
| Vorschau des Uploads | Dozent, Prüfungsamt |
| Studierende suchen, Übersicht pro Person und Semester | Prüfungsamt |
| Historie einer Bewertung | Prüfungsamt |
| Katalog: Prüfung anlegen, ändern, entfernen | Prüfungsamt |
| Katalogimport mit Vorschau und Liste der offenen Zuordnungen | Prüfungsamt |
| Datenschutzhinweise, Impressum, Erklärung zur Barrierefreiheit | alle, auch ohne Login |

- Alle Seiten funktionieren als normale HTML-Seiten. htmx ergänzt nur Suche und Filter. Einzelne
  Bewertungen werden in einem normalen Formular geändert.
- Ziel für die Barrierefreiheit ist WCAG 2.1 AA: echte Tabellen, beschriftete Felder, Bedienung per
  Tastatur, Fehler als Text und nicht nur als Farbe.
- In der Übersicht pro Person stehen gelöschte Bewertungen getrennt von den gültigen.
- Namen, Matrikelnummern und Suchbegriffe stehen nie in der URL, damit sie nicht in Logdateien landen.
  Matrikelnummern und Suchbegriffe werden im Formular per POST übertragen.

### Katalogimport

Der Prüfungsplan enthält Prüfungen mit IDs, Prüfer aber nur mit Nachnamen. Er wird einmal pro Semester
importiert.

- Jeder Nachname wird unter den aktiven Personen mit der Rolle Dozent gesucht, mit derselben
  Vereinheitlichung wie beim Namensabgleich (Umlaute, Groß- und Kleinschreibung). Bei genau einem
  Treffer wird er vorgeschlagen.
- **Vorschau vor dem Import (A17):** Eine Zuordnung verleiht sofort Rechte, und der Vorschlag kann falsch
  sein, wenn von zwei Personen gleichen Namens nur eine bekannt ist. Das Prüfungsamt sieht deshalb vorher
  alle Prüfungen mit vorgeschlagenen Dozenten (Vorname, Nachname, Kennung) und Bewertungsart. Es kann
  Vorschläge abwählen und die Bewertungsart ändern. Erst mit der Bestätigung entstehen Prüfungen und
  Rechte.
- Wie beim Upload steht die Vorschau im Formular, und der Server prüft bei der Bestätigung alles erneut.
  Die Grenzen von Tomcat für Anzahl und Größe der Felder müssen für einen ganzen Prüfungsplan reichen.
  Ein Test prüft das.
- Nicht eindeutige und abgewählte Zuordnungen bleiben leer. Am Ende steht eine Liste davon mit Prüfung
  und Nachname, auch zum Herunterladen. Das Prüfungsamt ordnet dann über die Suche zu. Prüfungen ohne
  Dozent lassen sich in der Liste filtern.
- Hat ein Dozent aus der Vorschau bei der Bestätigung keine Rolle Dozent mehr oder ist sein Nachname
  nicht mehr eindeutig, wird nichts importiert, sondern eine neue Vorschau gezeigt.
- Wurden Prüfungen des Semesters schon von Hand angelegt, entfernt das Prüfungsamt sie vor dem Import
  aus der Datei.
- Existiert eine ID im Semester schon, bricht der Import ab. Entfernte Prüfungen (A2) zählen nicht als
  vorhanden. Gespeichert wird alles oder nichts.
- Das Semester wird beim Import ausgewählt, vorbelegt ist das aktuelle.
- Enthält der Plan keine Art der Bewertung, ist in der Vorschau überall benotet vorbelegt, mit dem
  Hinweis, unbenotete Prüfungen umzustellen.
- **Noch festzulegen, bevor der Import gebaut wird:** Dateiformat, Spalten für ID, Datum, Name, Prüfer
  und Studiengänge, Trennzeichen bei mehreren Prüfern oder Studiengängen, ob die Art der Bewertung
  enthalten ist. Dafür kommt eine Beispieldatei mit erfundenen Namen als Testdatei ins Repository.

## 10. Sicherheit

| Gefahr | Maßnahme |
|---|---|
| Zugriff auf fremde Noten | zentrale Rechteprüfung, Tests für jede verbotene Aktion, Abgleich der Matrikelnummer beim Login |
| Weiterarbeiten nach Rechteentzug | Rollen und Sperren werden bei jeder Anfrage gelesen |
| Neu vergebene Kennung oder Matrikelnummer | Konfliktprüfung bei der Aktualisierung der Benutzerdatenbank, Sperre bis zur Klärung |
| Erraten von Passwörtern | Begrenzung der Versuche pro Kennung, Benachrichtigung bei Auffälligkeiten. Keine Grenze pro IP-Adresse, weil sich VPN-Nutzer Adressen teilen können |
| Sperren fremder Hochschulkonten durch Fehlversuche | Begrenzung strenger als die Kontosperre des LDAP |
| Testbenutzer in Produktion | ein Schalter für Login und Kennzeichnung "TESTSYSTEM" |
| Fremde Seiten lösen Aktionen aus (CSRF) | Token in jedem Formular, Cookies mit `SameSite`, `Secure`, `HttpOnly` |
| Eingeschleuste Skripte (XSS) | JTE maskiert Ausgaben, strenge Content Security Policy, htmx wird selbst ausgeliefert |
| Präparierte Excel-Dateien | Größenlimits, Schutz vor Zip-Bomben, keine Makros, keine externen Verweise |
| Note bei falscher Person | Namensabgleich mit ausdrücklicher Bestätigung |
| Nachträgliches Fälschen | Anwendung kann Events weder ändern noch löschen |
| Personenbezogene Daten in Logs | nur Kennung, Aktion, Fehlernummer |

**Bekanntes Restrisiko:** Beim Namensabgleich sieht ein Dozent zu einer Matrikelnummer den Namen aus der
Benutzerdatenbank. Er könnte so Namen zu beliebigen Nummern abfragen.

## 11. Entwicklung, Tests und Betrieb

### Umgebungen

| | Entwicklung | Testsystem | Produktion |
|---|---|---|---|
| Ort | Devcontainer auf dem Rechner des Entwicklers | eigene x86-VM der Hochschule, vorerst ein anderer Rechner mit Docker | Produktiv-VM der Hochschule, hinter dem VPN |
| Aufbau | alles in einem Container, auch Postgres und Browser | wie die Produktion | Anwendung, Postgres und Webserver in getrennten Containern |
| Login | Testbenutzer | Testbenutzer, "TESTSYSTEM" auf jeder Seite | LDAP |
| Daten | erfundene | erfundene, bleiben beim Deployment erhalten | echte |
| Neue Version | aktueller Arbeitsstand | automatisch | von Hand, nach Freigabe durch den Entwickler |
| Zugriff für Coding Agenten | ja | nur im Browser, wie ein Benutzer | nein |

Ein eigenes Stagingsystem gibt es nicht, diese Aufgabe übernimmt das Testsystem.

### Tests

| Art | Prüft | Benötigt |
|---|---|---|
| Unit-Tests | Regeln, Events, Rechte, Excel | nichts |
| Datenbanktests | Konvertierung, Konflikte, Datenbankrechte, Neuberechnung | Postgres |
| Tests der Benutzerdatenbank | Aktualisierung, Konflikte mit früheren Personen, Rechteentzug bei offener Sitzung | Postgres |
| LDAP-Tests | Login, Abgleich der Matrikelnummer, Begrenzung, nicht erreichbares LDAP | Test-LDAP-Server im Testprozess |
| UI-Tests | ganze Abläufe pro Rolle, Barrierefreiheit, Vorschauen in zwei Tabs, Vorschau mit 2000 Zeilen | Browser, Postgres |

- `./gradlew check` führt alles aus, lokal und in der CI. Die Datenbanktests starten selbst eine
  leere Postgres-Instanz.
- Playwright wird über seine Java-Bibliothek aus Kotlin genutzt. Eine zweite Sprache ist nicht nötig.
- UI-Tests finden Elemente über Rolle und Beschriftung, nie über CSS-Klassen.
- Die manuelle Prüfung der Barrierefreiheit geschieht vor dem Piloten auf dem Testsystem: jede Rolle
  einmal nur mit Tastatur und einmal mit Screenreader.
- jOOQ erzeugt seinen Code beim Bauen aus den Migrationen. Er wird nicht eingecheckt.

### Vom Commit zur Produktion

1. Commits gehen bis auf weiteres direkt auf `main`. Jeder Push durchläuft in GitHub Actions alle
   Prüfungen.
2. Sind sie erfolgreich, baut die CI ein Image für x86 und legt es, benannt nach dem
   Commit, in der GitHub Container Registry ab.
3. Die Test-VM holt neue Images alle 15 Minuten.
4. Produktion erhält nur Versionen, die auf dem Testsystem liefen, und nur nach Freigabe von Hand.

**Update der Produktion und Rückkehr zur vorigen Version:**

1. Der Webserver zeigt eine Wartungsseite, niemand kann etwas ändern.
2. Backup, Migration, neue Version starten.
3. Prüfen: Vergleich mit dem Eventlog, Login, Anzeige einer Prüfung. Schlägt etwas fehl, wird das
   Backup eingespielt und die vorige Version gestartet. Dabei geht nichts verloren.
4. Wartungsseite abschalten.

Danach ist eine Rückkehr nur möglich, wenn die neue Version keine neuen Eventtypen oder Eventversionen
schreibt. Andernfalls werden Fehler nur noch mit einer weiteren neuen Version behoben. Die Notizen zu
jedem Release sagen, welcher Fall gilt. Ein Test in der CI meldet, wenn Eventtypen oder
Eventversionen hinzukommen.

### Wartungsbefehle

Dasselbe Image enthält Befehle für: Migration, Neuberechnung, Vergleich mit dem Eventlog,
Aktualisierung der Benutzerdatenbank, Auflösen eines Konflikts darin, vollständiger Export und Zurücksetzen der Testdaten (nur im Testsystem).

Der **vollständige Export** für die Rückkehr zum Hauptsystem enthält alle Events als JSON und alle
aktuellen Bewertungen als Excel-Datei, dort mit den Namen aus der Benutzerdatenbank.

## 12. Festlegungen und offene Punkte

### Festlegungen (bestätigt am 22.12.2026)

- **A1:** Die ID aus dem Prüfungsplan ist nur innerhalb eines Semesters eindeutig. Eine Prüfung wird
  deshalb durch Semester und ID bestimmt, beides ist nachträglich nicht änderbar.
- **A2:** Eine irrtümlich angelegte Prüfung kann entfernt werden, solange sie keine
  Bewertungen hat. Die Events bleiben erhalten. *Verschärft, siehe unten.*
- **A3:** Das Prüfungsamt ändert, ergänzt und löscht einzelne Bewertungen erst nach dem Abschluss. Es
  kann die Prüfung dafür auch selbst abschließen.
- **A4:** Eine Prüfung ohne Bewertungen kann nicht abgeschlossen werden. Eine Prüfung ohne Teilnehmer
  bleibt "ohne Bewertungen".
- **A5:** Wer an der Hochschule arbeitet und studiert, hat dafür getrennte Benutzer. Das System kann
  deshalb nicht erkennen, wenn jemand seine eigene Bewertung ändert. Nachvollziehbar bleibt es über
  das Eventlog.
- **A6:** Rollen kommen aus der lokalen Benutzerdatenbank. Liefert deren Quelle das Prüfungsamt nicht,
  stehen die Kennungen seiner Mitarbeiter in der Konfiguration auf der VM. Sie vergibt nur die Rolle,
  die Person muss trotzdem in der Benutzerdatenbank stehen und aktiv sein. In der Anwendung lassen
  sich keine Rollen vergeben.
- **A7:** Die Rolle Admin entfällt. Das aktuelle Semester ist eine Einstellung auf der VM.
- **A8:** Das Prüfungsamt kann einen Abschluss mit Begründung aufheben.
- **A9:** Bei einer bestätigten Namensabweichung wird der Name aus der Datei gespeichert. *Ergänzt,
  siehe unten.*
- **A10:** Nach dem Entfernen (A2) kann eine Prüfung mit derselben ID neu angelegt werden. Ihre Events
  setzen den bisherigen Stream fort.
- **A11:** Für nicht mehr aktive Studierende können weiterhin Bewertungen eingetragen werden.
- **A12:** Nicht mehr aktive Studierende können ihre Noten weiter ansehen, solange das LDAP sie anmeldet
  und die Matrikelnummer übereinstimmt.

### Ergänzungen aus dem Codex-Review (bestätigt am 22.12.2026)

- **A2, verschärft:** Entfernen geht nur, wenn die Prüfung nie eine Bewertung hatte.
- **A9, ergänzt:** Der Name wird in einem eigenen Event gespeichert, auch wenn die Bewertung gleich
  bleibt.
- **A13:** Das Löschen der letzten Bewertung hebt den Abschluss auf. Uploads ohne Bewertungen werden
  abgelehnt.
- **A14:** Der Pilot läuft auf dem Produktivsystem mit ausgewählten echten Prüfungen und echten Noten.
  Probebuchungen gibt es dort nicht, weil Events dauerhaft sind.
- **A15:** Das Semesterfenster begrenzt nur die Listen der Dozenten, nicht ihre Rechte.
- **A16:** Bei einem Konflikt mit einer früheren Kennung oder Matrikelnummer bleibt die Person gesperrt,
  bis der Betrieb ihn auflöst.
- **A17:** Das Prüfungsamt bestätigt Zuordnungen und Bewertungsarten vor dem Katalogimport.

### Extern offen

Wird zurzeit bewusst nicht weiterverfolgt (Stand 22.12.2026). Die vollständige Liste steht in
[summary.md](summary.md).

| Frage | Auswirkung |
|---|---|
| Wer liefert die Datei für die Benutzerdatenbank und wie oft, oder gibt es ein Dienstkonto? | Aktualisierung, und wie schnell neue Personen bekannt sind |
| Schwelle und Zeitfenster der Kontosperre im LDAP | Begrenzung der Loginversuche |
| Werden Matrikelnummern oder Kennungen (auch von Beschäftigten) jemals neu vergeben? | Falls ja, braucht es eine dauerhafte Personenreferenz. Bis dahin bleibt die neue Person gesperrt (A16) |
| Wann werden nicht mehr aktive Personen gelöscht? | danach zeigt das System nur noch die Matrikelnummer |
| Name aus der Datei im Eventlog (A9) zulässig? | Inhalt der Events |
| Schreibweise der Matrikelnummern, z. B. führende Nullen | Vergleich beim Upload |
| Löschfristen im Eventlog | Verfahren zum Löschen ganzer Streams |
| Müssen auch lesende Zugriffe protokolliert werden? | zusätzliches Zugriffsprotokoll |

## 13. Reihenfolge der Umsetzung

Die einzelnen Aufgaben mit Akzeptanzkriterien stehen in [user-stories.md](user-stories.md).

1. **Gerüst:** Projekt, Devcontainer, CI, leere Anwendung mit Testlogin, Benutzerdatenbank mit
   Testdaten, Einstellung für das aktuelle Semester
2. **Durchstich:** Prüfung anlegen, Datei hochladen, abschließen, Student sieht die Note
3. **LDAP-Login:** früh von der Produktiv-VM aus testen, das prüft VM, Netz, Zertifikat und Login in
   einem Zug, auch mit einem echten studentischen Konto
4. **Prüfungsamt:** Listen, Suche, Übersicht, Einzeländerungen, Abschluss aufheben, Historie
5. **Katalog:** Bearbeiten, Import (sobald das Format des Prüfungsplans festgehalten ist)
6. **Aktualisierung der Benutzerdatenbank in Produktion:** sobald die Quelle feststeht, spätestens zum
   Piloten
7. **Betrieb:** Produktiv-VM, Backup, Wiederherstellung, Überwachung, Benachrichtigung, Pflichtseiten
8. **Pilot** mit Prüfungsamt und einigen Dozenten auf dem Produktivsystem, mit ausgewählten echten
   Prüfungen (A14). Davor steht die manuelle Prüfung der Barrierefreiheit auf dem Testsystem
9. **Nach dem Produktivstart möglich:** Export, Ansicht der Historie des Katalogs

Testsystem und automatisches Deployment entstehen gleich nach Schritt 1.
