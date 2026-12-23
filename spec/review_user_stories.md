# Review der User Stories zur Notenverwaltung

> **Hinweis vom 23.12.2026:** Die Architektur ist inzwischen nach arc42 gegliedert,
> `technical_summary.md` ist darin aufgegangen. Abschnittsnummern und Links in diesem Review beziehen
> sich auf die alten Fassungen, zuletzt in Commit `0890c41` enthalten. Die Zeilennummern gelten für
> Commit `2217b4c`.

Stand 22.12.2026 · Commit `2217b4c` · Bearbeitet am 22.12.2026, siehe Status.

Geprüft wurden [U1–U27 und die Abgrenzung von S1–S6](user-stories.md) gegen
[Fachbeschreibung](summary.md), [Architektur einschließlich A1–A17](architecture.md#L692-L733)
und [technische Vorgaben](technical_summary.md). Die Entscheidungen aus dem
[vorigen Review](review_spec.md#L7-L24) sind berücksichtigt. Die Zeilenverweise beziehen sich
auf diesen Stand. Gegenstand sind die Anforderungen und ihre Abnahme. Es gibt noch keinen
Anwendungscode.

**Die Reihenfolge lässt sich so nicht einhalten.** Vor Beginn sollten die Abhängigkeiten für
Betrieb und Pilot korrigiert werden. Fachlich am dringendsten sind zwei Fälle, bei denen
einzeln plausible Kriterien zusammen zu einer falschen Aktion führen. Zwei parallele Löschungen
können den Abschluss ohne Vorwarnung aufheben. Ohne den in der Architektur vorgesehenen
Versionsvergleich kann ein alter Dialog einen erneuerten Abschluss rückgängig machen.

Die [allgemeinen Regeln](user-stories.md#L3-L17) geben Fachbeschreibung und Architektur Vorrang.
Für jedes Kriterium ohne Kennzeichnung „von Hand“ ist ein automatischer Test vorgesehen.
Wo die Architektur bereits eindeutig ist, betrifft das Finding die Abnahme. Die vorgeschlagenen
Ergänzungen sind noch keine Festlegungen.

| Wann bearbeiten | Findings |
|---|---|
| Vor Beginn | 1–2 Reihenfolge und Ausweichverfahren für den Pilotbetrieb |
| Vor der jeweiligen Umsetzung | 3–4 Abschluss und Parallelzugriffe, 5–7 Identität und Nummernwechsel, 8–10 Bewertungen, Import und Eventlog |
| Vor der ersten betroffenen Story | 11–12 Update und Wiederherstellung, 13 gemeinsame Prüfungen ab U1 |
| Bei der Vorbereitung von Testsystem und Pilot | 14–18 externe Abnahmen, Loginbegrenzung, Meldungen, Barrierefreiheit und Pilotentscheidung |

## Status der Bearbeitung (22.12.2026)

"Umgesetzt" heißt: in Stories und Spezifikation eingearbeitet. Die Findings unten sind unverändert,
ihre Zeilennummern beziehen sich auf den Stand vor der Bearbeitung.

| Nr. | Status | Umsetzung |
|---|---|---|
| 1 | umgesetzt | Reihenfolge U22, U24, U23. Die Nummern bleiben, damit Verweise gültig sind. Backup in Produktion gehört zu U23 |
| 2 | umgesetzt | U20 blockiert U21 bis U27 nicht mehr. Der gekürzte Plan ist Teil von U20. Für die Freigabe an alle (U28) müssen alle Prüfungen im Katalog sein, egal auf welchem Weg |
| 3 | umgesetzt | Befehl enthält, ob die Aufhebung angekündigt war (Architektur, Abschnitt 4), Tests in U15 |
| 4 | umgesetzt | "Nur einmal" ersetzt, ganzer Ablauf mit altem Dialog in U16 |
| 5 | umgesetzt | U12. Der Test mit gesperrter Kennung steht in U21 |
| 6 | umgesetzt | Sperre bleibt bis zur Auflösung (Architektur, Abschnitt 6), Fälle in U21. Ergänzt: Der Befehl kann eine Sperre nach falscher Lieferung aufheben |
| 7 | umgesetzt | Reihenfolge der Korrektur und Löschen bei abgelöster Nummer (Architektur, Abschnitte 4 und 6), Tests in U21 |
| 8 | umgesetzt | Fehlende Regel "Hinzufügen nur ohne gültige Bewertung" in der Architektur ergänzt, Tests in U15 |
| 9 | umgesetzt | U9 und U20 |
| 10 | umgesetzt | Allgemeine Regeln, U5 und U9 |
| 11 | umgesetzt | U23, Hinweis für den Betrieb über die Notizen zum Release (U5) |
| 12 | umgesetzt | U22 und U24 |
| 13 | umgesetzt, angepasst | Allgemeine Regeln, U3, U4 und U23. Weil ohne Pull Requests gearbeitet wird, prüft der Entwickler kritische Commits spätestens vor der Freigabe für die Produktion |
| 14 | umgesetzt | Externe Nachweise halten andere Stories nicht auf, sind aber Voraussetzung für den Piloten |
| 15 | umgesetzt | U13 |
| 16 | umgesetzt | U25. Vorläufige Grenzen stehen in den technischen Vorgaben, Abschnitt Betrieb |
| 17 | umgesetzt | U26 |
| 18 | umgesetzt, Person offen | Stichprobe in U27, neue Story U28 für die Freigabe an alle. Wer entscheidet, muss noch benannt werden |
| Kleine Ergänzungen | umgesetzt | In den jeweiligen Stories. Entschieden: Die Personenübersicht zeigt gelöschte Bewertungen getrennt, das Rollenfeld der CSV-Datei darf leer sein |
| Spätere Stories | S1 angepasst | Export als Wartungsbefehl. Die übrigen Hinweise gelten beim späteren Zuschnitt |

## Blocker für die vorgesehene Reihenfolge

### 1. U23 braucht U24, die Wiederherstellung in U24 braucht U22

[Die Liste](user-stories.md#L7-L11) schreibt die Reihenfolge vor. [U23](user-stories.md#L362-L374)
kann erst nach U24 abgenommen werden. [U24](user-stories.md#L376-L385) nennt nur U5, verlangt
aber nach der Wiederherstellung genau den Vergleichsbefehl aus [U22](user-stories.md#L352-L360).
Ein Vorziehen von U24 direkt hinter U5 reicht daher nicht.

**Korrektur.** Übersicht und Detailabschnitte in die Reihenfolge U22 → U24 → U23 bringen,
U22 bei U24 als Vorgänger ergänzen. U24 kann die Sicherung und Wiederherstellung zunächst
auf getrennten Testrechnern nachweisen. Die Einrichtung auf der Produktiv-VM und die Kontrolle
des ersten erfolgreichen Sicherungslaufs gehören dann ausdrücklich zu U23.

### 2. Die Ausnahme für U20 greift weder vor U21 noch vor U27

[U20](user-stories.md#L317-L330) wartet auf eine externe Beispieldatei. Bei strikter Reihenfolge
wartet damit auch der gesamte Betrieb ab U21. Selbst wenn man U20 überspringt, verlangt
[U26](user-stories.md#L400-L408) alle Stories mit Oberfläche und [U27](user-stories.md#L410-L422)
ausdrücklich U1 bis U26. Damit ist der dort beschriebene Pilot über U6 unerreichbar.

**Korrektur.** U20 ab U19 einplanen, sobald das Format vorliegt. U21–U27 dürfen ohne U20
fortfahren. U26 prüft alle für den Piloten freigegebenen Oberflächen. Bei späterer Lieferung
die Prüfung für den Import vor dessen Freigabe nachholen. U27 verlangt U1–U19 und U21–U26
sowie entweder den geprüften Import oder die manuelle Anlage. Die Ausnahme betrifft zunächst
nur den Piloten. Ob sie auch für den allgemeinen Start gilt, ist zu entscheiden.

**Folgetest für dasselbe Semester.** Pilotprüfung P ist von Hand angelegt und bereits bewertet.
Der spätere Plan enthält P und Q. [Der Import muss komplett abbrechen](architecture.md#L610-L615),
[P darf nicht mehr entfernt werden](architecture.md#L721-L727). Ohne beschriebenen Anschluss
bleibt Q draußen. Einen bereinigten Restplan mit nur Q als Verfahren vorsehen und testen.
P behält Stream, Bewertungen, Zustand und Zuordnungen. Der ungefilterte Plan bleibt ein Fehler.

## Hohe Priorität vor Umsetzung der betroffenen Story

### 3. U15 kann die letzte Bewertung ohne angekündigte Aufhebung löschen

[U15](user-stories.md#L263-L270) verlangt unabhängige Änderungen verschiedener Bewertungen und
eine Warnung vor der letzten Löschung. Zwei Personen öffnen bei genau zwei Bewertungen jeweils
einen anderen Löschdialog. Beide sehen zwei Einträge. Nach der ersten Löschung stimmt die
[Eventnummer der zweiten Bewertung](architecture.md#L294-L302) weiterhin. Die zweite Löschung
würde jetzt zusätzlich den Abschluss aufheben. Das konnte ihr Dialog nicht ankündigen.

**Entscheidungsvorschlag und Test.** Unter der Prüfungssperre auch vergleichen, ob die
[Zusatzwirkung nach A13](architecture.md#L269-L274) angekündigt war. Ist der Eintrag erst
inzwischen der letzte geworden, zunächst ohne Event mit aktualisiertem Dialog zurückkehren,
Begründung erhalten. Erst nach erneuter Bestätigung entstehen `BewertungGeloescht` und
`PruefungAbschlussAufgehoben` mit derselben Vorgangs-ID und Begründung. Gegenprobe mit drei
Einträgen und zwei Löschungen durchführen. Beide müssen ohne Rückfrage gelingen.

### 4. U10 und U16 lassen den zweiten Abschluss und alte Formulare offen

[„Nur einmal“ in U10](user-stories.md#L197-L206) kann als dauerhaftes Verbot verstanden werden.
Nach [U16](user-stories.md#L274-L281) oder A13 könnte man dann wieder hochladen, aber die Noten
nie mehr veröffentlichen. Umgekehrt reicht für U16 der Test „ist abgeschlossen“ nicht. Ein
Dialog zum ersten Abschluss kann noch offen sein, wenn eine andere Person aufhebt, korrigiert
und erneut abschließt. Der alte Dialog würde die neuen Noten wieder ausblenden.

**Abnahme.** Abschließen ist gesperrt, solange die Prüfung abgeschlossen ist. Den ganzen Ablauf
mit der Studentenansicht testen. Abschluss → sichtbar, Aufheben → unsichtbar, neuer Upload →
weiter unsichtbar, erneuter Abschluss → neuer Wert sichtbar. Den alten Aufhebungsdialog jetzt
absenden. Die Noten bleiben sichtbar, es entsteht kein Event. Für beide Befehle gilt die
[gesamte gesehene Version](architecture.md#L176-L186), auch nach reiner Stammdatenänderung.
Den Wiederabschluss zusätzlich nach Löschen der letzten Bewertung und erneutem Upload prüfen.

### 5. U12 prüft die Identität des angemeldeten Kontos nur teilweise

[U12](user-stories.md#L220-L232) prüft Suchergebnis, Zertifikat und Matrikelnummer.
Ein eindeutiger Suchtreffer beweist noch kein korrektes Passwort. Auch der erfolgreiche
manuelle Login deckt weder ein falsches Passwort noch die Wahl der lokalen Kennung ab.
[Architektur 6](architecture.md#L432-L445) verlangt die Anmeldung mit dem gefundenen DN
und die Kennung aus dem LDAP-Eintrag. An ihr hängen die lokalen Rechte.

**Abnahme am Test-LDAP.** Eindeutiger Treffer und falsches, nicht leeres Passwort ergeben
keine Sitzung. Bei erfolgreicher Anmeldung mit abweichender Eingabe zählt allein die
zurückgelieferte `uid` für Rollen, Matrikelnummer und Sitzung. Fehlt diese Kennung lokal,
entsteht auch bei gültigem Passwort weder Sitzung noch Benutzer. Als Positivfälle eine
übereinstimmende Matrikelnummer bei inaktiver Person (A12) und ein Beschäftigtenkonto ohne
Matrikelnummer prüfen. Den Test mit gesperrtem Konto ergänzen, sobald U21 die Sperre einführt.

### 6. U21 lässt offen, welche Kennung gesperrt wird und wie lange

[U21](user-stories.md#L339-L349) fordert Erkennung aller vier Konflikte. Das Ergebnis
„B sieht die Noten von A nicht“ würde auch erreicht, wenn man beide Konten pauschal sperrt.
[Architektur 6](architecture.md#L402-L424) unterscheidet den Schutz eines bestehenden
Kontos von der Ablehnung einer neuen Kennung. [A16](architecture.md#L731-L732) verlangt,
dass eine Sperre bis zur Klärung besteht.

**Abnahme mit mehreren Importläufen.** Die Datei ist jeweils formal gültig und die
Mengenschwelle eingehalten oder ausdrücklich freigegeben.

| Fall | Nachweis |
|---|---|
| A fehlt, neue Kennung B hat die Matrikelnummer von A | B wird nicht angelegt. A wird inaktiv, behält die Studentenrolle und kann sich bei passendem LDAP weiter anmelden. |
| Bestehende Kennung erhält andere Nummer oder beide Namen ändern sich | Bisherige Daten bleiben erhalten. Die Kennung verliert auch in einer offenen Sitzung alle Rechte. Ein späterer regulärer Import darf die Sperre nicht still aufheben. |
| Dieselbe Person erhält eine neue Kennung | Nach manueller Klärung bleiben Noten bei gleicher Nummer sichtbar. Dozentenzuordnungen werden separat neu vergeben. Die alte Kennung bleibt auch im nächsten Import gesperrt. |
| Die Identität ist ungeklärt oder es ist eine andere Person | Keine Freigabe über den Schalter für die Mengenschwelle. Unbeteiligte Änderungen werden übernommen. |

Die [Fehler der Datei in U3](user-stories.md#L94-L99) bleiben davon getrennt. Zwei gleiche
Nummern **innerhalb** der CSV verwerfen weiterhin die ganze Lieferung. Konflikte mit dem
Altbestand werden pro Person behandelt. Die gesamte Aktualisierung bleibt eine Transaktion.

### 7. U21 endet beim Nummernwechsel vor der eigentlichen Notenkorrektur

Der [Wartungsbefehl](user-stories.md#L347-L349) nennt betroffene Prüfungen. Laut
[Architektur](architecture.md#L414-L421) wandern die Noten nicht mit. Bei einer abgeschlossenen
Prüfung mit genau einer Note führt „zuerst alte Note löschen“ über A13 zum Verlust des
Abschlusses. [U15](user-stories.md#L258-L270) verbietet danach das einzelne Hinzufügen.
Bei offenen Prüfungen sind Einzelkorrekturen von vornherein ausgeschlossen.

**Abnahme und Betriebsanleitung.** Für eine bestätigte Identität die neue Nummer freigeben,
die alte für künftige Importe sperren und keine Note automatisch umhängen. Bei abgeschlossener
Prüfung zuerst die neue Bewertung mit Begründung anlegen, dann die alte löschen. Der Abschluss
bleibt bestehen. Bei offener Prüfung den vollständigen korrigierten Upload mit bestätigtem
Wegfall der alten Zeile prüfen. In beiden Fällen muss die alte Bewertung trotz abgelöster
Nummer löschbar und historisch auffindbar bleiben. Nach Abschluss sieht die betroffene
Person unter der neuen Nummer genau eine gültige Bewertung.

### 8. U15 prüft bei Einzelkorrekturen weder Zielperson noch zulässige Werte

[U8](user-stories.md#L167-L174) testet unbekannte Nummern und falsche Bewertungsarten beim
Dateiimport. [U15](user-stories.md#L258-L272) deckt nur Zustand, Begründung, Konkurrenz und
Rechte ab. Eine falsche Einzelkorrektur wäre sofort für Studierende sichtbar. Die
[gemeinsamen Regeln](architecture.md#L244-L263) gelten auch hier.

**Abnahme.** Hinzufügen für eine unbekannte Nummer und für einen bereits vorhandenen gültigen Eintrag
ablehnen. Eine bekannte inaktive Person ist zulässig. Hinzufügen und Ändern mit unpassender
Bewertung sowie alle drei Aktionen mit leerer oder nur aus Leerzeichen bestehender Begründung
ablehnen. Jeweils Eventzahl, aktuellen Wert und Studentenansicht prüfen. Nach Löschen und
erneutem Hinzufügen derselben Nummer muss ein altes Änderungsformular auch bei identischem
Notenwert scheitern.

### 9. U9 und U20 prüfen die Bestätigung nur für einen Teil der möglichen Änderungen

Beide Vorschauen liegen im Browser. [U9](user-stories.md#L183-L195) prüft unter anderem
Doppelungen und die Zielprüfung. [U20](user-stories.md#L322-L330) prüft Abwählen und
mehrdeutige Namen. Die erneute Prüfung aller Regeln beim Absenden ist in
[Architektur 8](architecture.md#L517-L538) und [9](architecture.md#L599-L614) vorgesehen.
Sie ist besonders wichtig, weil die Bestätigung Daten ersetzt oder Leserechte vergibt.

**Abnahme über den tatsächlichen Bestätigungsweg.**

- **U9** – Nach gültiger Vorschau eine leere Liste, eine unbekannte Matrikelnummer oder
  eine für die Prüfung unzulässige Note übermitteln. Auch bei vorhandenen Bewertungen darf
  kein Event entstehen. Bei gleichzeitiger Namenswarnung und Wegfall jeweils nur eine der
  beiden Bestätigungen geben. Keine davon darf die andere ersetzen.
- **U9** – Nach der Vorschau entzieht das Prüfungsamt die Zuordnung des Dozenten oder
  schließt die Prüfung ab. Bei Rechteverlust darf auch die sonst verlangte neue Vorschau
  keine Daten mehr preisgeben. Nach Abschluss bleibt der Upload gesperrt. Dagegen erfordert
  ein geänderter Verzeichnisname bei weiter bestehendem Recht eine neue Vorschau.
- **U20** – Zwischen Vorschau und Bestätigung wird der vorgeschlagene Dozent inaktiv,
  verliert seine Rolle oder der Nachname ist nun mehrdeutig. Keine ungeprüfte Übernahme
  und kein stiller Wechsel auf eine andere Kennung. Vorschläge mit Vorname, Nachname und
  Kennung erneut vorlegen. Ein bestätigter Import darf nur den bestätigten aktiven
  Dozenten Zugriff geben.
- **U20** – Doppelte ID innerhalb des Plans, zwischenzeitlich belegte ID und Fehler beim
  letzten Datensatz getrennt testen. In keinem Fall dürfen einzelne Prüfungen, Events
  oder Rechte zurückbleiben. Eine früher entfernte ID setzt dagegen ihren Stream fort.

Die [bewusste Entscheidung zur unsignierten Vorschau](architecture.md#L523-L526) bleibt
bestehen. Eine andere, fachlich gültige Note im Formular ist kein geeigneter Negativtest.

### 10. Die Abnahme der Revisionssicherheit endet zu früh

[U5](user-stories.md#L124-L137) prüft gemeinsame Felder, Schreibschutz und Fehlersituationen.
Die [allgemeine Beispielpflicht](user-stories.md#L12-L16) gilt für neue Events. Eine
neue Formatversion eines vorhandenen Typs kann so die CI-Meldung auslösen, ohne dass
jemand die Lesbarkeit der bisherigen Beispiele prüft. Auch eine korrekte Oberfläche beweist
noch keine vollständige [Änderungshistorie](summary.md#L18-L24).

**Ergänzung der allgemeinen Abnahme ab U5.**

1. Für jede Kombination aus Typ und Version ein dauerhaftes Beispiel im Repository behalten
   und in `check` durch den produktiven Leser in das erwartete Fachobjekt umwandeln.
   Unbekannte Versionen und ungültige Daten ablehnen. Die Datenbank muss doppelte Paare
   aus Stream und Nummer zurückweisen. [Vorgabe zur Konvertierung](architecture.md#L340-L351)
2. Ab U6 je schreibender Aktion [Typ und Nutzdaten](architecture.md#L140-L161) prüfen,
   einschließlich alter und neuer Werte, tatsächlich genutzter Rolle bei Doppelrolle,
   Begründung und fortlaufender Nummer. Das betrifft auch Katalogänderungen und den
   Abschluss mit Anzahl und automatischer Begründung. S2 verschiebt nur die Ansicht.
3. In U9 eine Datei mit neuem, geändertem, entfallenem und identischem Eintrag verwenden.
   Für den identischen Eintrag mit bestätigter Namensabweichung entsteht nur das Namensevent.
   Seine letzte Bewertungsnummer bleibt gleich. Alle Events gehören zu einem Vorgang.
   Bei Fehler im letzten Schreibschritt bleiben Eventlog und abgeleitete Tabellen unverändert.

### 11. U23 lässt offen, bis wann die Rückkehr zur Vorversion sicher ist

[U23](user-stories.md#L362-L374) verlangt eine einmalige Rückkehrprobe. Vor und nach
Schreibfreigabe gelten [unterschiedliche Regeln](architecture.md#L669-L682).
Ein erfolgreiches Zurückspielen des Backups nach neuen Noteneingaben würde diese verlieren.
Die CI-Meldung aus U5 erreicht allein noch keine Person, die das Update durchführt.

**Abnahme.** Nur das auf dem Testsystem gelaufene Image nach Freigabe durch den Entwickler
übernehmen. Bis zur Schreibfreigabe müssen Wartungsseite und Schreibsperre
wirken. Vergleich mit Eventlog, Login und Prüfungsanzeige einzeln prüfen. Einen Fehler
simulieren, Backup und Vorversion zurückspielen und Datenstand vor dem Update nachweisen.
Für die Erstinstallation ohne Prüfung den Prüfschritt vorab festlegen, ohne Probebuchung.

Für jedes Release die Rückkehrmöglichkeit nach Freigabe dokumentieren. Mit neuem Eventtyp
oder neuer Formatversion dann eine korrigierte Folgeversion einspielen. Für den anderen Fall
die [Verträglichkeit der Migration mit der Vorversion](technical_summary.md#L115-L121) prüfen.
Die Probe mit bereits erfolgter Eingabe muss die neue Bewertung erhalten.

### 12. U22 und U24 können trotz unbrauchbarer Wiederherstellung bestehen

[U22](user-stories.md#L352-L360) erwartet nach der Neuberechnung denselben Stand wie vorher.
Das gilt nur bei intakten Tabellen. [U24](user-stories.md#L376-L385) prüft nach dem Einspielen
die Übereinstimmung mit dem Eventlog. Auch ein leerer oder veralteter Bestand kann in sich
konsistent sein. [Benutzer und abgelöste Kennungen](architecture.md#L321-L326) fehlen im
Vergleich vollständig. Ihr Verlust könnte frühere Sperren unwirksam machen.

**Abnahme mit bekanntem Testbestand.** Zuerst Gleichheit bei intaktem Stand nachweisen.
Danach eine Zuordnung entfernen und eine Löschmarkierung verfälschen. Der Vergleich meldet
beides ohne Schreibzugriff. Neuberechnung stellt den erwarteten Stand wieder her und ein
zweiter Vergleich ist sauber. Alle vier abgeleiteten Tabellen einbeziehen.

Für die Wiederherstellung vorher einen bekannten letzten Vorgang, eine inaktive Person,
eine Konfliktsperre und eine abgelöste Nummer festhalten. Auf dem Ersatzrechner deren
Vorhandensein und Wirkung nachweisen. Beim simulierten Ausfall darf der jüngste
wiederherstellbare Stand höchstens eine Stunde zurückliegen. Auch Schlüsselzugriff der
Vertretung, zweite sichere Schlüsselkopie und Benachrichtigung testen
([Betriebsvorgaben](technical_summary.md#L108-L128), Benachrichtigung ab U25).

### 13. Mehrere verbindliche Prüfungen haben keine zuständige Story

Die [allgemeine Abnahme](user-stories.md#L7-L17) deckt Rollen, axe, Tastatur, Testdaten
und Teile der Protokollierung ab. Die folgenden Vorgaben könnten trotz grüner Tests bei
jeder Story ausfallen.

| Zuständig | Ergänzung für die Abnahme | Grundlage |
|---|---|---|
| U1, jede Änderung | Entwickler prüft Login, Rechte, Zuordnung zur Matrikelnummer, Eventlog, Migrationen und Änderungen bestehender Tests. Für die übrigen Änderungen die vorgesehene zweite Prüfung durch einen Agenten und Stichproben festhalten. Diese Prüfungen als manuell kennzeichnen. | [Entwicklung](technical_summary.md#L94-L101) |
| U3, U5, U23 | Anwendung startet keine Migration, kennt die Zugangsdaten dafür nicht und darf das Schema nicht verändern. Schemaänderung mit dem Anwendungsbenutzer negativ testen. | [Datenbankrechte](architecture.md#L328-L338) |
| U4, alle Seiten | Strenge Content Security Policy, lokal ausgeliefertes htmx und maskierte Ausgabe auch für Dateiinhalte, Namen und Begründungen prüfen. Gleiches Verhalten bei fehlendem Recht und nicht vorhandener Prüfung für alle betreffenden Anfragen absichern. | [Sicherheit](architecture.md#L624-L638), [Rechte](architecture.md#L493-L501) |
| U6, U9, U15–U20 | Die URL-Regel aus U14 und U17 auch auf Dozentensuche, Formulare, Links zur Historie, Weiterleitungen und Downloads anwenden. Mit erfundenen Testwerten URLs und Logs auch im Fehlerfall kontrollieren. | [Oberfläche](architecture.md#L587-L592) |
| U12, U21, U23, U27 | Ab der ersten Prüfung auf der Produktiv-VM die manuellen Schritte dem Entwickler bzw. Betrieb zuordnen. Agenten erhalten weder Zugriff noch Daten oder Zugangsdaten. Test und Produktion verwenden getrennte Datenbanken und Zugangsdaten. | [Umgebungen](technical_summary.md#L28-L39), [Betrieb](technical_summary.md#L105-L108) |

## Weitere Lücken in Ablauf und Testbarkeit

### 14. Frühe Stories vermischen Entwicklung und externe Abnahme

[U2](user-stories.md#L75-L87) verlangt Migration und Rücksetzen auf Ausgangsdaten, bevor
[U3 und U4](user-stories.md#L89-L120) Wartungsbefehl, Personen und Loginmodus bereitstellen.
[U12](user-stories.md#L220-L232) braucht eine Verbindung von der Produktiv-VM und ein echtes
Konto. [U21](user-stories.md#L334-L350) verlangt den produktiven Zeitplan bei noch offener Quelle.
Beides kann die strikte Folge lange vor U23 anhalten. Der
[frühe Verbindungstest](architecture.md#L755-L766) ist sinnvoll und braucht keine fertige
Produktivinstallation.

**Vorschlag.** In U2 Migration und Rücksetzen mit einem kleinen Testbestand abnehmen,
ab U3/U4 den echten Importweg mit erfundenen Personen und die Sperre im LDAP-Modus
nachtesten. Für U12 einen frühen manuellen Test auf bereitgestellter VM mit Netzfreigabe,
CA und lokalem Benutzereintrag ausweisen. Bei Verzögerung dürfen die unabhängigen Stories
weiterlaufen. Den offenen Nachweis und die erste erfolgreiche zeitgesteuerte Aktualisierung
als explizite Voraussetzungen für den Piloten führen.

### 15. U13 testet einen vorläufigen Wert als feste Grenze

[Drei Versuche in 15 Minuten](user-stories.md#L234-L244) sind eine Voreinstellung. Ob sie
den Zweck erfüllen, hängt von der [noch offenen Hochschulgrenze](summary.md#L136-L143) ab.
Die [Architektur](architecture.md#L446-L455) unterscheidet lokale Sperren von reinen
Auffälligkeitsmeldungen.

**Abnahme.** Mit steuerbarer Uhr und gezählten LDAP-Aufrufen die Voreinstellung und eine
zweite Konfiguration prüfen. Während der Wartezeit keine Anfrage, danach wieder Anmeldung
möglich. Die beiden Meldeschwellen einzeln auslösen, ohne zusätzliche Sperre anderer Konten.
Vor echtem Einsatz die konfigurierte Grenze samt Zeitfenster mit der Hochschule abgleichen.

### 16. U25 erfasst zwei geforderte Benachrichtigungen nicht

Bei einem [fehlgeschlagenen Testdeployment](technical_summary.md#L22-L27) verlangt
[U2](user-stories.md#L80-L85) nur Sichtbarkeit. Beim [Abbruch wegen zu vieler weggefallener
Personen](architecture.md#L396-L401) verlangt U21 nur den Abbruch. Beide Anlässe fehlen in
[U25](user-stories.md#L387-L398). Die spätere Warnung vor einem veralteten Bestand kann
deutlich später kommen.

**Abnahme.** Beide Fehler getrennt auslösen und den Eingang an der konfigurierten
Betriebsadresse prüfen. Bei genau 5 % Wegfall greift die voreingestellte Schwelle nicht,
darüber bleiben alle Daten unverändert und die Meldung kommt sofort. Für „altes Backup“,
„ablaufendes Zertifikat“ und „veraltete Benutzerdatenbank“ messbare Grenzen vereinbaren.
Die Backupwarnung muss noch Zeit zum Handeln vor Ablauf der Stunde lassen.

### 17. U26 erlaubt, eine unbedienbare Kernfunktion nur zu dokumentieren

Nach [U26](user-stories.md#L400-L408) reicht bei gefundenen Problemen die Erwähnung in der
Erklärung. Selbst eine mit Screenreader nicht erreichbare Upload-Bestätigung könnte so
abgenommen werden. Das verfehlt das [fachliche Ziel](summary.md#L25-L28) und die
[Vorgabe WCAG 2.1 AA](architecture.md#L587-L592).

**Vorschlag für die Freigabe.** Pro Rolle einen vollständigen Ablauf mit Tastatur und mit
Screenreader nachweisen, einschließlich Fehlerkorrektur, Warnungen und Dialogen. Wenn
Notenansicht, Upload mit Bestätigung, Abschluss oder Einzelkorrektur nicht selbstständig
möglich sind, vor dem Piloten beheben und nachprüfen. Verbleibende Abweichungen einzeln
bewerten und dokumentieren.

### 18. U27 beschreibt die Durchführung, aber keinen auswertbaren Abschluss

[U27](user-stories.md#L410-L422) verlangt, übersehene Verwechslungen festzuhalten. Aus der
Liste der Warnungen lässt sich das nicht ermitteln. Zudem endet die Aufgabenliste beim
Pilotversuch, während das [Terminziel](summary.md#L1-L6) der allgemeine Produktivbetrieb
am 20.1.2027 ist.

**Entscheidungsvorschlag.** Prüfungsamt und beteiligte Dozenten vergleichen im vorgesehenen
Produktivablauf auch eine vorab definierte Auswahl **ungewarnter** Zeilen mit einer von
ihnen geprüften Zuordnung. Nur Anzahlen für geprüfte Zeilen, Warnungen, Fehlwarnungen
und festgestellte übersehene Fälle festhalten. Ohne unabhängige Kontrolle ist die Zahl
übersehener Fälle unbekannt. Keine künstlichen Verwechslungen in echten Prüfungen erzeugen.

Vor dem Piloten benennen, wer über Start und Ausweitung entscheidet und welche offenen
Punkte diese Entscheidung beeinflussen. Die [externen Fragen](summary.md#L127-L157) bleiben
offen. Insbesondere Quelle und Aktualität der Personen, LDAP-Grenzen, Betriebsvertretung,
Umgang mit Namen im Eventlog und ein möglicher vorgezogener Bedarf an S5 müssen für den
jeweiligen Einsatz bewertet sein. Nach dem Piloten Ergebnis, verbleibende Fehler und
Entscheidung über die Ausweitung festhalten.

## Kleine, direkt übernehmbare Ergänzungen

| Story | Fehlender oder zu unbestimmter Nachweis |
|---|---|
| [U1](user-stories.md#L67-L73) | Im frischen Build Migrationen auf leerer Datenbank anwenden und jOOQ daraus erzeugen. ArchUnit muss auch eine zusätzliche Bibliothek in `domain` erkennen. Die Paketmatrix allein beschränkt nur Projektimporte. [Arch. 2](architecture.md#L38-L52), [Arch. 11](architecture.md#L654-L660) |
| [U1, U2](user-stories.md#L67-L87), [U4](user-stories.md#L104-L110) | Commit auf **jeder** Testseite zusammen mit „TESTSYSTEM“ prüfen. 15 Minuten sind laut [technischen Vorgaben](technical_summary.md#L22-L31) das Abfrageintervall. Für eine verbindliche Obergrenze bis zur laufenden Version muss die Dauer von Download, Migration und Start berücksichtigt werden. |
| [U3, U4](user-stories.md#L94-L116) | Bei einer Person mit zwei Rollen nur die Prüfungsamtsrolle entfernen. Die nächste Anfrage muss Amtsfunktionen verweigern und den Zugriff als zugeordneter Dozent erhalten. Den Fall einer aktiven, nur per Konfiguration berechtigten Person im CSV-Format klären, falls die Quelle ein leeres Rollenfeld liefert. [Arch. 6](architecture.md#L459-L471) |
| [U7](user-stories.md#L151-L160), [U9, U10](user-stories.md#L178-L206) | A15 fordert nach Semesterwechsel **Lesen, Hochladen und Abschließen** über den alten Link. Die Prüfung muss außerhalb des gesamten Dreisemesterfensters liegen. Den Test in U10 vervollständigen. [Arch. 4](architecture.md#L134-L137) |
| [U8](user-stories.md#L162-L176) | Je Tabellenzeile nur ein Test kann mehrere Fälle auslassen. Alias-Doppelung „Note“ und „Bewertung“, nur abweichender Vorname, ignorierte Zusatzspalten und zweites Blatt, Textformat der Vorlage sowie die beiden Hinweise bei unbekannter Nummer getrennt prüfen. Für Dateifehler ohne Zeile eine Dateimeldung zulassen. [Arch. 8](architecture.md#L505-L510), [Leseregeln](architecture.md#L540-L570) |
| [U8, U9](user-stories.md#L167-L195) | Festlegen, dass die Obergrenze 2000 Bewertungszeilen **zuzüglich** Kopfzeile zulässt. 2000 über den Browser bis zur Speicherung testen, 2001 ablehnen. Mit den [zulässigen Werten je Bewertungsart](summary.md#L117-L120) auch `krank`, `fehlt`, `taeuschung` und ungültige Zwischennoten prüfen. |
| [U11](user-stories.md#L208-L216) | Den UI-Test mit zwei Studierenden derselben Prüfung und zwei verschiedenen Noten durchführen. Vor dem Abschluss sieht keiner eine Note, danach sieht jeder genau die eigene. Die fremde Matrikelnummer in der Anfrage darf daran nichts ändern. Ab U15 die Sichtbarkeit nach einer Korrektur prüfen. [Arch. 7](architecture.md#L493-L501) |
| [U14](user-stories.md#L248-L256) | Ohne Auswahl das aktuelle Semester anzeigen. Alle drei Prüfungszustände auch für das Prüfungsamt und auch bei kombinierten Filtern prüfen. [Fachbeschreibung](summary.md#L75-L85) |
| [U17, U18](user-stories.md#L283-L302) | Für die Personenübersicht entscheiden, ob gelöschte Werte fehlen oder getrennt erscheinen. Dieselbe Nummer in zwei Semestern, eine offene Prüfung und Löschen mit erneutem Hinzufügen prüfen. Keine doppelte gültige Note, bisherige Historie bleibt erreichbar. [Arch. 5](architecture.md#L321-L323) |
| [U19](user-stories.md#L306-L315) | Zwei normale parallele Stammdatenänderungen zusätzlich zur Neuanlage testen. Veraltetes Formular ablehnen und Eingaben erhalten. Nach A13 bleibt Entfernen gesperrt, die Bewertungsart ist wieder änderbar. [Arch. 5](architecture.md#L299-L304), [A13](architecture.md#L269-L274) |
| [U20](user-stories.md#L322-L330) | „Realistische Größe“ mit der Beispieldatei quantifizieren. Semesterwahl mit aktuellem Semester als Vorgabe, fehlende Bewertungsart mit Hinweis auf „benotet“ und eine teilweise offene Mehrfachzuordnung im Download mit Prüfung und Nachnamen testen. [Arch. 9](architecture.md#L607-L620) |

## Abgrenzung der späteren Stories

Die [fehlenden Detailkriterien für S1–S6](user-stories.md#L424-L440) sind ausdrücklich
vorgesehen. Beim späteren Zuschnitt von **S1** die Namen aus dem lokalen Verzeichnis im
Excel-Export und die Ausführung als Wartungsbefehl berücksichtigen. Klären, wie das
Prüfungsamt den Export erhält, ohne allgemeine Betriebsrechte zu bekommen
([Arch. 11](architecture.md#L684-L690)). **S2** setzt die vollständigen Katalogevents ab
U6 voraus. **S3** bleibt vom Dienstkonto abhängig. Für **S4 und S5** beeinflussen die
[offenen Datenschutzfragen](architecture.md#L735-L749) den Zeitpunkt der Umsetzung.
**S6** kann auf den gemeinsamen Bewertungsregeln aufbauen. Ein zusätzlicher Eingabeweg
ist für den beschriebenen Piloten nicht erforderlich.
