# User Stories

Aufgabenliste für die Umsetzung. Was das System tut, steht in [summary.md](summary.md), wie es gebaut
wird, in [architecture.md](architecture.md) (hier kurz "Arch."). Bei Widersprüchen gelten diese beiden
Dokumente. Kürzel wie A13 verweisen auf die Festlegungen in Arch. 12.

**Für jede Story gilt zusätzlich:**

- Sie wird allein umgesetzt, in der angegebenen Reihenfolge. "Braucht" nennt die nötigen Vorgänger.
- Zu jedem Kriterium gibt es mindestens einen automatischen Test, außer es ist mit *(von Hand)* markiert.
- `./gradlew check` ist erfolgreich.
- Neue Aktionen stehen in der Rechtetabelle (Arch. 7), mit Tests für alle Rollen, auch die verbotenen.
- Neue Seiten bestehen die Prüfung mit axe und sind mit der Tastatur bedienbar.
- Neue Events haben ein Beispiel ihres JSON-Formats als Datei im Repository.
- Tests und Testdaten enthalten nur erfundene Personen. Logs enthalten keine Noten, Namen oder
  Matrikelnummern.
- Ist die Story fertig, wird sie in der Übersicht abgehakt.

## Übersicht

**Bis 20.1.2027**

- [ ] N1 Projektgerüst mit einem Prüfbefehl
- [ ] N2 Testsystem mit automatischem Deployment
- [ ] N3 Benutzerdatenbank aus Datei füllen
- [ ] N4 Testlogin, Rollen und Sitzungen
- [ ] N5 Events speichern und lesen
- [ ] N6 Prüfung anlegen
- [ ] N7 Dozent sieht seine Prüfungen
- [ ] N8 Excel-Datei prüfen
- [ ] N9 Vorschau bestätigen und Bewertungen speichern
- [ ] N10 Prüfung abschließen
- [ ] N11 Student sieht seine Noten
- [ ] N12 Login über LDAP
- [ ] N13 Fehlversuche beim Login begrenzen
- [ ] N14 Prüfungsamt findet Prüfungen
- [ ] N15 Einzelne Bewertungen ändern
- [ ] N16 Abschluss aufheben
- [ ] N17 Studierende suchen, Übersicht pro Person
- [ ] N18 Historie und gelöschte Bewertungen
- [ ] N19 Prüfung ändern und entfernen
- [ ] N20 Prüfungsplan importieren (wartet auf die Beispieldatei)
- [ ] N21 Benutzerdatenbank sicher aktualisieren
- [ ] N22 Abgeleitete Tabellen prüfen und neu berechnen
- [ ] N23 Produktivsystem aufsetzen und aktualisieren
- [ ] N24 Backup und Wiederherstellung
- [ ] N25 Überwachung und Benachrichtigung
- [ ] N26 Pflichtseiten und Barrierefreiheit
- [ ] N27 Pilot

**Später**

- [ ] S1 Vollständiger Export
- [ ] S2 Historie des Prüfungskatalogs
- [ ] S3 LDAP als Quelle der Benutzerdatenbank
- [ ] S4 Personenbezogene Daten nach Ablauf der Fristen löschen
- [ ] S5 Lesende Zugriffe protokollieren (nur falls verlangt)
- [ ] S6 Bewertungen interaktiv eingeben

## Gerüst

### N1 Projektgerüst mit einem Prüfbefehl

Als Entwickler möchte ich ein leeres, lauffähiges Projekt, damit Coding Agenten ihre Arbeit selbst
prüfen können. Arch. 2, 11

- Im neu gebauten Devcontainer läuft `./gradlew check` ohne weitere Einrichtung durch. *(von Hand)*
- Der Befehl umfasst Build, Unit-Tests, Datenbanktests gegen eine selbst gestartete Postgres-Instanz,
  einen Playwright-Test mit axe und ArchUnit.
- Die Startseite wird mit JTE erzeugt und zeigt den Commit.
- Ein ArchUnit-Test schlägt fehl, wenn eine Abhängigkeit der Tabelle in Arch. 2 widerspricht oder
  jOOQ-Typen außerhalb von `adapter.persistence` vorkommen.
