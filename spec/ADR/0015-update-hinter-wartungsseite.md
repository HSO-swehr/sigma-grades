# ADR 15: Update hinter einer Wartungsseite, danach eingeschränkte Rückkehr

Status: angenommen (22.12.2026), geändert (24.12.2026)

## Kontext

Schlägt ein Update fehl, soll eine Rückkehr zur vorigen Version ohne Datenverlust möglich sein. Eine
ältere Version der Anwendung kann aber keinen Prüfungsblock laden, in dem ein neuer Eventtyp oder
eine neue Eventversion steht.

## Entscheidung

- Während des Updates zeigt der Webserver eine Wartungsseite, niemand kann etwas ändern. Vorher wird
  ein Backup erstellt. Die Seite wird erst abgeschaltet, wenn die neue Version geprüft ist.
- Danach ist eine Rückkehr nur möglich, wenn die neue Version keine neuen Eventtypen oder
  Eventversionen schreibt. Sonst werden Fehler mit einer weiteren neuen Version behoben.
- Die Notizen zu jedem Release sagen, welcher Fall gilt.

## Folgen

- Bis zur Freigabe geht bei einer Rückkehr nichts verloren.
- Jedes Update unterbricht den Betrieb.
- Migrationen müssen mit der vorigen Version verträglich bleiben.
- Ein Test in der CI meldet, wenn Eventtypen oder Eventversionen hinzukommen.
