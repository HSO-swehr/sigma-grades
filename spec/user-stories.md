# User Stories

Aufgabenliste für die Umsetzung, mit allen Details zu einzelnen Funktionen. Was das System tut,
steht in [summary.md](summary.md), wie es gebaut wird, in [architecture.md](architecture.md) (hier
kurz "Arch."). Bei Widersprüchen gelten diese beiden Dokumente.

Kürzel: U1 bis U28 sind die User Stories bis zum Produktivstart, S1 bis S6 die für später. A1 bis
A17 sind die Festlegungen in Arch. 9.2.

**Für jede Story gilt zusätzlich:**

- Sie wird allein umgesetzt, in der Reihenfolge der Übersicht. "Braucht" nennt die nötigen
  Vorgänger.
- Wartet eine Story auf etwas Externes, geht es mit der nächsten weiter, deren Vorgänger fertig
  sind. Offene Prüfungen von Hand stehen in der Übersicht hinter der Story, bis sie erledigt sind.
- Zu jedem Kriterium gibt es mindestens einen automatischen Test, außer es ist mit *(von Hand)*
  markiert.
- `./gradlew check` ist erfolgreich.
- Neue Aktionen stehen in der Rechtetabelle (Arch. 8.5), mit Tests für alle Rollen, auch die
  verbotenen.
- Neue Seiten bestehen die Prüfung mit axe und sind mit der Tastatur bedienbar.
- Für jede Kombination aus Eventtyp und Version liegt ein Beispiel als Datei im Repository. Es wird
  nie geändert oder gelöscht. Ein Test liest alle Beispiele und vergleicht mit dem erwarteten
  Objekt.
- Schreibende Aktionen haben einen Test, der die entstandenen Events vollständig prüft: Typ, alte
  und neue Werte, Benutzer, genutzte Rolle (auch bei zwei Rollen), Begründung und Nummer.
- Abgelehnte Aktionen haben einen Test, dass kein Event entsteht und die Anzeige gleich bleibt.
- Tests und Testdaten enthalten nur erfundene Personen. Logs enthalten keine Noten, Namen oder
  Matrikelnummern, auch nicht im Fehlerfall. In URLs stehen keine Namen, Matrikelnummern oder
  Suchbegriffe, auch nicht in Weiterleitungen und Downloads.
- Ein zweiter Agent hat die Änderung geprüft. Betrifft sie Login, Rechte, Eventlog, Migrationen, die
  Zuordnung zur Matrikelnummer oder bestehende Tests, steht das in der Commit-Nachricht. Der
  Entwickler prüft diese Commits spätestens vor der Freigabe für die Produktion. *(von Hand)*
- Schritte auf der Produktiv-VM führt nur der Entwickler oder der Betrieb aus, nie ein Agent.
- Ist die Story fertig, wird sie in der Übersicht abgehakt.

## Übersicht

**Bis 20.1.2027**

- [ ] U1 Projektgerüst mit einem Prüfbefehl
- [ ] U2 Testsystem mit automatischem Deployment
- [ ] U3 Benutzerdatenbank aus Datei füllen
- [ ] U4 Testlogin, Rollen und Sitzungen
- [ ] U5 Events speichern und lesen
- [ ] U6 Prüfung anlegen
- [ ] U7 Prüfer sieht seine Prüfungen
- [ ] U8 Excel-Datei prüfen
- [ ] U9 Vorschau bestätigen und Bewertungen speichern
- [ ] U10 Prüfung abschließen
- [ ] U11 Student sieht seine Noten
- [ ] U12 Login über LDAP
- [ ] U13 Fehlversuche beim Login begrenzen
- [ ] U14 Prüfungsamt findet Prüfungen
- [ ] U15 Einzelne Bewertungen ändern
- [ ] U16 Abschluss aufheben
- [ ] U17 Studenten suchen, Übersicht pro Person
- [ ] U18 Historie und gelöschte Bewertungen
- [ ] U19 Prüfung ändern und entfernen
- [ ] U20 Prüfungsplan importieren (wartet auf die Beispieldatei, blockiert U21 bis U27 nicht)
- [ ] U21 Benutzerdatenbank sicher aktualisieren
- [ ] U22 Abgeleitete Tabellen prüfen und neu berechnen
- [ ] U24 Backup und Wiederherstellung
- [ ] U23 Produktivsystem aufsetzen und aktualisieren
- [ ] U25 Überwachung und Benachrichtigung
- [ ] U26 Pflichtseiten und Barrierefreiheit
- [ ] U27 Pilot
- [ ] U28 Für alle freigeben

**Später**

- [ ] S1 Vollständiger Export
- [ ] S2 Historie des Prüfungskatalogs
- [ ] S3 LDAP als Quelle der Benutzerdatenbank
- [ ] S4 Personenbezogene Daten nach Ablauf der Fristen löschen
- [ ] S5 Lesende Zugriffe protokollieren (nur falls verlangt)
- [ ] S6 Bewertungen interaktiv eingeben

## Gerüst

### U1 Projektgerüst mit einem Prüfbefehl

Als Entwickler möchte ich ein leeres, lauffähiges Projekt, damit Coding Agenten ihre Arbeit selbst
prüfen können. Arch. 5.1, 7.3, 7.4, 8.8

- Im neu gebauten Devcontainer läuft `./gradlew check` ohne weitere Einrichtung durch. *(von Hand)*
- Der Befehl umfasst Build, Unit-Tests, Datenbanktests gegen eine selbst gestartete
  Postgres-Instanz, einen Playwright-Test mit axe und ArchUnit.
- Die Startseite wird mit JTE erzeugt und zeigt den Commit.
- Ein ArchUnit-Test schlägt fehl, wenn eine Abhängigkeit den Regeln in Arch. 5.1 widerspricht,
  jOOQ-Typen außerhalb von `adapter.persistence` vorkommen oder `domain` eine fremde Bibliothek
  nutzt.
