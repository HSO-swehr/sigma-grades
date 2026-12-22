Ziel: möglichst schnell ein einfaches Notenverwaltungssystem für eine Hochschule für angewandte
Wissenschaften zu programmieren.
Das System ist eine Notfalllösung, weil das Hauptsystem nach einem Cyberangriff auf einen
externen Dienstleister ausgefallen ist.

Deadline ist 20.1.2027 für den Produktivbetrieb.

Personengruppen:

- Student: kann die Noten für die von ihnen absolvierten Prüfungen einsehen
- Dozent: kann Noten für die von ihnen abgenommenen Prüfungen eintragen
- Prüfungsamtmitarbeiter: kann alle Noten einsehen und verändern, erhält pro
  Student eine Übersicht aller in einem Semester abgelegten Noten
- Admin: kann Konfigurationen ändern, aber keine Noten sehen

Randbedingungen:

- Ca. 4000 Studenten, 400 Dozenten und 50 Prüfungsamtmitarbeiter
- Bewertungen müssen revisionssicher abgelegt werden.
  - Jede Änderung einer Bewertung wird in einem Eventlog mit Timestamp, altem und neuem Wert,
    änderndem Benutzer sowie einer Begründung gesichert. Gelöschte Einträge
    werden als gelöscht markiert.
    Als Änderung zählt: neu anlegen, aktualisieren, abschließen, löschen.
    Bei Uploads und beim Abschließen wird die Begründung automatisch erzeugt.
  - Änderungen am Prüfungskatalog werden ebenfalls protokolliert.
- Datenschutz, Sicherheit und Korrektheit sind sehr wichtig, denn es handelt sich um
  sensible Daten.
  - Studenten und Dozenten dürfen nur ihre Noten sehen.
- Barrierefreiheit muss gegeben sein.

Ablauf:

- Der Katalog der Prüfungen pro Semester wird vorab aus dem Prüfungsplan erstellt.
  - Informationen pro Prüfung:
    ID, Datum, Name, verantwortliche Dozenten, Art der Bewertung, Studiengänge.
  - Diese Informationen sind durch Prüfungsamtmitarbeiter und Admins editierbar.
  - Dozenten werden mit ihrer Kennung zugeordnet. Zugeordnet werden können nur Personen
    mit der Rolle Dozent.
  - Wenn für eine Prüfung bereits Daten eingetragen sind, kann die Art
    der Bewertung nicht mehr geändert werden.
- Ein Dozent lädt pro Prüfung ein Excel-Spreadsheet hoch.
  - Die Datei enthält pro an der Prüfung teilnehmendem Studenten folgende Infos:
    Vorname, Nachname, Matrikelnummer, Bewertung. In der Datei dürfen weitere Spalten
    enthalten sein.
  - Vorname, Nachname und Matrikelnummer werden auf Plausibilität gegen
    das externe System "Benutzerverwaltung" geprüft.
  - Die Bewertung wird gegen die Art der Bewertung aus dem Prüfungsplan geprüft.
  - Wenn folgende Fehler beim Hochladen auftreten, wird die gesamte Datei abgelehnt:
    Matrikelnummer unbekannt oder doppelt, ungültige Bewertung, fehlende Pflichtspalten
    oder leere Pflichtfelder.
    Wenn Vorname oder Nachname nicht zur Matrikelnummer passen, wird eine Warnung angezeigt.
    In diesem Fall werden die Daten aus der Datei und die aus der Benutzerverwaltung
    zusammen angezeigt und der Dozent muss bestätigen.
  - Erneutes Hochladen überschreibt alles. Es wird nach einer Bestätigung gefragt.
    Bei fehlenden Datensätzen wird eine extra Warnung angezeigt.
  - Der Dozent wählt vorher aus dem Katalog die passende Prüfung aus, der
    Katalog ist vorab gefiltert auf die Prüfungen, die der Dozent editieren darf.
  - Nach dem Hochladen werden die erfassten Daten dem Dozenten angezeigt. Der
    Dozent kann durch erneutes Hochladen die Daten korrigieren. Es wird
    dem Dozenten auch die Anzahl der Einträge zur Bestätigung angezeigt.
  - Der Dozent kann die Eingabe der Daten für eine Prüfung "abschließen". Danach
    sind durch Dozenten keine Änderungen mehr möglich. Erst nach Abschluss sehen Studenten
    die Bewertung. Der Dozent und die Prüfungsamtmitarbeiter sehen die Bewertungen weiterhin,
    der Dozent kann sie aber nicht editieren.
  - Der Dozent sieht in seiner Liste alle Prüfungen des aktuellen Semesters.
    Eine Prüfung ist in einem der folgenden Zustände: ohne Bewertungen (noch keine Daten
    eingetragen), Bewertung eingetragen (Bewertungen eingetragen, aber noch nicht abgeschlossen)
    oder abgeschlossen.
  - Dozenten können zwischen dem aktuellen, dem vorigen und dem kommenden
    Semester auswählen. Default ist das aktuelle Semester.