- GitHub Actions führt bei jedem Push denselben Befehl aus. *(von Hand)*

### N2 Testsystem mit automatischem Deployment

Als Entwickler möchte ich den aktuellen Stand immer im Browser sehen, damit ich Fehler früh bemerke.
Arch. 11 · Braucht: N1

- Nach einem erfolgreichen Lauf auf `main` liegt ein x86-Image, benannt nach dem Commit, in der GitHub
  Container Registry. Schlägt eine Prüfung fehl, entsteht keines. *(von Hand)*
- Das Testsystem übernimmt es innerhalb von 15 Minuten und führt vorher die Migrationen aus. *(von Hand)*
- Schlägt das Deployment fehl, ist das sichtbar, und es wird nicht automatisch zurückgewechselt.
  *(von Hand)*
- Die Daten bleiben beim Deployment erhalten. *(von Hand)* Ein Befehl setzt sie auf die Ausgangsdaten
  zurück und verweigert das, wenn LDAP eingestellt ist.
- Bis die Test-VM bereitsteht, laufen dieselben Skripte auf einem anderen Rechner mit Docker.

### N3 Benutzerdatenbank aus Datei füllen

Als Betrieb möchte ich Personen aus einer CSV-Datei übernehmen, damit das System Namen, Rollen und
Matrikelnummern kennt. Arch. 5 (Zugriffsrechte), 6 · Braucht: N1

- Ein Wartungsbefehl liest das Format aus Arch. 6, auch mit Byte Order Mark, und übernimmt alles oder
  nichts.
- Abgelehnt werden doppelte Kennungen und Matrikelnummern, leere Pflichtfelder, unbekannte Rollen, eine
  fehlende Matrikelnummer bei Rolle `student` und eine vorhandene ohne diese Rolle.
- Kennungen in verschiedener Groß- und Kleinschreibung gelten als gleich.
- Nach der Übernahme wird die Datei gelöscht, außer es sind die Testdaten.
- Migrationen laufen nur über einen Wartungsbefehl mit eigenem Datenbankbenutzer.
- Die Testdaten enthalten alle Rollen, eine Person mit Dozent und Prüfungsamt, zwei Dozenten mit
  gleichem Nachnamen sowie Namen mit Umlaut, Akzent, Bindestrich und mehreren Vornamen.

### N4 Testlogin, Rollen und Sitzungen

Als Benutzer möchte ich mich anmelden und nur sehen, was zu meiner Rolle passt. Arch. 6, 7 ·
Braucht: N3

- Mit Testbenutzern zeigt jede Seite "TESTSYSTEM". Mit der Einstellung LDAP gibt es keine Testbenutzer.
- Wer in der Benutzerdatenbank fehlt oder keine Rolle hat, bekommt keinen Zugang und eine Meldung, die
  das sagt.
- Das Prüfungsamt lässt sich über die Konfiguration festlegen. Eine dort genannte Person, die in der
  Benutzerdatenbank fehlt oder inaktiv ist, bekommt die Rolle nicht.
- Rollen und Aktivstatus werden bei jeder Anfrage gelesen: Wird einer angemeldeten Person die einzige
  Rolle entzogen, endet ihre Sitzung bei der nächsten Anfrage.
- Weicht die Matrikelnummer in der Benutzerdatenbank von der in der Sitzung ab, endet die Sitzung.
- Sitzungen enden nach 30 Minuten ohne Aktivität und spätestens nach 8 Stunden. Vorher erscheint ein
  Hinweis, bei Inaktivität mit einem Knopf zum Verlängern.
- Formulare ohne gültiges CSRF-Token werden abgelehnt. Cookies sind `SameSite`, `Secure` und `HttpOnly`.
- Die Rechtetabelle steht an einer Stelle in `application`.

## Durchstich

### N5 Events speichern und lesen

Als Prüfungsamt möchte ich, dass jede Änderung unveränderlich festgehalten wird, damit Noten
revisionssicher sind. Arch. 4, 5 · Braucht: N3

