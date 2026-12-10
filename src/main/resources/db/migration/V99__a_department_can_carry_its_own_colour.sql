-- =============================================================================
-- A department can carry its own colour
-- =============================================================================
-- WHAT CHANGES
--   · departments.color (new, nullable): the colour family the department's
--     pill is drawn in (employee list etc.) — a palette family name such as
--     'teal' or 'grape', NOT a hex. The client derives a soft tint for the
--     ground and a theme-resolved shade for the text from the family, so the
--     pill keeps its contrast in both light and dark theme. NULL means "not
--     chosen"; the client then draws the pill neutral, as before.
--   · The allowed families are checked in DepartmentService, not here, so the
--     palette can grow without another migration.
--
-- BACKFILL
--   The five colours the client used to hard-code by name stay exactly as
--   they were (Livnica blue, Kontrola kvaliteta red, Logistika green, Montaža
--   grape, Plastika yellow). The departments that all fell back to the same
--   grey get a family of their own. Matching is by lower(name), so a database
--   without one of these departments simply skips that row.
--
-- WHY NOTHING RECOMPUTES
--   Appearance only. Payroll, norms, the recalc and the reports never read
--   this column. The change is additive; unmatched rows stay NULL.
-- =============================================================================

ALTER TABLE departments
    ADD COLUMN color VARCHAR(20);

UPDATE departments d
SET color = m.color
FROM (VALUES
          ('livnica',            'blue'),
          ('kontrola kvaliteta', 'red'),
          ('logistika',          'green'),
          ('montaža',            'grape'),
          ('plastika',           'yellow'),
          ('administracija',     'indigo'),
          ('strugara',           'orange'),
          ('alatnica',           'teal'),
          ('preseraj',           'cyan'),
          ('magacin',            'lime'),
          ('komercijala',        'pink'),
          ('laboratorija',       'violet'),
          ('galvanizacija',      'green'),
          ('varionica',          'dark')
     ) AS m(name, color)
WHERE lower(d.name) = m.name;
