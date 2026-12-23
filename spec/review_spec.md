# Review der Notenverwaltung vor der Implementierung

> **Hinweis vom 23.12.2026:** Die Architektur ist inzwischen nach arc42 gegliedert,
> `technical_summary.md` ist darin aufgegangen. Abschnittsnummern und Links in diesem Review beziehen
> sich auf die alten Fassungen, zuletzt in Commit `0890c41` enthalten. Die Zeilennummern gelten für einen
> noch früheren Stand, der nicht im Repository liegt.

Geprüft wurde der bereits überarbeitete Stand vom 22.12.2026 von [Fachbeschreibung](summary.md),
[technischen Vorgaben](technical_summary.md) und [Architektur](architecture.md). Dies ist ein
erneutes Review. Die Vorschläge sind noch keine Festlegungen. Bereits als extern offen markierte
Fragen bleiben offen.

## Status der Bearbeitung (22.12.2026)

"Umgesetzt" heißt: in die Spezifikation eingearbeitet. Code gibt es noch nicht. Die Findings unten
sind unverändert, ihre Zeilennummern beziehen sich auf den Stand vor der Bearbeitung. Die neuen
und geänderten Festlegungen (A2, A9, A13 bis A17) hat der Entwickler am 22.12.2026 bestätigt, siehe
Abschnitt 12 der [Architektur](architecture.md).

| Nr. | Status | Umsetzung |
|---|---|---|
| 1 | umgesetzt, einfacher als vorgeschlagen | Rollen, Aktivstatus und Sperre werden bei jeder Anfrage gelesen, eine Version der Berechtigungen ist nicht nötig. Test aufgenommen (Architektur, Abschnitt 6) |
| 2 | umgesetzt, ein Teil extern offen | Konfliktprüfung gegen alle früheren Personen, Sperre im Einzelfall, eigener Befehl zum Auflösen, Schalter gilt nur für die Mengenschwelle (A16). Eine dauerhafte Personenreferenz kommt nur, falls die Hochschule Kennungen oder Nummern neu vergibt. Die Frage steht in der externen Liste, auch für Beschäftigte |
| 3 | umgesetzt | Leere Uploads werden abgelehnt, das Löschen der letzten Bewertung hebt den Abschluss auf (A13). Entfernen bleibt ab der ersten Bewertung dauerhaft gesperrt (A2), die Bewertungsart nur, solange Bewertungen vorhanden sind |
| 4 | teilweise umgesetzt | Prüfung im Formular und Suche nach Doppelten vor der `Map` sind aufgenommen. **Nicht übernommen:** Signatur oder Speicherung der Vorschau. Wer das Formular manipuliert, dürfte dieselben Noten auch als Datei hochladen. Die zu weit gehende Zusage ist gestrichen, die Grenze beschrieben (Architektur, Abschnitt 8). Der vorgeschlagene Test entfällt damit |
| 5 | umgesetzt | Vorschau mit Zuordnungen und Bewertungsarten vor dem Import (A17) |
| 6 | umgesetzt | Alle drei Befehle enthalten `geseheneVersion`, Tests aufgenommen |
| 7 | umgesetzt | Eigenes Event `AbweichenderNameBestaetigt`, auch bei gleicher Bewertung (A9) |
| 8 | entschieden | Das Semesterfenster begrenzt nur die Anzeige. Lesen, Hochladen und Abschließen bleiben über einen Link möglich und werden getestet (A15) |
| 9 | umgesetzt | Prüfung hinter einer Wartungsseite, danach Rückkehr nur ohne neue Eventformate, Angabe pro Release (Architektur, Abschnitt 11) |
| 10 | umgesetzt | Testsystem nur mit erfundenen Personen, Pilot auf dem Produktivsystem mit echten Prüfungen und ohne Probebuchungen (A14) |
| Redaktionell | umgesetzt | ID und Semester ausgenommen, Hinweis bei unbekannter Matrikelnummer ergänzt, Frage zu lesenden Zugriffen aufgenommen |