- Jedes Event enthält globale ID, Stream und Nummer, Zeitpunkt vom Server, Benutzer mit Rolle,
  Vorgangs-ID und Begründung.
- Der Datenbankbenutzer der Anwendung kann auf `events` kein `UPDATE`, `DELETE` oder `TRUNCATE`
  ausführen.
- Zwei gleichzeitige Änderungen derselben Prüfung laufen nacheinander. Die zweite wird gegen das
  Ergebnis der ersten geprüft.
- Schlägt das Aktualisieren der abgeleiteten Tabellen fehl, wird auch kein Event gespeichert.
- Ein unbekanntes oder ungültiges Event führt beim Lesen zu einem Fehler.
- Das Repository listet alle Eventtypen und ihre Versionen. Die CI meldet, wenn etwas hinzukommt.

### N6 Prüfung anlegen

Als Prüfungsamt möchte ich eine einzelne Prüfung anlegen, damit Dozenten Bewertungen hochladen können.
Arch. 3, 4, 9 · Braucht: N4, N5

- Eingegeben werden Semester, ID, Name, Datum, Dozenten, Art der Bewertung und Studiengänge. Das
  aktuelle Semester ist vorbelegt und kommt aus der Einstellung auf der VM.
- Dozenten werden über eine Suche gewählt. Personen ohne Rolle Dozent und inaktive Personen werden
  abgelehnt, auch bei verändertem Formular.
- Dieselbe ID im selben Semester wird abgelehnt, in einem anderen Semester ist sie erlaubt.
- Die neue Prüfung hat den Zustand *ohne Bewertungen*.

### N7 Dozent sieht seine Prüfungen

Als Dozent möchte ich meine Prüfungen mit ihrem Zustand sehen, damit ich weiß, was noch fehlt.
Arch. 7, 9 · Braucht: N6

- Die Liste zeigt nur zugeordnete Prüfungen des gewählten Semesters. Wählbar sind voriges, aktuelles und
  kommendes Semester, vorbelegt ist das aktuelle.
- Jede Prüfung zeigt einen der drei Zustände.
- Eine fremde und eine nicht vorhandene Prüfung liefern dieselbe Antwort.
- Eine ältere eigene Prüfung bleibt über ihren Link erreichbar (A15).

### N8 Excel-Datei prüfen

Als Dozent möchte ich bei einer fehlerhaften Datei alle Fehler auf einmal sehen, damit ich sie in einem
Durchgang korrigieren kann. Arch. 4 (Namensabgleich), 8 · Braucht: N7

- Jede Zeile der beiden Tabellen in Arch. 8 (Überschriften und Besonderheiten beim Lesen) ist durch einen
  Test mit einer Datei abgedeckt.
- Unbekannte oder doppelte Matrikelnummern, ungültige Bewertungen, fehlende Spalten, leere Pflichtfelder
  und Dateien ohne Bewertung führen zur Ablehnung der ganzen Datei. Alle Fehler stehen mit Zeilennummer da.
- Eine Bewertung, die nicht zur Art der Bewertung passt, ist ein Fehler.
- Der Namensabgleich meldet keine Abweichung bei den in Arch. 4 genannten Schreibweisen, aber bei einem
  anderen Nachnamen.
- Für nicht mehr aktive Studierende sind Bewertungen erlaubt (A11).
- Zip-Bomben, Makros und externe Verweise richten keinen Schaden an.
- Eine leere Vorlage steht zum Herunterladen bereit. Ausgefüllt wird sie ohne Fehler angenommen.

### N9 Vorschau bestätigen und Bewertungen speichern

Als Dozent möchte ich vor dem Speichern sehen, was sich ändert, damit ich Verwechslungen bemerke.
Arch. 4, 5, 8 · Braucht: N8

- Die Vorschau zeigt Name, ID und Datum der Prüfung, die Anzahl der Einträge, alle Bewertungen, neue,
  geänderte und wegfallende Einträge sowie abweichende Namen im Vergleich.
- Abweichende Namen und wegfallende Einträge müssen jeweils einmal ausdrücklich bestätigt werden.
- Vor der Bestätigung wird nichts gespeichert.
- Gespeichert wird ein Event pro neuer, geänderter oder gelöschter Bewertung, alle mit derselben
  Vorgangs-ID und automatischer Begründung.
