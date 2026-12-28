# Files for testing sigma by hand

All people are invented and come from [test_users.csv](../src/main/resources/sigma/test_users.csv).
The password is `test` for everybody. The Prüfungsblöcke are those that every
`tools/run-local start` creates, plus those of the list `pruefungsbloecke/1-erste-liste.xlsx`.

The expected results follow the [user stories](../spec/user-stories.md) and the
[requirements](../spec/requirements.md), sections 4.3 and 5. A Prüfungsamt member
(`bbutterblume`) can upload every file as well.

## 1. Lists of Prüfungsblöcke (U20)

Log in as `bbutterblume`, "Liste importieren".

- `1-erste-liste.xlsx`: creates 5 Prüfungsblöcke.
- `2-geaenderte-liste.xlsx`: import it after list 1. 1 is created, 2 are changed, 2 rows are
  rejected, 1 stays unchanged.
- `3-nach-bewertungen.xlsx`: shows the lock by Bewertungen. Use it after list 1, without
  list 2:
  1. Upload `mathematik-1.xlsx` and `webtechnologien.xlsx` (section 2) and save them.
  2. Import list 3. Expected: 2 are changed, 1 row is rejected.
     - Mathematik 1: rejected, because the Beginn is locked.
     - Mathematik 2: changed, because it has no Bewertungen.
     - Webtechnologien: changed, because Prüfer and Studiengänge are not locked.

  Without step 1, all three are changed.

## 2. Valid files: `bewertungen/1-gueltig`

Expected for each: no error, no warning, and all Bewertungen are new. The number of Bewertungen is
in the column "Rows".

| File                              | Datum      | Log in as | Rows | Special                    |
|-----------------------------------|------------|-----------|------|----------------------------|
| `privatrecht`                     | 26.01.2027 | gadler    | 3    | plain texts                |
| `algorithmen-und-datenstrukturen` | 28.01.2027 | sfink2    | 10   | numbers in the cells       |
| `software-engineering-1`          | 03.02.2027 | hhabicht  | 10   | Täuschung, KRANK, 1.3, 2   |
| `betriebssysteme`                 | 03.02.2027 | ckranich  | 10   | other spellings of names   |
| `anwendungsentwicklung`           | 05.02.2027 | sfink     | 10   | unbenotet                  |
| `kuenstliche-intelligenz`         | 08.02.2027 | hhabicht  | 3    | formulas                   |
| `computer-vision`                 | 09.02.2027 | wzeisig   | 3    | 1.2999999999999998, gaps   |
| `wirtschaftsinformatik-1`         | 09.02.2027 | bbussard  | 3    | block with three names     |
| `datenbanksysteme-2`              | 10.02.2027 | mmeise    | 7    | other headers, 2nd sheet   |
| `mathematik-1`                    | 15.02.2027 | gadler    | 7    | needs list 1               |
| `webtechnologien`                 | 16.02.2027 | sfink     | 7    | needs list 1, unbenotet    |
| `programmieren-2`                 | 13.07.2026 | sfink     | 7    | previous Semester          |
| `statistik`                       | 15.07.2026 | bbussard  | 3    | previous Semester          |
| `rechnernetze`                    | 12.07.2027 | ckranich  | 7    | next Semester              |
| `theoretische-informatik`         | 02.02.2026 | sfink     | 4    | unbenotet, old Semester    |

- `betriebssysteme`: "Joerg Suesskirsche", "Rene", "Karl Heinz", only "Maria", "Ayse", Vorname and
  Nachname swapped, spaces, "Schwarz Erle". None of them is a deviating name.
- `kuenstliche-intelligenz`: the calculated Bewertungen are 1,3, 2,7 and 5,0.
- `theoretische-informatik`: only the Prüfungsamt finds the Prüfungsblock, with "Alle Semester".
  For `sfink` it is only reachable by its address. This prints it:

  ```
  psql -h 127.0.0.1 -p "$(cat /tmp/sigma-local/postgres/port)" -U sigma_migration sigma -Atc \
      "SELECT 'http://localhost:8080/pruefungsblock/' || id FROM pruefungsblock
       WHERE datum < '2026-03-01'"
  ```

## 3. Several uploads and warnings: `bewertungen/2-ablauf`

Prüfungsblock "Datenbanksysteme 1, Datenbanken", 29.01.2027, as `sfink`, in this order:

1. `datenbanken-1.xlsx`: 8 new Bewertungen. Save.
2. `datenbanken-1.xlsx` again: nothing changes.
3. `datenbanken-2.xlsx`: 2 new (100009, 100010), 2 changed (100002 from 2,0 to 1,7 and 100004 from
   5,0 to 4,0), 1 dropped (100007), 5 the same. The dropped one needs its own confirmation. Save.
4. `datenbanken-3.xlsx`: a deviating name (100005: Hainbuche instead of Buche), 1 dropped (100010),
   8 the same. Both need a confirmation, and one does not replace the other.

`privatrecht-abweichende-namen.xlsx`, Prüfungsblock "Privatrecht", as `gadler`: three warnings. The
Matrikelnummern of Lena Kiefer and Vera Schwarz-Erle are swapped, and 100010 is Tim and not
Sebastian Tanne.

After that, "alle Bewertungen löschen" (U32) and "abschließen" (U10) can be tried on any of them.

## 4. Rejected files: `bewertungen/3-fehler`

Use a benoteter Prüfungsblock, for example "Privatrecht" as `gadler`. Nothing is ever saved.

- `alle-fehler-in-zeilen.xlsx`: errors in 11 rows, all at the same time:
  - 3: unknown Matrikelnummer 999999, with the way out
  - 5: 100002 is already in row 4
  - 6: 1,5 does not exist
  - 7: 1,34 is not rounded
  - 8: "bestanden" in a benoteter Prüfungsblock
  - 9: no Bewertung
  - 10: no Vorname
  - 11: no Matrikelnummer
  - 12: a date instead of a Note, with a hint at the cause
  - 13: Matrikelnummer 100010.5
  - 15: "sehr gut"

  Rows 2 and 4 (valid) and 14 (empty) must not appear.
- `spalte-fehlt.xlsx`: no Matrikelnummer, the error refers to the Vorlage
- `spalte-doppelt.xlsx`: "Note" next to "Bewertung"
- `keine-bewertung.xlsx`: only the headers
- `formel-ohne-wert.xlsx`: row 3 has a formula without a stored value. Do not save it in Excel,
  that would add the value.
- `2001-zeilen.xlsx`: one row too many
- `altes-format.xls` and `textdatei.csv`: with a hint at the right format
- `mit-passwort.xlsx`: the password is `test`
- `groesser-als-5-mb.xlsx`: a valid table with a large picture

Two more cases without a file of their own:

- **Wrong Art:** upload `anwendungsentwicklung.xlsx` to "Privatrecht". Every row with "bestanden"
  or "nicht bestanden" is an error.
- **Inactive Student:** he stays valid (requirements, section 6.2). The test data have none, this
  makes René Linde one:

  ```
  psql -h 127.0.0.1 -p "$(cat /tmp/sigma-local/postgres/port)" -U sigma_migration sigma \
      -c "UPDATE benutzer SET aktiv = false WHERE kennung = 'rlinde'"
  ```

  Then upload `algorithmen-und-datenstrukturen.xlsx` as `sfink2`. Expected: no error.

## 5. Examples of the user stories: `bewertungen/4-beispiele`

Prüfungsblock "Algorithmen und Datenstrukturen", 28.01.2027, as `sfink2`. It must have no
Bewertungen yet, so do not upload its file from section 2 before.

1. `bewertungen.xlsx`: 10 new Bewertungen, in many notations. Save.
2. `bewertungen-geaendert.xlsx`: 2 changed, 6 the same, 2 dropped (100007, 100009) and a deviating
   name (100008: Fichte instead of Kiefer).
3. `bewertungen-fehler.xlsx`: rejected with errors in 8 rows. Row 8 has a deviating name, but no
   error.

## Changing the files

Automatic tests use the lists 1 and 2 and the files of section 5. Their source is the test code:
[ImportExamples.kt](../src/test/kotlin/sigma/ImportExamples.kt) and
[UploadExamples.kt](../src/test/kotlin/sigma/UploadExamples.kt) explain how to write them again.

`generator/Generate.java` writes all other files, which no test reads. It needs Apache POI and its
libraries, which Gradle has already downloaded for the tests. In the root of the repository:

```
jars="$(find ~/.gradle/caches/modules-2 -name '*.jar' |
    grep -E '/(poi|xmlbeans|commons-|log4j-api|SparseBitSet)' | paste -sd:)"
java -cp "$jars" test-data/generator/Generate.java test-data
```

This changes all these Excel files, because each contains the time of its creation. Commit only
those whose content is different.