- Ein frischer Build spielt die Migrationen in eine leere Datenbank ein und erzeugt daraus den Code
  für jOOQ. Er wird nicht eingecheckt.
- GitHub Actions führt bei jedem Push denselben Befehl aus. *(von Hand)*

### U2 Testsystem mit automatischem Deployment

Als Entwickler möchte ich den aktuellen Stand immer im Browser sehen, damit ich Fehler früh bemerke.
Arch. 7.1, 7.2, 7.5 · Braucht: U1

- Nach einem erfolgreichen Lauf auf `main` liegt ein x86-Image, benannt nach dem Commit, in der
  GitHub Container Registry. Schlägt eine Prüfung fehl, entsteht keines. *(von Hand)*
- Das Testsystem fragt alle 15 Minuten nach einem neuen Image und führt vor dem Start die
  Migrationen aus. *(von Hand)*
- Schlägt das Deployment fehl, ist das sichtbar, und es wird nicht automatisch zurückgewechselt.
  *(von Hand)*
- Die Daten bleiben beim Deployment erhalten. *(von Hand)* Ein Befehl setzt sie auf die
  Ausgangsdaten zurück. Zunächst genügt dafür ein kleiner Testbestand, ab U3 kommen die Personen aus
  der Testdatei.
- Jede Seite zeigt den Commit. *(von Hand)*
- Bis die Test-VM bereitsteht, laufen dieselben Skripte auf einem anderen Rechner mit Docker.

### U3 Benutzerdatenbank aus Datei füllen

Als Betrieb möchte ich Personen aus einer CSV-Datei übernehmen, damit das System Namen, Rollen und
Matrikelnummern kennt. Arch. 5.2.4 (Zugriffsrechte), 5.2.5 · Braucht: U1

- Ein Wartungsbefehl liest die Datei und übernimmt alles oder nichts. Ihr Pfad ist eine Einstellung.
- Das Format ist CSV in UTF-8 mit Semikolon, auch mit Byte Order Mark. Die erste Zeile enthält die
  Spaltennamen `kennung`, `vorname`, `nachname`, `rollen`, `matrikelnummer`, `studiengang`.
  - Pflicht sind Kennung, Vor- und Nachname. Der Studiengang darf fehlen.
  - Rollen sind `student`, `pruefer` und `pruefungsamt`, mehrere durch Komma getrennt.
- Abgelehnt werden doppelte Kennungen und Matrikelnummern, leere Pflichtfelder, unbekannte Rollen,
  eine fehlende Matrikelnummer bei Rolle `student` und eine vorhandene ohne diese Rolle.
- Kennungen in verschiedener Groß- und Kleinschreibung gelten als gleich.
  Leerzeichen am Rand von Matrikelnummern werden entfernt.
- Nach der Übernahme wird die Datei gelöscht, weil sie die Daten aller Personen enthält, außer es
  sind die Testdaten.
- Ein leeres Rollenfeld ist erlaubt. Die Person hat dann ohne Eintrag in der Konfiguration keine
  Rolle.
- Migrationen laufen nur über einen Wartungsbefehl mit eigenem Datenbankbenutzer. Die Anwendung
  startet keine Migration, und ihr Datenbankbenutzer kann das Schema nicht ändern.
- Die Testdaten enthalten alle Rollen, eine Person mit Prüfer und Prüfungsamt, zwei Prüfer mit
  gleichem Nachnamen sowie Namen mit Umlaut, Akzent, Bindestrich und mehreren Vornamen.

### U4 Testlogin, Rollen und Sitzungen

Als Benutzer möchte ich mich anmelden und nur sehen, was zu meiner Rolle passt. Arch. 8.4, 8.5 ·
Braucht: U3

- Mit Testbenutzern zeigt jede Seite "TESTSYSTEM" und den Commit. Mit der Einstellung LDAP gibt es
  keine Testbenutzer, und der Befehl zum Zurücksetzen der Daten aus U2 verweigert die Ausführung.
- Wer in der Benutzerdatenbank fehlt oder keine Rolle hat, bekommt keinen Zugang und eine Meldung,
  die das sagt.
- Das Prüfungsamt lässt sich über die Konfiguration festlegen. Eine dort genannte Person, die in der
  Benutzerdatenbank fehlt oder inaktiv ist, bekommt die Rolle nicht.
- Rollen und Aktivstatus werden bei jeder Anfrage gelesen: Wird einer angemeldeten Person die
  einzige Rolle entzogen, endet ihre Sitzung bei der nächsten Anfrage. Verliert eine Person mit zwei
  Rollen nur das Prüfungsamt, bleibt sie angemeldet und behält die Rechte als Prüfer.
- Weicht die Matrikelnummer in der Benutzerdatenbank von der in der Sitzung ab, endet die Sitzung.
- Sitzungen enden nach 30 Minuten ohne Aktivität und spätestens nach 8 Stunden. Vorher erscheint ein
  Hinweis, bei Inaktivität mit einem Knopf zum Verlängern.
- Formulare ohne gültiges CSRF-Token werden abgelehnt. Cookies sind `SameSite`, `Secure` und
  `HttpOnly`.
- Die Content Security Policy erlaubt nur eigene Skripte, htmx wird selbst ausgeliefert. Namen mit
  HTML werden als Text angezeigt. Dasselbe wird später für Dateiinhalte (U8) und Begründungen (U15)
  geprüft.
- Die Rechtetabelle steht an einer Stelle in `application`.

## Durchstich

### U5 Events speichern und lesen

Als Prüfungsamt möchte ich, dass jede Änderung unveränderlich festgehalten wird, damit Noten
revisionssicher sind. Arch. 5.2.2, 5.2.4, 6.1, 8.1 bis 8.3 ·
Braucht: U3

