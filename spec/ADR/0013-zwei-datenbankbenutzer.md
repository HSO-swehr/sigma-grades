# ADR 13: Zwei Datenbankbenutzer, Migrationen nur per Wartungsbefehl

Status: angenommen (22.12.2026), geändert (24.12.2026, 28.12.2026)

## Kontext

Noten müssen revisionssicher sein. Events dürfen auch bei einem Fehler oder Angriff auf die laufende
Anwendung nicht geändert werden. Dasselbe gilt für die Benutzerdatenbank: Sie legt fest, wer welche
Rolle hat, und damit, wer Events schreiben darf.

## Entscheidung

- Der Datenbankbenutzer der Anwendung darf Events nur lesen und anlegen, aber nicht ändern oder
  löschen. Das Schema kann er nicht ändern.
- Die Benutzerdatenbank darf er nur lesen.
- Migrationen laufen über einen zweiten Benutzer, nur per Wartungsbefehl in einem eigenen
  kurzlebigen Container. Auch die Benutzerdatenbank ändert nur ein Wartungsbefehl.

## Folgen

- Die laufende Anwendung startet Flyway nicht und kennt die Zugangsdaten des zweiten Benutzers
  nicht.
- Ein Test prüft, dass `UPDATE`, `DELETE` und `TRUNCATE` auf `pruefungsblock_events` scheitern.
- Ein Test prüft, dass die Anwendung `benutzer` lesen, aber nicht ändern kann.
- Deployment und Update brauchen einen eigenen Schritt für Migrationen.
- Gegen jemanden mit den Zugangsdaten für Migrationen schützt das nicht.
