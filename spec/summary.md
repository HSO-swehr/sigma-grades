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

Randbedingungen:

- Ca. 4000 Studenten, 400 Dozenten und 50 Prüfungsamtmitarbeiter
- Bewertungen müssen revisionssicher abgelegt werden.
  - Jede Änderung einer Bewertung wird in einem Eventlog mit Timestamp, altem und neuem Wert,
    änderndem Benutzer sowie einer Begründung gesichert. Gelöschte Einträge
    werden als gelöscht markiert.
    Als Änderung zählt: neu anlegen, aktualisieren, abschließen, Abschluss aufheben, löschen.
    Bei Uploads und beim Abschließen wird die Begründung automatisch erzeugt.
  - Änderungen am Prüfungskatalog werden ebenfalls protokolliert.
- Datenschutz, Sicherheit und Korrektheit sind sehr wichtig, denn es handelt sich um
  sensible Daten.
  - Studenten und Dozenten dürfen nur ihre Noten sehen.
- Barrierefreiheit muss gegeben sein.

Ablauf:

- Der Katalog der Prüfungen pro Semester wird vorab aus dem Prüfungsplan erstellt.
  - Prüfer stehen im Prüfungsplan nur mit Nachnamen. Das System schlägt Zuordnungen zu Kennungen
    vor, das Prüfungsamt bestätigt sie zusammen mit der Art der Bewertung vor dem Import. Nicht
    eindeutige Zuordnungen bleiben zunächst leer, das Prüfungsamt ergänzt sie danach.
  - Informationen pro Prüfung:
    ID, Datum, Name, verantwortliche Dozenten, Art der Bewertung, Studiengänge.
  - Diese Informationen sind durch Prüfungsamtmitarbeiter editierbar, außer ID und Semester.
  - Eine irrtümlich angelegte Prüfung können sie entfernen, wenn sie nie Bewertungen hatte.
  - Dozenten werden mit ihrer Kennung zugeordnet. Zugeordnet werden können nur Personen
    mit der Rolle Dozent.
  - Wenn für eine Prüfung bereits Daten eingetragen sind, kann die Art
    der Bewertung nicht mehr geändert werden.
- Ein Dozent lädt pro Prüfung ein Excel-Spreadsheet hoch.
  - Die Datei enthält pro an der Prüfung teilnehmendem Studenten folgende Infos:
    Vorname, Nachname, Matrikelnummer, Bewertung. In der Datei dürfen weitere Spalten
    enthalten sein.
  - Vorname, Nachname und Matrikelnummer werden auf Plausibilität gegen
    die lokale Benutzerdatenbank geprüft.
  - Die Bewertung wird gegen die Art der Bewertung aus dem Prüfungsplan geprüft.
  - Wenn folgende Fehler beim Hochladen auftreten, wird die gesamte Datei abgelehnt:
    Matrikelnummer unbekannt oder doppelt, ungültige Bewertung, fehlende Pflichtspalten
    oder leere Pflichtfelder, keine einzige Bewertung.
    Wenn Vorname oder Nachname nicht zur Matrikelnummer passen, wird eine Warnung angezeigt.
    In diesem Fall werden die Daten aus der Datei und die aus der Benutzerdatenbank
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
    Semester auswählen. Default ist das aktuelle Semester. Das begrenzt nur die Liste: Über einen
    gespeicherten Link erreichen sie auch ihre älteren Prüfungen.
- Prüfungsamtmitarbeiter haben Zugriff auf alle Prüfungen eines Semesters.
  - Sie können die Liste der Prüfungen nach Studiengang filtern und
    mittels Suche über den Namen nach einer Prüfung suchen.
  - Sie sehen, in welchem Zustand eine Prüfung ist.
  - Sie können Bewertungen für abgeschlossene Prüfungen editieren (mit Begründungstext).
    Einzelne Bewertungen ändern, hinzufügen und löschen sie erst nach dem Abschluss.
  - Sie können nach Studenten über Name, Vorname, Matrikelnummer suchen.
  - Sie bekommen pro Student eine Übersicht angezeigt.
  - Sie können sich für eine Bewertung die Historie anzeigen lassen.
  - Sie können zwischen dem aktuellen, dem vorigen, dem kommenden und allen Semestern
    auswählen. Default ist das aktuelle Semester.
  - Prüfungsamtmitarbeiter können wie Dozenten auch Bewertungen als Excel hochladen,
    allerdings nicht mehr, sobald die Prüfung abgeschlossen wurde.
  - Sie können einzelne Bewertungen einer Prüfung mit Begründung löschen. Ist es die letzte, wird
    auch der Abschluss aufgehoben.
  - Sie können einzelne Bewertungen mit Begründung hinzufügen.
  - Sie können eine Prüfung abschließen. Das geht, wie bei Dozenten, nur mit mindestens einer
    Bewertung.
  - Sie können einen irrtümlichen Abschluss mit Begründung aufheben. Studenten sehen die Bewertungen
    dann nicht mehr, und ein neuer Upload ist möglich.
  - Sie sehen auch gelöschte Bewertungen, getrennt von den gültigen.
