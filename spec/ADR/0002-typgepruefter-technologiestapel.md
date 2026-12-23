# ADR 2: Kotlin, Spring Boot, jOOQ, Flyway und JTE

Status: angenommen (22.12.2026)

## Kontext

Die Entwicklung erfolgt hauptsächlich mit Coding Agenten. Sie sollen Fehler möglichst früh und
selbst bemerken. Statische Typen sind dafür wichtig.

## Entscheidung

- Kotlin mit Spring Boot
- jOOQ für typgeprüfte Datenbankabfragen, Flyway für Migrationen
- JTE für typgeprüfte HTML-Vorlagen
- JUnit für Tests, Playwright für UI-Tests, über dessen Java-Bibliothek aus Kotlin
- Java 25 als aktuelle LTS und Postgres 18. Postgres 19 gibt es erst seit dem 19.11.2026, das ist
  für den Produktivstart zu frisch

## Folgen

- Der Compiler prüft Abfragen und Vorlagen mit. jOOQ erzeugt seinen Code beim Bauen aus den
  Migrationen, er wird nicht eingecheckt.
- Für die UI-Tests ist keine zweite Sprache nötig.
- Offen ist, ob die Campus IT mit Spring Boot, Postgres und Containern arbeiten kann.
