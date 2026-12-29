# Fachliche Anforderungen an sigma

**Inhalt:** [1 Ziel](#1-ziel) ·
[2 Personengruppen und Rechte](#2-personengruppen-und-rechte) ·
[3 Randbedingungen](#3-randbedingungen) ·
[4 Ablauf](#4-ablauf) ·
[5 Art der Bewertung](#5-art-der-bewertung) ·
[6 Externe Systeme](#6-externe-systeme) ·
[7 Extern zu klären](#7-extern-zu-klären)

## 1. Ziel

Ziel ist, möglichst schnell ein einfaches Notenverwaltungssystem für eine Hochschule für angewandte
Wissenschaften zu programmieren. Das System ist eine Notfalllösung, weil das Hauptsystem nach einem
Cyberangriff auf einen externen Dienstleister ausgefallen ist.

**Deadline** ist der 20.1.2027 für den Produktivbetrieb. Der Funktionsumfang soll so früh wie
möglich fertig sein, danach folgt der Pilot (Abschnitt 3).

## 2. Personengruppen und Rechte

### 2.1 Personengruppen

Aus Gründen der Lesbarkeit verwendet dieses Dokument die männliche Form. Gemeint sind immer alle
Geschlechter.

- **Student:** ca. 4000
- **Prüfer:** ca. 400
- **Prüfungsamt:** ca. 50 Personen

Für diese Rollen gilt:

- Ein Benutzer hat höchstens eine Rolle. Wer mehrere braucht, hat dafür getrennte Benutzer, zum
  Beispiel wenn jemand an der Hochschule arbeitet und studiert. Das System kann deshalb nicht
  erkennen, wenn jemand seine eigene Bewertung ändert. Nachvollziehbar bleibt es über das Eventlog.
- Es gibt keine Rolle Admin. Das aktuelle Semester ist eine Einstellung auf der VM.
- In der Anwendung lassen sich keine Rollen vergeben.

### 2.2 Rechte

| Aktion                                                  | Student | Prüfer | Prüfungsamt |
|---------------------------------------------------------|---------|--------|-------------|
| Eigene Bewertungen abgeschlossener Prüfungsblöcke sehen | ja      | nein   | nein        |
| Prüfungsblöcke mit Zustand sehen                        | nein    | eigene | alle        |
| Bewertungen eines Prüfungsblocks sehen                  | nein    | eigene | alle        |
| Datei hochladen, Prüfungsblock abschließen              | nein    | eigene | alle        |
| Alle Bewertungen vor dem Abschluss löschen              | nein    | eigene | alle        |
| Abschluss aufheben                                      | nein    | nein   | alle        |
| Einzelne Bewertung hinzufügen, ändern, löschen          | nein    | nein   | alle        |
| Gelöschte Bewertungen sehen                             | nein    | nein   | alle        |
| Historie einer Bewertung sehen                          | nein    | nein   | alle        |
| Studenten suchen, Übersicht pro Person                  | nein    | nein   | alle        |
| Prüfungskatalog bearbeiten und importieren              | nein    | nein   | ja          |

"Eigene" heißt beim Prüfer: Er ist dem Prüfungsblock zugeordnet.

## 3. Randbedingungen

- **Revisionssicherheit:** Bewertungen müssen revisionssicher abgelegt werden.
  - Jede Änderung einer Bewertung wird in einem Eventlog mit Timestamp, altem und neuem Wert,
    änderndem Benutzer sowie einer Begründung gesichert. Gelöschte Einträge werden als gelöscht
    markiert.
  - Als Änderung zählt: neu anlegen, aktualisieren, abschließen, Abschluss aufheben, löschen.
  - Bei Uploads, beim Löschen aller Bewertungen vor dem Abschluss, beim Abschließen und bei
    Änderungen am Prüfungskatalog wird die Begründung automatisch erzeugt.
  - Änderungen am Prüfungskatalog werden ebenfalls protokolliert.
- **Datenschutz, Sicherheit und Korrektheit** sind sehr wichtig, denn es handelt sich um sensible
  Daten. Wer was sehen darf, steht in Abschnitt 2.2. Der Datenschutzbeauftragte wird eingebunden.
- **Barrierefreiheit** muss gegeben sein.
- **Betrieb:** Das System läuft auf einer VM der Hochschule, hinter einem VPN (mit 2FA).
- **Alte Noten** (aus zurückliegenden Semestern) werden nicht übernommen. Für die Rückkehr zum
  Hauptsystem gibt es einen vollständigen Export.
- **Nicht verwaltet** werden Prüfungsanmeldungen, Benutzerkonten und Passwörter.
- **Pilot:** Vor der Freigabe für alle läuft ein Pilot auf dem Produktivsystem, mit ausgewählten
  echten Prüfungsblöcken und echten Noten. Probebuchungen gibt es nicht, weil jede Änderung
  dauerhaft protokolliert wird.
  - Der Kreis der Benutzer ist nicht eingeschränkt. Studenten sehen ihre Noten wie sonst auch direkt
    nach dem Abschluss.
  - Die betroffenen Studenten werden vorher informiert.

## 4. Ablauf

### 4.1 Prüfungskatalog

Der Katalog enthält die Prüfungsblöcke ([Glossar](architecture.md#12-glossar)) und wird vorab aus
dem Prüfungsplan erstellt. Art der Bewertung, Prüfer, Upload und Abschluss gibt es einmal pro
Prüfungsblock.

- **Informationen pro Prüfungsblock:** Datum, Beginn, Namen, verantwortliche Prüfer, Art der
  Bewertung, Studiengänge. Prüfer und Studiengänge dürfen fehlen.
- **Semester:** Das Semester eines Prüfungsblocks folgt aus seinem Datum. Es wird weder eingegeben
  noch gespeichert und dient nur dazu, Listen einzugrenzen. Das Sommersemester eines Jahres reicht
  vom 1. März bis zum 31. August, das Wintersemester vom 1. September bis zum letzten Tag im
  Februar des folgenden Jahres.
- **Beginn:** die Uhrzeit, auf die Minute genau.
- **Namen:** Ein Prüfungsblock hat einen oder mehrere Namen. Prüfer und Studenten sehen alle davon.
- **ID:** Der Prüfungsplan enthält keine IDs, weder für die Prüfungen des Hauptsystems noch für
  die Prüfungsblöcke. Jeder Prüfungsblock hat deshalb eine eigene ID von sigma, die sich nie
  ändert. Die Liste für den Import nennt sie, damit eine geänderte Zeile ihren Prüfungsblock
  wiederfindet. Menschen finden einen Prüfungsblock über seine Namen, sein Datum und seine Prüfer.
- **Schon vorhanden:** Einen Prüfungsblock gibt es schon, wenn es einen mit demselben Datum,
  demselben Beginn und denselben Namen gibt. Die Reihenfolge der Namen zählt nicht, die Prüfer
  zählen nicht. Was es schon gibt, entsteht kein zweites Mal, weder beim Anlegen von Hand noch
  durch eine Änderung noch beim Import. Zwei Prüfungsblöcke zur selben Zeit mit denselben Namen
  gibt es deshalb nicht, auch nicht mit verschiedenen Prüfern: Einer von beiden bekommt einen
  anderen oder einen weiteren Namen.
- **Import:** Das Prüfungsamt importiert eine Liste von Prüfungsblöcken. Eine Zeile ersetzt alle
  Angaben des Prüfungsblocks mit ihrer ID, eine Zeile ohne ID oder mit einer neuen erstellt
  einen. Für jede Zeile gelten die Regeln der Eingabe von Hand. Vor dem Import zeigt das System,
  wie viele Prüfungsblöcke erstellt und geändert werden, was sich ändert und welche Zeilen es
  ablehnt. Das Prüfungsamt bestätigt das.
- **Liste aus dem Prüfungsplan:** Prüfer stehen im Prüfungsplan nur mit Nachnamen, bei gleichen
  Nachnamen mit dem Anfang des Vornamens. Das System schlägt Zuordnungen zu Kennungen vor, das
  Prüfungsamt prüft sie in der Liste vor dem Import. Nicht eindeutige Zuordnungen bleiben
  zunächst leer, das Prüfungsamt ergänzt sie. Die Art der Bewertung steht nicht im
  Prüfungsplan, das Prüfungsamt trägt sie in die Liste ein.
- **Prüfer** werden mit ihrer Kennung zugeordnet. Zugeordnet werden können nur Personen mit der
  Rolle Prüfer.
- **Studiengänge** haben eine ID und einen Namen, zum Beispiel AI-B und Angewandte Informatik. Es
  gibt eine feste, kleine Liste, nur daraus kann gewählt werden. Gespeichert wird nur die ID.
- **Bearbeiten:** Solange ein Prüfungsblock keine Bewertungen hat, kann das Prüfungsamt alle
  Informationen ändern. Solange Bewertungen vorhanden sind, sind Datum, Beginn, Namen und Art der
  Bewertung gesperrt. Prüfer und Studiengänge bleiben änderbar. Nach dem Löschen der letzten
  Bewertung ist wieder alles änderbar.
- **Entfernen:** Einen irrtümlich angelegten Prüfungsblock kann das Prüfungsamt entfernen, wenn er
  nie Bewertungen hatte. Er bleibt entfernt: Wer ihn noch einmal anlegt, legt einen neuen an.

### 4.2 Zustände eines Prüfungsblocks

- **Ohne Bewertungen:** noch keine Daten eingetragen
- **Bewertungen eingetragen:** mindestens eine Bewertung, aber noch nicht abgeschlossen
- **Abgeschlossen:** siehe Abschnitt 4.4

### 4.3 Bewertungen hochladen

Ein Prüfer lädt pro Prüfungsblock ein Excel-Spreadsheet hoch.

**Auswahl des Prüfungsblocks:** Der Prüfer wählt vorher aus dem Katalog den passenden
Prüfungsblock aus. Der Katalog ist vorab gefiltert auf die Prüfungsblöcke, die der Prüfer editieren
darf.

**Inhalt der Datei:** Sie enthält pro teilnehmendem Studenten Vorname, Nachname, Matrikelnummer und
Bewertung. Weitere Spalten dürfen enthalten sein.

**Was an der Datei geprüft wird:**

- Vorname, Nachname und Matrikelnummer werden auf Plausibilität gegen das Benutzerverzeichnis
  (Abschnitt 6.2) geprüft.
- Die Bewertung wird gegen die Art der Bewertung des Prüfungsblocks geprüft.

**Fehler:** In diesen Fällen wird die gesamte Datei abgelehnt:

- Matrikelnummer unbekannt oder doppelt
- ungültige Bewertung
- fehlende Pflichtspalten oder leere Pflichtfelder
- keine einzige Bewertung

**Warnung:** Wenn Vorname oder Nachname nicht zur Matrikelnummer passen, wird eine Warnung
angezeigt. In diesem Fall werden die Daten aus der Datei und die aus dem Benutzerverzeichnis
zusammen angezeigt, und der Prüfer muss bestätigen. Der Name aus der Datei wird dann mit
protokolliert.

**Anzeige der Daten:** Nach dem Hochladen werden die erfassten Daten dem Prüfer angezeigt, auch
die Anzahl der Einträge zur Bestätigung.

**Erneutes Hochladen:** Damit kann der Prüfer die Daten korrigieren. Es überschreibt alles, deshalb
wird nach einer Bestätigung gefragt. Bei fehlenden Datensätzen wird eine extra Warnung angezeigt.

**Alle Bewertungen löschen:** Solange der Prüfungsblock nicht abgeschlossen ist, kann der Prüfer
alle Bewertungen des Prüfungsblocks auf einmal löschen. Vorher wird nach einer Bestätigung gefragt.
Der Prüfungsblock ist danach wieder ohne Bewertungen, und das Prüfungsamt kann alle seine
Informationen ändern (Abschnitt 4.1).

### 4.4 Prüfungsblock abschließen

Der Prüfer kann die Eingabe der Daten für einen Prüfungsblock "abschließen".

- Das geht nur mit mindestens einer Bewertung und nur, solange der Prüfungsblock nicht
  abgeschlossen ist.
- Danach sind durch Prüfer keine Änderungen mehr möglich. Niemand kann mehr hochladen oder alle
  Bewertungen auf einmal löschen.
- Erst nach Abschluss sehen Studenten die Bewertung.
- Der Prüfer und das Prüfungsamt sehen die Bewertungen weiterhin, der Prüfer kann sie
  aber nicht editieren.

### 4.5 Ansicht für Prüfer

- Der Prüfer sieht in seiner Liste alle ihm zugeordneten Prüfungsblöcke des gewählten Semesters mit
  ihrem Zustand.
- Prüfer können zwischen dem aktuellen, dem vorigen und dem kommenden Semester auswählen. Default
  ist das aktuelle Semester.
- Das begrenzt nur die Liste: Über einen gespeicherten Link erreichen sie auch ihre älteren
  Prüfungsblöcke.

### 4.6 Prüfungsamt

Das Prüfungsamt hat Zugriff auf alle Prüfungsblöcke.

**Ansehen und suchen:**

- Es kann zwischen dem aktuellen, dem vorigen, dem kommenden und allen Semestern auswählen. Default
  ist das aktuelle Semester.
- Es kann die Liste der Prüfungsblöcke nach Studiengang filtern und mittels Suche über die Namen
  nach einem Prüfungsblock suchen.
- Es sieht, in welchem Zustand ein Prüfungsblock ist.
- Es kann nach Studenten über Name, Vorname, Matrikelnummer suchen.
- Es bekommt pro Student eine Übersicht aller Bewertungen angezeigt, nach Semester geordnet.
- Es kann sich für eine Bewertung die Historie anzeigen lassen.
- Es sieht auch gelöschte Bewertungen, getrennt von den gültigen.

**Vor dem Abschluss:**

- Es kann Bewertungen hochladen, alle Bewertungen löschen und Prüfungsblöcke abschließen, nach
  denselben Regeln wie Prüfer.
- Auch das Prüfungsamt korrigiert hier nur per Upload, weil der nächste Upload des Prüfers einzelne
  Änderungen unbemerkt überschreiben würde.

**Nach dem Abschluss:**

- Erst jetzt kann es einzelne Bewertungen ändern, hinzufügen und löschen, jeweils mit Begründung.
- Löscht es die letzte Bewertung eines Prüfungsblocks, wird auch der Abschluss aufgehoben.
- Es kann einen irrtümlichen Abschluss mit Begründung aufheben. Studenten sehen die Bewertungen dann
  nicht mehr, und ein neuer Upload ist möglich.

## 5. Art der Bewertung

Ein Prüfungsblock ist benotet oder unbenotet. Danach richten sich die erlaubten Bewertungen:

- **Benotet:** 1,0; 1,3; 1,7; 2,0; 2,3; 2,7; 3,0; 3,3; 3,7; 4,0; 4,3; 4,7; 5,0; krank; fehlt;
  taeuschung
- **Unbenotet:** bestanden; nicht bestanden; krank; fehlt; taeuschung

Auch Prüfer können krank eintragen.

## 6. Externe Systeme

### 6.1 Login mit dem LDAP der Hochschule

Ohne LDAP ist kein Login möglich. Bei Studenten liefert es beim Login auch die Matrikelnummer
(überprüft am 22.12.2026).

### 6.2 Benutzerverzeichnis

Es nennt zu einer Kennung Vorname, Nachname und Rolle, bei Studenten auch Matrikelnummer und (falls
vorhanden) Studiengang und Fachsemester. Das Fachsemester ist nur eine zusätzliche Information,
keine Regel hängt davon ab. Außerdem findet es Studenten über ihre Matrikelnummer und Personen über
ihren Namen.

Studiengang und Fachsemester braucht das Prüfungsamt, um eine Bewertung der Prüfung des
Hauptsystems zuzuordnen, die zum Studiengang des Studenten gehört. Es sieht beide dafür in der
Übersicht pro Person und im vollständigen Export.

- **Quelle:** Woher die Daten kommen, ist offen (Abschnitt 7.1). Das System setzt nicht voraus, dass
  es alle Personen auf einmal lesen kann.
- **Abgleich beim Login:** Beim Login von Studenten muss die Matrikelnummer aus dem LDAP mit der aus
  dem Benutzerverzeichnis übereinstimmen. Sonst gibt es keinen Zugang.
- **Fehlende Personen:** Wer im Benutzerverzeichnis fehlt, hat keinen Zugang.
- **Nicht mehr aktive Studenten** können ihre Noten weiter ansehen, solange das LDAP sie anmeldet.
  Auch Bewertungen können für sie weiterhin eingetragen werden.
- **Neu vergebene Nummern:** Taucht eine frühere Matrikelnummer oder Kennung bei einer anderen
  Person auf, bekommt diese keinen Zugang, bis der Betrieb den Fall geklärt hat. Das System kann das
  nur erkennen, wenn es eine eigene Kopie der Personendaten führt. Sonst muss die Hochschule
  ausschließen, dass sie Nummern neu vergibt. Für Kennungen ist das bisher nur eine Annahme
  (Abschnitt 7.1).
- **Prüfungsamt:** Liefert die Quelle nicht, wer zum Prüfungsamt gehört, steht das in der
  Konfiguration auf der VM. Die Personen selbst müssen trotzdem im Benutzerverzeichnis stehen.
  - Die Konfiguration gibt die Rolle nur Benutzern ohne Rolle.
  - Hat ein Benutzer schon die Rolle Student oder Prüfer, behält er sie, und der Eintrag wird als
    Fehler gemeldet.
  - Bei einem Benutzer, der schon zum Prüfungsamt gehört, hat der Eintrag keine Wirkung.

## 7. Extern zu klären

Noch zu tun, wird zurzeit bewusst nicht weiterverfolgt (Stand 22.12.2026). Was schon beantwortet
ist, steht bei der Frage, mit der Stelle, die es bestätigt hat.

### 7.1 Rechenzentrum (LDAP)

- Quelle für das Benutzerverzeichnis: Bekommen wir ein Dienstkonto mit Lesezugriff auf Kennung,
  Vorname, Nachname, Rolle und Matrikelnummer (optional Studiengang)? Falls nicht: Wer liefert
  regelmäßig eine Liste mit diesen Daten? Wie oft wird sie aktualisiert?
- Kann man damit nach Matrikelnummern suchen, bis zu 2000 auf einmal, und nach Vor- und Nachnamen?
- Sind die Daten für alle Personen gepflegt?
- An welchen Gruppen erkennt man Studenten, alle Prüfer (auch Lehrbeauftragte) und das
  Prüfungsamt?
- Werden Matrikelnummern oder Kennungen (auch von Beschäftigten) jemals neu vergeben? Kann sich bei
  derselben Person eine davon ändern?
  - Matrikelnummern werden nie an eine andere Person vergeben (vom Rechenzentrum bestätigt, Stand
    24.12.2026).
  - Annahme: Eine vergebene Kennung wird nie an eine andere Person vergeben. Die Hochschule hat das
    noch nicht bestätigt.
  - Offen ist, ob sich bei derselben Person eine davon ändern kann.
- Nach wie vielen Fehlversuchen in welcher Zeit sperrt das LDAP ein Konto?
- Haben Matrikelnummern führende Nullen, und sind sie überall gleich geschrieben?
  - Sie haben keine führenden Nullen (vom Rechenzentrum bestätigt, Stand 24.12.2026). Offen ist,
    ob sie überall gleich geschrieben sind.
- Wie lange bestehen Konten nach der Exmatrikulation?
- Enthält die Quelle alle Beschäftigten des Prüfungsamts?
- Offizielles CA-Zertifikat des LDAP-Servers.
- Freischaltung der Verbindung von der VM zum LDAP.

### 7.2 Betrieb der VM

- Wer betreut sie? Wer macht Backups und testet die Wiederherstellung?
- Auf welchem System liegen die Backups?
- Wer kann ab dem Produktivstart als Vertretung das System neu starten und ein Backup einspielen?
  Das ist Voraussetzung für die Freigabe an alle.
- Kann die Campus IT mit Spring Boot, Postgres und Containern arbeiten, falls sie später die Wartung
  übernimmt?
- DNS-Name und Zertifikat für den Webserver.
- Ausgehender Zugriff auf GitHub und Docker Hub (zugesagt ist nur die GitHub Container Registry, auf
  der VM testen).
- Darf die VM E-Mails über den Mailserver der Hochschule senden, und an welche Adresse?
- Welches System meldet, wenn die VM selbst ausfällt?

### 7.3 VPN

- Haben alle Studenten Zugang inklusive 2FA?
- Reicht die Kapazität, wenn viele gleichzeitig ihre Noten abrufen?

### 7.4 Datenschutzbeauftragter

- Einbindung starten, Aufbewahrungs- und Löschfristen festlegen.
- Falls das System eine eigene Kopie der Personendaten führt: Sie enthält alle Studenten, auch
  solche ohne Noten im System. Wann werden nicht mehr aktive Personen daraus gelöscht? Danach zeigt
  das System nur noch die Matrikelnummer.
- Bei einer bestätigten Namensabweichung steht der Name aus der Datei im Eventlog.
  Ist das zulässig?
  - Ja (vom Datenschutzbeauftragten bestätigt, Stand 24.12.2026).
- Müssen auch lesende Zugriffe protokolliert werden?
- Das Zugriffslog speichert Kennung, IP-Adresse und aufgerufene Seite für eine Woche
  ([architecture.md, Abschnitt 8.11](architecture.md#811-logs-überwachung-und-benachrichtigung)).
  Ist das zulässig? Zu klären vor dem Piloten.
- Muss das Eventlog zusätzlich extern gesichert werden?

### 7.5 Hochschule und Prüfungsamt

- Hochschule: Texte für Datenschutzhinweise, Impressum und Erklärung zur Barrierefreiheit mit
  Kontakt.
- Prüfungsamt: Gibt es die Noten 4,3 und 4,7 wirklich?
  - Ja (vom Prüfungsamt bestätigt, Stand 24.12.2026).
