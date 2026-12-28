# Testplan für den Test von Hand

Zehn Testfälle für die Kernfunktionen von sigma und die häufigsten Fehler der Benutzer. Was das
System tun soll, steht in den [Anforderungen](../spec/requirements.md) und den
[User Stories](../spec/user-stories.md). Offene Kontrollen zu einzelnen Stories, etwa zu Deployment
und Smartphones, stehen in `notes/manual-checks.md`.

Stand 28.12.2026: Alle erwarteten Ergebnisse sind an der laufenden Anwendung überprüft (Version
`2985166`), Fall 9 allerdings nur mit einer nachgebauten Datei, nicht mit einem echten Excel.

## Vorbereitung

- **Version:** `2985166` oder neuer. Auf dem Testsystem muss sie schon laufen.
- **Daten zurücksetzen:** lokal mit `tools/run-local start` (<http://localhost:8080/>), auf dem
  Testsystem als root mit `reset-test-data`. Während des Tests nicht noch einmal zurücksetzen.
- **Reihenfolge:** Die Fälle bauen aufeinander auf. Alle in dieser Reihenfolge durchführen.
- **Drei Anmeldungen gleichzeitig:** Alle Tabs eines Browsers teilen sich eine Anmeldung. Deshalb
  für den Prüfer ein normales Fenster nehmen, für den Studenten ein privates und für das Prüfungsamt
  einen zweiten Browser, zum Beispiel Firefox oder Safari.
- **Passwort:** lokal für alle `test`, auf dem Testsystem `SIGMA_TEST_PASSWORD` aus `settings.env`.

| Kennung         | Rolle        | Person                               |
|-----------------|--------------|--------------------------------------|
| `bbutterblume`  | Prüfungsamt  | Berta Butterblume                    |
| `sfink2`        | Prüfer       | Stefan Fink                          |
| `sfink`         | Prüfer       | Sabine Fink                          |
| `jsuesskirsche` | Student      | Jörg Süßkirsche, 100002              |
| `pfichte`       | Student      | Paul Fichte, 100007                  |

**Dateien:** Alle liegen fertig in [test-data](../test-data/README.md). Nur in Fall 9 entsteht eine
Datei von Hand, denn dort geht es um Excel selbst.

| Fall | Datei in `test-data`                                 |
|------|------------------------------------------------------|
| 3    | `bewertungen/4-beispiele/bewertungen.xlsx`           |
| 3    | `pruefungsbloecke/1-erste-liste.xlsx`                |
| 3    | `pruefungsbloecke/2-geaenderte-liste.xlsx`           |
| 4    | `bewertungen/3-fehler/altes-format.xls`              |
| 4    | `bewertungen/3-fehler/spalte-fehlt.xlsx`             |
| 4    | `bewertungen/4-beispiele/bewertungen-fehler.xlsx`    |
| 5    | `bewertungen/4-beispiele/bewertungen.xlsx`           |
| 5    | `bewertungen/1-gueltig/anwendungsentwicklung.xlsx`   |
| 6    | `bewertungen/4-beispiele/bewertungen.xlsx`           |
| 6    | `bewertungen/4-beispiele/bewertungen-geaendert.xlsx` |
| 8    | `bewertungen/4-beispiele/bewertungen.xlsx`           |

**Protokoll:** Für jeden Durchgang diesen Plan nach `notes/testlauf.md` kopieren und nur die Kopie
ausfüllen, damit der Plan unverändert bleibt. Datum, Tester, Browser und Version notieren. Die
Version steht unten auf jeder Seite. Einen Fall abhaken, wenn alle Ergebnisse stimmen, sonst die
Abweichung darunter schreiben.

## Testfälle

### Fall 1: Anmelden und Zugriff

- [ ] bestanden

1. Als `sfink` mit dem Passwort `falsch` anmelden.
   **Erwartet:** "Kennung oder Passwort falsch."
2. Als `sfink` richtig anmelden.
   **Erwartet:** "Meine Prüfungsblöcke" mit zwei Zeilen: "Datenbanksysteme 1, Datenbanken" und
   "Anwendungsentwicklung".
3. Als `jsuesskirsche` anmelden.
   **Erwartet:** "Meine Noten" ohne Noten.
4. Als `bbutterblume` anmelden.
   **Erwartet:** "Prüfungsblöcke" mit zehn Zeilen.
5. Als `bbutterblume` "Privatrecht" öffnen, die Adresse kopieren und als `sfink` und als
   `jsuesskirsche` öffnen.
   **Erwartet:** beide Male "Seite nicht gefunden".

### Fall 2: Prüfungsblock anlegen, ändern und entfernen

- [ ] bestanden

1. Als `bbutterblume` "Prüfungsblock anlegen" öffnen und das leere Formular absenden.
   **Erwartet:** vier Fehler gleichzeitig: Datum, Beginn, Namen und Art der Bewertung.
2. 26.01.2027, 08:00, den Namen "Privatrecht" und "benotet" eingeben und absenden.
   **Erwartet:** "Diesen Prüfungsblock gibt es schon." mit einem Link zum vorhandenen. Die Eingaben
   sind noch da.
3. Den Namen in "Handelsrecht" ändern und absenden.
   **Erwartet:** "Der Prüfungsblock wurde angelegt.", Zustand "ohne Bewertungen", "Es sind keine
   Prüfer*innen zugeordnet."
4. "Prüfungsblock ändern" öffnen, nach "fink" suchen, Sabine Fink ankreuzen, den Beginn auf 09:00
   setzen und speichern.
   **Erwartet:** "Der Prüfungsblock wurde geändert.", und `sfink` hat "Handelsrecht" nach dem
   Neuladen in der Liste.
5. "Prüfungsblock entfernen" und "Endgültig entfernen".
   **Erwartet:** "Der Prüfungsblock wurde entfernt." Er fehlt in der Liste, auch bei `sfink`.

### Fall 3: Liste importieren und Prüfungsblöcke finden

- [ ] bestanden

1. Als `bbutterblume` "Liste importieren" öffnen und die falsche Datei `bewertungen.xlsx` prüfen.
   **Erwartet:** Ein Fehler nennt die fehlenden Spalten. "Es wurde nichts gespeichert."
2. `1-erste-liste.xlsx` prüfen und den Import bestätigen.
   **Erwartet:** 5 Prüfungsblöcke werden erstellt, 0 geändert, 0 Zeilen abgelehnt. Die Liste hat
   danach 15 Zeilen.
3. "Nur ohne Prüfer*innen" ankreuzen.
   **Erwartet:** nur "IT-Sicherheit". Danach "Auswahl zurücksetzen".
4. `2-geaenderte-liste.xlsx` prüfen, aber noch nicht bestätigen.
   **Erwartet:** 1 wird erstellt, 2 werden geändert, 2 Zeilen abgelehnt, 1 bleibt unverändert.
   - Zeile 4 ist abgelehnt: `xmuster` ist nicht bekannt, `aahorn` ist kein Prüfer.
   - Zeile 6 ist abgelehnt: Den Prüfungsblock gibt es schon.
   - Bei "Mathematik 2" stehen der neue Beginn, die neuen Namen und die Prüfer, die hinzukommen und
     wegfallen.
5. Den Import bestätigen und "mathe" in die Suche tippen.
   **Erwartet:** zwei Zeilen: "Mathematik 1, Analysis" und "Mathematik 2, Lineare Algebra". Danach
   "Auswahl zurücksetzen", die Liste hat 16 Zeilen.

### Fall 4: Fehlerhafte Dateien mit Bewertungen

- [ ] bestanden

Als `sfink2` "Algorithmen und Datenstrukturen" und "Bewertungen hochladen" öffnen.

1. `altes-format.xls` prüfen.
   **Erwartet:** "Die Datei hat das alte Excel-Format (.xls)." mit einem Hinweis auf .xlsx.
2. `spalte-fehlt.xlsx` prüfen.
   **Erwartet:** "In der ersten Zeile fehlt die Spalte Matrikelnummer." mit Verweis auf die Vorlage.
3. `bewertungen-fehler.xlsx` prüfen.
   **Erwartet:** "8 Zeilen enthalten Fehler", alle auf einmal und mit Zeilennummer:
   - Zeile 2: 1,34 hat zu viele Nachkommastellen.
   - Zeile 3: "bestanden" gibt es nur unbenotet.
   - Zeile 4: Die Zelle ist als Datum formatiert.
   - Zeile 5: 999999 ist nicht bekannt. Über der Tabelle steht, was dann zu tun ist.
   - Zeile 6: Die Matrikelnummer steht schon in Zeile 2.
   - Zeile 7: Die Bewertung fehlt.
   - Zeile 9: Die Matrikelnummer hat Nachkommastellen.
   - Zeile 10: 1,5 ist nicht zulässig.

   Zeile 8 steht getrennt davon als abweichender Name: "Lena Kiefer" statt "Paul Fichte".
4. Zurück zum Prüfungsblock.
   **Erwartet:** weiterhin "ohne Bewertungen".

### Fall 5: Falscher Prüfungsblock, Sperre und alle Bewertungen löschen

- [ ] bestanden

1. Als `sfink2` für "Anwendungsentwicklung" (unbenotet) die benotete Datei `bewertungen.xlsx`
   prüfen.
   **Erwartet:** "7 Zeilen enthalten Fehler", denn Noten gibt es nur bei benoteten Prüfungsblöcken.
2. `anwendungsentwicklung.xlsx` prüfen und die Bewertungen speichern.
   **Erwartet:** Die Vorschau sagt "10 neu" und dass noch nichts gespeichert ist. Danach hat der
   Prüfungsblock 10 Bewertungen und den Zustand "Bewertungen eingetragen".
3. Als `bbutterblume` für "Anwendungsentwicklung" "Prüfungsblock ändern" öffnen.
   **Erwartet:** Datum, Beginn, Namen und Art der Bewertung sind gesperrt. Prüfer und Studiengänge
   lassen sich ändern. Nichts speichern.
4. Als `sfink2` "Alle Bewertungen löschen" und "Endgültig löschen".
   **Erwartet:** Die Seite nennt vorher die Anzahl 10. Danach "10 Bewertungen wurden gelöscht." und
   "ohne Bewertungen".
5. Als `bbutterblume` "Prüfungsblock ändern" und danach "Prüfungsblock entfernen" öffnen.
   **Erwartet:** Alle Angaben sind wieder änderbar. Entfernen geht nicht mehr, weil der
   Prüfungsblock schon Bewertungen hatte.

### Fall 6: Bewertungen hochladen, ersetzen und abschließen

- [ ] bestanden

Als `sfink2` "Algorithmen und Datenstrukturen" öffnen.

1. `bewertungen.xlsx` prüfen und speichern.
   **Erwartet:** 10 neu, danach 10 Bewertungen. `jsuesskirsche` hat unter "Meine Noten" noch nichts.
2. "Prüfungsblock abschließen" in einem zweiten Tab öffnen und dort noch nichts drücken.
   **Erwartet:** Die Seite zeigt 10 Bewertungen.
3. Im ersten Tab `bewertungen-geaendert.xlsx` prüfen.
   **Erwartet:** 0 neu, 2 geändert, 6 unverändert, 2 wegfallende (Paul Fichte und Vera
   Schwarz-Erle), 1 abweichender Name ("Lena Fichte" statt "Lena Kiefer").
4. Speichern, ohne etwas anzukreuzen.
   **Erwartet:** nichts gespeichert, beide fehlenden Bestätigungen werden genannt.
5. Beide Kästchen ankreuzen und speichern.
   **Erwartet:** 8 Bewertungen. Süßkirsche hat jetzt 1,7.
6. Im zweiten Tab "Prüfungsblock abschließen" drücken.
   **Erwartet:** nicht abgeschlossen, weil sich der Prüfungsblock seit der Anzeige geändert hat. Die
   Seite zeigt jetzt 8 Bewertungen.
7. Dort noch einmal "Prüfungsblock abschließen" drücken.
   **Erwartet:** Zustand "abgeschlossen". Die Aktionen zum Hochladen, Löschen und Abschließen
   fehlen.
8. "Meine Noten" als `jsuesskirsche` und als `pfichte` ansehen, möglichst in einem schmalen Fenster
   oder auf einem Smartphone.
   **Erwartet:** `jsuesskirsche` sieht nur die eigene Note 1,7, `pfichte` keine.

### Fall 7: Einzelne Bewertungen korrigieren

- [ ] bestanden

Als `bbutterblume` "Algorithmen und Datenstrukturen" öffnen.

1. Bei Süßkirsche "Ändern", als neue Bewertung 1,3 wählen und ohne Begründung speichern.
   **Erwartet:** "Bitte geben Sie eine Begründung ein.", nichts gespeichert.
2. 1,3 wählen, die Begründung "Punkte falsch addiert" eingeben und speichern.
   **Erwartet:** "Die Bewertung wurde geändert." `jsuesskirsche` sieht nach dem Neuladen 1,3.
3. "Bewertung hinzufügen" mit 999999, 2,7 und der Begründung "Klausur nachgereicht".
   **Erwartet:** "Diese Matrikelnummer ist nicht bekannt." Die Eingaben sind noch da.
4. Die Matrikelnummer in 100001 ändern.
   **Erwartet:** "Für diese Matrikelnummer gibt es schon eine Bewertung: 1,3."
5. Die Matrikelnummer in 100007 ändern.
   **Erwartet:** Die Seite zeigt "Paul Fichte" und sagt, dass noch nichts gespeichert ist.
   "Bewertung hinzufügen" drücken. `pfichte` sieht danach 2,7.
6. Bei Tanne "Ändern" und "Bewertung löschen", mit der Begründung "Falsche Person" bestätigen.
   **Erwartet:** "Die Bewertung wurde gelöscht." In der Tabelle stehen 8 Bewertungen, Tanne fehlt.

### Fall 8: Abschluss aufheben und neu hochladen

- [ ] bestanden

1. Als `bbutterblume` für "Algorithmen und Datenstrukturen" "Abschluss aufheben" öffnen und ohne
   Begründung absenden.
   **Erwartet:** "Der Abschluss wurde nicht aufgehoben." und "Bitte geben Sie eine Begründung ein."
2. Die Begründung "Falsche Datei hochgeladen" eingeben und absenden.
   **Erwartet:** "Der Abschluss wurde aufgehoben." mit der Bitte, die Prüfer*innen zu informieren,
   Zustand "Bewertungen eingetragen". `jsuesskirsche` sieht keine Note mehr.
3. Als `sfink2` `bewertungen.xlsx` prüfen und speichern.
   **Erwartet:** 2 neu, 3 geändert, 5 unverändert. Der Upload ersetzt damit auch die Korrekturen aus
   Fall 7. `jsuesskirsche` sieht weiterhin nichts.
4. Als `sfink2` den Prüfungsblock abschließen.
   **Erwartet:** `jsuesskirsche` sieht 2,0.
5. **Eventlog:** Bis es die Historie gibt (U18), zeigt nur die Datenbank, ob alles festgehalten
   ist. Lokal:

   ```
   psql -h 127.0.0.1 -p "$(cat /tmp/sigma-local/postgres/port)" -U sigma_migration sigma \
       -c "SELECT nr, typ, kennung, rolle, begruendung FROM events
           WHERE pruefungsblock_id = (SELECT id FROM pruefungsblock
               WHERE 'Algorithmen und Datenstrukturen' = ANY (namen)) ORDER BY nr"
   ```

   Auf dem Testsystem dieselbe Abfrage mit
   `docker exec sigma-db-1 psql -U sigma_migration -d sigma`.

   **Erwartet:** 27 Zeilen, lückenlos nummeriert. Die abgelehnten Versuche stehen nicht darin.

   | Nummer    | Was                                           | Wer            |
   |-----------|-----------------------------------------------|----------------|
   | 1         | angelegt                                      | `bbutterblume` |
   | 2 bis 11  | erster Upload                                 | `sfink2`       |
   | 12 bis 16 | zweiter Upload, mit dem abweichenden Namen    | `sfink2`       |
   | 17        | abgeschlossen                                 | `sfink2`       |
   | 18 bis 20 | drei Korrekturen mit den Begründungen aus 7   | `bbutterblume` |
   | 21        | Abschluss aufgehoben, mit der Begründung      | `bbutterblume` |
   | 22 bis 26 | dritter Upload                                | `sfink2`       |
   | 27        | abgeschlossen                                 | `sfink2`       |

### Fall 9: Vorlage mit Excel ausfüllen

- [ ] bestanden

1. Als `sfink` für "Datenbanksysteme 1, Datenbanken" "Bewertungen hochladen" öffnen, die leere
   Vorlage herunterladen und in Excel genau so ausfüllen:

   | Matrikelnummer | Vorname | Nachname   | Bewertung |
   |----------------|---------|------------|-----------|
   | 100001         | Anna    | Ahorn      | 1,3       |
   | 100002         | Jörg    | Süßkirsche | 1.7       |
   | 100003         | René    | Linde      | krank     |

   **Erwartet:** Excel lässt 1.7 stehen und macht daraus kein Datum.
2. Als .xlsx speichern, hochladen und die Bewertungen speichern.
   **Erwartet:** keine Fehler, 3 neu: 1,3, 1,7 und krank. Den Prüfungsblock nicht abschließen.

### Fall 10: Studenten suchen

- [ ] bestanden

1. Als `bbutterblume` "Studierende" öffnen und "suesskirsche" tippen.
   **Erwartet:** schon beim Tippen "Treffer: 1", "Süßkirsche, Jörg" mit 100002.
2. Den Treffer öffnen.
   **Erwartet:** Angewandte Informatik (AI-B), Fachsemester 3, und im Wintersemester 2026/27 genau
   zwei Zeilen:
   - "Algorithmen und Datenstrukturen", abgeschlossen, 2,0
   - "Datenbanksysteme 1, Datenbanken", Bewertungen eingetragen, 1,7, mit dem Hinweis, dass
     Studierende solche Bewertungen noch nicht sehen

   Die gelöschte Bewertung aus Fall 5 steht nicht da.
3. Nach "gibtesnicht" suchen.
   **Erwartet:** "Zu dieser Suche wurde niemand gefunden."
4. Die Adresse der Übersicht aus Schritt 2 als `sfink2` und als `jsuesskirsche` öffnen.
   **Erwartet:** beide Male "Seite nicht gefunden".

## Was die Fälle abdecken

| Funktion                                  | Stories       | Fälle   |
|-------------------------------------------|---------------|---------|
| Anmelden, Rollen und Rechte               | U4, U7        | 1, 10   |
| Prüfungsblöcke pflegen                    | U6, U19       | 2, 5    |
| Prüfungsblöcke importieren und finden     | U20, U14      | 3       |
| Datei prüfen, Fehler melden               | U8            | 4, 5, 9 |
| Vorschau, Speichern, Ersetzen             | U9            | 5, 6, 8 |
| Alle Bewertungen löschen                  | U32           | 5       |
| Abschließen, Noten ansehen                | U10, U11      | 6, 8    |
| Einzelne Bewertungen korrigieren          | U15           | 7       |
| Abschluss aufheben                        | U16           | 8       |
| Übersicht pro Person                      | U17           | 10      |
| Lückenloses Eventlog                      | U5            | 8       |

**Bewusst nicht enthalten:**

- Was es noch nicht gibt: Login über LDAP (U12), Historie und gelöschte Bewertungen (U18).
- Seltene Fälle, die automatische Tests abdecken: Ende der Sitzung, gleichzeitige Anfragen, Löschen
  der letzten Bewertung, sehr große, präparierte und mit Passwort geschützte Dateien. Wer sie
  trotzdem ausprobieren will, findet Dateien in `test-data/bewertungen/3-fehler`.
