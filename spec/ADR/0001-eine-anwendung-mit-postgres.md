# ADR 1: Eine einzige Anwendung mit Postgres

Status: angenommen (22.12.2026)

## Kontext

Die Notenverwaltung ist eine Notfalllösung und muss am 20.1.2027 in Produktion gehen. Sie hat ca. 4500
Benutzer. Die Wartung liegt zunächst bei einer Person.

## Entscheidung

Das System ist eine einzige Anwendung mit einer Postgres-Datenbank. Es läuft genau eine Instanz. Sie
ist browserbasiert und hat kein getrenntes Frontend.

## Folgen

- Für die Zahl der Benutzer genügt eine Instanz.
- Sitzungen können im Speicher der Anwendung liegen.
- Jeder Neustart meldet alle ab. Updates der Produktion laufen deshalb außerhalb der Arbeitszeit.
- Fällt die VM aus, steht das System bis zur Wiederherstellung still.