- Jedes Event enthält globale ID, Stream und Nummer, Zeitpunkt vom Server, Benutzer mit Rolle,
  Vorgangs-ID und Begründung.
- Der Datenbankbenutzer der Anwendung kann auf `events` kein `UPDATE`, `DELETE` oder `TRUNCATE`
  ausführen.
- Zwei gleichzeitige Änderungen derselben Prüfung laufen nacheinander. Die zweite wird gegen das
  Ergebnis der ersten geprüft.
- Die Datenbank weist ein zweites Event mit gleichem Stream und gleicher Nummer zurück.
- Schlägt das Aktualisieren der abgeleiteten Tabellen fehl, wird auch kein Event gespeichert.
- Ein unbekanntes oder ungültiges Event führt beim Lesen zu einem Fehler.
- Das Repository listet alle Eventtypen und ihre Versionen. Kommt etwas hinzu, verlangt der Test
  einen Eintrag in den Notizen zum Release, dass eine Rückkehr zur vorigen Version nicht mehr geht.

### U6 Prüfung anlegen

Als Prüfungsamt möchte ich eine einzelne Prüfung anlegen, damit Prüfer Bewertungen hochladen
können. Arch. 5.2.1 bis 5.2.3, 8.7 · Braucht: U4, U5

- Eingegeben werden Semester, ID, Name, Datum, Prüfer, Art der Bewertung und Studiengänge. Das
  aktuelle Semester ist vorbelegt und kommt aus der Einstellung auf der VM.
- Prüfer werden über eine Suche gewählt. Personen ohne Rolle Prüfer und inaktive Personen werden
  abgelehnt, auch bei verändertem Formular.
- Dieselbe ID im selben Semester wird abgelehnt, in einem anderen Semester ist sie erlaubt.
- Die neue Prüfung hat den Zustand *ohne Bewertungen*.

### U7 Prüfer sieht seine Prüfungen

Als Prüfer möchte ich meine Prüfungen mit ihrem Zustand sehen, damit ich weiß, was noch fehlt. Arch.
5.2.1, 8.5 · Braucht: U6

- Die Liste zeigt nur zugeordnete Prüfungen des gewählten Semesters. Wählbar sind voriges, aktuelles
  und kommendes Semester, vorbelegt ist das aktuelle.
- Jede Prüfung zeigt einen der drei Zustände.
- Eine fremde und eine nicht vorhandene Prüfung liefern dieselbe Antwort, bei jeder Aktion.
- Eine eigene Prüfung außerhalb der drei Semester bleibt über ihren Link lesbar (A15).

### U8 Excel-Datei prüfen

Als Prüfer möchte ich bei einer fehlerhaften Datei alle Fehler auf einmal sehen, damit ich sie in
einem Durchgang korrigieren kann. Arch. 5.2.6, 6.2 · Braucht: U7

**Format der Datei**

- Gelesen wird das erste Tabellenblatt einer `.xlsx`-Datei. Zusätzliche Spalten werden ignoriert und
  nicht gespeichert.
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
- Fehler sind:
  - eine Zelle im Format Datum (aus "1.3" wurde der 1. März), mit Hinweis auf die Ursache
  - eine Note mit weiteren Nachkommastellen (1,34), gerundet wird nicht
  - eine Matrikelnummer mit Nachkommastellen
  - eine Formel ohne gespeicherten Wert
  - `.xls` oder `.csv`, mit Hinweis auf das richtige Format
  - Dateien, die größer als 5 MB oder mit Passwort geschützt sind
- Jeder dieser Fälle ist durch einen Test mit einer Datei abgedeckt, auch zusätzliche Spalten und
  ein zweites Tabellenblatt.

**Prüfung der Zeilen**

- Unbekannte oder doppelte Matrikelnummern, ungültige Bewertungen, fehlende Spalten, leere
  Pflichtfelder und Dateien ohne Bewertung führen zur Ablehnung der ganzen Datei. Alle Fehler stehen
  mit Zeilennummer da, Fehler der ganzen Datei ohne.
- Bei unbekannter Matrikelnummer nennt die Meldung den Ausweg: Zeile weglassen und hochladen,
  das Prüfungsamt ergänzt die Bewertung nach dem Abschluss, sobald die Person in der
  Benutzerdatenbank steht. Bleibt sonst keine Zeile übrig: erst die Benutzerdatenbank aktualisieren
  lassen, dann hochladen.
- 2000 Bewertungen plus Kopfzeile sind erlaubt, 2001 nicht.
- Alle Werte aus [summary.md](summary.md) werden angenommen, auch `krank`, `fehlt` und `taeuschung`.
  Andere Noten wie 1,5 und Werte der falschen Art der Bewertung sind Fehler.
- Der Namensabgleich soll eine falsche Matrikelnummer erkennen, nicht jede andere Schreibweise.
  Meldet er zu viel, geht der echte Zahlendreher unter. Die Testdaten bilden alle Fälle nach.
  - Keine Abweichung: Groß- und Kleinschreibung, zusätzliche Leerzeichen, Bindestrich statt
    Leerzeichen, Umlaute und Akzente (Müller und Mueller, René und Rene), nur ein Teil der
    Vornamen, wenn mindestens einer übereinstimmt, vertauschter Vor- und Nachname
  - Abweichung: ein anderer Nachname, ganz andere Vornamen
- Für nicht mehr aktive Studenten sind Bewertungen erlaubt (A11).
- Zip-Bomben, Makros und externe Verweise richten keinen Schaden an.
- Eine leere Vorlage steht zum Herunterladen bereit. Ihre Notenspalte ist als Text formatiert.
  Ausgefüllt wird sie ohne Fehler angenommen.

### U9 Vorschau bestätigen und Bewertungen speichern