- Es gibt keine Rolle Admin. Das aktuelle Semester ist eine Einstellung auf der VM.

Externe Systeme:

- LDAP der Hochschule: dient nur dem Login. Ohne LDAP ist kein Login möglich. Bei Studierenden
  liefert es beim Login auch die Matrikelnummer (überprüft am 22.12.2026).
- Lokale Benutzerdatenbank: enthält Kennung, Vorname, Nachname, Rolle und bei Studierenden
  Matrikelnummer und (falls vorhanden) Studiengang.
  - Sie wird regelmäßig aus einer Datei aktualisiert. Offen ist, wer die Datei liefert und ob später
    das LDAP als Quelle dazukommt.
  - Beim Login von Studierenden muss die Matrikelnummer aus dem LDAP mit der lokalen übereinstimmen.
    Sonst gibt es keinen Zugang.
  - Wer in der Benutzerdatenbank fehlt, hat bis zur nächsten Aktualisierung keinen Zugang.
  - Nicht mehr aktive Studenten können ihre Noten weiter ansehen, solange das LDAP sie anmeldet.
  - Taucht eine frühere Matrikelnummer oder Kennung bei einer anderen Person auf, bekommt diese
    keinen Zugang, bis der Betrieb den Fall geklärt hat.
  - Liefert die Quelle nicht, wer zum Prüfungsamt gehört, steht das in der Konfiguration auf der VM.
    Die Personen selbst müssen trotzdem in der Benutzerdatenbank stehen.

Weitere Infos:

- Art der Bewertung einer Prüfung
  - Benotet: 1,0; 1,3; 1,7; 2,0; 2,3; 2,7; 3,0; 3,3; 3,7; 4,0; 4,3; 4,7; 5,0; krank; fehlt;
    taeuschung
  - Unbenotet: bestanden; nicht bestanden; krank; fehlt; taeuschung
  - Auch Dozenten können krank eintragen.
- Es gibt keine Prüfungsanmeldung.
- Das System läuft auf einer VM der Hochschule, hinter einem VPN (mit 2FA).
- Datenschutzbeauftragter wird eingebunden.
- Alte Noten (aus zurückliegenden Semestern) werden nicht übernommen. Für die Rückkehr
  zum Hauptsystem gibt es einen vollständigen Export.

Extern zu klären (noch zu tun, wird zurzeit bewusst nicht weiterverfolgt, Stand 22.12.2026):

- Rechenzentrum (LDAP):
  - Quelle für die lokale Benutzerdatenbank: Bekommen wir ein Dienstkonto mit Lesezugriff auf
    Kennung, Vorname, Nachname, Rolle und Matrikelnummer (optional Studiengang)? Falls nicht: Wer
    liefert regelmäßig eine Liste mit diesen Daten? Wie oft wird sie aktualisiert?
  - Sind die Daten für alle Personen gepflegt?
  - An welchen Gruppen erkennt man Studenten, alle Dozenten (auch Lehrbeauftragte) und
    Prüfungsamtmitarbeiter?
  - Werden Matrikelnummern oder Kennungen (auch von Beschäftigten) jemals neu vergeben? Kann sich
    bei derselben Person eine davon ändern?
  - Nach wie vielen Fehlversuchen in welcher Zeit sperrt das LDAP ein Konto?
  - Haben Matrikelnummern führende Nullen, und sind sie überall gleich geschrieben?
  - Wie lange bestehen Konten nach der Exmatrikulation?
  - Enthält die Quelle der Benutzerdatenbank alle Beschäftigten des Prüfungsamts?
  - Offizielles CA-Zertifikat des LDAP-Servers.
  - Freischaltung der Verbindung von der VM zum LDAP.
- Betrieb der VM: Wer betreut sie? Wer macht Backups und testet die Wiederherstellung?
  - DNS-Name und Zertifikat für den Webserver.
  - Ausgehender Zugriff auf die GitHub Container Registry (zugesagt, auf der VM testen).
  - Darf die VM E-Mails über den Mailserver der Hochschule senden, und an welche Adresse?
  - Welches System meldet, wenn die VM selbst ausfällt?
- VPN: Haben alle Studenten Zugang inklusive 2FA? Reicht die Kapazität, wenn viele
  gleichzeitig ihre Noten abrufen?
- Datenschutzbeauftragter: Einbindung starten, Aufbewahrungs- und Löschfristen festlegen.
  - Die Benutzerdatenbank enthält alle Studenten, auch solche ohne Noten im System.
  - Bei einer bestätigten Namensabweichung steht der Name aus der Datei im Eventlog.
  - Wann werden nicht mehr aktive Personen aus der Benutzerdatenbank gelöscht?
  - Müssen auch lesende Zugriffe protokolliert werden?
- Hochschule: Texte für Datenschutzhinweise, Impressum und Erklärung zur Barrierefreiheit mit
  Kontakt.
- Prüfungsamt: Gibt es die Noten 4,3 und 4,7 wirklich?
