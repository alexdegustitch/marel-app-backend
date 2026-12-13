-- ============================================================================
-- Employees who hold BOTH transport modes on some date — 2026-12-13
-- ============================================================================
-- READ-ONLY. Changes nothing; run it and look at the list.
--
-- WHY
--   Transport is paid one way at a time (docs/business-rules/transport-allowance.md
--   §1). Until 2026-12-13 the profile let a fixed amount and "Prevoz po danu: Da"
--   be entered side by side. The payroll paid only the fixed amount (it wins), so
--   nobody was paid twice — but the profile showed both, and removing the fixed
--   amount would have quietly switched per-arrival on.
--   From 2026-12-13 the server ends the other mode itself on every change.
--
-- WHAT IT LISTS
--   Every live fixed period that overlaps a live per-arrival TRUE period, with
--   the dates they share. Fix each one on the profile — usually by removing the
--   per-arrival period from its history (the fixed amount is what was paid).
--
-- Run:  docker compose exec -T db psql -U <user> -d <db> < this-file
-- ============================================================================

SELECT e.id                                    AS employee_id,
       e.employee_no,
       e.first_name || ' ' || e.last_name      AS employee,
       f.numeric_value                         AS fixed_amount,
       f.valid_from                            AS fixed_from,
       f.valid_until                           AS fixed_until,
       d.valid_from                            AS per_day_from,
       d.valid_until                           AS per_day_until,
       GREATEST(f.valid_from, d.valid_from)    AS overlap_from,
       LEAST(COALESCE(f.valid_until, 'infinity'::date),
             COALESCE(d.valid_until, 'infinity'::date)) AS overlap_until
FROM employee_payroll_value_history f
JOIN employee_payroll_value_definitions fd
  ON fd.id = f.value_definition_id AND fd.code = 'TRANSPORT_FIXED_MONTHLY'
JOIN employee_payroll_value_history d
  ON d.employee_id = f.employee_id
 AND d.archived_at IS NULL
 AND d.boolean_value IS TRUE
JOIN employee_payroll_value_definitions dd
  ON dd.id = d.value_definition_id AND dd.code = 'TRANSPORT_PER_DAY'
JOIN employees e ON e.id = f.employee_id
WHERE f.archived_at IS NULL
  AND f.valid_from <= COALESCE(d.valid_until, 'infinity'::date)
  AND d.valid_from <= COALESCE(f.valid_until, 'infinity'::date)
ORDER BY e.last_name, e.first_name, overlap_from;