Als Prüfer möchte ich vor dem Speichern sehen, was sich ändert, damit ich Verwechslungen bemerke.
Arch. 5.2.2, 5.2.3, 6.1, 6.2, 8.2 · Braucht: U8

- Die Vorschau zeigt Name, ID und Datum der Prüfung, die Anzahl der Einträge, alle Bewertungen,
  neue, geänderte und wegfallende Einträge sowie abweichende Namen im Vergleich.
- Abweichende Namen und wegfallende Einträge müssen jeweils einmal ausdrücklich bestätigt werden.
  Die eine Bestätigung ersetzt die andere nicht.
- Vor der Bestätigung wird nichts gespeichert.
- Der Upload ersetzt den bisherigen Stand: Neue Zeilen werden eingetragen, abweichende geändert,
  fehlende gelöscht, gleiche ignoriert. Gespeichert wird ein Event pro geänderter Bewertung, alle
  mit derselben Vorgangs-ID und automatischer Begründung.
- Jede bestätigte Abweichung erzeugt `AbweichenderNameBestaetigt`, auch bei gleicher Bewertung (A9).
  Bei gleicher Bewertung entsteht nur dieses Event, `lastEvent` bleibt unverändert.
- Ein Test lädt eine Datei mit neuem, geändertem, wegfallendem und gleichem Eintrag hoch. Schlägt
  der letzte Schreibschritt fehl, bleibt alles unverändert.
- Hat sich die Prüfung oder ein angezeigter Name seit der Vorschau geändert, wird nichts
  gespeichert, sondern eine neue Vorschau gezeigt.
- Beim Bestätigen wird alles erneut geprüft. Eine leere Liste, doppelte oder unbekannte
  Matrikelnummern, unzulässige Bewertungen und eine falsche Prüfung im Formular werden abgelehnt.
- Doppelte Matrikelnummern werden gesucht, bevor aus den Zeilen eine `Map` entsteht, beim Lesen der
  Datei und des Formulars. Sonst ginge eine Zeile unbemerkt verloren.
- Das Formular enthält zu jeder Abweichung die Matrikelnummer und den angezeigten Namen aus der
  Benutzerdatenbank. Nur wenn beides noch stimmt, gilt sie als bestätigt. `decide` vergleicht die
  Namen selbst und lehnt unbestätigte Abweichungen ab.
- Verliert der Prüfer nach der Vorschau die Zuordnung, sieht er beim Bestätigen keine Daten mehr.
  Wurde die Prüfung inzwischen abgeschlossen, wird abgelehnt.
- Vorschauen in zwei Tabs stören sich nicht. Eine Vorschau mit 2000 Zeilen lässt sich bestätigen.
- Nach dem Speichern sieht der Prüfer alle Bewertungen der Prüfung.
- Auch das Prüfungsamt kann hochladen, für jede Prüfung.

### U10 Prüfung abschließen

Als Prüfer möchte ich eine Prüfung abschließen, damit Studenten ihre Noten sehen.
Arch. 5.2.3, 6.1, 8.2 · Braucht: U9

- Abschließen geht nur mit mindestens einer Bewertung (A4) und nur, solange die Prüfung nicht
  abgeschlossen ist.
- Hat sich die Prüfung seit der Anzeige geändert, auch nur in den Stammdaten, wird der Abschluss
  abgelehnt und der neue Stand gezeigt.
- Danach sind keine Uploads mehr möglich, weder durch Prüfer noch durch das Prüfungsamt.
- Der Prüfer sieht die Bewertungen weiterhin.
- Auch das Prüfungsamt kann abschließen.
- Ein zugeordneter Prüfer kann auch eine Prüfung außerhalb der drei Semester über ihren Link
  hochladen und abschließen (A15).

### U11 Student sieht seine Noten

Als Student möchte ich meine Noten sehen, sobald eine Prüfung abgeschlossen ist. Arch. 8.5 ·
Braucht: U10

- Angezeigt werden nur eigene Bewertungen aus abgeschlossenen Prüfungen.
- Zwei Studenten derselben Prüfung sehen vor dem Abschluss nichts, danach jeder genau die eigene
  Note.
- Die Matrikelnummer kommt aus der Sitzung. Ein Wert in der Anfrage hat keine Wirkung.
- Gelöschte Bewertungen erscheinen nicht.
- Nicht mehr aktive Studenten sehen ihre Noten weiterhin (A12).
- Ein UI-Test spielt den ganzen Ablauf durch: anlegen, hochladen, abschließen, Note ansehen.

## Login

### U12 Login über LDAP

Als Benutzer möchte ich mich mit meiner Hochschulkennung anmelden. Arch. 6.3 · Braucht: U4

- Der Ablauf ist wie bei Praktomat: DN zur Kennung suchen, genau ein Treffer, dann mit DN und
  Passwort anmelden.
- Getestet wird gegen einen LDAP-Server im Testprozess.
- Leere Passwörter werden abgelehnt, ohne das LDAP zu fragen. Sonderzeichen in der Kennung verändern
  den Suchfilter nicht. Kein oder mehr als ein Treffer führt zur Ablehnung.
- Ein falsches Passwort ergibt auch bei eindeutigem Treffer keine Sitzung.
- Rollen, Matrikelnummer und Sitzung richten sich nach der `uid` aus dem LDAP-Eintrag, nicht nach
  der Eingabe. Fehlt diese Kennung in der Benutzerdatenbank, entsteht weder Sitzung noch Benutzer.
- Ein ungültiges Zertifikat verhindert die Verbindung.
- Bei Studenten wird abgelehnt, wenn das LDAP keine, eine ungültige, mehrere oder eine andere
  Matrikelnummer liefert als die Benutzerdatenbank. Inaktive Studenten mit passender Nummer (A12)
  und Beschäftigte ohne Matrikelnummer können sich anmelden.