## Vor dem ersten durchgängigen Ablauf entscheiden

### 1. Wie schnell wirkt ein Rechteentzug?

Die [Rollen werden beim Login gelesen](architecture.md#L410-L419). Bei der
[Aktualisierung](architecture.md#L376-L380) verlieren inaktive Beschäftigte ihre Rechte.
Eine zentrale Rechteprüfung kann trotzdem bis zu acht Stunden mit einer veralteten Rolle arbeiten,
wenn sie nur die Sitzung auswertet. Eine Prüfungsamtsmitarbeiterin könnte dann trotz Entzug noch
Noten ändern. Auch ein Wechsel der Matrikelnummer betrifft die [Notenansicht aus der Sitzung](architecture.md#L444-L445).

**Vorschlag.** Die Sitzung bei Änderung von Rollen, Aktivstatus oder Matrikelnummer beim nächsten
Zugriff ungültig machen. Dafür die bei der Anmeldung gelesene Version der Berechtigungen mit dem
aktuellen Verzeichnis vergleichen. Die Prüfungszuordnung für Dozenten weiter je Zugriff prüfen.

**Test.** Eine Person öffnet ein Änderungsformular, der Import entzieht ihr die Rolle Prüfungsamt,
danach schickt sie das Formular ab. Es entsteht kein Event. Ein inaktiver Student kann sich gemäß A12
mit passender Matrikelnummer erneut anmelden.

### 2. Wer behält historische Noten und Prüfungszuordnungen bei einem Kennungswechsel?

Die [fachlichen Referenzen](architecture.md#L112-L119) bestehen nur aus Matrikelnummer bzw.
Benutzerkennung. Der [Import](architecture.md#L368-L380) erlaubt nach manueller Prüfung sogar
eine geänderte Matrikelnummer. Eindeutigkeit innerhalb der neuen Datei löst die Zuordnung zu
früheren und inaktiven Personen nicht. Der [LDAP-Abgleich](architecture.md#L393-L396) kann auch
für einen neuen Inhaber einer alten Nummer erfolgreich sein. Bei wiedervergebenen Dozentenkennungen
würden alte Prüfungsrechte mitwandern.

**Vorschlag.** Bis zur Klärung der [Wiedervergabe](summary.md#L130) auch historische Bindungen
prüfen und Konflikte separat sperren. Den Schalter für Massenaustritte auf die Mengenschwelle
beschränken. Für Korrekturen die Zuordnung der bisherigen Noten explizit festlegen. Falls die
Hochschule Kennungen wiederverwendet, braucht es eine dauerhafte Personenreferenz oder eine
eindeutige Zuordnung über die Zeit. Auch für Beschäftigte die Garantie zur Wiedervergabe erfragen.

**Test.** A fehlt im neuen Bestand, B hat erstmals die bisherige Matrikelnummer von A. Weder der
normale Import noch die Freigabe für den Semesterwechsel darf B Zugriff auf As Noten geben.

### 3. Darf die letzte Bewertung verschwinden?

[A3 und A4](architecture.md#L612-L615) erlauben Einzelkorrekturen nach Abschluss und verlangen
mindestens eine Bewertung beim Abschließen. Das Löschen der letzten Bewertung ist danach nicht
geregelt. Laut [Zustandsberechnung](architecture.md#L109-L111) bleibt die leere Prüfung abgeschlossen.
Beim [Aufheben](architecture.md#L251-L253) müsste sie gleichzeitig „ohne Bewertungen“ und
„Bewertungen eingetragen“ sein. Außerdem könnten [Bewertungsart und Entfernen](architecture.md#L233-L242)
wieder freigegeben sein. Ein Upload nur mit Überschriften kann vor Abschluss ebenfalls alle
Einträge entfernen, wenn [leere Zeilen ignoriert](architecture.md#L499) und
[fehlende Einträge gelöscht](architecture.md#L153-L156) werden.

**Vorschlag.** Leere Uploads ablehnen. Dem Prüfungsamt die Korrektur der letzten falschen Note
ermöglichen und dabei den Abschluss im selben Vorgang mit Begründung aufheben. Als Endzustand
„ohne Bewertungen“ festlegen. Separat entscheiden, ob die Bewertungsart und das Entfernen ab der
ersten jemals erfassten Bewertung dauerhaft gesperrt bleiben. So bliebe die Historie erreichbar.

**Test.** Eine einzige Note veröffentlichen, löschen, den Stand aus Events neu berechnen und
Studentenansicht, Historie, erneuten Upload, Bewertungsart und Entfernen prüfen.

### 4. Was genau bestätigt die Upload-Vorschau?

Die [Vorschau](architecture.md#L462-L474) steckt vollständig im Browser. Prüfungsstand und
Verzeichnisname belegen weder die angezeigte Note noch den Namen aus der Datei. Bei unveränderter
Version kann etwa eine andere gültige Note im JSON alle fachlichen Prüfungen bestehen. Die Zusage,
dass ausschließlich die [konkrete Vorschau](architecture.md#L280-L281) gespeichert wird, ist so
nicht überprüfbar. Die hochladende Person darf ohnehin eine neue Datei einreichen. Betroffen ist
die Verlässlichkeit des Bestätigungsschritts.

**Vorschlag.** Die normalisierte Vorschau einschließlich Prüfungs-ID, Version, Benutzer, Zeilen
und Warnungen serverseitig signieren oder kurzzeitig je Vorschau speichern. Bei Bestätigung
zusätzlich alle Regeln, aktuellen Rechte und nötigen Bestätigungen prüfen. Doppelte Matrikelnummern
müssen vor Umwandlung in die [Map](architecture.md#L171-L174) auffallen.

**Test.** Nach der Vorschau nur eine Note oder den abweichenden Dateinamen ändern. Es darf kein
Event entstehen. Zwei unveränderte Vorschauen in unterschiedlichen Tabs funktionieren weiterhin,
solange der jeweilige Prüfungsstand aktuell ist.

### 5. Wann darf eine importierte Zuordnung Rechte verleihen?

Der [Katalogimport](architecture.md#L534-L546) ordnet bei einem einzigen bekannten Nachnamen
sofort zu und sieht eine nachträgliche Kontrolle vor. Die [Rechte](architecture.md#L425-L438)
hängen direkt an dieser Zuordnung. Fehlt eine zweite gleichnamige Person in der Quelle, kann die
falsch zugeordnete Person bereits vor der Kontrolle hochladen, abschließen oder Noten lesen,
sobald ein weiterer Prüfer sie einträgt. Auch die vorbelegte Bewertungsart könnte dann schon
gesperrt sein.

**Vorschlag.** Dem Prüfungsamt Zuordnungen und vorbelegte Bewertungsarten vor dem verbindlichen
Import zur Bestätigung zeigen. Ungeklärte Zuordnungen bleiben leer. Das erhält den vorgesehenen
atomaren Import ohne zusätzlichen Prüfungszustand.

**Test.** Bei zwei Prüfern ist einer falsch vorgeschlagen. Vor Bestätigung hat er keinen Zugriff,
nach Korrektur erhalten nur die bestätigten Personen Zugriff.

## Vor dem jeweiligen Umsetzungsschritt klären

### 6. Alte Formulare können eine neu angelegte Prüfung treffen

[A10](architecture.md#L626-L627) setzt nach Entfernen und Neuanlegen denselben Stream fort.
[Stammdatenänderung und Entfernen](architecture.md#L164-L181) vergleichen nur Feldwerte.
Bei identischer Neuanlage kann ein altes Löschformular die neue Prüfung entfernen. Beim Hinzufügen
einer Note fehlt jeder Standvergleich. Ein altes Formular kann eine zwischenzeitlich hinzugefügte
und wieder gelöschte Note erneut eintragen.

**Vorschlag und Test.** Für diese drei Befehle zunächst die Streamversion prüfen. Entfernen und
Neuanlegen mit identischen Daten sowie Hinzufügen und Löschen zwischen Anzeigen und Absenden
müssen jeweils zur erneuten Prüfung durch den Nutzer führen.

### 7. Bestätigte Namensabweichung bei unveränderter Note

[A9](architecture.md#L625) verlangt den Dateinamen im Event. Beim [erneuten Upload](architecture.md#L153-L156)
entsteht für dieselbe Matrikelnummer mit derselben Note kein Event, selbst wenn erstmals ein
anderer Name bestätigt wurde. Gerade bei einer Verwechslung fehlt damit der vorgesehene Hinweis.

**Vorschlag und Test.** Entweder A9 ausdrücklich auf neue und geänderte Bewertungen begrenzen
oder ein eigenes Event für die bestätigte Abweichung vorsehen. Zweimal dieselbe 2,0 hochladen,
beim zweiten Mal mit abweichendem Nachnamen. Die Historie soll die gewählte Regel abbilden.

### 8. Das Semesterfenster ist als Zugriffsregel unklar

Die [Fachbeschreibung](summary.md#L66-L71) beschränkt die Auswahl für Dozenten auf drei Semester.
Die [Architektur](architecture.md#L133-L134) versteht das aktuelle Semester nur als Vorgabe für
die Anzeige. Die [Rechtetabelle](architecture.md#L425-L438) prüft nur die Zuordnung.

**Entscheidung und Test.** Darf ein weiterhin zugeordneter Dozent eine ältere Prüfung über einen
gespeicherten Link lesen, hochladen und abschließen? Für alle drei Aktionen nach einem
Semesterwechsel die erwartete Antwort festlegen und unabhängig von der Liste testen.

### 9. Rückkehr zur Vorversion nach dem ersten neuen Event

Die [Betriebsvorgaben](technical_summary.md#L114-L115) verlangen die Möglichkeit zum Zurückwechseln.
Die [Eventkonvertierung](architecture.md#L318-L322) garantiert nur, dass neuer Code alte Events
lesen kann. Sobald die neue Version ein unbekanntes Event schreibt, kann die vorige Version den
betroffenen Stream trotz kompatiblem Datenbankschema nicht mehr laden. Ein Einspielen des Backups
würde zwischenzeitliche Änderungen verlieren.

**Vorschlag und Test.** Pro Release festlegen, bis wann zurückgewechselt werden kann. Für einen
Rückwechsel nach Schreibfreigabe die Vorversion gegen die neuen Events testen. Andernfalls vor
Schreibfreigabe prüfen und danach eine Fehlerbehebung auf Basis der neuen Version vorsehen.

### 10. Echtdaten im Piloten

Der [Namensabgleich](architecture.md#L216-L218) soll mit echten Dateien geprüft werden.
Auf dem [Testsystem](technical_summary.md#L26-L36) sind nur erfundene Daten erlaubt, die zudem
über Deployments hinweg bestehen bleiben. Der [Pilot](architecture.md#L659-L661) legt die
Umgebung dafür nicht fest.

**Vorschlag.** Für das Testsystem die relevanten Schreibweisen mit erfundenen Personen nachbilden.
Falls echte Dateien nötig sind, vor dem Piloten Umgebung, Teilnehmer, Umgang mit bestätigten
Abweichungen und Verbleib der Testbuchungen festlegen.

## Redaktioneller Abgleich

- Die [Fachbeschreibung](summary.md#L35-L41) nennt die ID unter den editierbaren Angaben.
  [A1](architecture.md#L608-L609) legt sie fest. ID und Semester ausdrücklich ausnehmen.
- Der [Hinweis bei unbekannter Matrikelnummer](architecture.md#L500) funktioniert nur, wenn
  mindestens eine gültige Zeile übrig bleibt. Andernfalls auf die Aktualisierung des Verzeichnisses
  und den anschließenden Erstupload verweisen.
- Die als vollständig bezeichnete [externe Liste](summary.md#L121-L148) um die Frage nach der
  [Protokollierung lesender Zugriffe](architecture.md#L646) ergänzen.
