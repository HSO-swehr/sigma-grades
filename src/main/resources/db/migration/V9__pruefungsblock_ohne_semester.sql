-- The Semester of a Pruefungsblock follows from its Datum and is no longer stored (requirements,
-- section 4.1). The Stammdaten in the existing events contain a Semester, which the event formats
-- no longer accept. No event has been written in production yet, so all events and all derived
-- rows are deleted instead of rewritten. The test data is loaded again afterwards.
TRUNCATE pruefungsblock_events, bewertung, pruefungsblock_studiengang, pruefungsblock_pruefer,
    pruefungsblock;

ALTER TABLE pruefungsblock DROP COLUMN semester;