- Ist das LDAP nicht erreichbar, lautet die Meldung "Anmeldung zurzeit nicht möglich" und nicht
  "Kennung oder Passwort falsch".
- Der Login gelingt von der Produktiv-VM aus, auch mit einem echten studentischen Konto. *(von
  Hand)* Das braucht VM, Netzfreigabe, CA-Zertifikat und einen Eintrag in der Benutzerdatenbank,
  aber noch keine fertige Produktivinstallation. Es soll früh geschehen, hält andere Stories nicht
  auf und muss vor dem Piloten erledigt sein.

### U13 Fehlversuche beim Login begrenzen

Als Benutzer möchte ich nicht aus allen Hochschuldiensten ausgesperrt werden, weil jemand meine
Kennung ausprobiert. Arch. 6.3 · Braucht: U12

- Nach der eingestellten Zahl von Fehlversuchen wird das LDAP für diese Kennung nicht mehr gefragt,
  voreingestellt sind drei in 15 Minuten. Die Wartezeit wächst bis höchstens 15 Minuten, danach ist
  der Login wieder möglich. Eine dauerhafte Sperre gibt es nicht. Die Tests steuern die Uhr und
  zählen die Anfragen an das LDAP.
- Verschiedene Schreibweisen derselben Kennung zählen zusammen.
- Alle Schwellen sind Einstellungen. Ein Test verwendet andere Werte als die voreingestellten.
- Drei Sperren einer Kennung an einem Tag und mehr als 200 Fehlversuche pro Stunde insgesamt werden
  als Auffälligkeit gemeldet. Sie sperren keine weiteren Konten. Bis U25 genügt dafür das Log.
- Vor dem Piloten sind die Werte mit der Kontosperre der Hochschule abgeglichen. *(von Hand)*

## Prüfungsamt

### U14 Prüfungsamt findet Prüfungen

Als Prüfungsamt möchte ich alle Prüfungen filtern und durchsuchen, damit ich den Stand überblicke.
Arch. 8.5, 8.7 · Braucht: U7

- Wählbar sind voriges, aktuelles, kommendes und alle Semester, vorbelegt ist das aktuelle.
- Jede Prüfung zeigt ihren Zustand.
- Es gibt Filter nach Studiengang und nach fehlendem Prüfer sowie eine Suche über den Namen. Sie
  lassen sich kombinieren.
- Filter und Suche funktionieren auch ohne JavaScript.
- Suchbegriffe stehen nicht in der URL.

### U15 Einzelne Bewertungen ändern

Als Prüfungsamt möchte ich nach dem Abschluss einzelne Bewertungen hinzufügen, ändern und löschen,
damit Fehler korrigiert werden können. Arch. 5.2.3, 6.1, 8.2 · Braucht: U10

- Alle drei Aktionen gehen nur nach dem Abschluss (A3) und nur mit Begründung. Nur Leerzeichen
  genügen nicht. Vor dem Abschluss korrigiert auch das Prüfungsamt per Upload, weil der nächste
  Upload des Prüfers Einzeländerungen unbemerkt überschreiben würde.
- Eine unbekannte Matrikelnummer, eine schon vorhandene gültige Bewertung beim Hinzufügen und ein
  Wert, der nicht zur Art der Bewertung passt, werden abgelehnt. Inaktive Studenten sind erlaubt
  (A11).
- Haben zwei Personen dieselbe Bewertung offen, wird die zweite Änderung abgelehnt und der neue Wert
  gezeigt. Änderungen an verschiedenen Bewertungen stören sich nicht.
- Beim Hinzufügen wird abgelehnt, wenn sich die Prüfung seit der Anzeige geändert hat. Die Eingaben
  bleiben erhalten.
- Wird die letzte Bewertung gelöscht, hebt das den Abschluss im selben Vorgang auf (A13), mit
  derselben Begründung. Der Dialog kündigt das an. Die Prüfung ist danach *ohne Bewertungen*, und
  die Neuberechnung aus den Events ergibt denselben Stand.
- Zwei Personen löschen gleichzeitig verschiedene Bewertungen. Gibt es genau zwei, wird die zweite
  Löschung zunächst abgelehnt und der Dialog mit der Ankündigung neu gezeigt, die Begründung bleibt
  erhalten. Gibt es drei, gelingen beide ohne Rückfrage.
- Wurde eine Bewertung gelöscht und gleich wieder hinzugefügt, scheitert ein altes Formular zum
  Ändern.
- Studenten sehen nach einer Korrektur sofort den neuen Wert.
- Wird der Person die Rolle Prüfungsamt entzogen, während ein Formular offen ist, entsteht beim
  Absenden kein Event.

### U16 Abschluss aufheben

Als Prüfungsamt möchte ich einen irrtümlichen Abschluss aufheben, damit der Prüfer neu hochladen
kann. Arch. 5.2.3, 8.2 · Braucht: U15

- Aufheben geht nur bei abgeschlossenen Prüfungen und nur mit Begründung (A8).
- Danach sehen Studenten die Bewertungen nicht mehr, und ein neuer Upload ist möglich.
- Ein Test spielt den ganzen Ablauf durch: abschließen (Note sichtbar), aufheben (unsichtbar), neu
  hochladen (weiter unsichtbar), erneut abschließen (neuer Wert sichtbar). Ein vor dem Aufheben
  geöffneter Dialog zum Aufheben wird danach abgelehnt, die Noten bleiben sichtbar.
- Auch nach dem Löschen der letzten Bewertung (A13) kann neu hochgeladen und abgeschlossen werden.
- Prüfer können den Abschluss nicht aufheben.

### U17 Studenten suchen, Übersicht pro Person

Als Prüfungsamt möchte ich zu einer Person alle Bewertungen sehen, damit ich Auskunft geben kann.
Arch. 8.5, 8.7 · Braucht: U15