- Jede bestätigte Abweichung erzeugt `AbweichenderNameBestaetigt`, auch bei gleicher Bewertung (A9).
- Hat sich die Prüfung oder ein angezeigter Name seit der Vorschau geändert, wird nichts gespeichert,
  sondern eine neue Vorschau gezeigt.
- Doppelte Matrikelnummern und eine falsche Prüfung im Formular werden abgelehnt.
- Vorschauen in zwei Tabs stören sich nicht. Eine Vorschau mit 2000 Zeilen lässt sich bestätigen.
- Nach dem Speichern sieht der Dozent alle Bewertungen der Prüfung.
- Auch das Prüfungsamt kann hochladen, für jede Prüfung.

### N10 Prüfung abschließen

Als Dozent möchte ich eine Prüfung abschließen, damit Studierende ihre Noten sehen. Arch. 4 ·
Braucht: N9

- Abschließen geht nur mit mindestens einer Bewertung (A4) und nur einmal.
- Wurde seit der Anzeige etwas hochgeladen, wird der Abschluss abgelehnt und der neue Stand gezeigt.
- Danach sind keine Uploads mehr möglich, weder durch Dozenten noch durch das Prüfungsamt.
- Der Dozent sieht die Bewertungen weiterhin.
- Auch das Prüfungsamt kann abschließen.

### N11 Student sieht seine Noten

Als Student möchte ich meine Noten sehen, sobald eine Prüfung abgeschlossen ist. Arch. 7 · Braucht: N10

- Angezeigt werden nur eigene Bewertungen aus abgeschlossenen Prüfungen.
- Die Matrikelnummer kommt aus der Sitzung. Ein Wert in der Anfrage hat keine Wirkung.
- Gelöschte Bewertungen erscheinen nicht.
- Nicht mehr aktive Studierende sehen ihre Noten weiterhin (A12).
- Ein UI-Test spielt den ganzen Ablauf durch: anlegen, hochladen, abschließen, Note ansehen.

## Login

### N12 Login über LDAP

Als Benutzer möchte ich mich mit meiner Hochschulkennung anmelden. Arch. 6 · Braucht: N4

- Getestet wird gegen einen LDAP-Server im Testprozess.
- Leere Passwörter werden abgelehnt, ohne das LDAP zu fragen. Sonderzeichen in der Kennung verändern den
  Suchfilter nicht. Kein oder mehr als ein Treffer führt zur Ablehnung.
- Ein ungültiges Zertifikat verhindert die Verbindung.
- Bei Studierenden wird abgelehnt, wenn das LDAP keine, eine ungültige, mehrere oder eine andere
  Matrikelnummer liefert als die Benutzerdatenbank.
- Ist das LDAP nicht erreichbar, lautet die Meldung "Anmeldung zurzeit nicht möglich".
- Der Login gelingt von der Produktiv-VM aus, auch mit einem echten studentischen Konto. *(von Hand,
  durch den Entwickler)*

### N13 Fehlversuche beim Login begrenzen

Als Benutzer möchte ich nicht aus allen Hochschuldiensten ausgesperrt werden, weil jemand meine Kennung
ausprobiert. Arch. 6 · Braucht: N12

- Nach drei Fehlversuchen in 15 Minuten wird das LDAP für diese Kennung nicht mehr gefragt. Die Wartezeit
  wächst bis höchstens 15 Minuten.
- Verschiedene Schreibweisen derselben Kennung zählen zusammen.
- Alle Schwellen sind Einstellungen.
- Drei Sperren einer Kennung an einem Tag und mehr als 200 Fehlversuche pro Stunde insgesamt werden als
  Auffälligkeit gemeldet. Bis N25 genügt dafür das Log.

## Prüfungsamt

### N14 Prüfungsamt findet Prüfungen

Als Prüfungsamt möchte ich alle Prüfungen filtern und durchsuchen, damit ich den Stand überblicke.
Arch. 9 · Braucht: N7

