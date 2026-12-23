# ADR 4: Hexagonale Architektur mit reiner Fachlogik

Status: angenommen (22.12.2026)

## Kontext

Korrektheit ist eines der wichtigsten Ziele. Qualitätskontrolle soll vor allem mit Unit-Tests
erfolgen. Formulare und Excel-Upload brauchen dieselben Regeln, später eventuell auch ein
interaktiver Editor.

## Entscheidung

Der Code folgt der hexagonalen Architektur (Ports and Adapters). Fachlogik und Abläufe kennen weder
Datenbank noch Web noch LDAP. Die Regeln in `domain` sind reine Funktionen und verwenden außer der
Kotlin-Standardbibliothek keine Bibliotheken. Das Datenmodell ist unabhängig vom Datenbankschema.

Die Pakete und erlaubten Abhängigkeiten stehen in der [Architektur](../architecture.md), Abschnitt
5.1.

## Folgen

- Regeln sind ohne Datenbank testbar und gelten für alle Eingabewege.
- Quelle der Personendaten und Art des Logins sind austauschbar.
- Die Datenbankschicht muss explizit zwischen Datenbanktypen und Datenmodell konvertieren. Tests
  decken das ab.
- ArchUnit prüft die Abhängigkeiten. Ein Verstoß lässt die Tests fehlschlagen.