- Gesucht wird nach Vorname, Nachname und Matrikelnummer.
- Die Übersicht zeigt alle Bewertungen der Person nach Semester, mit dem Zustand der Prüfung.
  Gelöschte stehen getrennt von den gültigen.
- Nach Löschen und erneutem Hinzufügen erscheint genau eine gültige Bewertung.
- Auch nicht mehr aktive Personen werden gefunden und sind als solche erkennbar.
- Namen, Matrikelnummern und Suchbegriffe stehen nicht in der URL.

### U18 Historie und gelöschte Bewertungen

Als Prüfungsamt möchte ich sehen, wer eine Bewertung wann und warum geändert hat.
Arch. 5.2.2, 5.2.4 · Braucht: U15

- Die Historie zeigt Zeitpunkt, Benutzer, alten und neuen Wert, Begründung und bestätigte
  abweichende Namen.
- Gelöschte Bewertungen stehen auf der Seite der Prüfung getrennt von den gültigen. Ihre Historie
  lässt sich öffnen.
- Prüfer und Studenten haben keinen Zugriff.

## Katalog

### U19 Prüfung ändern und entfernen

Als Prüfungsamt möchte ich falsche Angaben im Katalog korrigieren. Arch. 5.2.3, 8.2 · Braucht: U15

- Alle Angaben außer ID und Semester sind änderbar. Die Art der Bewertung ist gesperrt, solange
  Bewertungen vorhanden sind. Nach dem Löschen der letzten (A13) ist sie wieder änderbar.
- Ändern zwei Personen gleichzeitig, wird die zweite Änderung abgelehnt. Ihre Eingaben bleiben
  erhalten.
- Eine neue Zuordnung gibt einem Prüfer sofort Zugriff, eine entfernte entzieht ihn sofort.
- Entfernen geht nur, wenn die Prüfung nie eine Bewertung hatte (A2), auch nicht nach A13.
- Eine entfernte Prüfung kann mit derselben ID neu angelegt werden (A10). Ein vorher geöffnetes
  Formular zum Ändern oder Entfernen wird dann abgelehnt, auch bei gleichen Angaben.

### U20 Prüfungsplan importieren

Als Prüfungsamt möchte ich den Prüfungsplan als Datei einlesen, damit ich nicht jede Prüfung von
Hand anlegen muss. Arch. 6.2 · Braucht: U19 und eine Beispieldatei des Prüfungsplans

- Die Story beginnt, sobald die Beispieldatei vorliegt. U21 bis U27 warten nicht darauf.
- Vor dem Bau wird das Dateiformat hier festgehalten: Spalten für ID, Datum, Name, Prüfer und
  Studiengänge, Trennzeichen bei mehreren Prüfern oder Studiengängen, und ob die Art der Bewertung
  enthalten ist. Die Beispieldatei liegt mit erfundenen Namen als Testdatei im Repository.
- Der Plan nennt Prüfer nur mit Nachnamen. Gesucht wird unter den aktiven Personen mit der Rolle
  Prüfer, mit derselben Vereinheitlichung wie beim Namensabgleich (U8). Genau ein Treffer wird
  vorgeschlagen.
- Die Vorschau zeigt alle Prüfungen mit vorgeschlagenen Prüfern (Vorname, Nachname, Kennung) und Art
  der Bewertung. Vorschläge lassen sich abwählen, die Art der Bewertung ändern (A17). Ein Vorschlag
  kann falsch sein, wenn von zwei Personen gleichen Namens nur eine bekannt ist.
- Das Semester ist wählbar, vorbelegt ist das aktuelle. Fehlt die Art der Bewertung im Plan, ist
  "benotet" vorbelegt und ein Hinweis erscheint.
- Verliert ein vorgeschlagener Prüfer vor der Bestätigung seine Rolle, wird er inaktiv oder ist sein
  Nachname nicht mehr eindeutig, wird nichts importiert, sondern eine neue Vorschau gezeigt.
- Vor der Bestätigung entstehen weder Prüfungen noch Rechte. Ein abgewählter Prüfer hat auch danach
  keinen Zugriff.
- Bei mehreren gleichnamigen Prüfern wird niemand vorgeschlagen.
- Offene Zuordnungen stehen danach mit Prüfung und Nachname in einer Liste, auch zum Herunterladen.
  Das gilt auch, wenn nur einer von mehreren Prüfern offen ist.
- Existiert eine ID im Semester schon oder steht sie doppelt im Plan, wird nichts importiert.
  Dasselbe gilt bei einem Fehler in der letzten Zeile und wenn die ID erst nach der Vorschau
  vergeben wurde. Eine früher entfernte ID ist erlaubt (A10).
- Sind einzelne Prüfungen schon von Hand angelegt und bewertet, lässt sich der um sie gekürzte Plan
  importieren. Die vorhandenen Prüfungen ändern sich dadurch nicht.
- Ein Plan mit doppelt so vielen Prüfungen wie in einem echten Semester lässt sich in einem Schritt
  bestätigen. Die Zahl wird mit der Beispieldatei festgelegt.
- Tastatur und Screenreader sind geprüft, falls U26 schon abgeschlossen ist. *(von Hand)*

## Betrieb

### U21 Benutzerdatenbank sicher aktualisieren

Als Betrieb möchte ich die Personendaten regelmäßig aktualisieren, ohne dass jemand fremde Noten
oder Rechte bekommt. Arch. 6.4 · Braucht: U12, U15

- Wer in der Datei fehlt, wird inaktiv, behält seinen Namen und verliert alle Rollen außer Student.
  Bewertungen für ihn können weiter eingetragen werden (A11).