- Wählbar sind voriges, aktuelles, kommendes und alle Semester.
- Es gibt Filter nach Studiengang und nach fehlendem Dozenten sowie eine Suche über den Namen.
- Filter und Suche funktionieren auch ohne JavaScript.
- Suchbegriffe stehen nicht in der URL.

### N15 Einzelne Bewertungen ändern

Als Prüfungsamt möchte ich nach dem Abschluss einzelne Bewertungen hinzufügen, ändern und löschen, damit
Fehler korrigiert werden können. Arch. 4, 5 · Braucht: N10

- Alle drei Aktionen gehen nur nach dem Abschluss (A3) und nur mit Begründung.
- Haben zwei Personen dieselbe Bewertung offen, wird die zweite Änderung abgelehnt und der neue Wert
  gezeigt. Änderungen an verschiedenen Bewertungen stören sich nicht.
- Beim Hinzufügen wird abgelehnt, wenn sich die Prüfung seit der Anzeige geändert hat. Die Eingaben
  bleiben erhalten.
- Wird die letzte Bewertung gelöscht, hebt das den Abschluss im selben Vorgang auf (A13). Der Dialog
  kündigt das an. Die Prüfung ist danach *ohne Bewertungen*, und die Neuberechnung aus den Events ergibt
  denselben Stand.
- Wird der Person die Rolle Prüfungsamt entzogen, während ein Formular offen ist, entsteht beim Absenden
  kein Event.

### N16 Abschluss aufheben

Als Prüfungsamt möchte ich einen irrtümlichen Abschluss aufheben, damit der Dozent neu hochladen kann.
Arch. 4 · Braucht: N10

- Aufheben geht nur bei abgeschlossenen Prüfungen und nur mit Begründung (A8).
- Danach sehen Studierende die Bewertungen nicht mehr, und ein neuer Upload ist möglich.
- Dozenten können den Abschluss nicht aufheben.

### N17 Studierende suchen, Übersicht pro Person

Als Prüfungsamt möchte ich zu einer Person alle Bewertungen sehen, damit ich Auskunft geben kann.
Arch. 9 · Braucht: N10

- Gesucht wird nach Vorname, Nachname und Matrikelnummer.
- Die Übersicht zeigt alle Bewertungen der Person nach Semester, mit dem Zustand der Prüfung.
- Auch nicht mehr aktive Personen werden gefunden und sind als solche erkennbar.
- Namen, Matrikelnummern und Suchbegriffe stehen nicht in der URL.

### N18 Historie und gelöschte Bewertungen

Als Prüfungsamt möchte ich sehen, wer eine Bewertung wann und warum geändert hat. Arch. 4, 5 ·
Braucht: N15

- Die Historie zeigt Zeitpunkt, Benutzer, alten und neuen Wert, Begründung und bestätigte abweichende
  Namen.
- Gelöschte Bewertungen stehen auf der Seite der Prüfung getrennt von den gültigen. Ihre Historie lässt
  sich öffnen.
- Dozenten und Studierende haben keinen Zugriff.

## Katalog

### N19 Prüfung ändern und entfernen

Als Prüfungsamt möchte ich falsche Angaben im Katalog korrigieren. Arch. 4, 5 · Braucht: N9

- Alle Angaben außer ID und Semester sind änderbar. Die Art der Bewertung ist gesperrt, solange
  Bewertungen vorhanden sind.
- Eine neue Zuordnung gibt einem Dozenten sofort Zugriff, eine entfernte entzieht ihn sofort.
- Entfernen geht nur, wenn die Prüfung nie eine Bewertung hatte (A2).
- Eine entfernte Prüfung kann mit derselben ID neu angelegt werden (A10). Ein vorher geöffnetes Formular
  zum Ändern oder Entfernen wird dann abgelehnt, auch bei gleichen Angaben.

### N20 Prüfungsplan importieren

Als Prüfungsamt möchte ich den Prüfungsplan als Datei einlesen, damit ich nicht jede Prüfung von Hand
anlegen muss. Arch. 9 · Braucht: N19 und eine Beispieldatei des Prüfungsplans

