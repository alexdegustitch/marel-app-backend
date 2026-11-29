-- =============================================================================
-- An employee has a birth date and an address
-- =============================================================================
-- WHAT CHANGES
--   Three NEW nullable columns on employees: birth_date, address, city.
--   Nothing existing is touched and no constraint lands on data already there.
--
-- WHY
--   The register so far held only what payroll needed. The owner asked for two
--   things it cannot answer:
--     · birthdays — the application should mark the person on the day and tell
--       the signed-in users, which needs the date itself;
--     · the postal facts of a worker (street address, and the town/village/
--       municipality) that the old Excel sheet used to carry.
--   The JMBG column does encode a birth date, but it is deliberately kept off
--   every DTO (who may read a JMBG is a decision nobody has made), may be
--   absent, and for a foreign worker is not a JMBG at all — so the birth date
--   is its own, explicitly entered column.
--
-- MIGRATION IMPACT
--   Purely additive: three nullable columns, no backfill, no rewrite of the
--   table (PostgreSQL adds a nullable column without touching rows), no
--   downtime. The generic audit trigger trg_audit_logs_employees picks the new
--   columns up by itself. Hibernate runs with ddl-auto=validate, so this ships
--   in the same change as the entity fields.
--
-- ROLLBACK
--   ALTER TABLE public.employees
--     DROP COLUMN IF EXISTS birth_date,
--     DROP COLUMN IF EXISTS address,
--     DROP COLUMN IF EXISTS city;
-- =============================================================================

ALTER TABLE public.employees
    ADD COLUMN IF NOT EXISTS birth_date date,
    ADD COLUMN IF NOT EXISTS address    varchar(255),
    ADD COLUMN IF NOT EXISTS city       varchar(120);

-- Refuses garbage, not legitimate history: nobody in the register was born
-- before 1900, and a plainly impossible date is a typo the form should hear
-- about rather than store. The upper bound (not in the future) is enforced in
-- the application, where "today" is a moving target a CHECK should not name.
ALTER TABLE public.employees
    ADD CONSTRAINT chk_employees_birth_date
        CHECK (birth_date IS NULL OR birth_date >= DATE '1900-01-01');

COMMENT ON COLUMN public.employees.birth_date IS
    'Entered explicitly, never derived from jmbg (which may be absent, foreign, or unreadable). Drives the birthday badge and the daily birthday notification.';
COMMENT ON COLUMN public.employees.address IS
    'Street address, free text.';
COMMENT ON COLUMN public.employees.city IS
    'Town / village / municipality, free text.';