- Fallen mehr als 5 % der aktiven Personen weg, bricht die Aktualisierung ab und nichts ändert sich.
  Genau 5 % sind erlaubt, die Schwelle ist eine Einstellung. Nach Prüfung von Hand erlaubt ein
  Schalter die Aktualisierung trotzdem, zum Beispiel zum Semesterwechsel. Die Konfliktprüfung hebt
  er nicht auf.
- Verglichen wird mit allen bekannten Personen, auch inaktiven, und mit abgelösten Kennungen und
  Matrikelnummern. Ein Konflikt liegt vor, wenn
  - eine Matrikelnummer schon zu einer anderen Kennung gehört,
  - eine Kennung eine andere Matrikelnummer bekommt,
  - bei einer Kennung Vor- und Nachname beide anders sind (Vereinheitlichung wie in U8),
  - eine Kennung oder Matrikelnummer bereits abgelöst ist.
- Jeder dieser Konflikte wird erkannt. Die Daten der betroffenen Person werden nicht übernommen,
  alle anderen schon (A16).
- Taucht die Matrikelnummer einer früheren Person bei einer neuen auf, sieht die neue deren Noten
  nicht, mit und ohne Schalter. Dasselbe gilt für Prüfungen bei einer neu vergebenen
  Prüferkennung.
- Im ersten Fall wird nur die neue Kennung nicht angelegt. Die frühere Person wird inaktiv, wenn sie
  in der Datei fehlt, und sieht ihre Noten weiterhin.
- Ändert sich bei einer bestehenden Kennung die Matrikelnummer oder der ganze Name, wird sie
  gesperrt: kein Login, laufende Sitzungen enden, die bisherigen Daten bleiben. Eine spätere
  Aktualisierung hebt die Sperre nicht auf.
- Doppelte Nummern innerhalb der Datei verwerfen dagegen die ganze Datei (U3).
- Ein Wartungsbefehl löst einen Konflikt für eine einzelne Person auf, zum Beispiel bei neuer
  Kennung nach einer Heirat. Die alte Kennung oder
  Matrikelnummer wird danach nie wieder angenommen. Er kann auch eine Sperre aufheben, wenn die
  Lieferung falsch war. Ist es wirklich eine andere Person, bleibt sie gesperrt. Dafür gibt es
  bewusst noch keine Lösung.
- Bei neuer Kennung und gleicher Nummer bleiben die Noten sichtbar. Prüfungen eines Prüfers müssen
  neu zugeordnet werden.
- Bei neuer Matrikelnummer wandern Noten nicht mit, der Befehl nennt die betroffenen Prüfungen.
  Bewertungen unter der alten Nummer lassen sich weiterhin löschen. Tests spielen die Korrektur
  durch: bei einer abgeschlossenen Prüfung mit nur einer Note erst neu eintragen, dann die alte
  löschen, der Abschluss bleibt bestehen. Bei einer offenen Prüfung durch erneuten Upload. Am Ende
  sieht die Person genau eine Note, und die Historie der alten bleibt erreichbar. Die
  Betriebsanleitung beschreibt das Vorgehen.
- In Produktion läuft die Aktualisierung zeitgesteuert, sobald die Quelle feststeht. Das hält andere
  Stories nicht auf, muss aber vor dem Piloten einmal erfolgreich gelaufen sein. *(von Hand)*

### U22 Abgeleitete Tabellen prüfen und neu berechnen

Als Betrieb möchte ich nachweisen können, dass die angezeigten Daten dem Eventlog entsprechen. Arch.
8.1, 8.9 · Braucht: U10

- Ein Befehl berechnet alle vier abgeleiteten Tabellen neu. Bei intaktem Stand ändert sich dadurch
  nichts.
- Ein zweiter Befehl vergleicht sie mit dem Eventlog, ohne etwas zu ändern.
- Ein Test verfälscht jede Tabelle, zum Beispiel eine Zuordnung und eine Löschmarkierung. Der
  Vergleich meldet jede Abweichung, die Neuberechnung behebt sie, und der nächste Vergleich ist
  sauber.
- Der Vergleich läuft jede Nacht und nach jedem Update. *(von Hand)*

### U24 Backup und Wiederherstellung

Als Betrieb möchte ich nach einem Ausfall höchstens eine Stunde an Änderungen verlieren. Arch. 8.10
· Braucht: U21, U22

- Die Story wird auf Testrechnern mit erfundenen Daten nachgewiesen, die Einrichtung in Produktion
  gehört zu U23.
- Alle 30 Minuten entsteht ein Backup, verschlüsselt mit einem öffentlichen Schlüssel, auf einem
  anderen System. Die VM kann alte Backups dort nicht löschen. *(von Hand)*
- Der private Schlüssel liegt nicht auf der VM. *(von Hand)*
- Die Wiederherstellung ist auf einem anderen Rechner geprobt. *(von Hand)* Danach
  - ist eine vorher notierte letzte Änderung vorhanden, sofern sie älter als eine Stunde ist,
  - wirken eine inaktive Person, eine Sperre wegen eines Konflikts und eine abgelöste Matrikelnummer
    wie vorher,
  - meldet der Vergleich mit dem Eventlog keine Abweichung.
- Die Vertretung hat den privaten Schlüssel und kann damit ein Backup öffnen. Die zweite Kopie liegt
  an einem sicheren Ort. *(von Hand)*

### U23 Produktivsystem aufsetzen und aktualisieren

Als Betrieb möchte ich neue Versionen ohne Datenverlust einspielen. Arch. 6.5, 7.2 · Braucht: U2,
U12, U22, U24

- Anwendung, Postgres und Webserver laufen in getrennten Containern. Nur der Webserver ist von außen
  erreichbar, nur über HTTPS. *(von Hand)*