- Das Dateiformat ist in Arch. 9 festgehalten, die Beispieldatei liegt als Testdatei im Repository.
- Die Vorschau zeigt alle Prüfungen mit vorgeschlagenen Dozenten und Art der Bewertung. Vorschläge lassen
  sich abwählen, die Art der Bewertung ändern (A17).
- Vor der Bestätigung entstehen weder Prüfungen noch Rechte. Ein abgewählter Dozent hat auch danach
  keinen Zugriff.
- Bei mehreren gleichnamigen Dozenten wird niemand vorgeschlagen.
- Offene Zuordnungen stehen danach in einer Liste, auch zum Herunterladen.
- Existiert eine ID im Semester schon, wird nichts importiert.
- Ein Plan in realistischer Größe lässt sich in einem Schritt bestätigen.

## Betrieb

### N21 Benutzerdatenbank sicher aktualisieren

Als Betrieb möchte ich die Personendaten regelmäßig aktualisieren, ohne dass jemand fremde Noten oder
Rechte bekommt. Arch. 6 · Braucht: N4, N7, N11

- Wer in der Datei fehlt, wird inaktiv, behält seinen Namen und verliert alle Rollen außer Student.
- Fallen mehr als 5 % der aktiven Personen weg, bricht die Aktualisierung ab. Ein Schalter erlaubt sie
  trotzdem, hebt aber die Konfliktprüfung nicht auf.
- Jeder der vier Konflikte aus Arch. 6 wird erkannt. Die Daten der betroffenen Person werden nicht
  übernommen, alle anderen schon (A16).
- Taucht die Matrikelnummer einer früheren Person bei einer neuen auf, sieht die neue deren Noten nicht,
  mit und ohne Schalter. Dasselbe gilt für Prüfungen bei einer neu vergebenen Dozentenkennung.
- Eine wegen eines Konflikts gesperrte Kennung kann sich nicht anmelden, laufende Sitzungen enden.
- Ein Wartungsbefehl löst einen Konflikt für eine einzelne Person auf. Die alte Kennung oder
  Matrikelnummer wird danach nie wieder angenommen. Bei neuer Matrikelnummer nennt der Befehl die
  betroffenen Prüfungen.
- In Produktion läuft die Aktualisierung zeitgesteuert, sobald die Quelle feststeht. *(von Hand)*

### N22 Abgeleitete Tabellen prüfen und neu berechnen

Als Betrieb möchte ich nachweisen können, dass die angezeigten Daten dem Eventlog entsprechen. Arch. 5 ·
Braucht: N10

- Ein Befehl berechnet die abgeleiteten Tabellen neu. Das Ergebnis ist mit dem vorherigen Stand gleich.
- Ein zweiter Befehl vergleicht sie mit dem Eventlog, ohne etwas zu ändern, und meldet eine von Hand
  eingebaute Abweichung.
- Der Vergleich läuft jede Nacht und nach jedem Update. *(von Hand)*

### N23 Produktivsystem aufsetzen und aktualisieren

Als Betrieb möchte ich neue Versionen ohne Datenverlust einspielen. Arch. 11 · Braucht: N2, N12, N22,
N24

- Anwendung, Postgres und Webserver laufen in getrennten Containern. Nur der Webserver ist von außen
  erreichbar, nur über HTTPS. *(von Hand)*
- Ein Update läuft in der Reihenfolge aus Arch. 11: Wartungsseite, Backup, Migration, Prüfung, Freigabe.
  Es startet nur von Hand. *(von Hand)*
- Die Rückkehr zur vorigen Version ist einmal auf dem Testsystem geprobt. *(von Hand)*
- Zugangsdaten liegen nur auf der VM.
- Die Betriebsanleitung beschreibt alle Punkte aus [technical_summary.md](technical_summary.md),
  Abschnitt Wartung.

### N24 Backup und Wiederherstellung

Als Betrieb möchte ich nach einem Ausfall höchstens eine Stunde an Änderungen verlieren. Technische
Vorgaben, Abschnitt Betrieb · Braucht: N5

- Alle 30 Minuten entsteht ein Backup, verschlüsselt mit einem öffentlichen Schlüssel, auf einem anderen
  System. Die VM kann alte Backups dort nicht löschen. *(von Hand)*
