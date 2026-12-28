# ADR 8: Personendaten nur über ein abstraktes Benutzerverzeichnis

Status: angenommen (22.12.2026), geändert (28.12.2026)

## Kontext

Das System braucht Namen, Rollen und Matrikelnummern, zum Beispiel für den Namensabgleich beim
Upload. Woher sie kommen, ist offen: direkt aus dem LDAP der Hochschule, aus einer eigenen Tabelle,
die aus einer anderen Quelle gefüllt wird, oder auf einem anderen Weg. Ein normales Konto kann diese
Daten im LDAP nicht lesen, und ob es ein Dienstkonto gibt, ist offen. Auch ob sich je alle Personen
auf einmal lesen lassen, ist nicht bekannt.

## Entscheidung

Die Anwendung kennt nur ein Benutzerverzeichnis, das vier Fragen beantwortet:

- **Anmelden:** Stimmen Kennung und Passwort? Bei Studenten gehört die Matrikelnummer zur Antwort.
- **Kennung nachschlagen:** Welchen Namen und welche Rolle hat diese Person?
- **Matrikelnummern nachschlagen:** Welche Studenten gehören zu diesen Nummern?
- **Nach Vorname und Nachname suchen:** Ob jede Quelle das kann, ist noch nicht klar.

Alle Personen liefert es nie. Wer die Hochschule verlassen hat, darf darin nicht mehr vorkommen,
sonst bekäme er über die Konfiguration die Rolle Prüfungsamt. Ausgenommen sind Studenten, weil sie
ihre Noten weiter ansehen dürfen.

Bei Studenten muss die Matrikelnummer aus der Anmeldung mit der nachgeschlagenen übereinstimmen,
sonst entsteht keine Sitzung.

Die erste Umsetzung ist eine eigene Tabelle, die Benutzerdatenbank. Ein Wartungsbefehl füllt sie aus
einer CSV-Datei (U3). Entwicklung, Tests und Testsystem verwenden sie dauerhaft. Womit das
Produktivsystem arbeitet, entscheidet sich mit der Quelle.

## Folgen

- Eine andere Quelle ändert weder Regeln noch Oberfläche.
- Lieferungen, Konflikte und inaktive Personen kennt nur die Benutzerdatenbank, nicht die übrige
  Anwendung.
- Wer im Verzeichnis fehlt, hat keinen Zugang. Steht er schon in einem Prüfungsblock, erscheint nur
  seine Kennung oder Matrikelnummer.
- Kann die Quelle nicht nach Namen suchen, brauchen die Auswahl der Prüfer (U6), die Suche nach
  Studenten (U17) und der Import des Prüfungsplans (U20) einen Ersatz, zum Beispiel die Eingabe der
  Kennung.
- Die Benutzerdatenbank findet Studenten auch mit einer anderen Schreibweise des Namens und mit
  einem Teil der Matrikelnummer (U17). Eine Quelle, die das nicht kann, findet nur genaue Angaben.
- Neu vergebene Kennungen und Matrikelnummern erkennt nur, wer frühere Personen kennt. Mit der
  Benutzerdatenbank geht das ([ADR 9](0009-konflikte-bei-kennungen-sperren.md)), direkt aus dem LDAP
  nicht.
- Ohne LDAP ist in Produktion kein Login möglich.