- Ein Update läuft in der Reihenfolge aus Arch. 6.5: Wartungsseite, Backup, Migration, Prüfung,
  Freigabe. Es startet nur von Hand, nur mit einem vom Entwickler freigegebenen Image, das auf dem
  Testsystem lief. *(von Hand)*
- Solange die Wartungsseite aktiv ist, kann niemand etwas ändern. *(von Hand)*
- Bei der Erstinstallation gibt es noch keine Prüfung. Statt ihrer Anzeige wird die leere Liste
  geprüft, ohne etwas anzulegen. *(von Hand)*
- Zwei Fälle sind auf dem Testsystem geprobt *(von Hand)*:
  - Ein Fehler vor der Freigabe: Nach Backup und voriger Version ist der Stand wie vor dem Update.
  - Ein Fehler nach der Freigabe und einer neuen Eingabe: Die Eingabe bleibt erhalten, entweder mit
    der vorigen Version oder mit einer korrigierten neuen.
- Die Notizen zu jedem Release sagen, ob nach der Freigabe eine Rückkehr möglich ist.
- Das Backup aus U24 läuft auf der Produktiv-VM, der erste Lauf ist geprüft. *(von Hand)*
- Zugangsdaten liegen nur auf der VM und sind andere als im Testsystem. Die laufende Anwendung kennt
  die des Migrationsbenutzers nicht. *(von Hand)*
- Eine kurze Betriebsanleitung im Repository beschreibt:
  - starten, aktualisieren, Backup einspielen
  - Semester umstellen
  - Zugangsdaten erneuern
  - Benutzerdatenbank aktualisieren, auch zum Semesterwechsel, wenn viele Personen wegfallen
  - Konflikte bei Kennungen auflösen
  - Vorgehen bei unbekannter Matrikelnummer

### U25 Überwachung und Benachrichtigung

Als Betrieb möchte ich Probleme erfahren, bevor Benutzer sie melden. Arch. 8.11 ·
Braucht: U13, U21 bis U24

- Benachrichtigt wird bei: voller Festplatte, fehlendem oder altem Backup, ablaufendem Zertifikat,
  veralteter Benutzerdatenbank, Konflikten darin, Abweichung vom Eventlog, abgelehntem Login wegen
  der Matrikelnummer, Auffälligkeiten beim Login, abgebrochener Aktualisierung der Benutzerdatenbank
  und fehlgeschlagenem Deployment des Testsystems.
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

### U27 Pilot

Als Prüfungsamt möchte ich das System mit wenigen echten Prüfungen erproben, bevor es alle nutzen.
Arch. 9.2 (A14) · Braucht: U1 bis U19, U21 bis U26 und die dort noch offenen Prüfungen von Hand

- Der Pilot läuft auf dem Produktivsystem mit ausgewählten echten Prüfungen. Es gibt keine
  Probebuchungen. *(von Hand)*
- Einbezogen sind das Prüfungsamt und einige Prüfer mit ihren echten Dateien. *(von Hand)*
- Prüfer vergleichen eine vorher festgelegte Stichprobe von Zeilen **ohne** Warnung mit ihren
  eigenen Unterlagen. Festgehalten werden nur Anzahlen: geprüfte Zeilen, Warnungen, falsche
  Warnungen, übersehene Verwechslungen. *(von Hand)*
- Vor dem Start steht fest, wer über Beginn und Freigabe für alle entscheidet. Diese Person hat die
  offenen externen Fragen aus [summary.md](summary.md) für den Piloten bewertet. *(von Hand)*
- Ergebnis und offene Fehler sind festgehalten. *(von Hand)*
- Coding Agenten bekommen keine echten Daten. Fehler werden mit erfundenen Daten nachgestellt.

Ist U20 noch nicht fertig, werden die Prüfungen für den Piloten von Hand angelegt (U6).

### U28 Für alle freigeben

Als Hochschule möchte ich das System ab dem 20.1.2027 für alle nutzen. Braucht: U27

- Die in U27 benannte Person hat anhand der Ergebnisse des Piloten die Freigabe erteilt. *(von
  Hand)*
- Fehler aus dem Piloten, die Noten, Rechte oder Bedienbarkeit betreffen, sind behoben.
- Alle Prüfungen des Semesters sind im Katalog, per Import (U20) oder von Hand. *(von Hand)*
- Die Vertretung des Betriebs ist benannt und kann das System neu starten und ein Backup einspielen.
  *(von Hand)*

## Später

Diese Stories sind für den Produktivstart nicht nötig. Ihre Kriterien werden vor der Umsetzung
ergänzt.

- **S1 Vollständiger Export:** Als Betrieb möchte ich alle Daten mit einem Wartungsbefehl
  exportieren, damit sie ins Hauptsystem zurückkönnen. Der Export enthält alle Events als JSON und
  alle aktuellen Bewertungen mit Namen als Excel-Datei. Zu klären ist, wie das Prüfungsamt ihn
  sicher erhält. Arch. 8.9
- **S2 Historie des Prüfungskatalogs:** Als Prüfungsamt möchte ich sehen, wer eine Prüfung wann
  geändert hat. Die Daten entstehen schon ab U6, es fehlt nur die Ansicht.
- **S3 LDAP als Quelle der Benutzerdatenbank:** Als Betrieb möchte ich keine Dateien mehr einspielen
  müssen. Braucht ein Dienstkonto.
- **S4 Daten löschen:** Als Datenschutzbeauftragter möchte ich, dass personenbezogene Daten nach
  Ablauf der Fristen verschwinden. Die Fristen sind noch festzulegen.
- **S5 Lesende Zugriffe protokollieren:** nur, falls der Datenschutzbeauftragte es verlangt.
  Verlangt er es schon zum Start, rückt die Story nach vorn.
- **S6 Bewertungen interaktiv eingeben:** Als Prüfer möchte ich Bewertungen direkt im Browser
  eintragen, statt eine Datei hochzuladen.