- Der private Schlüssel liegt nicht auf der VM. *(von Hand)*
- Die Wiederherstellung ist auf einem anderen Rechner geprobt, danach meldet der Vergleich mit dem
  Eventlog keine Abweichung. *(von Hand)*

### N25 Überwachung und Benachrichtigung

Als Betrieb möchte ich Probleme erfahren, bevor Benutzer sie melden. Technische Vorgaben, Abschnitt
Betrieb · Braucht: N13, N21, N22, N24

- Benachrichtigt wird bei: voller Festplatte, fehlendem oder altem Backup, ablaufendem Zertifikat,
  veralteter Benutzerdatenbank, Konflikten darin, Abweichung vom Eventlog, abgelehntem Login wegen der
  Matrikelnummer und Auffälligkeiten beim Login.
- E-Mails enthalten nur Kennung, Anlass und Zeitpunkt.
- Abgelehnte Logins wegen der Matrikelnummer werden pro Kennung höchstens einmal am Tag gemeldet.
- Ein anderes System meldet den Ausfall der VM. *(von Hand)*
- Jede Benachrichtigung ist einmal ausgelöst und angekommen. *(von Hand)*

### N26 Pflichtseiten und Barrierefreiheit

Als Benutzer möchte ich das System unabhängig von einer Behinderung nutzen können. Arch. 9, 11 ·
Braucht: alle Stories mit Oberfläche

- Datenschutzhinweise, Impressum und Erklärung zur Barrierefreiheit sind ohne Login erreichbar. Die Texte
  liefert die Hochschule.
- Jede Rolle ist auf dem Testsystem einmal nur mit Tastatur und einmal mit Screenreader durchgespielt.
  Gefundene Probleme sind behoben oder in der Erklärung genannt. *(von Hand)*

### N27 Pilot

Als Prüfungsamt möchte ich das System mit wenigen echten Prüfungen erproben, bevor es alle nutzen.
Arch. 12 (A14) · Braucht: N1 bis N26

- Der Pilot läuft auf dem Produktivsystem mit ausgewählten echten Prüfungen. Es gibt keine Probebuchungen.
  *(von Hand)*
- Einbezogen sind das Prüfungsamt und einige Dozenten mit ihren echten Dateien. *(von Hand)*
- Festgehalten ist, wie oft der Namensabgleich zu Unrecht warnt und ob er echte Verwechslungen
  übersieht, ohne Namen oder Matrikelnummern zu notieren. *(von Hand)*
- Coding Agenten bekommen keine echten Daten. Fehler werden mit erfundenen Daten nachgestellt.

Verzögert sich N20, werden die Prüfungen für den Piloten von Hand angelegt (N6).

## Später

Diese Stories sind für den Produktivstart nicht nötig. Ihre Kriterien werden vor der Umsetzung ergänzt.

- **S1 Vollständiger Export:** Als Prüfungsamt möchte ich alle Daten exportieren, damit sie ins
  Hauptsystem zurückkönnen. Der Export enthält alle Events als JSON und alle aktuellen Bewertungen als
  Excel-Datei. Arch. 11
- **S2 Historie des Prüfungskatalogs:** Als Prüfungsamt möchte ich sehen, wer eine Prüfung wann geändert
  hat. Die Daten entstehen schon ab N6, es fehlt nur die Ansicht.
- **S3 LDAP als Quelle der Benutzerdatenbank:** Als Betrieb möchte ich keine Dateien mehr einspielen
  müssen. Braucht ein Dienstkonto.
- **S4 Daten löschen:** Als Datenschutzbeauftragter möchte ich, dass personenbezogene Daten nach Ablauf
  der Fristen verschwinden. Die Fristen sind noch festzulegen.
- **S5 Lesende Zugriffe protokollieren:** nur, falls der Datenschutzbeauftragte es verlangt. Verlangt er
  es schon zum Start, rückt die Story nach vorn.
- **S6 Bewertungen interaktiv eingeben:** Als Dozent möchte ich Bewertungen direkt im Browser eintragen,
  statt eine Datei hochzuladen.
