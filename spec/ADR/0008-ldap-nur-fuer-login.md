# ADR 8: LDAP nur für den Login, Personendaten aus einer lokalen Benutzerdatenbank

Status: angenommen (22.12.2026)

## Kontext

Das System braucht Namen, Rollen und Matrikelnummern aller Personen, zum Beispiel für den
Namensabgleich beim Upload und für die Suche. Ein normales Konto kann diese Daten im LDAP der
Hochschule nicht lesen. Ob es ein Dienstkonto gibt, ist offen.

## Entscheidung

Das LDAP dient nur dem Login. Alle anderen Personendaten kommen aus einer lokalen Benutzerdatenbank.
Sie wird regelmäßig aus einer austauschbaren Quelle aktualisiert, zunächst nur aus einer CSV-Datei.
LDAP mit Dienstkonto kann später dazukommen (S3).

Bei Studierenden muss die Matrikelnummer aus dem LDAP mit der aus der Benutzerdatenbank
übereinstimmen, sonst entsteht keine Sitzung.

## Folgen

- Die Testdaten haben dasselbe Format, der Import wird dadurch ständig mitgetestet.
- Wer in der Benutzerdatenbank fehlt, hat bis zur nächsten Aktualisierung keinen Zugang.
- Ohne LDAP ist kein Login möglich.
- Offen ist, wer die Datei liefert und wie oft. Ihr Alter wird überwacht.
- Die Benutzerdatenbank enthält alle Studierenden, auch solche ohne Noten im System. Das ist mit dem
  Datenschutzbeauftragten zu klären.
