-- Marks the database as test or production. The application compares it with its setting at
-- startup, so that test users never get access to real data (user story U4). It can only read the
-- marking, the maintenance command "mark-database" creates it.
CREATE TABLE umgebung (
    umgebung      text NOT NULL CHECK (umgebung IN ('test', 'produktion')),
    -- Allows a single row only.
    einzige_zeile boolean PRIMARY KEY DEFAULT true CHECK (einzige_zeile)
);

GRANT SELECT ON umgebung TO sigma_app;
