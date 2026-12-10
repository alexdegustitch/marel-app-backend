-- ============================================================================
-- Transport entitlement from the employee columns — 2026-12-10
-- ============================================================================
-- WHY
--   The payroll pays transport only from a dated value in
--   employee_payroll_value_history (TRANSPORT_FIXED_MONTHLY or
--   TRANSPORT_PER_DAY = TRUE). The employee form wrote its choice to
--   employees.transport_allowance_mode / _rsd only, which no calculation reads.
--   On production on 2026-12-10 NOT ONE employee held a transport value, so
--   every payslip showed transport 0 with NO_TRANSPORT_ENTITLEMENT — including
--   the six workers the list showed as "fiksno".
--
-- WHAT IT DOES — for every employee (archived included) with NO live transport
-- row of either kind:
--   · mode FIXED with an amount  → TRANSPORT_FIXED_MONTHLY = that amount (0 too:
--     a worker from the town, not paid transport), from
--     GREATEST(2025-01-01, employment_start_date);
--   · anything else              → TRANSPORT_PER_DAY = TRUE (paid per arrival),
--     from the FIRST of the month of that same date — a payroll month is priced
--     on its first day, and there are no arrivals before the hire to pay.
--   2025-01-01 is the owner's answer to when transport started, see
--   docs/business-rules/transport-allowance.md §3.
--
--   Then marks every unlocked payroll item of those employees
--   needs_recalculation = true; each is recalculated the next time it is opened.
--
-- WHAT IT LEAVES ALONE
--   · Anybody who already has a transport row — TRUE, FALSE or a fixed amount.
--     A FALSE row is a decision (§3), never overwritten. That is also what makes
--     a second run a clean no-op.
--   · FIXED without an amount: nothing honest to write. Listed at the end.
--
-- RUN (rehearse on a clone first, as in §5 of the doc):
--   psql -v ON_ERROR_STOP=1 -d marel_app -f scripts/2026-12-10-transport-entitlement-from-employee-columns.sql
-- ============================================================================

BEGIN;

CREATE TEMP TABLE transport_backfill ON COMMIT DROP AS
SELECT e.id                                                   AS employee_id,
       e.transport_allowance_mode                             AS mode,
       e.transport_allowance_rsd                              AS rsd,
       GREATEST(DATE '2025-01-01', e.employment_start_date)   AS from_date
FROM employees e
WHERE NOT EXISTS (
    SELECT 1
    FROM employee_payroll_value_history h
    JOIN employee_payroll_value_definitions d ON d.id = h.value_definition_id
    WHERE h.employee_id = e.id
      AND h.archived_at IS NULL
      AND d.code IN ('TRANSPORT_FIXED_MONTHLY', 'TRANSPORT_PER_DAY')
);

INSERT INTO employee_payroll_value_history
    (employee_id, value_definition_id, value_type, numeric_value, valid_from, note)
SELECT t.employee_id, d.id, 'NUMERIC', t.rsd, t.from_date,
       'Prenos iz kartona radnika (fiksni iznos), 2026-12-10'
FROM transport_backfill t
JOIN employee_payroll_value_definitions d ON d.code = 'TRANSPORT_FIXED_MONTHLY'
WHERE t.mode = 'FIXED' AND t.rsd IS NOT NULL;

INSERT INTO employee_payroll_value_history
    (employee_id, value_definition_id, value_type, boolean_value, valid_from, note)
SELECT t.employee_id, d.id, 'BOOLEAN', TRUE, date_trunc('month', t.from_date)::date,
       'Prenos iz kartona radnika (prevoz po dolasku), 2026-12-10'
FROM transport_backfill t
JOIN employee_payroll_value_definitions d ON d.code = 'TRANSPORT_PER_DAY'
WHERE t.mode IS DISTINCT FROM 'FIXED';

-- The list mirrors the entitlement now: a per-arrival worker has no figure.
UPDATE employees e
SET transport_allowance_mode = 'AUTO',
    transport_allowance_rsd  = NULL
FROM transport_backfill t
WHERE t.employee_id = e.id
  AND t.mode IS DISTINCT FROM 'FIXED'
  AND (e.transport_allowance_mode IS DISTINCT FROM 'AUTO' OR e.transport_allowance_rsd IS NOT NULL);

UPDATE payroll_run_items i
SET needs_recalculation = TRUE
FROM transport_backfill t
WHERE i.employee_id = t.employee_id
  AND i.status <> 'LOCKED'
  AND i.archived_at IS NULL
  AND NOT (t.mode = 'FIXED' AND t.rsd IS NULL);

-- Summary
SELECT CASE WHEN mode = 'FIXED' AND rsd IS NOT NULL THEN 'fiksni iznos upisan'
            WHEN mode = 'FIXED'                     THEN 'PRESKOČEN: fiksni bez iznosa'
            ELSE 'prevoz po dolasku upisan' END AS result,
       count(*)
FROM transport_backfill
GROUP BY 1
ORDER BY 1;

SELECT t.employee_id, e.first_name || ' ' || e.last_name AS skipped_fixed_without_amount
FROM transport_backfill t
JOIN employees e ON e.id = t.employee_id
WHERE t.mode = 'FIXED' AND t.rsd IS NULL;

COMMIT;
