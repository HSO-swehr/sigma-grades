# User Stories

Aufgabenliste für die Umsetzung. Welches Dokument was enthält, steht in
[CONTRIBUTING.md](../CONTRIBUTING.md#documents). Die Stories wiederholen keine Regeln, sondern
verweisen darauf. "Req." steht für [requirements.md](requirements.md), "Arch." für
[architecture.md](architecture.md), "ADR" mit Nummer für eine Datei in [ADR/](ADR/). Die genannten
Abschnitte und ADRs gehören zur Aufgabe.

Kürzel: U1 bis U34 sind die User Stories bis zum Produktivstart, S1 bis S6 die für später. U13
und U31 sind entfallen. Eine Nummer bleibt für immer bei ihrer Story, die Reihenfolge steht nur in
der Übersicht.

**Für jede Story gilt:**

- Sie ist fertig, wenn sie die [Definition of Done](../CONTRIBUTING.md#definition-of-done) erfüllt.
  Dann wird sie in der Übersicht abgehakt.
- Sie wird allein umgesetzt, in der Reihenfolge der Übersicht. "Braucht" nennt die nötigen
  Vorgänger.
- Wartet eine Story auf etwas Externes, geht es mit der nächsten weiter, deren Vorgänger fertig
  sind.
- Offene Kontrollen von Hand halten nachfolgende Stories nicht auf, außer den Piloten (U27). Sie
  stehen nicht hier, siehe [Definition of Done](../CONTRIBUTING.md#definition-of-done).
- Unter "Bei der Planung zu klären" stehen Hinweise aus Reviews. Sie sind keine Kriterien. Wer die
  Story plant, entscheidet darüber. Was daraus folgt, wird ein Kriterium, und der Hinweis entfällt.

## Übersicht

**Bis zum Produktivstart: MVP**

- [x] U1 Projektgerüst mit einem Prüfbefehl
- [x] U2 Testsystem
- [x] U3 Benutzerdatenbank aus Datei füllen
- [x] U4 Testlogin, Rollen und Sitzungen
- [x] U5 Events speichern und lesen
- [x] U6 Prüfungsblock anlegen
- [x] U7 Prüfer sieht seine Prüfungsblöcke (bringt vorher den Code von U6 auf den Stand von
  Req. 4.1)
- [x] U19 Prüfungsblock ändern und entfernen
- [x] U20 Liste von Prüfungsblöcken importieren
- [x] U8 Excel-Datei mit Bewertungen prüfen
- [x] U9 Vorschau bestätigen und Bewertungen speichern
- [x] U32 Alle Bewertungen eines Prüfungsblocks löschen (nur falls noch nicht abgeschlossen)
- [x] U10 Prüfungsblock abschließen
- [x] U11 Student sieht seine Noten
- [x] U33 Modernes und seriöses Design
- [x] U14 Prüfungsamt findet Prüfungsblöcke
- [x] U15 Einzelne Bewertungen ändern
- [x] U16 Abschluss aufheben
- [x] U17 Studenten suchen, Übersicht pro Person

**Bis zum Produktivstart: Pilot**

- [x] U34 Zugriffslog
- [ ] Benchmarking
- [ ] U18 Historie und gelöschte Bewertungen
- [ ] U22 Abgeleitete Tabellen prüfen und neu berechnen
- [ ] U12 Login über LDAP
- [ ] U21 Benutzerdatenbank sicher aktualisieren (wartet auf die Quelle der Personendaten, blockiert
  die anderen Stories bis U26 nicht)
- [ ] U29 Studiengänge ohne neue Version ändern
- [ ] U24 Backup und Wiederherstellung
- [ ] U23 Produktivsystem aufsetzen und aktualisieren
- [ ] U25 Überwachung und Benachrichtigung
- [ ] U26 Pflichtseiten und Barrierefreiheit
- [ ] U30 Prüfungsplan in eine Liste von Prüfungsblöcken umwandeln
- [ ] U27 Pilot
- [ ] U28 Für alle freigeben

**Später**

- [ ] S1 Vollständiger Export
- [ ] S2 Historie des Prüfungskatalogs
- [ ] S3 LDAP als Benutzerverzeichnis
- [ ] S4 Personenbezogene Daten nach Ablauf der Fristen löschen
- [ ] S5 Lesende Zugriffe protokollieren (nur falls verlangt)
- [ ] S6 Bewertungen interaktiv eingeben

## MVP

### U1 Projektgerüst mit einem Prüfbefehl

Als Entwickler möchte ich ein leeres, lauffähiges Projekt, damit Coding Agenten ihre Arbeit selbst
prüfen können. Arch. 5.1, 7.3, 8.8

- Im neu gebauten Devcontainer läuft `./gradlew check` ohne weitere Einrichtung durch. *(von Hand)*
- Der Befehl umfasst den Build, ArchUnit und mindestens einen Test jeder Art aus Arch. 8.8, außer
  für das LDAP.
- Die Startseite wird mit JTE erzeugt und zeigt den Commit.
- ArchUnit prüft die Regeln aus Arch. 5.1, die zu jOOQ aus Arch. 8.3 und die zu fremden Bibliotheken
  aus ADR 4.
- Ein frischer Build erzeugt den Code für jOOQ aus den Migrationen, mit einer leeren Datenbank.
- `tools/run-local start` startet den aktuellen Commit im Hintergrund, samt eigener Datenbank, und
  ersetzt eine laufende Instanz. Die Anwendung ist auf Port 8080 über alle Netzwerkschnittstellen
  des Devcontainers erreichbar. `tools/run-local stop` beendet sie.
- GitHub Actions führt bei jedem Push `./gradlew check` aus. *(von Hand)*

### U2 Testsystem

Als Entwickler möchte ich einen Stand mit einem Befehl auf ein Testsystem bringen, damit ich Fehler
früh bemerke.
Arch. 7.1, 7.2, 8.9 · ADR 13, ADR 14 · Braucht: U1

- Images und Deployment des Testsystems funktionieren wie in ADR 14. *(von Hand)*
- Ein Befehl veröffentlicht den letzten Commit, ein zweiter installiert ihn auf der VM. *(von Hand)*
- Vor dem Start einer neuen Version laufen die Migrationen wie in ADR 13. *(von Hand)*
- Ein fehlgeschlagenes Deployment ist sichtbar. *(von Hand)*
- Die Daten bleiben beim Deployment erhalten. *(von Hand)* Ein Schalter setzt sie dabei auf die
  Ausgangsdaten zurück. Zunächst genügt dafür ein kleiner Testbestand, ab U3 kommen die Personen aus
  der Testdatei.
- Jede Seite zeigt den Commit. *(von Hand)*
- Bis die Test-VM bereitsteht, laufen dieselben Skripte auf einem anderen Rechner mit Docker.

### U3 Benutzerdatenbank aus Datei füllen

Als Betrieb möchte ich Personen aus einer CSV-Datei übernehmen, damit das System Namen, Rollen und
Matrikelnummern kennt. Req. 6.2 · Arch. 5.2.4, 5.2.5 · ADR 8 · Braucht: U1

- Ein Wartungsbefehl liest die Datei und übernimmt alles oder nichts. Ihr Pfad ist eine Einstellung.
- Das Format ist CSV in UTF-8 mit Semikolon, auch mit Byte Order Mark. Die erste Zeile enthält die
  Spaltennamen `kennung`, `vorname`, `nachname`, `rolle`, `matrikelnummer`, `studiengang`.
  - Pflicht sind Kennung, Vor- und Nachname. Der Studiengang darf fehlen.
  - `studiengang` enthält die ID des Studiengangs, direkt dahinter kann das Fachsemester stehen, zum
    Beispiel `AI-B` oder `AI-B3`.
  - Die Rolle ist `student`, `pruefer` oder `pruefungsamt`.
- Abgelehnt werden doppelte Kennungen und Matrikelnummern, leere Pflichtfelder, unbekannte oder
  mehrere Rollen, unbekannte Studiengänge, eine fehlende Matrikelnummer bei Rolle `student` sowie
  eine Matrikelnummer oder ein Studiengang ohne diese Rolle.
- Kennungen in verschiedener Groß- und Kleinschreibung gelten als gleich.
  Leerzeichen am Rand von Matrikelnummern werden entfernt.
- Matrikelnummern bestehen aus Ziffern ohne führende Null, die Länge ist beliebig (Req. 7.1).
- Personen, die schon in der Benutzerdatenbank stehen, werden anhand der Kennung aktualisiert. Wer
  in der Datei fehlt, bleibt bis U21 unverändert. Gehört eine Matrikelnummer schon zu einer
  Kennung, die nicht in der Datei steht, wird die ganze Datei abgelehnt.
- Nach der Übernahme wird die Datei gelöscht, weil sie die Daten aller Personen enthält, außer es
  sind die Testdaten.
- Ein leeres Feld für die Rolle ist erlaubt. Der Benutzer hat dann ohne Eintrag in der Konfiguration
  keine Rolle.
- Die Testdaten für das Testsystem und lokale Instanzen enthalten zehn Studenten aus drei
  Studiengängen, drei Personen aus dem Prüfungsamt und neun Prüfer. Die Kennung besteht aus dem
  ersten Buchstaben des Vornamens und dem Nachnamen. Ist sie schon vergeben, folgt eine Ziffer.
- Die automatischen Tests haben eigene erfundene Personen: alle Rollen, einen Benutzer ohne Rolle,
  zwei Prüfer mit gleichem Nachnamen sowie Namen mit Umlaut, Akzent, Bindestrich und mehreren
  Vornamen.

### U4 Testlogin, Rollen und Sitzungen

Als Benutzer möchte ich mich anmelden und nur sehen, was zu meiner Rolle passt. Req. 2, 6.2 ·
Arch. 8.4, 8.5 · Braucht: U3

- Login und Kennzeichnung des Testsystems hängen an dem Schalter aus ADR 14. Steht er auf
  Produktion, verweigert auch der Befehl zum Zurücksetzen der Daten aus U2 die Ausführung.
- Die Datenbank wird bei der Einrichtung als Test oder Produktion markiert. Passt der Schalter nicht
  dazu oder fehlt die Markierung, startet die Anwendung nicht, und das Zurücksetzen wird verweigert.
- Wer im Benutzerverzeichnis fehlt, bekommt keinen Zugang und dieselbe Meldung wie bei einem
  falschen Passwort: "Kennung unbekannt oder Passwort falsch." So erfährt niemand, welche Benutzer
  es gibt. Wer keine Rolle hat, bekommt keinen Zugang und eine Meldung, die das sagt.
- Tests belegen die Regeln für das Prüfungsamt aus der Konfiguration (Req. 6.2): für Benutzer ohne
  Rolle und mit jeder der drei Rollen. Auch eine inaktive Person bekommt die Rolle nicht.
- Tests belegen ADR 10: Wird einem angemeldeten Benutzer die Rolle entzogen, endet seine Sitzung bei
  der nächsten Anfrage. Wechselt seine Rolle vom Prüfungsamt zum Prüfer, bleibt er angemeldet und
  hat nur noch die Rechte als Prüfer.
- Weicht die Matrikelnummer im Benutzerverzeichnis von der in der Sitzung ab, endet die Sitzung.
- Sitzungen enden nach 30 Minuten ohne Aktivität und spätestens nach 8 Stunden. Vorher erscheint ein
  Hinweis, bei Inaktivität mit einem Knopf zum Verlängern.
- Formulare ohne gültiges CSRF-Token werden abgelehnt. Cookies sind `SameSite`, `Secure` und
  `HttpOnly`.
- Die Ausnahme ist das Login-Formular, denn ein Token bräuchte Daten auf dem Server vor dem Login
  (Arch. 8.4). Es wird stattdessen an seiner Herkunft geprüft und mit dem Status 403 abgelehnt,
  wenn `Sec-Fetch-Site` vorhanden und weder `same-origin` noch `none` ist, oder wenn `Origin`
  vorhanden ist und nicht zu `Host` passt. Fehlen beide, wird es angenommen: Browser senden mit
  einem Formular mindestens einen davon, Werkzeuge wie curl keinen.
- Eine Anfrage ohne Login legt auf dem Server nichts an. Ein Test belegt für jede Adresse der
  Anwendung und jede HTTP-Methode, dass sie kein Cookie setzt und der Server danach keine
  Sitzungsdaten hält.
- Nach dem Login öffnet sich die Seite, die jemand ohne Login aufgerufen hat. Sie steht als
  Parameter `ziel` in der Adresse der Login-Seite. Verwendet wird nur ein Pfad von sigma mit
  höchstens 500 Zeichen, sonst öffnet sich die Startseite. Tests belegen das auch für `//host` und
  `/\host`.
- Die Content Security Policy entspricht ADR 3. Namen mit HTML werden als Text angezeigt. Dasselbe
  wird später für Dateiinhalte (U8) und Begründungen (U15) geprüft.
- Die Rechtetabelle (Req. 2.2) ist wie in ADR 10 umgesetzt.

### U5 Events speichern und lesen

Als Prüfungsamt möchte ich, dass jede Änderung unveränderlich festgehalten wird, damit Noten
revisionssicher sind. Arch. 5.2.2, 5.2.4, 6.1, 8.1 bis 8.3 · ADR 5, ADR 6, ADR 7, ADR 13 ·
Braucht: U3

- Events enthalten die Angaben aus Arch. 5.2.2.
- Tests belegen ADR 7: Zwei gleichzeitige Änderungen desselben Prüfungsblocks laufen nacheinander,
  und die Datenbank weist ein zweites Event mit gleichem Prüfungsblock und gleicher Nummer zurück.
- Der Test aus ADR 13 zu den Rechten auf `pruefungsblock_events` besteht.
- Schlägt das Aktualisieren der abgeleiteten Tabellen fehl, wird auch kein Event gespeichert.
- Ein Test belegt den Umgang mit unbekannten und ungültigen Events (Arch. 8.3).
- Das Repository listet alle Eventtypen und ihre Versionen. Kommt etwas hinzu, verlangt ein Test den
  Eintrag in den Notizen zum Release aus ADR 15.

### U6 Prüfungsblock anlegen

Als Prüfungsamt möchte ich einen einzelnen Prüfungsblock anlegen, damit Prüfer Bewertungen
hochladen können. Req. 4.1, 4.2 · Arch. 5.2.1 bis 5.2.3, 8.5, 8.7 · ADR 5, ADR 6 · Braucht: U4, U5

- Eingegeben werden alle Informationen aus Req. 4.1.
- Eine ID gibt niemand ein. sigma erzeugt sie (ADR 6), und sie steht in der Adresse der Seite des
  Prüfungsblocks. Eine ungültige, eine unbekannte und eine fremde ID liefern dieselbe Antwort
  (Arch. 8.5).
- **Datum:** jedes gültige Datum mit vierstelligem Jahr, auch außerhalb der Semester, die die
  Listen anbieten (Req. 4.5). Ein Semester gibt niemand ein, es folgt aus dem Datum (Req. 4.1).
- **Beginn:** eine Uhrzeit aus Stunde und Minute, zum Beispiel 08:00.
- **Namen:** ein Textfeld mit einem Namen pro Zeile. Leerzeichen am Rand und leere Zeilen zählen
  nicht, ein doppelter Name zählt einmal, die Reihenfolge bleibt. Nötig ist mindestens ein Name,
  erlaubt sind höchstens 20. Ein Name hat höchstens 200 Zeichen und keine unsichtbaren.
- Prüfer werden über eine Suche nach Name oder Kennung gewählt. Unbekannte Personen und solche ohne
  Rolle Prüfer werden abgelehnt, auch bei verändertem Formular.
- Die Studiengänge aus der festen Liste werden wie die Prüfer über eine Suche nach Name oder ID
  gewählt. Andere werden abgelehnt, auch bei verändertem Formular.
- Die Liste ist eine CSV-Datei im Repository mit den Spalten `id` und `name`, in UTF-8 mit
  Semikolon. Eine ID endet nie mit einer Ziffer, damit das Fachsemester erkennbar ist (U3). Eine
  ungültige Liste verhindert den Start.
- Sie enthält die Studiengänge aus dem Prüfungsplan und aus § 1 der Studien- und Prüfungsordnungen,
  sortiert nach Namen. Die ID ist das Kürzel aus dem Prüfungsplan ohne das Fachsemester. Ein
  Bachelor endet auf -B, ein Master auf -M, zum Beispiel AI-B und WIN-M. Nur DEN, MI und mgp stehen
  dort ohne Endung. Auch am Namen ist zu erkennen, ob ein Master gemeint ist.
- Fehlt ein gespeicherter Studiengang später in der Liste, zeigt der Prüfungsblock nur seine ID.
- Prüfer und Studiengänge dürfen fehlen, alle anderen Angaben sind Pflicht. Die Seite des
  Prüfungsblocks sagt deutlich, wenn kein Prüfer zugeordnet ist.
- Die Seite des Prüfungsblocks zeigt alle Namen als Überschrift, getrennt durch Kommas.
- **Schon vorhanden:** Gibt es den Prüfungsblock schon (Req. 4.1), wird die Eingabe abgelehnt, und
  die Meldung verweist auf den vorhandenen. Geprüft wird in den abgeleiteten Tabellen (ADR 5).
  Tests belegen:
  - Dieselben Namen in anderer Reihenfolge gelten als gleich.
  - Andere, mehr, weniger oder keine Prüfer ändern daran nichts: Die Eingabe wird abgelehnt.
  - Ein anderes Datum, ein anderer Beginn und mehr, weniger oder andere Namen ergeben einen neuen
    Prüfungsblock. Auch ein Name in anderer Groß- und Kleinschreibung ist ein anderer Name.
- Eine Suche zeigt höchstens 20 Treffer und weist darauf hin, wenn es mehr gibt. Jedes Wort muss
  vorkommen, Groß- und Kleinschreibung zählen nicht. Die Suche nach Studiengängen findet auch andere
  Schreibweisen des Namens, zum Beispiel "Kuenstliche" für "Künstliche". Ihr Suchbegriff hat
  höchstens 200 Zeichen.
- Die Eingabetaste in einem Suchfeld sucht im Abschnitt dieses Feldes, die Seite geht dort weiter.
  Ohne JavaScript sucht sie mit beiden Feldern, und die Seite geht bei den Prüfern weiter. In einem
  anderen einzeiligen Feld sucht sie ebenso, sie legt also nie einen Prüfungsblock an.
- Alle Fehler stehen gleichzeitig da, die Eingaben bleiben erhalten.
- Der neue Prüfungsblock hat den Zustand *ohne Bewertungen*.
- Zu den Testdaten (U3) gehören zehn Prüfungsblöcke, mindestens einer für jeden Prüfer und
  mindestens einer mit mehreren Namen. Sie entstehen nach denselben Regeln wie über das Formular.

### U7 Prüfer sieht seine Prüfungsblöcke

Als Prüfer möchte ich meine Prüfungsblöcke mit ihrem Zustand sehen, damit ich weiß, was noch fehlt.
Req. 4.1, 4.2, 4.5 · Arch. 5.2.1, 8.5 · ADR 5, ADR 10 · Braucht: U6

**Vorher: U6 auf den Stand von Req. 4.1 bringen**

U6 ist nach dem früheren Modell gebaut: Das Semester wird eingegeben und gespeichert, und "Schon
vorhanden" richtet sich nach den Prüfern statt nach den Namen. Bevor die Liste entsteht, folgt der
Code dem, was Req. 4.1 und U6 jetzt beschreiben.

- Stammdaten, Eventformate, Tabellen, Formular, Seite des Prüfungsblocks und Testdaten haben kein
  Semester mehr. Die Eventformate mit Stammdaten und ihre Beispieldateien ändern sich an Ort und
  Stelle ([Definition of Done](../CONTRIBUTING.md#definition-of-done)).
- Die Kriterien von U6 zum Datum und zu "Schon vorhanden" sind erfüllt. Ihre Tests ersetzen die
  bisherigen.
- Tests belegen die Grenzen der Semester (Req. 4.1): den ersten und den letzten Tag, auch den
  29. Februar.

**Liste**

- Liste, Auswahl des Semesters und Zugriff über den Link verhalten sich wie in Req. 4.5.
- Die Liste steht unter `/pruefungsbloecke`, die Startseite verweist darauf.
- Das Prüfungsamt sieht dort alle Prüfungsblöcke des gewählten Semesters, U19 und U20 bauen
  darauf auf. Filter, Suche und die Auswahl "alle Semester" folgen mit U14. Bis dahin steht ein
  Prüfungsblock mit einem Datum außerhalb der drei Semester in keiner Liste und ist nur über seine
  Adresse erreichbar.
- Tests belegen für jede Aktion, dass ein fremder und ein nicht vorhandener Prüfungsblock dieselbe
  Antwort liefern (Arch. 8.5).
- Zu den Testdaten kommen vier Prüfungsblöcke: zwei im Sommersemester 2026, einer im
  Sommersemester 2027 und einer im Wintersemester 2025/26, das die Listen nicht anbieten.
- Das Semester steht als Parameter `semester` in der Adresse. Jeder andere Wert als die drei
  Semester zeigt das aktuelle.
- Jede Zeile zeigt Datum, Beginn, alle Namen, die Prüfer und den Zustand. Die Namen führen zur
  Seite des Prüfungsblocks. Sortiert ist nach Datum, Beginn und Namen.
- Die Seite eines Prüfungsblocks verweist auf die Liste seines Semesters, außerhalb der drei
  Semester auf die des aktuellen.
- Studenten bekommen dieselbe Antwort wie bei einer unbekannten Adresse.
- Listen lesen die abgeleiteten Tabellen über den Port `PruefungsblockQueries`. Welche
  Prüfungsblöcke eine Abfrage liefern darf, regelt ADR 10. U11 ergänzt, was Studenten sehen.
- Bei 320 Pixeln Breite braucht die Seite kein waagrechtes Scrollen. Eine breitere Tabelle
  scrollt in ihrem eigenen Bereich, der mit der Tastatur erreichbar ist.

### U19 Prüfungsblock ändern und entfernen

Als Prüfungsamt möchte ich falsche Angaben im Katalog korrigieren. Req. 3, 4.1 · Arch. 5.2.3, 8.2,
8.5 · ADR 5, ADR 6, ADR 7 · Braucht: U7

- Tests belegen die Regeln aus Req. 4.1 zum Bearbeiten und Entfernen. Was von Bewertungen abhängt,
  belegen hier nur Tests von `decide`, den ganzen Ablauf testen U9, U32 und U15.
- Tests belegen ADR 7 für zwei gleichzeitige Änderungen.
- Für die Eingabe gelten die Regeln aus U6, auch für das Datum.
- **Gesperrt** sind Datum, Beginn, Namen und Art der Bewertung, solange Bewertungen vorhanden sind
  (Req. 4.1). Das Formular lässt sie dann nicht ändern, und eine Anfrage, die es trotzdem tut,
  wird abgelehnt.
- **Schon vorhanden:** Ändern sich Datum, Beginn oder Namen, wird die Eingabe wie beim Anlegen
  abgelehnt, wenn es den Prüfungsblock dann schon gäbe (Req. 4.1, U6). Bei jeder anderen Änderung
  wird das nicht geprüft, damit sich auch einer von zwei gleichen (ADR 5) noch ändern lässt.
- **Nicht mehr gültige Angaben:** Auch ein schon zugeordneter Prüfer braucht die Rolle Prüfer. Hat
  er sie verloren, lässt sich erst speichern, wenn er abgewählt ist. Ein gespeicherter Studiengang,
  der in der Liste fehlt, entfällt beim Speichern. Das Formular kündigt das an.
- Eine neue Zuordnung gibt einem Prüfer sofort Zugriff, eine entfernte entzieht ihn sofort.
- Entfernen wird auf einer eigenen Seite bestätigt.
- Ein entfernter Prüfungsblock bleibt entfernt (ADR 6). Ein vorher geöffnetes Formular zum Ändern
  oder Entfernen wird abgelehnt, auch wenn inzwischen ein neuer mit denselben Angaben angelegt
  wurde.
- Eine Funktion in `application` macht aus der Eingabe Stammdaten oder Fehler, für U6, U19 und
  U20. Sie steht außerhalb der Typen, mit denen Events gelesen werden. Sonst ließe sich eine Grenze
  nie mehr senken (ADR 5).
- Die Seite eines Prüfungsblocks verweist das Prüfungsamt auf `/pruefungsblock/{id}/aendern` und
  `/pruefungsblock/{id}/entfernen`. Alle anderen bekommen dort dieselbe Antwort wie bei einem
  Prüfungsblock, den es nicht gibt (Arch. 8.5), ebenso jeder bei einem entfernten.
- Das Formular ersetzt die gespeicherten Stammdaten durch die Eingabe. Speichern ohne Änderung
  erzeugt kein Event, die Seite sagt das.
- Gesperrte Angaben zeigt das Formular als Text. Dieselben Namen in anderer Reihenfolge gelten dann
  als Änderung. Ohne Sperre wird eine andere Reihenfolge gespeichert und nicht als "schon
  vorhanden" geprüft.
- Hat sich der Prüfungsblock seit dem Öffnen des Formulars geändert, wird nichts gespeichert. Die
  Seite zeigt den aktuellen Stand, die Eingaben bleiben erhalten (ADR 7). Sind inzwischen
  Bewertungen hinzugekommen, bleiben nur die Eingaben zu Prüfern und Studiengängen.
- Nach dem Entfernen erscheint die Liste der Prüfungsblöcke (U7) mit einem Hinweis. Hatte der
  Prüfungsblock je Bewertungen, sagt die Seite zum Entfernen, warum er bleibt. Hat er sich seit der
  Anzeige geändert, wird nichts entfernt, und die Seite zeigt den neuen Stand (ADR 7).
- Die Begründung ist "Prüfungsblock geändert" oder "Prüfungsblock entfernt" (Req. 3).

### U20 Liste von Prüfungsblöcken importieren

Als Prüfungsamt möchte ich eine Liste von Prüfungsblöcken als Excel-Datei einlesen, damit ich nicht
jeden Prüfungsblock von Hand anlegen und ändern muss. Req. 3, 4.1 · Arch. 5.2.6, 6.2, 8.6 · ADR 5,
ADR 6, ADR 7, ADR 11, ADR 16 · Braucht: U7, U19

Die Liste schreibt das Prüfungsamt selbst, oder sie entsteht aus dem Prüfungsplan der Hochschule
(U30). Danach pflegt das Prüfungsamt sie weiter: Ein Import ändert die Prüfungsblöcke, die die
Liste mit ihrer ID nennt.

**Format der Datei**

- Gelesen wird das erste Tabellenblatt einer `.xlsx`-Datei mit höchstens 5 MB. Die Überschriften
  stehen in der ersten Zeile: ID, Datum, Beginn, Namen, Prüfer*innen, Art und Studiengänge. Die
  Reihenfolge der Spalten ist frei. Weitere Spalten und leere Zeilen werden übergangen. Jede andere
  Zeile ist ein Prüfungsblock, erlaubt sind höchstens 2000.
- Was eine `.xlsx`-Datei ist, entscheidet ihr Inhalt und nicht ihr Name. Eine Datei mit
  aktivierten Makros (`.xlsm`) ist keine. Zeilen und Zellen stehen in der Datei von oben nach unten
  und von links nach rechts, wie Excel und LibreOffice sie schreiben, sonst ist sie nicht lesbar
  (ADR 16). Welche Zeichen die Texte enthalten, spielt keine Rolle: Auch eine Datei voller `&`,
  `<` und Anführungszeichen wird gelesen.
- Eine Zelle mit einer Formel liefert den zuletzt berechneten Wert. Excel speichert ihn immer,
  ein Programm, das eine Datei schreibt, nicht unbedingt. Fehlt er in einer der sieben Spalten,
  ist die Datei ein Fehler: Sonst würde aus der Zelle eine 0 oder eine leere Zelle, also zum
  Beispiel der Beginn 00:00. Ein berechneter Wert 0 und ein berechneter leerer Text zählen.
  Das gilt auch für jede Zelle im Bereich einer Matrixformel: Die Formel steht nur in der ersten
  Zelle des Bereichs, einen Wert braucht jede, auch wenn die Datei für sie keine Zelle enthält.
- Überschriften und die Art der Bewertung werden ohne Rücksicht auf Groß- und Kleinschreibung
  und ohne Leerzeichen am Rand gelesen. Die ID darf in Großbuchstaben stehen. Als Text hat
  das Datum die Form `26.01.2027` oder `26.1.2027`, der Beginn die Form `08:00` oder `8:00`.
  Ein Beginn mit Sekunden wird abgelehnt.
- Alle gelesenen Zellen enthalten zusammen höchstens 1 Million Zeichen. Gelesen werden alle
  Zellen der ersten Zeile und in jeder weiteren Zeile die Zellen der sieben Spalten, auch wenn die
  Zeile sich als leer herausstellt. Leerzeichen am Rand zählen mit. Eine Liste, deren Vorschau
  nicht in das Formular zur Bestätigung passt, wird schon beim Hochladen als Fehler gemeldet.
- Spalte `ID`: die ID des Prüfungsblocks, eine UUID (ADR 6). Bei einem vorhandenen steht sie in der
  Adresse seiner Seite (U6). Die Zelle darf leer sein.
- Spalte `Datum`: eine Datumszelle oder Text wie `26.01.2027`. Eine Uhrzeit in der Zelle zählt
  nicht.
- Spalte `Beginn`: eine Zeitzelle oder Text wie `08:00`.
- Spalte `Namen`: getrennt durch senkrechte Striche, zum Beispiel `Datenbanksysteme 1|Datenbanken`.
- Spalte `Prüfer*innen`: Kennungen, getrennt durch Kommas. Die Zelle darf leer sein.
- Spalte `Art`: `benotet` oder `unbenotet`.
- Spalte `Studiengänge`: IDs aus der Liste der Studiengänge (U6), getrennt durch Kommas. Die Zelle
  darf leer sein.
- Für präparierte Dateien gilt das Kriterium aus U8: Zip-Bomben, Makros und externe Verweise
  richten keinen Schaden an, und der Aufwand für das Lesen hängt nur von der Größe der Datei ab.
  Entpackt hat die Datei höchstens 4 MB. Diese Story liest als erste eine Excel-Datei und bringt
  die Tests dafür mit. Für den Aufwand lesen sie jede dieser Dateien in höchstens 30 Sekunden.
  Bis auf die letzte hat jede gepackt weniger als 100 KB:
  - 5000 Spaltenbereiche, die sich überlappen
  - eine Arbeitsmappe, die dasselbe Tabellenblatt 50.000-mal nennt, mit 500.000 leeren Zellen
  - eine volle erste Zeile, deren weitere Zellen alle auf denselben Text mit 2,4 Millionen
    Zeichen zeigen
  - 11.000 Zeilen, deren Zellen alle auf denselben Text aus 2 Millionen Leerzeichen zeigen
  - eine Überschrift aus einem Buchstaben mit 900.000 Akzenten
  - 84.000 Matrixformeln, deren Bereiche fast das ganze Tabellenblatt füllen
  - XML, das 200.000 Ebenen tief verschachtelt ist
  - Teile mit so vielen Einträgen, wie in 4 MB passen, und 4002 Zellen mit je eigenem Zahlenformat
- Zwei Beispieldateien entstehen mit dieser Story: eine erste Liste und eine geänderte Fassung
  davon. Sie nennen nur Personen der Testdaten (U3). Ein Test vergleicht beide mit ihrer Quelle im
  Testcode.

**Zuordnung der Zeilen**

- Welchen Prüfungsblock eine Zeile meint, entscheidet allein ihre ID. Datum, Beginn und Namen
  lassen sich deshalb über die Liste ändern.
- **Erstellt** wird ein Prüfungsblock, wenn die Zeile keine ID hat oder eine, die es noch nicht
  gibt. Er bekommt die ID der Zeile. Fehlt sie, erzeugt sigma eine wie beim Anlegen von Hand.
- **Geändert** wird der Prüfungsblock mit der ID der Zeile, wenn sie von ihm abweicht. Die Zeile
  ersetzt alle seine Angaben. Eine leere Zelle entfernt alle Prüfer oder alle Studiengänge.
- **Unverändert** bleibt der Prüfungsblock mit der ID der Zeile, wenn sie nicht von ihm abweicht.
- Für eine Zeile gelten dieselben Regeln wie für die Eingabe im Formular: beim Erstellen die aus
  U6, beim Ändern die aus U19.
- **Abgelehnt** wird eine Zeile, die das Formular nicht annähme, zum Beispiel
  - mit einer unbekannten Kennung, einer Person ohne die Rolle Prüfer, einem unbekannten
    Studiengang oder einem ungültigen Datum,
  - mit einem anderen Datum, einem anderen Beginn, anderen Namen oder einer anderen Art der
    Bewertung, solange der Prüfungsblock Bewertungen hat (Req. 4.1),
  - mit Datum, Beginn und Namen, die es schon gibt (Req. 4.1, "Schon vorhanden"). Das gilt auch,
    wenn sie in einer früheren Zeile der Datei stehen.
- Abgelehnt wird auch eine Zeile, deren ID keine UUID ist, zu einem entfernten Prüfungsblock gehört
  (ADR 6) oder schon in einer früheren Zeile der Datei steht.
- Die Zeilen werden von oben nach unten geprüft, jede gegen den Stand, den die früheren Zeilen
  hinterlassen. Eine abgelehnte Zeile hinterlässt nichts. Eine ID, die schon in einer früheren
  Zeile steht, wird auch dann abgelehnt, wenn die frühere Zeile abgelehnt wurde.
- Die Reihenfolge der Zeilen zählt deshalb, wie bei der Eingabe von Hand: Eine Zeile darf Datum,
  Beginn und Namen übernehmen, die eine frühere Zeile freigegeben hat. Gibt erst eine spätere
  Zeile sie frei, wird die Zeile abgelehnt, weil es ihren Prüfungsblock an dieser Stelle noch
  gibt. Zwei Zeilen, die Datum, Beginn und Namen zweier Prüfungsblöcke tauschen, werden deshalb
  beide abgelehnt.
- Ein Grund nennt den Wert, um den es geht: die unbekannte Kennung, die Person ohne die Rolle
  Prüfer, den unbekannten Studiengang oder die frühere Zeile. Gilt die Sperre durch Bewertungen
  und gibt es Datum, Beginn und Namen der Zeile schon, stehen beide Gründe da.
- An dem Prüfungsblock einer abgelehnten Zeile ändert sich nichts, auch nicht seine Prüfer. Die
  anderen Zeilen hält sie nicht auf.
- Ein Prüfungsblock, den die Liste nicht nennt, bleibt, wie er ist.

**Bestätigung und Import**

- Nach dem Hochladen ist nichts gespeichert. Eine Seite nennt die Zahlen: "5 Prüfungsblöcke werden
  neu erstellt. 2 bereits existierende werden geändert, 15 bleiben unverändert. 2 Zeilen aus der
  Datei werden abgelehnt." Unverändert bleiben alle bestehenden Prüfungsblöcke ohne die geänderten,
  auch die, die die Liste nicht nennt.
- Darunter steht eine Tabelle mit allen Zeilen der Liste, in der Reihenfolge der Datei. Jede Zeile
  hat ihre Nummer, die Angaben der Datei ohne die ID und eine Spalte Status. Der Status ist Text,
  nicht nur Farbe: "neu", "geändert", "unverändert" oder "abgelehnt", darunter alle Gründe. Von dem
  Text einer Zelle zeigt die Seite höchstens 200 Zeichen.
- Ab einer Fensterbreite von 1120 px braucht die Tabelle kein waagrechtes Scrollen, auch nicht bei
  überlangen Wörtern. In schmaleren Fenstern scrollt sie in ihrem Bereich (U7). Ab 640 px bleibt die
  Spalte Status dabei am rechten Rand sichtbar.
- In der Statusspalte einer geänderten Zeile stehen das bisherige Datum, der Beginn und die Namen
  des Prüfungsblocks und alles, was sich ändert: die neuen Werte für Datum, Beginn, Namen und Art
  der Bewertung und die Prüfer und Studiengänge, die hinzukommen und die wegfallen. Jeder Prüfer
  steht mit Vorname, Nachname und Kennung da. Jeder Name steht für sich in einer eigenen Zeile,
  bisher wie neu: Ein Name darf jedes Zeichen enthalten, das Namen trennen könnte, auch ein Komma
  oder einen senkrechten Strich.
- Lässt sich die Datei nicht lesen, erscheint stattdessen ein Fehler. Das gilt für eine Datei, die
  keine `.xlsx`-Datei ist, für eine fehlende oder doppelte Spalte, für eine Formel ohne
  berechneten Wert, für eine Datei ohne Zeilen, für eine mit mehr als 2000 und für eine mit zu viel
  Text. Auch ohne Datei erscheint ein Fehler.
- Die Grenze von 5 MB gilt für die Datei, eine weitere für die ganze Anfrage. Die Datei bleibt im
  Arbeitsspeicher und wird nirgends gespeichert. Eine zu große Datei bekommt eine eigene Meldung.
- Erst die Bestätigung erstellt und ändert. Vorher entstehen weder Prüfungsblöcke noch Rechte. Gibt
  es nichts zu erstellen und nichts zu ändern, fehlt die Schaltfläche dafür.
- Bei der Bestätigung wird alles erneut geprüft (ADR 11). Kommt etwas anderes heraus als angezeigt,
  wird nichts gespeichert, und die Seite erscheint mit dem neuen Stand. Das gilt zum Beispiel, wenn
  inzwischen ein Prüfungsblock der Liste angelegt wurde oder ein Prüfer seine Rolle verloren hat.
  Verglichen wird jede Zeile und nicht nur die Zahlen: Das Formular enthält zu jeder Zeile, was die
  Seite dazu gezeigt hat.
- Verglichen werden Kennungen und IDs. Ein geänderter Name einer Person ist kein anderes
  Ergebnis.
- Kommt bei der Bestätigung etwas anderes heraus, nennt die Seite als mögliche Ursachen eine
  andere Änderung, einen anderen Import und einen doppelten Klick.
- Ein Import ist ein Änderungsvorgang: eine Transaktion, ein Zeitpunkt und eine ID des
  Änderungsvorgangs für alle Prüfungsblöcke, oder nichts. Die Begründung ist
  "Prüfungsblöcke importiert" (Req. 3).
- Ein unveränderter Prüfungsblock und eine abgelehnte Zeile erzeugen kein Event.
- Danach erscheint die Liste der Prüfungsblöcke (U7) mit denselben Zahlen: "Der Import ist
  gespeichert: 5 Prüfungsblöcke wurden neu erstellt. ..." Ein hinzugekommener Prüfer hat
  sofort Zugriff, ein weggefallener verliert ihn sofort, und der Prüfer einer abgelehnten Zeile
  bekommt keinen.
- Dieselbe Datei ein zweites Mal ändert nichts an dem, was der erste Import erstellt oder
  geändert hat: Zeilen mit ID bleiben unverändert, Zeilen ohne ID werden abgelehnt, weil es ihren
  Prüfungsblock schon gibt. Was inzwischen von Hand geändert wurde, setzt eine Zeile mit ID auf
  ihren Stand zurück. Die Seite zur Bestätigung zeigt das vorher.
- Eine Zeile, die der erste Import abgelehnt hat, wird beim zweiten Mal geprüft wie jede andere.
  Sie wird angenommen, wenn ihr Grund entfallen ist. Das kann der erste Import selbst bewirkt
  haben: Stand die Zeile über derjenigen, die Datum, Beginn und Namen freigibt, erstellt oder
  ändert erst der zweite Import ihren Prüfungsblock. Auch das zeigt die Seite zur Bestätigung
  vorher. Hat ein Import keine Zeile aus diesem Grund abgelehnt, ändert dieselbe Datei danach
  nichts mehr.
- Zwei gleichzeitige Importe legen keinen Prüfungsblock doppelt an, auch nicht nach einem doppelten
  Klick auf die Bestätigung. ADR 5 schließt eine Sperre bisher aus und beschreibt danach diese
  Ausnahme.
- Importe laufen nacheinander. Jeder sperrt die Prüfungsblöcke seiner Liste in aufsteigender
  Reihenfolge der IDs (ADR 5, ADR 7).
- Eine Liste mit 2000 Prüfungsblöcken lässt sich in einem Schritt bestätigen.
- Der Import steht unter `/pruefungsbloecke/importieren`. Alle außer dem Prüfungsamt bekommen dort
  dieselbe Antwort wie bei einer unbekannten Adresse.
- Die Startseite verweist das Prüfungsamt auf den Import.
- Arch. 6.2, ADR 11 und die beiden Absätze zum Import in Req. 4.1 beschreiben danach den neuen
  Stand: Importiert wird eine Liste und nicht mehr der Prüfungsplan, eine Zeile ersetzt die Angaben
  des Prüfungsblocks mit ihrer ID, und die Seite zeigt Zahlen, Änderungen und abgelehnte Zeilen
  statt aller Prüfungsblöcke.
- Tastatur und Screenreader sind geprüft, falls U26 schon abgeschlossen ist. *(von Hand)*

### U8 Excel-Datei mit Bewertungen prüfen

Als Prüfer möchte ich bei einer fehlerhaften Datei alle Fehler auf einmal sehen, damit ich sie in
einem Durchgang korrigieren kann. Req. 4.3, 4.4, 5 · Arch. 5.2.6, 6.2, 8.5, 8.6 · ADR 10, ADR 16 ·
Braucht: U7, U20

**Seite**

- Der Upload steht unter `/pruefungsblock/{id}/hochladen`, die Seite des Prüfungsblocks verweist
  darauf. Wer nicht hochladen darf, bekommt dieselbe Antwort wie bei einem Prüfungsblock, den es
  nicht gibt (Arch. 8.5). Bei einem abgeschlossenen Prüfungsblock fehlt das Formular, und eine
  Datei wird nicht gelesen (Req. 4.4).
- Diese Story prüft nur. Nach einer Datei ohne Fehler nennt die Seite die Anzahl der Bewertungen
  und sagt, dass nichts gespeichert wurde. Vorschau und Speichern folgen mit U9.
- Die Seite nennt die erlaubten Überschriften und die Bewertungen, die die Art der Bewertung des
  Prüfungsblocks erlaubt.

**Format der Datei**

- Gelesen wird das erste Tabellenblatt einer `.xlsx`-Datei. Zusätzliche Spalten werden nicht
  gespeichert.
- Was eine `.xlsx`-Datei ist, entscheidet ihr Inhalt und nicht ihr Name (U20). Eine alte
  Excel-Datei (`.xls`) und eine Datei mit Passwort bekommen je eine eigene Meldung.
- Die Überschriften stehen in der ersten Zeile. Erlaubt sind, ohne Rücksicht auf Groß- und
  Kleinschreibung:

  | Spalte         | Überschriften                          |
  |----------------|----------------------------------------|
  | Matrikelnummer | Matrikelnummer, Matrikelnr., Matr.-Nr. |
  | Vorname        | Vorname                                |
  | Nachname       | Nachname, Name                         |
  | Bewertung      | Bewertung, Note                        |

- Fehlt eine Spalte oder kommt sie doppelt vor (auch "Note" neben "Bewertung"), ist das ein Fehler
  mit Verweis auf die Vorlage.
- Akzeptiert werden:
  - Noten als Zahl (1.3, auch 2 für 2,0) oder Text ("1,3", "1.3"). Winzige Rechenfehler von Excel
    (1,2999999999999998) werden vorher entfernt
  - Matrikelnummern als Text oder ganze Zahl
  - jede Groß- und Kleinschreibung sowie "täuschung" statt "taeuschung"
  - Formeln, verwendet wird der in der Datei gespeicherte Wert
  - leere Zeilen, sie werden ignoriert
- Eine Zeile ist leer, wenn ihre vier Zellen leer sind. In jeder anderen Zeile ist jede leere der
  vier Zellen ein Fehler, auch Vorname und Nachname.
- Eine Zahl wird gelesen, wie Excel sie anzeigt, mit 15 Stellen. `1,30` als Text ist 1,3.
- Fehler sind:
  - eine Zelle im Format Datum (aus "1.3" wurde der 1. März), mit Hinweis auf die Ursache
  - eine Note mit weiteren Nachkommastellen (1,34), gerundet wird nicht
  - eine Matrikelnummer mit Nachkommastellen
  - eine Formel ohne gespeicherten Wert
  - `.xls` oder `.csv`, mit Hinweis auf das richtige Format
  - Dateien, die größer als 5 MB oder mit Passwort geschützt sind
- Eine Formel ohne gespeicherten Wert, ein Fehlerwert wie `#REF!` und eine Zelle im Format Datum
  sind Fehler ihrer Zeile, in jeder der vier Spalten.
- Als Format Datum zählt jedes Format für ein Datum oder eine Uhrzeit. Dazu gehören die Formate,
  die Excel für Chinesisch, Japanisch, Koreanisch und Thai mitbringt und die eine Datei nur mit
  ihrer Nummer nennt (27 bis 36, 50 bis 58 und 71 bis 81).
- Ein Format, das die Datei selbst festlegt, ist ein Format Datum, sobald einer seiner Abschnitte
  einen Buchstaben für einen Teil eines Datums oder einer Uhrzeit enthält. Das gilt auch für
  andere Kalender (`[$-411]ge.m.d`, `[$-404]e/m/d`, `B2d/mm/yyyy`), für Wochentage (`aaaa`) und für
  vergangene Zeit (`[h]`, `[mm]`, `[ss]`). Ein Format für Zahlen hat Buchstaben nur in `General`,
  im Exponenten (`0.00E+00`) und als `t` direkt vor thailändischen Ziffern (`t0.00`). Nicht als
  Buchstaben zählen Text in Anführungszeichen, das Zeichen nach `\`, `_` oder `*` und der Inhalt
  eckiger Klammern, also Farbe, Bedingung und Sprache.
- Eine Matrikelnummer hat in einer Datei höchstens 15 Ziffern, mehr behält Excel nicht.
- Ein Vorname oder Nachname hat höchstens 100 Zeichen und keine unsichtbaren. Ein längerer Name
  wird nicht vereinheitlicht.
- Alle gelesenen Zellen enthalten zusammen höchstens 1 Million Zeichen: die der ersten Zeile und
  die der vier Spalten in jeder weiteren Zeile.
- Jeder dieser Fälle ist durch einen Test mit einer Datei abgedeckt, auch zusätzliche Spalten und
  ein zweites Tabellenblatt.

**Was an den Zeilen geprüft wird**

- Tests belegen jeden Fehler aus Req. 4.3. Alle Fehler einer Datei stehen gleichzeitig da, mit
  Zeilennummer, außer sie betreffen die ganze Datei.
- Bei unbekannter Matrikelnummer nennt die Meldung den Ausweg: Zeile weglassen und hochladen,
  das Prüfungsamt ergänzt die Bewertung nach dem Abschluss, sobald die Person im
  Benutzerverzeichnis steht. Bleibt sonst keine Zeile übrig: warten, bis sie dort steht, dann
  hochladen.
- Der Ausweg steht einmal über den Fehlern. "Sonst keine Zeile übrig" heißt: Keine Zeile der Datei
  hat eine bekannte Matrikelnummer.
- Eine doppelte Matrikelnummer ist ein Fehler der späteren Zeile, der die frühere nennt.
- 2000 Bewertungen plus Kopfzeile sind erlaubt, 2001 nicht.
- Tests belegen für jede Art der Bewertung alle erlaubten Werte aus Req. 5 und dass andere Noten wie
  1,5 und Werte der falschen Art Fehler sind.
- Der Namensabgleich soll eine falsche Matrikelnummer erkennen, nicht jede andere Schreibweise.
  Meldet er zu viel, geht der echte Zahlendreher unter. Die Tests bilden alle Fälle nach.
  - Keine Abweichung: Groß- und Kleinschreibung, zusätzliche Leerzeichen, Bindestrich statt
    Leerzeichen, Umlaute und Akzente (Müller und Mueller, René und Rene), ein Umlaut ohne Punkte
    und Buchstaben wie ß und ł (Muller, Gross, Pawel), nur ein Teil der Vornamen, wenn mindestens
    einer übereinstimmt, ein abgekürzter Vorname (A. für Anna), vertauschter Vor- und Nachname
  - Abweichung: ein anderer Nachname, ganz andere Vornamen, ein Teil eines Doppelnamens (Schmidt
    und Schmidt-Schulz)
  - Der Nachname passt, wenn seine Buchstaben gleich sind. Leerzeichen, Bindestriche, Apostrophe
    und Punkte zählen nicht. Für die Vereinheitlichung sind ae, oe und ue dasselbe wie a, o und u,
    deshalb gelten auch Bauer und Baur als gleich.
  - Ein Teil der Vornamen ist eine Abkürzung, wenn er aus einem Buchstaben besteht oder ein Punkt
    auf ihn folgt. Er passt zu jedem Vornamen, der so beginnt. Die Vornamen passen auch, wenn ihre
    Buchstaben gleich sind (Karlheinz und Karl-Heinz).
  - Ein Name ohne Buchstaben passt zu keinem.
- Unter den Fehlern einer abgelehnten Datei stehen die Zeilen mit bekannter Matrikelnummer, deren
  Name abweicht, mit dem Namen aus der Datei und dem aus dem Benutzerverzeichnis. Sie sind
  Hinweise und keine Fehler. Die abweichenden Namen einer Datei ohne Fehler zeigt die Vorschau
  (U9).
- Ein Test enthält einen nicht mehr aktiven Studenten (Req. 6.2).
- Zip-Bomben, Makros und externe Verweise richten keinen Schaden an. Zeit und Speicher für das
  Lesen hängen nur von der Größe der Datei ab, nicht von ihrem Inhalt (ADR 16). Texte, auf die
  viele Zellen zeigen, zählen für jede gelesene Zelle.
- Eine leere Vorlage steht zum Herunterladen bereit. Ihre Notenspalte ist als Text formatiert.
  Ausgefüllt wird sie ohne Fehler angenommen. Sie steht unter `/assets/bewertungen-vorlage.xlsx`
  und gilt für beide Arten der Bewertung.
- Zwei Beispieldateien liegen in `test-data/bewertungen/4-beispiele`: eine ohne Fehler und eine
  mit Fehlern und einem abweichenden Namen. Sie nennen nur Personen der Testdaten (U3). Ein Test
  vergleicht die Vorlage und beide Beispieldateien mit ihrer Quelle im Testcode.

### U9 Vorschau bestätigen und Bewertungen speichern

Als Prüfer möchte ich vor dem Speichern sehen, was sich ändert, damit ich Verwechslungen bemerke.
Req. 3, 4.1, 4.3, 4.4 · Arch. 5.2.2, 5.2.3, 6.1, 6.2, 8.2, 8.5, 8.7 · ADR 6, ADR 7, ADR 10, ADR 11,
ADR 12 · Braucht: U8

- Die Vorschau zeigt Namen, Datum und Beginn des Prüfungsblocks, die Anzahl der Einträge, alle
  Bewertungen, neue, geänderte und wegfallende Einträge sowie abweichende Namen im Vergleich.
- Die Vorschau steht unter der Adresse des Uploads (U8) und ersetzt dort die Meldung für eine Datei
  ohne Fehler. Abweichende Namen, wegfallende und geänderte Bewertungen haben je eine eigene
  Tabelle, die geänderten mit altem und neuem Wert. Darunter stehen alle Bewertungen in der
  Reihenfolge der Datei, jede als neu, geändert oder unverändert.
- Abweichende Namen und wegfallende Einträge müssen getrennt bestätigt werden. Die eine Bestätigung
  ersetzt die andere nicht.
- Eine Bestätigung gilt für alle abweichenden Namen, eine zweite für alle wegfallenden Bewertungen.
  Fehlt eine, wird nichts gespeichert, und die Seite nennt jede fehlende.
- Abweichende Namen werden bei jedem Upload neu bestätigt und protokolliert, auch wenn derselbe Name
  schon früher bestätigt wurde (ADR 12).
- Vor der Bestätigung wird nichts gespeichert.
- Welche Events entstehen, regeln ADR 6 und ADR 12. Für gleiche Zeilen entsteht keines. Wird nur ein
  abweichender Name bestätigt, bleibt `letzte_event_nummer` der Bewertung unverändert.
- Alle Events eines Uploads sind ein Änderungsvorgang mit der Begründung "Bewertungen hochgeladen"
  (Req. 3).
- Gibt es nichts zu speichern, sagt die Seite das und hat keine Schaltfläche. Ein Upload, der nichts
  ändert, hinterlässt keine Spur, und kein Event nennt die hochgeladene Datei.
- Ein Test lädt eine Datei mit neuem, geändertem, wegfallendem und gleichem Eintrag hoch. Schlägt
  der letzte Schreibschritt fehl, bleibt alles unverändert.
- Auch ein geänderter Name im Benutzerverzeichnis führt zu einer neuen Vorschau (ADR 11).
- Das Formular enthält den angezeigten Namen jeder Person auf der Seite. Ändert sich einer im
  Benutzerverzeichnis, erscheint eine neue Vorschau, auch wenn er noch zur Datei passt.
- Jede Änderung am Prüfungsblock seit der Vorschau führt zu einer neuen, auch eine andere Zuordnung
  der Prüfer und ein doppelter Klick auf die Bestätigung (ADR 7).
- Tests belegen, dass beim Bestätigen erneut geprüft wird: mit einer leeren Liste, doppelten und
  unbekannten Matrikelnummern, unzulässigen Bewertungen und einem falschen Prüfungsblock im
  Formular.
- Für die Zeilen im Formular gelten dieselben Regeln wie für die Datei (U8), auch die Höchstlänge
  der Namen und die Regel für unsichtbare Zeichen. Erst danach gelangt ein Name in ein Event.
- Wie lange die Prüfung eines Formulars dauert, hängt nur von seiner Größe ab. Ein Test belegt das
  mit Tausenden von Matrikelnummern, die denselben Hashwert haben.
- Doppelte Matrikelnummern werden gesucht, bevor aus den Zeilen eine `Map` entsteht, beim Lesen der
  Datei und des Formulars. Sonst ginge eine Zeile unbemerkt verloren.
- Das Formular enthält zu jeder Abweichung die Matrikelnummer und den angezeigten Namen aus dem
  Benutzerverzeichnis. Nur wenn beides noch stimmt, gilt sie als bestätigt. `decide` vergleicht die
  Namen selbst und lehnt unbestätigte Abweichungen ab.
- Verliert der Prüfer nach der Vorschau die Zuordnung, sieht er beim Bestätigen keine Daten mehr.
  Wurde der Prüfungsblock inzwischen abgeschlossen, wird abgelehnt.
- Tests belegen die Folgen aus ADR 11 für zwei Tabs und für 2000 Zeilen.
- Nach dem Speichern erscheinen alle Bewertungen des Prüfungsblocks.
- Die Seite des Prüfungsblocks zeigt alle Bewertungen mit Name und Matrikelnummer, sortiert nach
  Nachname. Wer im Benutzerverzeichnis fehlt, steht dort nur mit der Matrikelnummer.
- Die Seite zum Hochladen sagt, dass eine Datei alle bisherigen Bewertungen ersetzt, und nennt ihre
  Anzahl.
- Ab jetzt sind Datum, Beginn, Namen und Art der Bewertung gesperrt, und der Prüfungsblock lässt
  sich nicht mehr entfernen (Req. 4.1).
- Eine dritte Beispieldatei zeigt nach der ersten aus U8 geänderte, wegfallende und unveränderte
  Bewertungen und einen abweichenden Namen.

### U32 Alle Bewertungen eines Prüfungsblocks löschen

Als Prüfer möchte ich alle Bewertungen eines Prüfungsblocks auf einmal löschen, damit ich einen
Upload zum falschen Prüfungsblock zurücknehmen kann und das Prüfungsamt danach auch Datum, Beginn,
Namen und Art der Bewertung korrigieren kann. Req. 2.2, 3, 4.1, 4.3, 4.4 · Arch. 5.2.3, 6.1, 8.2,
8.5, 8.7 · ADR 6, ADR 7, ADR 10 · Braucht: U9

- Tests belegen die Regel aus Req. 4.3, für Prüfer und Prüfungsamt: Löschen geht nur mit mindestens
  einer Bewertung und nur, solange der Prüfungsblock nicht abgeschlossen ist. Den abgeschlossenen
  belegen hier nur Tests von `decide`, den ganzen Ablauf testet U10.
- Das Löschen wird auf einer eigenen Seite bestätigt, die die Anzahl der Bewertungen nennt.
- Die Bestätigung steht unter `/pruefungsblock/{id}/bewertungen-loeschen`. Die Seite des
  Prüfungsblocks verweist darauf, solange er Bewertungen hat und nicht abgeschlossen ist. Wer nicht
  löschen darf, bekommt dieselbe Antwort wie bei einem Prüfungsblock, den es nicht gibt (Arch. 8.5).
- Die Seite zeigt Namen, Datum, Beginn und Art der Bewertung und die Anzahl, aber nicht die
  einzelnen Bewertungen. Sie sagt, dass sich das Löschen nicht rückgängig machen lässt und dass die
  gelöschten Bewertungen protokolliert bleiben.
- Hat der Prüfungsblock keine Bewertungen oder ist er abgeschlossen, sagt die Seite das und hat
  keine Schaltfläche.
- Es entsteht ein `BewertungGeloescht` pro Bewertung, alle in einem Änderungsvorgang (ADR 6). Die
  Begründung ist "Alle Bewertungen gelöscht" (Req. 3).
- Danach ist der Prüfungsblock *ohne Bewertungen*, und die Neuberechnung aus den Events ergibt
  denselben Stand.
- Nach dem Löschen erscheint die Seite des Prüfungsblocks und nennt einmal die Anzahl der gelöschten
  Bewertungen.
- Hat sich der Prüfungsblock seit der Anzeige geändert, zum Beispiel durch einen neuen Upload, wird
  nichts gelöscht, und die Seite zeigt den neuen Stand (ADR 7).
- Jede Änderung am Prüfungsblock seit der Anzeige verhindert das Löschen, auch eine andere Zuordnung
  der Prüfer und ein doppelter Klick auf die Schaltfläche (ADR 7).
- Eine Vorschau (U9), die vor dem Löschen geöffnet wurde, lässt sich danach nicht speichern. Es
  erscheint eine neue.
- Verliert der Prüfer nach der Anzeige die Zuordnung, sieht er beim Bestätigen keine Daten mehr,
  und nichts wird gelöscht.
- Ein Test spielt den Ablauf durch, für den die Story da ist: hochladen, alle Bewertungen löschen,
  Datum und Namen ändern (U19), neu hochladen. Entfernen lässt sich der Prüfungsblock nach dem
  Löschen trotzdem nicht (Req. 4.1).

### U10 Prüfungsblock abschließen

Als Prüfer möchte ich einen Prüfungsblock abschließen, damit Studenten ihre Noten sehen. Req. 2.2,
3, 4.4, 4.5 · Arch. 5.2.3, 6.1, 8.2, 8.5, 8.7 · ADR 7, ADR 10 · Braucht: U9, U32

- Tests belegen alle Regeln aus Req. 4.4, für Prüfer und Prüfungsamt. Dazu gehört, dass nach dem
  Abschluss niemand mehr alle Bewertungen auf einmal löschen kann (U32).
- Dass Studenten ihre Bewertungen erst nach dem Abschluss sehen, belegt U11.
- Der Abschluss wird auf einer eigenen Seite bestätigt, unter `/pruefungsblock/{id}/abschliessen`.
  Die Seite des Prüfungsblocks verweist darauf, solange er Bewertungen hat und nicht abgeschlossen
  ist. Wer nicht abschließen darf, bekommt dieselbe Antwort wie bei einem Prüfungsblock, den es
  nicht gibt (Arch. 8.5).
- Die Seite zeigt alle Stammdaten, die Anzahl und alle Bewertungen. So bestätigt niemand einen
  Stand, den er nicht gesehen hat. Sie sagt, was der Abschluss bewirkt und dass danach nur noch das
  Prüfungsamt korrigiert.
- Hat der Prüfungsblock keine Bewertungen oder ist er schon abgeschlossen, sagt die Seite das und
  hat keine Schaltfläche.
- Es entsteht ein `PruefungsblockAbgeschlossen` mit der Anzahl der Bewertungen. Die Begründung ist
  "Prüfungsblock abgeschlossen" (Req. 3).
- Der Abschluss wird auch abgelehnt, wenn sich seit der Anzeige nur die Stammdaten geändert haben
  (ADR 7).
- Jede Änderung am Prüfungsblock seit der Anzeige verhindert den Abschluss, und die Seite zeigt den
  neuen Stand (ADR 7). Nach einem doppelten Klick auf die Schaltfläche sagt sie, dass der
  Prüfungsblock inzwischen abgeschlossen ist. Ein geänderter Name im Benutzerverzeichnis zählt
  nicht.
- Verliert der Prüfer nach der Anzeige die Zuordnung, sieht er beim Bestätigen keine Daten mehr, und
  der Prüfungsblock bleibt offen.
- Die Seite des Prüfungsblocks sagt vor dem Abschluss, dass Studenten die Bewertungen erst danach
  sehen, und nach dem Abschluss, dass nur noch das Prüfungsamt korrigiert.
- Das Datum spielt keine Rolle: Auch ein Prüfungsblock mit einem Datum in der Zukunft lässt sich
  abschließen.
- Upload und Abschluss gelingen über den Link auch bei einem Prüfungsblock außerhalb der drei
  Semester (Req. 4.5).

### U11 Student sieht seine Noten

Als Student möchte ich meine Noten sehen, sobald ein Prüfungsblock abgeschlossen ist. Req. 2.2,
4.1, 4.4, 5, 6.2 · Arch. 8.5, 8.7 · ADR 5, ADR 10 · Braucht: U10

- Zwei Studenten desselben Prüfungsblocks sehen vor dem Abschluss nichts, danach jeder genau die
  eigene Note.
- Eine Matrikelnummer in der Anfrage hat keine Wirkung (Arch. 8.5).
- Gelöschte Bewertungen erscheinen nicht.
- Ein Test enthält einen nicht mehr aktiven Studenten (Req. 6.2).
- Ein UI-Test spielt den ganzen Ablauf durch: anlegen, hochladen, abschließen, Note ansehen.
- Die Noten stehen unter `/noten` mit der Überschrift "Meine Noten". Die Startseite verweist
  Studenten darauf. Alle anderen bekommen dort dieselbe Antwort wie bei einer unbekannten
  Adresse (Arch. 8.5).
- Die Seite zeigt alle Noten auf einmal, ohne Auswahl: eine Tabelle pro Semester, das neueste
  zuerst, darin sortiert nach Datum, Beginn und Namen.
- Jede Zeile zeigt alle Namen des Prüfungsblocks (Req. 4.1), darunter das Datum, und die
  Bewertung in der Schreibweise aus Req. 5. Mehr erfahren Studenten über den Prüfungsblock
  nicht.
- Gibt es noch keine Note, sagt die Seite das. Der Text verrät nicht, ob schon eine Bewertung
  eingetragen, aber noch nicht abgeschlossen ist.
- Eine Abfrage der eigenen Bewertungen verlangt als Parameter, wessen Bewertungen sie liefern
  darf. Nur die Stelle mit den Rechten erzeugt ihn (ADR 10).
- Auch ein ungewöhnliches Datum, zum Beispiel im Januar des Jahres 1000, stört die Seite nicht.
- Bei 320 Pixeln Breite braucht die Seite kein waagrechtes Scrollen, auch nicht innerhalb der
  Tabelle.

### U33 Modernes und seriöses Design

Als Benutzer möchte ich eine übersichtliche und seriöse Oberfläche, damit ich mich schnell
zurechtfinde und dem System vertraue. Req. 2.2, 3, 4.2 · Arch. 8.6 bis 8.8 · ADR 3, ADR 10 ·
Braucht: U11

Die Story ändert Aussehen, Navigation und Aufbau aller Seiten, die es bis dahin gibt. Regeln,
Rechte, Events und die Texte der Meldungen bleiben, wie sie sind.

**Aussehen**

- Grundlage ist Pico CSS 2, als unveränderte Datei mit ihrer Lizenz im Repository. sigma liefert sie
  selbst aus. Alle eigenen Regeln stehen in `sigma.css`.
- Es gibt eine Akzentfarbe, ein dunkles Blau (`#1d4e89`). Dazu kommen nur Rot für Fehler und
  Löschen, Gelb für Warnungen und das Testsystem, Grün für Erfolg und Grautöne. Jede Farbe steht
  einmal als Variable am Anfang von `sigma.css`. Nur SVG-Dateien nennen ihre Farben selbst, weil sie
  keine Variablen lesen können.
- Links steht eine dunkelblaue Leiste, oben mit Logo und Navigation, unten mit Name, Rolle und
  Abmelden. Sie bleibt beim Scrollen stehen. Auf schmalen Bildschirmen steht sie über dem Inhalt und
  scrollt mit.
- Der Inhalt steht in weißen Kästen auf hellgrauem Grund und nutzt die Breite für die Tabellen.
- Verwendet werden die Schriften des Betriebssystems. Eine Schriftdatei gibt es nicht.
- Die Seiten sind immer hell. Ein Test belegt das für einen Browser, der dunkle Seiten bevorzugt,
  denn Pico schaltet sonst von selbst um.
- **Logo:** der Schriftzug "sigma" in einer serifenlosen Schrift. Der Punkt auf dem i trägt die
  Akzentfarbe, in der Leiste aufgehellt. Die Buchstaben sind Umrisse in einem SVG und sehen deshalb
  überall gleich aus. Das Logo steht in der Leiste und auf der Seite zur Anmeldung, ein weißes "s"
  auf blauem Grund ist das Symbol im Browser-Tab. Screenreader lesen "sigma".
- Das Testsystem ist auf jeder Seite an einem gelben Streifen mit dem Wort TESTSYSTEM zu erkennen.
- Der Zustand eines Prüfungsblocks steht überall in derselben farbigen Marke, immer mit Text.
- Die Content Security Policy bleibt unverändert (Arch. 8.6). Sie blockiert die Symbole, die Pico
  als `data:`-Adressen enthält, zum Beispiel den Haken in einem Kästchen. `sigma.css` ersetzt sie
  durch eigene Dateien. Ein Test öffnet jede Seite und schlägt fehl, wenn der Browser einen Verstoß
  meldet.

**Navigation**

- Jede Seite nach dem Login hat dieselbe Leiste. Der Commit steht weiterhin unten auf jeder Seite
  (U2).
- Die Navigation enthält nur, was die Rolle sehen darf: für das Prüfungsamt "Prüfungsblöcke", für
  Prüfer "Meine Prüfungsblöcke", für Studenten "Meine Noten". U17 ergänzt die Suche nach Studenten.
  Der Eintrag der aktuellen Seite ist hervorgehoben und trägt `aria-current`.
- Eine eigene Startseite gibt es nicht mehr. `/` führt Prüfer und Prüfungsamt zur Liste der
  Prüfungsblöcke und Studenten zu ihren Noten, ebenso das Logo. Das ersetzt die Kriterien zur
  Startseite in U1, U7, U11 und U20.
- Eine Seite unterhalb einer anderen beginnt mit einem Link zurück, zum Beispiel vom Prüfungsblock
  zur Liste seines Semesters (U7). Die Links am Ende der Seiten entfallen.
- Der erste Link jeder Seite führt direkt zum Inhalt. Er erscheint, sobald er den Fokus hat.

**Aufbau der Seiten**

- Die Aktionen einer Seite stehen zusammen unter der Überschrift, und nur die erlaubten
  (Req. 2.2). Beim Prüfungsamt gehören "Prüfungsblock anlegen" und "Liste importieren" zur Liste.
- Die Seite eines Prüfungsblocks hebt den nächsten Schritt hervor (Req. 4.2): "Bewertungen
  hochladen" im Zustand *ohne Bewertungen*, "Prüfungsblock abschließen" im Zustand *Bewertungen
  eingetragen*, keinen im Zustand *abgeschlossen*. Aktionen, die etwas löschen oder entfernen, sind
  rot.
- Danach folgen die Angaben und darunter die Bewertungen. Der Zustand steht neben der Überschrift
  und nicht mehr in den Angaben.
- Ein Link sieht aus wie eine Schaltfläche, wenn er zu einer Aktion führt. Er bleibt aber ein Link,
  auch für Screenreader.
- Formulare sind in Abschnitte mit Überschrift gegliedert. Die Schaltfläche zum Absenden steht am
  Ende, daneben ein Link zum Abbrechen.
- Die Seiten zum Hochladen und zum Importieren zeigen nur einen kurzen Hinweis zum Format der
  Datei. Alle Regeln stehen in einer Hilfe darunter. Sie erscheint, solange die Maus darauf zeigt,
  und bleibt nach einem Klick, einem Tippen oder der Eingabetaste offen. Sie braucht kein
  JavaScript, verdeckt nichts und verschiebt keine Schaltfläche.
- Meldungen stehen in einem farbigen Kasten unter der Überschrift: Fehler, Warnung oder Erfolg.
  Rot heißt, dass die Aktion nicht ausgeführt wurde, Gelb ist ein Hinweis, Grün ein Erfolg.
  Fehler eines Felds stehen zusätzlich am Feld, wie bisher. Der Hinweis auf das Ende der Sitzung
  (U4) bleibt auch beim Scrollen sichtbar.
- Studenten lesen ihre Noten bei 320 Pixeln Breite ohne waagrechtes Scrollen, auch innerhalb der
  Tabelle. Das Datum steht dort unter den Namen der Prüfung.
- Fehlerseiten ohne Leiste behalten den Link zur Startseite.

**Für jede Seite**

- Tests belegen für jede Seite: Sie besteht die Prüfung mit axe, und bei 320 Pixeln Breite braucht
  sie kein waagrechtes Scrollen (U7). Der Fokus der Tastatur ist überall deutlich sichtbar.
- Alles funktioniert weiterhin ohne JavaScript (ADR 3).
- Bestehende Tests ändern sich nur, wo diese Story etwas verschiebt oder entfernt: einen Link, eine
  Überschrift, eine Seite, Name und Rolle, den Zustand oder die Regeln zum Format einer Datei. Auch
  die Reihenfolge der Tabulatortaste darf sich ändern. Der Commit nennt jeden dieser Fälle.
- Leiste, Meldungen, Aktionen, Zustand und Tabellen sind Bausteine, die spätere Stories
  wiederverwenden. Arch. 8.7 beschreibt sie danach kurz, und ADR 3 nennt Pico CSS.
- Die Seite `/deployment` bleibt, wie sie ist. Sie kommt vom Webserver und funktioniert auch, wenn
  sigma nicht läuft.
- Der Entwickler hat jede Seite in jeder Rolle angesehen, am Rechner und am Telefon. *(von Hand)*

### U14 Prüfungsamt findet Prüfungsblöcke

Als Prüfungsamt möchte ich alle Prüfungsblöcke filtern und durchsuchen, damit ich den Stand
überblicke. Req. 4.1, 4.6 · Arch. 8.5, 8.7 · ADR 3, ADR 10 · Braucht: U33

- Auswahl, Filter und Suche entsprechen Req. 4.6. Dazu kommt ein Filter nach fehlendem Prüfer. Alle
  lassen sich kombinieren.
- Der Filter nach Studiengang ist eine Suche nach Name oder ID, wie die Suche nach Prüfern. Die
  Treffer stehen zur Auswahl, dazu "Alle Studiengänge". Für die Schreibweisen gilt dasselbe wie in
  U6. Fehlt der Suchbegriff, sagt die Seite das.
- Ein Test belegt Filter und Suche ohne JavaScript (ADR 3).
- Der Filter nach fehlendem Prüfer zeigt Prüfungsblöcke, denen niemand zugeordnet ist.
- **Suche:** Jedes Wort muss in einem der Namen vorkommen (Req. 4.1). Teile von Wörtern genügen,
  Groß- und Kleinschreibung zählt nicht. `%` und `_` sind normale Zeichen. Ein Suchbegriff hat
  höchstens 200 Zeichen.
- "Alle Semester" zeigt auch Prüfungsblöcke außerhalb der drei Semester aus U7, sortiert wie dort
  nach Datum, Beginn und Namen.
- Auswahl, Filter und Suche werden per POST gesendet und stehen nie in der Adresse (Arch. 8.7).
- Die Sitzung merkt sich die Auswahl. Die Navigation, der Link zurück von einem Prüfungsblock,
  die Zurück-Taste des Browsers und die Liste nach dem Entfernen zeigen sie wieder. Sie endet mit
  "Auswahl zurücksetzen" und mit der Sitzung. Das ergänzt die Links aus U7 und U19.
- Eine Adresse mit einem Semester (U7) zeigt dieses Semester ohne Filter und ändert die gemerkte
  Auswahl nicht.
- Ist ein Filter oder eine Suche aktiv, steht "gefiltert" in der Überschrift der Tabelle. Passt
  kein Prüfungsblock, sagt die Seite das.
- Für Prüfer ändert sich nichts. Wer nicht alle Prüfungsblöcke sieht, bekommt auf das Formular
  dieselbe Antwort wie bei einer unbekannten Adresse. Eine gemerkte Auswahl wirkt nicht mehr,
  wenn die Rolle Prüfungsamt entzogen ist.
- Mit JavaScript ändert sich die Liste schon beim Tippen und bei jeder Auswahl (ADR 3). Der Fokus
  bleibt, wo er ist, auch auf einem Prüfungsblock in der Liste. Fällt dieser weg, kommt der Fokus
  auf das Ergebnis. Screenreader lesen das Ergebnis vor, nach einer Suche nach Studiengängen die
  Zahl der Treffer oder den Hinweis auf den fehlenden Suchbegriff.
- Endet die Sitzung, führt auch eine solche Änderung zur Anmeldung. Kommt keine Antwort, sagt die
  Seite das und zeigt keine veraltete Liste.

### U15 Einzelne Bewertungen ändern

Als Prüfungsamt möchte ich nach dem Abschluss einzelne Bewertungen hinzufügen, ändern und löschen,
damit Fehler korrigiert werden können. Req. 2.2, 3, 4.1, 4.6, 5, 6.2 · Arch. 5.2.3, 6.1, 8.2, 8.5,
8.7 · ADR 7, ADR 10 · Braucht: U10

- Tests belegen die Regeln aus Req. 4.6. Als Begründung genügen Leerzeichen nicht.
- Eine unbekannte Matrikelnummer, eine schon vorhandene gültige Bewertung beim Hinzufügen und ein
  Wert, der nicht zur Art der Bewertung passt, werden abgelehnt. Ein Test enthält einen nicht mehr
  aktiven Studenten (Req. 6.2).
- Tests belegen ADR 7 für alle drei Aktionen, für dieselbe und für verschiedene Bewertungen.
- Beim Löschen der letzten Bewertung wird der Abschluss im selben Änderungsvorgang aufgehoben, mit
  derselben Begründung. Der Dialog kündigt das an. Der Prüfungsblock ist danach
  *ohne Bewertungen*, und die Neuberechnung aus den Events ergibt denselben Stand.
- Zwei Personen löschen gleichzeitig verschiedene Bewertungen. Gibt es genau zwei, wird die zweite
  Löschung zunächst abgelehnt und der Dialog mit der Ankündigung neu gezeigt, die Begründung bleibt
  erhalten. Gibt es drei, gelingen beide ohne Rückfrage.
- Wurde eine Bewertung gelöscht und gleich wieder hinzugefügt, scheitert ein altes Formular zum
  Ändern.
- Nach dem Löschen der letzten Bewertung sind Datum, Beginn, Namen und Art der Bewertung wieder
  änderbar. Entfernen lässt sich der Prüfungsblock trotzdem nicht (Req. 4.1).
- Studenten sehen nach einer Korrektur sofort den neuen Wert.
- Wird der Person die Rolle Prüfungsamt entzogen, während ein Formular offen ist, entsteht beim
  Absenden kein Event.
- **Begründung:** höchstens 500 Zeichen. Leerzeichen, Tabulatoren und Zeilenumbrüche
  hintereinander werden zu einem Leerzeichen, gespeichert wird also eine Zeile. Andere unsichtbare
  Zeichen werden abgelehnt, auch U+0000 und Füllzeichen wie U+3164, mit denen ein Text nur leer
  aussieht. Ein zu langer Text wird abgelehnt und nie abgeschnitten. Das Formular sagt, dass die
  Begründung dauerhaft bleibt und dass sie weder Namen noch gesundheitliche Gründe enthalten soll.
- Nach dem Abschluss hat die Tabelle auf der Seite des Prüfungsblocks für das Prüfungsamt in jeder
  Zeile einen Link "Ändern". Von dort führt "Bewertung löschen" zu einer eigenen Seite, die das
  Löschen bestätigt.
- Die Adressen sind `/pruefungsblock/{id}/bewertung/{nr}/aendern` und
  `/pruefungsblock/{id}/bewertung/{nr}/loeschen`. `nr` ist die Nummer des letzten Events der
  Bewertung, deshalb steht keine Matrikelnummer in der Adresse (Arch. 8.7).
- Hinzugefügt wird unter `/pruefungsblock/{id}/bewertung-hinzufuegen` in zwei Schritten. Der
  zweite zeigt zu den Eingaben den Namen aus dem Benutzerverzeichnis. Erst dort wird gespeichert,
  denn eine falsche Bewertung wäre sofort sichtbar.
- Ändern und Löschen vergleichen nur die eine Bewertung, Hinzufügen die Version des Prüfungsblocks
  (ADR 7). Hat dieser sich geändert, erscheint der zweite Schritt mit allen Eingaben neu.
- Auch der umgekehrte Fall wird abgelehnt: Die Seite hat die Aufhebung des Abschlusses
  angekündigt, aber inzwischen gibt es eine weitere Bewertung.
- Nach einer Ablehnung bleibt die Begründung erhalten. Hat sich die Bewertung inzwischen geändert,
  wird beim Ändern der neue Wert neu gewählt.
- Der bisherige Wert als neuer wird abgelehnt.
- Fehlt ein Student im Benutzerverzeichnis, lässt sich seine Bewertung nur löschen.
- Vor dem Abschluss sagen die Seiten, warum sich nichts ändern lässt, und haben kein Formular.
  Alle anderen bekommen dieselbe Antwort wie bei einem Prüfungsblock, den es nicht gibt (Arch.
  8.5).

### U16 Abschluss aufheben

Als Prüfungsamt möchte ich einen irrtümlichen Abschluss aufheben, damit der Prüfer neu hochladen
kann. Req. 2.2, 3, 4.1, 4.4, 4.6 · Arch. 5.2.3, 6.1, 8.2, 8.5, 8.7 · ADR 7, ADR 10 · Braucht: U15

- Aufheben geht nur bei abgeschlossenen Prüfungsblöcken.
- Ein Test spielt den ganzen Ablauf durch: abschließen (Note sichtbar), aufheben (unsichtbar), neu
  hochladen (weiter unsichtbar), erneut abschließen (neuer Wert sichtbar). Ein vor dem Aufheben
  geöffneter Dialog zum Aufheben wird danach abgelehnt, die Noten bleiben sichtbar.
- Auch nach dem Löschen der letzten Bewertung kann neu hochgeladen und abgeschlossen werden.
- Der Abschluss wird auf einer eigenen Seite aufgehoben, unter
  `/pruefungsblock/{id}/abschluss-aufheben`. Die Seite des Prüfungsblocks verweist nach dem
  Abschluss darauf, nur für das Prüfungsamt. Alle anderen bekommen dieselbe Antwort wie bei einem
  Prüfungsblock, den es nicht gibt (Arch. 8.5).
- Es entsteht genau ein `PruefungsblockAbschlussAufgehoben`. Für die Begründung gelten die Regeln
  aus U15.
- Die Seite nennt die Anzahl der Bewertungen und sagt, dass Studenten sie bis zum nächsten Abschluss
  nicht mehr sehen und dass sie gespeichert bleiben. Sie warnt, dass ein neuer Upload alle ersetzt,
  auch die einzeln korrigierten (U15).
- sigma benachrichtigt niemanden. Die Seite und die Meldung nach dem Aufheben bitten das
  Prüfungsamt, die Prüfer zu informieren.
- Ist der Prüfungsblock nicht abgeschlossen, sagt die Seite das und hat kein Formular.
- Jede Änderung am Prüfungsblock seit der Anzeige verhindert das Aufheben. Die Seite zeigt den neuen
  Stand, und die Begründung bleibt erhalten (ADR 7). Nach einem doppelten Klick sagt sie, dass der
  Abschluss inzwischen aufgehoben ist.
- Nach dem Aufheben gelten wieder die Regeln vor dem Abschluss: Der Prüfungsblock lässt sich auch
  ohne neuen Upload abschließen, alle Bewertungen lassen sich auf einmal löschen (U32), und
  einzelne lassen sich nicht mehr korrigieren (Req. 4.6).
- Auch andere Seiten, die vor dem Aufheben geöffnet wurden, speichern danach nichts mit altem Stand:
  die Vorschau eines Uploads, die Seite für den Abschluss und das Formular für eine einzelne
  Bewertung.

### U17 Studenten suchen, Übersicht pro Person

Als Prüfungsamt möchte ich zu einer Person alle Bewertungen sehen, damit ich Auskunft geben kann.
Req. 2.2, 4.1, 4.6, 6.2 · Arch. 5.2.5, 8.5, 8.7, 8.11 · ADR 3, ADR 8, ADR 10 · Braucht: U15

- Suche und Übersicht entsprechen Req. 4.6. Die Übersicht zeigt auch den Zustand jedes
  Prüfungsblocks.
- Nach Löschen und erneutem Hinzufügen erscheint genau eine gültige Bewertung.
- Auch nicht mehr aktive Studenten werden gefunden, solange das Benutzerverzeichnis sie kennt.
- **Suche** unter `/studenten`: Jedes Wort muss im Vornamen, im Nachnamen oder in der
  Matrikelnummer vorkommen, Teile genügen. Andere Schreibweisen eines Namens werden wie beim
  Namensabgleich gefunden (U8): "Mueller" findet Müller, "Yildiz" findet Yıldız.
- Die Suche zeigt höchstens 20 Treffer, sortiert nach Namen, und weist darauf hin, wenn es mehr
  gibt. Ein Treffer zeigt nur Name und Matrikelnummer. Ein Suchbegriff hat höchstens 200 Zeichen.
- Die Suche wird per POST gesendet und steht nie in der Adresse (Arch. 8.7). Die Sitzung merkt
  sie sich wie die Auswahl aus U14, bis zu "Suche zurücksetzen" oder bis zum Ende der Sitzung.
- Die Navigation des Prüfungsamts enthält "Studierende".
- **Übersicht** unter `/studenten/{kennung}`: Name, Matrikelnummer, Studiengang und Fachsemester
  (Req. 6.2), darunter eine Tabelle pro Semester, das neueste zuerst, auch für Semester
  außerhalb der Auswahl aus U7. Eine Kennung, die so nicht in einer Adresse stehen kann, zum
  Beispiel mit einem Schrägstrich, steht dort als "~" und Base64.
- Jede Zeile zeigt alle Namen des Prüfungsblocks (Req. 4.1) mit einem Link zu seiner Seite, das
  Datum, den Zustand und die Bewertung. Korrigiert wird dort (U15).
- Auch Bewertungen vor dem Abschluss erscheinen. Die Seite sagt, dass Studenten sie noch nicht
  sehen. Gelöschte Bewertungen erscheinen nicht, sie folgen mit U18.
- Wer im Benutzerverzeichnis fehlt, wird auch dann nicht gefunden, wenn es Bewertungen zu seiner
  Matrikelnummer gibt.
- Alle anderen Rollen bekommen auf beiden Seiten dieselbe Antwort wie bei einer unbekannten
  Adresse (Arch. 8.5), ebenso das Prüfungsamt bei einer Kennung, die zu keinem Studenten gehört.
  Eine gemerkte Suche wirkt nicht mehr, wenn die Rolle Prüfungsamt entzogen ist.
- Mit JavaScript erscheinen die Treffer schon beim Tippen, mit denselben Regeln für Fokus,
  Screenreader und das Ende der Sitzung wie in U14.

## Pilot

### U34 Zugriffslog

Als Betrieb möchte ich nachsehen können, wer wann welche Seite aufgerufen hat, damit ich Fehler und
auffällige Zugriffe untersuchen kann. Req. 7.4 · Arch. 7.2, 8.11 · Braucht: U2, U4

**Inhalt**

- Jede Anfrage eines angemeldeten Benutzers ergibt eine Zeile. Dazu gehören auch der erfolgreiche
  Login, das Abmelden und Anfragen, die mit einem Fehler wie 404 enden.
- Eine Zeile enthält Zeitpunkt, IP-Adresse, Methode, Adresse der Seite, Status, User Agent, Kennung
  und ID der Sitzung:

  ```
  2026-12-29T19:11:41.545Z 10.1.2.3 "GET /noten HTTP/1.1" 200 "Mozilla/5.0 ..." amueller 0b0b0b0b-...
  ```

- Die ID der Sitzung ist nicht der Wert des Cookies. Wer das Log lesen kann, könnte sonst eine
  Sitzung übernehmen.
- Anfragen ohne Login fehlen, auch fehlgeschlagene Logins. Sonst könnte jeder im VPN ohne Passwort
  das Log füllen. Ebenso fehlen Anfragen, die zur Anmeldung führen, weil die Sitzung endet, und die
  Dateien unter `/assets`.
- Tests belegen, dass Passwörter, der Wert des Cookies, Namen, Matrikelnummern und Suchbegriffe
  nicht im Log stehen (Arch. 8.7, 8.11).
- Von den Parametern der Adresse stehen nur `semester` und `meldung` im Log, und nur mit gültigen
  Werten. Alle anderen fehlen, weil sigma die Felder seiner Formulare auch dort annimmt, zum
  Beispiel das Passwort in der Anfrage eines Skripts. `ziel` fehlt, weil es jede Adresse enthalten
  kann.
- Anführungszeichen und Zeilenumbrüche in den Angaben eines Browsers werden maskiert, damit niemand
  Einträge vortäuschen kann.

**Dateien**

- Sie heißen zum Beispiel `access.2026-12-29.1.log`. Jede Nacht um 0 Uhr UTC beginnt eine neue mit
  der Nummer 1, auch ohne Anfragen.
- Eine Datei hat höchstens 100 MB, danach folgt die nächste Nummer. Ein Tag hat höchstens zwei
  Dateien: Bevor die dritte beginnt, wird die erste gelöscht.
- Die Dateien von heute und der sieben Tage davor bleiben, ältere werden gelöscht. Das gilt auch,
  wenn die Anwendung länger nicht lief.
- Lässt sich eine Datei nicht löschen, beginnt auch keine neue, damit die Grenzen immer gelten. Jede
  weitere Anfrage versucht es wieder.
- Nach einem Neustart geht es mit der letzten Datei des Tages weiter.
- Das Verzeichnis ist eine Einstellung. Fehlt sie, ist es nicht beschreibbar oder lässt sich eine
  alte Datei nicht löschen, startet die Anwendung nicht. Spätere Fehler stehen höchstens einmal pro
  Stunde im Log der Anwendung, und keine Anfrage scheitert daran.
- Auf dem Testsystem steht im Log die IP-Adresse des Browsers, auch wenn er einen falschen Header
  `X-Forwarded-For` sendet. Das Log bleibt bei einem Update erhalten. *(von Hand)*

### U12 Login über LDAP

Als Benutzer möchte ich mich mit meiner Hochschulkennung anmelden. Req. 6 · Arch. 5.2.5, 8.4, 8.8 ·
ADR 8 · Braucht: U4

- Der Ablauf ist wie bei Praktomat: DN zur Kennung suchen, genau ein Treffer, dann mit DN und
  Passwort anmelden.
- Leere Passwörter werden abgelehnt, ohne das LDAP zu fragen. Sonderzeichen in der Kennung verändern
  den Suchfilter nicht. Kein oder mehr als ein Treffer führt zur Ablehnung.
- Ein falsches Passwort ergibt auch bei eindeutigem Treffer keine Sitzung.
- Rolle, Matrikelnummer und Sitzung richten sich nach der `uid` aus dem LDAP-Eintrag, nicht nach
  der Eingabe. Fehlt diese Kennung im Benutzerverzeichnis, entsteht weder Sitzung noch Benutzer.
- Ein ungültiges Zertifikat verhindert die Verbindung.
- In Produktion erreicht `app` das LDAP über ein eigenes Netzwerk (Arch. 7.2). Auf dem Testsystem
  gibt es dieses Netzwerk nicht.
- Bei Studenten wird abgelehnt, wenn das LDAP keine, eine ungültige, mehrere oder eine andere
  Matrikelnummer liefert als das Benutzerverzeichnis. Nicht mehr aktive Studenten mit passender
  Nummer und Beschäftigte ohne Matrikelnummer können sich anmelden.
- Ist das LDAP nicht erreichbar, lautet die Meldung "Anmeldung zurzeit nicht möglich" und nicht
  "Kennung unbekannt oder Passwort falsch".
- Der Login gelingt von der Produktiv-VM aus, auch mit einem echten studentischen Konto. *(von
  Hand)* Das braucht VM, Netzfreigabe, CA-Zertifikat und einen Eintrag im Benutzerverzeichnis,
  aber noch keine fertige Produktivinstallation. Es soll früh geschehen, hält andere Stories nicht
  auf und muss vor dem Piloten erledigt sein.

**Bei der Planung zu klären**

- Zeitgrenzen für den Aufbau der Verbindung und für die Antwort fehlen in der Story. Ohne sie hält
  ein Verzeichnis, das Verbindungen annimmt, aber nicht antwortet, pro Login einen Thread des
  Servers fest.

### U18 Historie und gelöschte Bewertungen

Als Prüfungsamt möchte ich sehen, wer eine Bewertung wann und warum geändert hat. Req. 3, 4.6 ·
Arch. 5.2.2, 5.2.4 · Braucht: U15

- Die Historie zeigt alle Angaben, die Req. 3 verlangt, und bestätigte abweichende Namen (ADR 12).
- Gelöschte Bewertungen stehen auf der Seite des Prüfungsblocks. Auch ihre Historie lässt sich
  öffnen.

**Bei der Planung zu klären**

- Der Port liefert nur den Stand eines Prüfungsblocks. Zeitpunkt, Änderungsvorgang und dessen ID
  stehen in `StoredEvent`, das zum Adapter gehört. Die Historie braucht einen solchen Typ im Kern.
- Mit dieser Story zeigt sich, ob die Historie Aktionen unterscheiden muss (U27, "Eventformate vor
  dem Start").

### U21 Benutzerdatenbank sicher aktualisieren

Als Betrieb möchte ich die Personendaten regelmäßig aktualisieren, ohne dass jemand fremde Noten
oder Rechte bekommt. Req. 6.2 · Arch. 5.2.5 · ADR 8, ADR 9 · Braucht: U12, U15 und die Entscheidung,
woher die Personendaten kommen (Req. 7.1)

Nur nötig, falls das Produktivsystem die Benutzerdatenbank verwendet. Sonst tritt an ihre Stelle
eine Story für die andere Quelle, zum Beispiel S3. Die Kriterien werden vor dem Bau an die Quelle
angepasst.

- Wer in der Datei fehlt, wird inaktiv. Studenten bleiben im Benutzerverzeichnis, alle anderen
  verlieren ihre Rolle und kommen dort nicht mehr vor (ADR 8). Frühere Prüfer erscheinen in ihren
  Prüfungsblöcken deshalb nur noch mit ihrer Kennung.
- Fallen mehr als 5 % der aktiven Personen weg, bricht die Aktualisierung ab und nichts ändert sich.
  Genau 5 % sind erlaubt, die Schwelle ist eine Einstellung. Nach Kontrolle von Hand erlaubt ein
  Schalter die Aktualisierung trotzdem, zum Beispiel zum Semesterwechsel. Die Konfliktprüfung hebt
  er nicht auf.
- Verglichen wird wie in ADR 9. Ein Konflikt liegt vor, wenn
  - eine Matrikelnummer schon zu einer anderen Kennung gehört,
  - eine Kennung eine andere Matrikelnummer bekommt,
  - bei einer Kennung Vor- und Nachname beide anders sind (Vereinheitlichung wie in U8),
  - eine Kennung oder Matrikelnummer bereits abgelöst ist.
- Tests belegen jeden dieser Konflikte. Alle anderen Personen werden trotzdem übernommen.
- Taucht die Matrikelnummer einer früheren Person bei einer neuen auf, sieht die neue deren Noten
  nicht, mit und ohne Schalter. Dasselbe gilt für Prüfungsblöcke bei einer neu vergebenen
  Prüferkennung.
- Im ersten Fall wird nur die neue Kennung nicht angelegt. Die frühere Person wird inaktiv, wenn sie
  in der Datei fehlt, und sieht ihre Noten weiterhin.
- Ändert sich bei einer bestehenden Kennung die Matrikelnummer oder der ganze Name, wird sie
  gesperrt: kein Login, laufende Sitzungen enden, die bisherigen Daten bleiben. Eine spätere
  Aktualisierung hebt die Sperre nicht auf.
- Doppelte Nummern innerhalb der Datei verwerfen dagegen die ganze Datei (U3).
- Ein Wartungsbefehl löst einen Konflikt für eine einzelne Person auf, zum Beispiel bei neuer
  Kennung nach einer Heirat. Die alte Kennung oder Matrikelnummer wird danach nie wieder angenommen.
  Er kann auch eine Sperre aufheben, wenn die Lieferung falsch war.
- Bei neuer Kennung und gleicher Nummer bleiben die Noten sichtbar. Prüfungsblöcke eines Prüfers
  müssen neu zugeordnet werden.
- Bei neuer Matrikelnummer nennt der Befehl die betroffenen Prüfungsblöcke. Bewertungen unter der
  alten Nummer lassen sich weiterhin löschen. Tests spielen die Korrektur durch: bei einem
  abgeschlossenen Prüfungsblock mit nur einer Note erst neu eintragen, dann die alte löschen, der
  Abschluss bleibt bestehen. Bei einem offenen Prüfungsblock durch erneuten Upload. Am Ende sieht
  die Person genau eine Note, und die Historie der alten bleibt erreichbar. Die Betriebsanleitung
  beschreibt das Vorgehen.
- In Produktion läuft die Aktualisierung zeitgesteuert, sobald die Quelle feststeht. Das hält andere
  Stories nicht auf, muss aber vor dem Piloten einmal erfolgreich gelaufen sein. *(von Hand)*

**Bei der Planung zu klären**

- Die Regeln aus ADR 9 sind der Schutz für den Fall, dass die Annahme über Kennungen (Req. 7.1)
  nicht stimmt. Ihre bekannte Lücke (Arch. 11.1) ist mit der Annahme hingenommen.
- Die Regeln aus ADR 9 entscheiden, wer Zugang bekommt. Sie sollen Funktionen sein, die ohne
  CSV-Datei und ohne Datenbank getestet werden. Bisher verwendet `UpdateBenutzerdatenbank` die
  Klassen für die Datei und für die Tabelle direkt. Ein weiteres Interface ist nur nötig, wenn es
  dabei hilft.
- Jeder Wartungsbefehl läuft als `sigma_migration`, dem Eigentümer der Events
  (`deploy/compose.yaml`). Läuft die Aktualisierung in Produktion zeitgesteuert, liest sie fremde
  Eingaben unbeaufsichtigt mit diesem Benutzer. Vorschlag: ein eigener Datenbankbenutzer, der
  `benutzer` schreiben darf und sonst nichts.
- Ein unbekanntes Kürzel eines Studiengangs verwirft die ganze Datei, auch ihre Prüfer (U3). Vor der
  ersten echten Lieferung ist zu entscheiden, ob die Datei, die Zeile oder nur der Wert verworfen
  wird. Verwendet die Datei der Personen andere Kürzel als die Liste der Studiengänge, bekommt die
  Liste eine Spalte dafür.
- Die Vereinheitlichung von Namen: siehe U8.

### U22 Abgeleitete Tabellen prüfen und neu berechnen

Als Betrieb möchte ich nachweisen können, dass die angezeigten Daten dem Eventlog entsprechen.
Arch. 5.2.4, 8.9 · ADR 5 · Braucht: U10

- Ein Befehl berechnet alle vier abgeleiteten Tabellen neu. Bei intaktem Stand ändert sich dadurch
  nichts.
- Ein zweiter Befehl vergleicht sie mit dem Eventlog, ohne etwas zu ändern.
- Ein Test verfälscht jede Tabelle, zum Beispiel eine Zuordnung und eine Löschmarkierung. Der
  Vergleich meldet jede Abweichung, die Neuberechnung behebt sie, und der nächste Vergleich ist
  sauber.
- Der Vergleich läuft so oft wie in ADR 5 festgelegt. *(von Hand)*

**Bei der Planung zu klären**

- `DerivedTables` schreibt direkt in die Tabellen. Eine reine Funktion von Events zu den erwarteten
  Zeilen würde dem Aktualisieren, dem Neuberechnen und dem Vergleichen dienen.

### U29 Studiengänge ohne neue Version ändern

Als Betrieb möchte ich die Liste der Studiengänge auf der VM bearbeiten, damit ein neuer Studiengang
keine neue Version braucht. Req. 4.1 · Arch. 5.2.5, 7.2 · Braucht: U2, U6

- Die Liste ist eine CSV-Datei auf der VM, im Format aus U6. `setup` legt sie mit dem Inhalt aus dem
  Repository an, falls sie fehlt. Danach ändert sie nur noch der Betrieb, weder `setup` noch ein
  Deployment überschreibt sie.
- Nach dem Speichern gilt die neue Liste innerhalb einer Minute, ohne Neustart. Ein Test ersetzt die
  Datei dafür durch eine neue, denn so speichern viele Editoren.
- Ist die neue Fassung ungültig, gilt die bisherige Liste weiter. Das Log nennt die Zeile und den
  Fehler, aber nur einmal pro Änderung.
- Die Wartungsbefehle verwenden dieselbe Datei.
- Anwendung und Container dürfen die Datei nur lesen.
- Arch. 5.2.5, U6 und [deploy/README.md](../deploy/README.md) beschreiben danach den neuen Stand.

**Bei der Planung zu klären**

- Events enthalten nur die ID eines Studiengangs, die Liste ist also ihr Wörterbuch. Ab dieser Story
  bearbeitet der Betrieb sie auf der VM. Die Betriebsanleitung braucht die Regel: Eine ID ändert
  sich nie und geht nie an einen anderen Studiengang. Benennt eine Quelle ihr Kürzel um, ändert sich
  nur die Spalte für diese Quelle.

### U24 Backup und Wiederherstellung

Als Betrieb möchte ich das System nach einem Ausfall wiederherstellen können. Arch. 8.10 ·
Braucht: U22

- Die Story wird auf Testrechnern mit erfundenen Daten nachgewiesen, die Einrichtung in Produktion
  gehört zu U23.
- Das Backup erfüllt alle Punkte aus Arch. 8.10 und enthält auch die Liste der Studiengänge (U29).
  *(von Hand)*
- Die Wiederherstellung ist auf einem anderen Rechner geprobt. *(von Hand)* Danach
  - ist eine vorher notierte letzte Änderung vorhanden, sofern sie älter ist als der in Arch. 8.10
    erlaubte Verlust,
  - wirken, falls U21 umgesetzt ist, eine inaktive Person, eine Sperre wegen eines Konflikts und
    eine abgelöste Matrikelnummer wie vorher,
  - meldet der Vergleich mit dem Eventlog keine Abweichung.
- Die Vertretung hat den privaten Schlüssel und kann damit ein Backup öffnen. Die zweite Kopie liegt
  an einem sicheren Ort. *(von Hand)*

### U23 Produktivsystem aufsetzen und aktualisieren

Als Betrieb möchte ich neue Versionen ohne Datenverlust einspielen. Arch. 7.2 · ADR 14, ADR 15 ·
Braucht: U2, U12, U22, U24

- Die Container laufen wie in Arch. 7.2. *(von Hand)*
- Ein Update hält die Bedingungen aus ADR 1 und ADR 14 ein. *(von Hand)* Der Ablauf:
  1. Wartungsseite einschalten
  2. Backup, Migration, neue Version starten
  3. Prüfen: Vergleich mit dem Eventlog, Login, Anzeige eines Prüfungsblocks
  4. Freigabe: Wartungsseite abschalten
- Solange die Wartungsseite aktiv ist, kann niemand etwas ändern. Für Schritt 3 erreicht nur der
  Betrieb die Anwendung, über einen Zugang auf der VM. *(von Hand)*
- Bei der Erstinstallation gibt es noch keinen Prüfungsblock. Statt seiner Anzeige wird die leere
  Liste geprüft, ohne etwas anzulegen. *(von Hand)*
- Zwei Fälle sind auf dem Testsystem geprobt *(von Hand)*:
  - Ein Fehler vor der Freigabe: Nach Backup und voriger Version ist der Stand wie vor dem Update.
  - Ein Fehler nach der Freigabe und einer neuen Eingabe: Die Eingabe bleibt erhalten, entweder mit
    der vorigen Version oder mit einer korrigierten neuen.
- Das Backup aus U24 läuft auf der Produktiv-VM, der erste Lauf ist geprüft. *(von Hand)*
- Für die Zugangsdaten sind [CONTRIBUTING.md](../CONTRIBUTING.md#production-and-credentials),
  Arch. 7.1 und ADR 13 eingehalten. *(von Hand)*
- `update` bringt ein Produktivsystem nur auf eine ausdrücklich genannte, freigegebene Version mit
  Commit und Digest des Images. Ohne diese Angabe bricht es ab. Den Checkout mit den Skripten
  bringt der Betrieb vorher selbst auf diesen Commit (ADR 14). *(von Hand)*
- Eine kurze Betriebsanleitung im Repository beschreibt:
  - starten, aktualisieren, Backup einspielen
  - Semester umstellen
  - Studiengänge ändern (U29)
  - Zugangsdaten erneuern
  - falls U21 umgesetzt ist: Benutzerdatenbank aktualisieren, auch zum Semesterwechsel, wenn viele
    Personen wegfallen, und Konflikte bei Kennungen auflösen
  - Vorgehen bei unbekannter Matrikelnummer

**Bei der Planung zu klären**

- Optional: `header Strict-Transport-Security` im Caddyfile, sobald das echte Zertifikat da ist.
- `/deployment` ist ohne Login sichtbar. Bisher zeigt die Seite nur feste Texte, die Zeit und den
  Commit. Das soll eine Regel werden: keine Ausgabe eines Befehls und keine Einstellung auf dieser
  Seite.
- Betriebsanleitung: Fest eingetragene Versionen bekommen von selbst keine Sicherheitsupdates.
  Jemand muss danach sehen.
- Optional: Der Server fragt beim Start die Datenbank, ob sein eigener Benutzer Events ändern oder
  löschen darf (`has_table_privilege`), und startet dann nicht. Das ersetzt die Kontrolle von Hand
  "ADR 13 eingehalten".

### U25 Überwachung und Benachrichtigung

Als Betrieb möchte ich Probleme erfahren, bevor Benutzer sie melden. Arch. 8.11 ·
Braucht: U12, U22 bis U24

- Benachrichtigt wird bei: voller Festplatte, fehlendem oder altem Backup, ablaufendem Zertifikat,
  Abweichung vom Eventlog und abgelehntem Login wegen der Matrikelnummer. Falls U21 umgesetzt ist,
  auch bei veralteter Benutzerdatenbank, Konflikten darin und abgebrochener Aktualisierung.
- Vorläufige Grenzen, alle einstellbar:

  | Überwacht         | Benachrichtigung bei             |
  |-------------------|----------------------------------|
  | Festplatte        | zu 80 % belegt                   |
  | letztes Backup    | älter als 40 Minuten             |
  | Zertifikat        | nur noch 21 Tage gültig          |
  | Benutzerdatenbank | seit 14 Tagen nicht aktualisiert |

- E-Mails gehen an eine einstellbare Adresse. Sie enthalten nur Kennung, Anlass und Zeitpunkt.
- Abgelehnte Logins wegen der Matrikelnummer werden pro Kennung höchstens einmal am Tag gemeldet.
- Ein anderes System meldet den Ausfall der VM. *(von Hand)*
- Jede Benachrichtigung ist einmal ausgelöst und angekommen. *(von Hand)*

**Bei der Planung zu klären**

- Ein Neustart des Containers `app` fehlt in der Liste der Benachrichtigungen. Er ist die Folge
  eines vollen Arbeitsspeichers und dessen einziges Zeichen.

### U26 Pflichtseiten und Barrierefreiheit

Als Benutzer möchte ich das System unabhängig von einer Behinderung nutzen können.
Arch. 8.7, 8.8 · Braucht: alle Stories mit Oberfläche, die im Piloten genutzt werden

- Datenschutzhinweise, Impressum und Erklärung zur Barrierefreiheit sind ohne Login erreichbar. Die
  Texte liefert die Hochschule.
- Jede Rolle ist auf dem Testsystem einmal nur mit Tastatur und einmal mit Screenreader
  durchgespielt, auch mit Fehlermeldungen, Warnungen und Dialogen. *(von Hand)*
- Noten ansehen, Hochladen mit Bestätigung, Abschließen und Ändern einzelner Bewertungen sind so
  vollständig möglich. Probleme dabei werden vor dem Piloten behoben. Andere Probleme sind behoben
  oder in der Erklärung genannt. *(von Hand)*

### U30 Prüfungsplan in eine Liste von Prüfungsblöcken umwandeln

Als Betrieb möchte ich den Prüfungsplan der Hochschule mit einem Programm für die Kommandozeile in
eine Liste von Prüfungsblöcken umwandeln, damit das Prüfungsamt sie prüft, ergänzt und importiert
(U20). Req. 4.1 · Arch. 8.9, 8.11 · ADR 8 · Braucht: U8, U20

**Format des Prüfungsplans** (Stand: Prüfungsplan für das Wintersemester 2026/27)

- Gelesen wird das erste Tabellenblatt einer `.xlsx`-Datei. Die Überschriften stehen in der ersten
  Zeile: Block, Datum, Tag, Von, Bis, Fach, Semester, Prüfer*in, Raum und Update. Gebraucht werden
  nur Datum, Von, Fach, Semester und Prüfer*in. IDs enthält der Plan nicht.
- Zeilen mit denselben Prüfern, demselben Datum und demselben Beginn (Von) sind ein Prüfungsblock.
  Die Reihenfolge der Prüfer zählt nicht, Bis und Block auch nicht.
- **Namen:** stehen in Fach und bleiben, wie sie im Plan stehen, auch "WPF" am Anfang und Zusätze
  wie `_20202` am Ende. Nur Leerzeichen am Rand und doppelte Leerzeichen fallen weg. Haben die
  Zeilen eines Prüfungsblocks verschiedene Namen, bleiben alle erhalten, in der Reihenfolge der
  Zeilen.
- **Studiengänge:** stehen in Semester, getrennt durch Kommas, oft mit einem Fachsemester dahinter
  (AI-B3, MUK-B4bis7). Das Fachsemester wird ignoriert. SZ (Sprachenzentrum) und StartING sind keine
  Studiengänge und werden übergangen, jedes andere unbekannte Kürzel ist ein Fehler.
- **Prüfer:** nur Nachnamen, getrennt durch Kommas. Teilen sich mehrere einen Nachnamen, steht der
  Anfang des Vornamens dahinter (FinkS).
- **Art der Bewertung:** fehlt.
- Die Beispieldatei für die Tests entsteht mit dieser Story und enthält nur erfundene Namen. Der
  echte Plan kommt nicht ins Repository.

**Umwandlung**

- Das Programm schreibt eine `.xlsx`-Datei im Format von U20, mit einem Prüfungsblock pro Zeile.
  Jede Zeile bekommt eine neue, zufällige ID. Ein Test importiert die Liste aus der Beispieldatei,
  und keine Zeile wird abgelehnt.
- Prüfer werden nach Req. 4.1 zugeordnet. Gesucht wird unter allen Personen mit der Rolle Prüfer,
  mit der Vereinheitlichung, die U8 für den Namensabgleich beschreibt. Bei genau einem Treffer steht
  die Kennung in der Liste. Sonst fehlt dieser Prüfer dort, und das Prüfungsamt ergänzt ihn. Eine
  Zuordnung kann falsch sein, wenn von zwei Personen gleichen Namens nur eine bekannt ist.
- **Zur Kontrolle** hat jede Zeile drei weitere Spalten, die der Import übergeht (U20): die Prüfer,
  wie sie im Plan stehen, die zugeordneten Personen mit Vorname, Nachname und Kennung, und die
  Einträge ohne Kennung. So sieht das Prüfungsamt in Excel, wer hinter einer Kennung steht und wo
  eine fehlt, und bestätigt die Zuordnungen vor dem Import (Req. 4.1).
- **Gleiche Namen zur selben Zeit:** Haben mehrere Prüfungsblöcke des Plans dasselbe Datum,
  denselben Beginn und dieselben Namen, fasst das Programm sie nicht zusammen, denn ein Upload
  ersetzt alle Bewertungen eines Prüfungsblocks (Req. 4.3). Es schreibt alle in die Liste und
  kennzeichnet sie in einer weiteren Spalte. Das Prüfungsamt gibt ihnen in der Liste verschiedene
  Namen, sonst lehnt der Import alle bis auf den ersten ab (U20). Ein Test mit einer zweiten
  Beispieldatei belegt das.
- Als Art der Bewertung steht überall `benotet`. Das Prüfungsamt ändert sie in der Liste.
- Bei einem Fehler im Plan entsteht keine Liste. Alle Fehler stehen gleichzeitig da, jeder mit der
  Nummer der Zeile.
- Was das Programm auf der Konsole ausgibt, nennt keine Namen (Arch. 8.11).
- ADR 8 (nennt noch U20), Arch. 8.9, der Eintrag "Prüfungsplan" im Glossar und die "Liste offener
  Zuordnungen" in Arch. 3.1 beschreiben danach den neuen Stand.
- Das Programm wandelt den echten Plan ohne Fehler um, und das Prüfungsamt importiert die geprüfte
  Liste. *(von Hand)*

**Bei der Planung zu klären**

- **Zahlen aus dem echten Plan** für das Wintersemester 2026/27, nur zu seinem Aufbau:
  - 1064 Zeilen ergeben 640 Prüfungsblöcke. Die Regel dieser Story und die frühere (derselbe Wert in
    Block, dieselben Prüfer) ergeben dieselben Gruppen.
  - In 7 Prüfungsblöcken stehen dieselben Prüfer in anderer Reihenfolge. In 36 enden die Zeilen zu
    verschiedenen Zeiten. 284 Zeilen haben keinen Wert in Block, und 84 Werte von Block kommen mit
    verschiedenen Prüfern vor.
  - 461 Prüfungsblöcke haben einen Namen, 114 zwei, 40 drei, 16 vier, 5 fünf, 3 sechs und einer
    sieben. Der längste Name hat 90 Zeichen.
  - In 12 Zeilen enthält der Eintrag für die Prüfer ein Leerzeichen. 30 Einträge enden mit dem
    Anfang eines Vornamens.
  - 45 Zeilen haben einen Wert in Update: Der Plan ändert sich, nachdem er veröffentlicht ist.
  - Datum ist eine Zelle mit Datum und Uhrzeit, Von und Bis sind Zeitzellen. Viele leere Zellen
    enthalten einen leeren Text.
  - 13 Gruppen von Prüfungsblöcken haben dasselbe Datum, denselben Beginn und dieselben Namen, aber
    verschiedene Prüfer: 12 Paare und eine Gruppe aus drei, zusammen 27 Prüfungsblöcke. Jeder davon
    hat nur einen Namen. In allen Gruppen unterscheiden sich die Studiengänge, in 10 haben die
    Prüfungsblöcke keinen Prüfer gemeinsam.
- **Woher die Prüfer kommen:** Das Programm braucht alle Personen mit der Rolle Prüfer. Als
  Wartungsbefehl auf der VM fragt es das Benutzerverzeichnis. "Genau ein Treffer" muss unter allen
  gelten. Die Grenze von 20 Treffern aus U6 darf diese Suche nicht abschneiden, und eine Quelle
  kennt die Vereinheitlichung aus U8 nicht. ADR 8 nennt die Abfrage, die das Programm verwendet.
  Außerhalb der VM bräuchte es eine Datei mit den Prüfern. Den echten Plan wandeln nur der
  Entwickler oder der Betrieb um, nie ein Coding Agent
  ([CONTRIBUTING.md](../CONTRIBUTING.md#production-and-credentials)).
- **Abgleich der Nachnamen:** Vorschlag: Ein Eintrag passt zu einem Prüfer, wenn er dessen
  Nachnamen gleicht. Gibt es keinen solchen Prüfer, passt er auch, wenn er mit dem Nachnamen beginnt
  und der Rest ein Anfang des Vornamens ist (FinkSa).
- **Kürzel der Studiengänge:** Der Plan schreibt `AI-B3` und `MUK-B4bis7`. Vorschlag: Das Programm
  sucht einen solchen Wert in der Liste der Studiengänge. Ein Kürzel, das genau passt, gewinnt.
  Sonst zählt eines, das am Anfang steht und nur ein Fachsemester übrig lässt. Sind zwei Lesarten
  möglich, meldet es einen Fehler und rät nicht. Mit dieser Regel sind alle 269 Werte des echten
  Plans eindeutig. Die Regel "keine Ziffer am Ende" in `StudiengangId` und U6 braucht U3 weiterhin.
- **Geänderter Plan:** Jede Umwandlung vergibt neue IDs, die Liste aus einem geänderten Plan trifft
  also keinen vorhandenen Prüfungsblock. Der Import lehnt ihre Zeilen ab, soweit es sie unverändert
  schon gibt, und legt die mit anderem Datum, Beginn oder Namen neu an. Gedacht ist es anders: Das
  Prüfungsamt pflegt nach dem ersten Import seine Liste weiter und trägt Änderungen des Plans dort
  von Hand ein (U20). Soll das Programm das später übernehmen, braucht es die vorige Liste als
  Eingabe, um deren IDs zu übernehmen.
- Die Vereinheitlichung von Namen: siehe U8.

### U27 Pilot

Als Prüfungsamt möchte ich das System mit wenigen echten Prüfungsblöcken erproben, bevor es alle
nutzen. Braucht: U1 bis U19, U22 bis U26, U29, U32 bis U34, ein Benutzerverzeichnis mit echten Daten
(U21 oder S3) und die dort noch offenen Kontrollen von Hand

- Der Pilot läuft wie in Req. 3 beschrieben. *(von Hand)*
- Einbezogen sind das Prüfungsamt und einige Prüfer mit ihren echten Dateien. *(von Hand)*
- Die Liste der Studiengänge (U6) ist vollständig. *(von Hand)*
- Prüfer vergleichen eine vorher festgelegte Stichprobe von Zeilen **ohne** Warnung mit ihren
  eigenen Unterlagen. Festgehalten werden nur Anzahlen: geprüfte Zeilen, Warnungen, falsche
  Warnungen, übersehene Verwechslungen. *(von Hand)*
- Vor dem Start steht fest, wer über Beginn und Freigabe für alle entscheidet. Diese Person hat die
  offenen externen Fragen aus Req. 7 für den Piloten bewertet. *(von Hand)*
- Ergebnis und offene Fehler sind festgehalten. *(von Hand)*
- **Eventformate vor dem Start:** Die Formate und ihre Beispiele werden einmal durchgesehen. Mit dem
  ersten Event des Piloten gilt die Regel der
  [Definition of Done](../CONTRIBUTING.md#definition-of-done) ohne Ausnahme: Ein Format wird nicht
  mehr geändert, sondern bekommt eine neue Version (ADR 5). *(von Hand)* Die Durchsicht beantwortet:
  - Muss die Historie (U18) zeigen, welche Aktion ein Event geschrieben hat? Dieselben Typen
    entstehen bei verschiedenen Aktionen: eine Bewertung beim Upload (U9) oder bei einer einzelnen
    Änderung (U15), ein Prüfungsblock über das Formular (U6) oder den Import (U20). Bisher
    unterscheidet sie nur der Wortlaut der erzeugten Begründung, und denselben Satz kann jemand
    eintippen. Wenn ja, bekommen die Events eine Spalte mit einem Namen aus einer festen Liste. Die
    erzeugte Begründung aus Req. 3 bleibt. Ein Event, das ohne die Spalte entsteht, bekommt sie nie.
  - Soll ein Event die Version von sigma nennen, die es geschrieben hat? Das hilft, die Events einer
    fehlerhaften Version zu finden.
  - Hat jeder Text in einem Event eine Höchstlänge?
- **Gespeicherte Folgen von Events:** Sobald die Formate feststehen, entstehen einige Folgen von
  Events mit ihrem erwarteten Endstand. Ein Test liest sie über die echte Datenbank und vergleicht
  den Stand und die abgeleiteten Tabellen. Die Beispieldateien prüfen je ein Format. Dieser Test
  prüft, dass Lesen, `evolve` und die abgeleiteten Tabellen nach einer Änderung noch
  zusammenpassen.

Ist U20 noch nicht fertig, werden die Prüfungsblöcke für den Piloten von Hand angelegt (U6).

### U28 Für alle freigeben

Als Hochschule möchte ich das System zum Termin für alle nutzen. Req. 1 · Braucht: U27

- Die in U27 benannte Person hat anhand der Ergebnisse des Piloten die Freigabe erteilt. *(von
  Hand)*
- Fehler aus dem Piloten, die Noten, Rechte oder Bedienbarkeit betreffen, sind behoben.
- Alle Prüfungsblöcke des Semesters sind im Katalog, per Import (U20) oder von Hand. *(von Hand)*
- Die Vertretung des Betriebs ist benannt und kann das System neu starten und ein Backup einspielen.
  *(von Hand)*

### Benchmarking

- 5000 Studenten, 200 Prüfer, 50 Prüfungsamtmitarbeiter
- Jeder Student schreibt jedes Semester 10 Prüfungen
- Benchmark geht über 10 Semester, Benutzer bleiben konstant
- Benchmarks für:
  - Lookup alle Prüfungen eines Studenten
  - Lookup alle Prüfungsblöcke eines Prüfers
  - Eintragen der Bewertungen eines Prüfungsblocks für 20 Studenten
  - Ändern einer einzelnen Bewertung
  - TODO: weitere sinnvolle Benchmarks?
- Wir messen die Zeiten nach jedem Semester. Wir wollen sicherstellen, dass mit wachsender
  Datenmenge die Zeite nicht linear nach oben gehen sondern weitestgehend konstant bleiben.
- Außerdem messen wir die Größe der Datenbank nach jedem Semester

## Später

Diese Stories sind für den Produktivstart nicht nötig. Ihre Kriterien werden vor der Umsetzung
ergänzt.

- **S1 Vollständiger Export:** Als Betrieb möchte ich alle Daten mit einem Wartungsbefehl
  exportieren, damit sie ins Hauptsystem zurückkönnen. Der Export enthält alle Events als JSON und
  alle aktuellen Bewertungen mit Namen als Excel-Datei. Zu klären ist, wie das Prüfungsamt ihn
  sicher erhält. Arch. 8.9
  - Bei der Planung zu klären:
    - Die globale ID der Events kommt aus einer Sequenz. Ihre Reihenfolge ist nicht die der Commits,
      "alle Events nach ID n" kann also Events auslassen. Eine Reihenfolge ist nur innerhalb eines
      Prüfungsblocks festgelegt.
    - Der Export braucht eine Beschreibung der Formate, die ohne den Code auskommt.
    - Die Excel-Datei zeigt Studiengang und Fachsemester der Studenten (Req. 6.2).
- **S2 Historie des Prüfungskatalogs:** Als Prüfungsamt möchte ich sehen, wer einen Prüfungsblock
  wann geändert hat. Die Daten entstehen schon ab U6, es fehlt nur die Ansicht.
- **S3 LDAP als Benutzerverzeichnis:** Als Betrieb möchte ich keine Dateien einspielen müssen. Das
  LDAP beantwortet dann alle Fragen aus ADR 8, oder es füllt die Benutzerdatenbank. Ist das LDAP die
  Quelle für den Start, rückt die Story nach vorn.
  - Bei der Planung zu klären:
    - Ohne die Benutzerdatenbank gibt es keinen Schutz, falls die Annahme über Kennungen (Req. 7.1)
      nicht stimmt (ADR 9).
    - Jede Anfrage liest das Benutzerverzeichnis, und die Seite eines Prüfungsblocks liest es einmal
      pro Prüfer (`Pruefungsbloecke`). Eine entfernte Quelle braucht eine Abfrage für mehrere
      Kennungen auf einmal und eine Regel für "nicht erreichbar".
- **S4 Daten löschen:** Als Datenschutzbeauftragter möchte ich, dass personenbezogene Daten nach
  Ablauf der Fristen verschwinden. Die Fristen sind noch festzulegen.
  - Bei der Planung zu klären:
    - Das Datum ist änderbar und mit ihm das Semester (Req. 4.1). Löschen nach Semester richtet
      sich deshalb nach den aktuellen Stammdaten eines Prüfungsblocks, auch bei einem entfernten.
    - Der Name einer Person oder eine Begründung lässt sich ohne Schaden durch eine Markierung
      ersetzen, weil keine Regel von ihrem Inhalt abhängt.
- **S5 Lesende Zugriffe protokollieren:** nur, falls der Datenschutzbeauftragte es verlangt.
  Verlangt er es schon zum Start, rückt die Story nach vorn.
- **S6 Bewertungen interaktiv eingeben:** Als Prüfer möchte ich Bewertungen direkt im Browser
  eintragen, statt eine Datei hochzuladen.
