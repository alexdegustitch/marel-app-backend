-- =============================================================================
-- A worker may be one whose payroll this system does not keep
-- =============================================================================
-- WHY
--   Some workers have a karton, shifts and everything else, but their obračun
--   is not done here. Until now every karton of a started month got a payroll
--   item, and every such worker counted as "missing" until it was approved.
--
-- WHAT CHANGES
--   · employees.payroll_tracked — false: no obračun is created for this worker,
--     and the month can be handed over without one.
--
-- EXISTING DATA
--   Every existing worker gets TRUE, which is today's behaviour. No payroll
--   item is touched.
--
-- ROLLBACK
--   ALTER TABLE employees DROP COLUMN payroll_tracked;
-- =============================================================================

ALTER TABLE employees
    ADD COLUMN payroll_tracked boolean NOT NULL DEFAULT TRUE;

COMMENT ON COLUMN employees.payroll_tracked IS
    'FALSE: this system keeps no obračun for the worker. Kartoni are created as usual; payroll items are not.';