- Prüfungsamtmitarbeiter haben Zugriff auf alle Prüfungen eines Semesters.
  - Sie können die Liste der Prüfungen nach Studiengang filtern und
    mittels Suche über den Namen nach einer Prüfung suchen.
  - Sie sehen, in welchem Zustand eine Prüfung ist.
  - Sie können Bewertungen für abgeschlossene Prüfungen editieren (mit Begründungstext).
  - Sie können nach Studenten über Name, Vorname, Matrikelnummer suchen.
  - Sie bekommen pro Student eine Übersicht angezeigt.
  - Sie können sich für eine Bewertung die Historie anzeigen lassen.
  - Sie können zwischen dem aktuellen, dem vorigen, dem kommenden und allen Semestern
    auswählen. Default ist das aktuelle Semester.
  - Prüfungsamtmitarbeiter können wie Dozenten auch Bewertungen als Excel hochladen,
    allerdings nicht mehr, sobald die Prüfung abgeschlossen wurde.
  - Sie können einzelne Bewertungen einer Prüfung mit Begründung löschen.
  - Sie können einzelne Bewertungen mit Begründung hinzufügen.
  - Sie können eine Prüfung abschließen.
- Admin
  - Ändern der Konfiguration des aktuellen Semesters.
  - Verwaltung des Prüfungsplans.

Externe Systeme:

- Benutzerverwaltung via LDAP. Das LDAP dient als Loginquelle und für Metadaten
  für Benutzer.
  - Wir nehmen an, dass im LDAP hinterlegt ist, wer Student, Dozent oder Prüfungsamtmitarbeiter
    ist. Falls nicht, führen wir eine manuelle Liste für Dozenten und Prüfungsamtmitarbeiter.
  - Wir nehmen an, dass für Studierende Matrikelnummer und Studiengang im LDAP hinterlegt sind.
  - Wir nehmen an, dass im LDAP Vor- und Nachname hinterlegt sind.
  - Admins werden extern als solche konfiguriert.
  - Aktuell ist unklar, welche Infos im LDAP drin sind. Klar ist, dass das Login
    mit Benutzername und Passwort verifiziert werden kann. Die anderen Daten sind unklar,
    wir gehen aber davon aus, dass die Daten vorhanden sind. Falls nicht, importieren wir
    regelmäßig eine Liste mit den Daten. Wir müssen in jedem Fall über die Benutzerverwaltung
    abstrahieren.

Weitere Infos:

- Art der Bewertung einer Prüfung
  - Benotet: 1,0; 1,3; 1,7; 2,0; 2,3; 2,7; 3,0; 3,3; 3,7; 4,0; 4,3; 4,7; 5,0; krank; fehlt; taeuschung
  - Unbenotet: bestanden; nicht bestanden; krank; fehlt; taeuschung
  - Auch Dozenten können krank eintragen.
- Es gibt keine Prüfungsanmeldung.
- Das System läuft auf einer VM der Hochschule, hinter einem VPN (mit 2FA).
- Datenschutzbeauftragter wird eingebunden.
- Alte Noten (aus zurückliegenden Semestern) werden nicht übernommen. Für die Rückkehr
  zum Hauptsystem gibt es einen vollständigen Export.

Extern zu klären:

- Rechenzentrum (LDAP):
  - Bekommen wir ein Dienstkonto mit Lesezugriff auf Kennung, Vorname, Nachname, Rolle und
    Matrikelnummer (optional Studiengang)? Falls nicht: Wer liefert regelmäßig eine Liste
    mit diesen Daten?
  - Sind die Daten für alle Personen gepflegt?
  - An welchen Gruppen erkennt man Studenten, alle Dozenten (auch Lehrbeauftragte) und
    Prüfungsamtmitarbeiter?
  - Offizielles CA-Zertifikat des LDAP-Servers.
- Betrieb der VM: Wer betreut sie? Wer macht Backups und testet die Wiederherstellung?
- VPN: Haben alle Studenten Zugang inklusive 2FA? Reicht die Kapazität, wenn viele
  gleichzeitig ihre Noten abrufen?
- Datenschutzbeauftragter: Einbindung starten, Aufbewahrungs- und Löschfristen festlegen.
- Prüfungsamt: In welchem Format liegt der Prüfungsplan vor? Beispieldatei besorgen.
