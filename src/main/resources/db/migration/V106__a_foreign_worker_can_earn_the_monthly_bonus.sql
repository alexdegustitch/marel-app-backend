-- =============================================================================
-- A FOREIGN WORKER CAN EARN THE MONTHLY BONUS — from December 2026
-- =============================================================================
-- Owner, 2026-12-14: some foreign workers (montaža, for example) get the
-- monthly bonus, the others do not. Which ones is decided per person by the
-- bonus category, exactly as for everybody else (2026-12-09): no category, no
-- monthly bonus — neither the base nor the hours tier.
--
-- What stood in the way was the SCHEME saying "no monthly bonus" for all of
-- them, twice over:
--
--   1. its MONTHLY_BONUS line in payroll_adjustment_category_scheme_rules was
--      excluded (is_allowed = false, since 2026-08-01, re-dated to 2020-01-01);
--   2. PayrollRunItemService also read compensation_schemes.allows_performance_bonus
--      for the monthly bonus. That flag is the bonus on top of each worked
--      category (§7a), a different payment, and it stays FALSE here.
--
-- (2) is a code change in the same release: the monthly bonus now reads only
-- its matrix line (excluded → no line, ZERO → shown as nothing, which keeps
-- commercial staff exactly where they were). This migration does (1).
--
-- NO SCHEMA CHANGE. Data only, and VERSIONED rather than edited in place: the
-- excluded rule is closed on 2026-11-30 and an allowed one opens on 2026-12-01,
-- so a recalculation of November or earlier still answers "no monthly bonus".
-- ex_pacsr_no_overlap forbids the two to overlap, hence close-then-insert.
--
-- The scheme's own allows_performance_bonus is NOT touched: foreign workers still
-- earn no bonus on top of their worked categories.
--
-- Nobody gains money by this alone. A foreign worker is paid the monthly bonus
-- only once an administrator gives them a bonus category.
--
-- Re-runnable: both statements are guarded.
-- =============================================================================

-- ── Close the exclusion at the end of November ──────────────────────────────
UPDATE payroll_adjustment_category_scheme_rules r
SET valid_until = DATE '2026-11-30'
FROM compensation_schemes s, payroll_adjustment_categories c
WHERE r.compensation_scheme_id = s.id
  AND r.payroll_adjustment_category_id = c.id
  AND s.code = 'FOREIGN_FIXED_COEFFICIENT'
  AND c.code = 'MONTHLY_BONUS'
  AND r.is_active
  AND r.archived_at IS NULL
  AND r.is_allowed = FALSE
  AND r.valid_from <= DATE '2026-11-30'
  AND (r.valid_until IS NULL OR r.valid_until > DATE '2026-11-30');

-- ── Allow the line from December ─────────────────────────────────────────────
INSERT INTO payroll_adjustment_category_scheme_rules
    (compensation_scheme_id, payroll_adjustment_category_id,
     is_allowed, calculation_mode, valid_from, note)
SELECT s.id, c.id,
       TRUE, 'INHERIT', DATE '2026-12-01',
       'Strani radnik: mesečni bonus samo uz kategoriju bonusa radnika (od decembra 2026). '
       'Bonus učinka po kategoriji rada i dalje ne pripada.'
FROM compensation_schemes s
CROSS JOIN payroll_adjustment_categories c
WHERE s.code = 'FOREIGN_FIXED_COEFFICIENT'
  AND c.code = 'MONTHLY_BONUS'
  AND NOT EXISTS (
      SELECT 1 FROM payroll_adjustment_category_scheme_rules r
      WHERE r.compensation_scheme_id = s.id
        AND r.payroll_adjustment_category_id = c.id
        AND r.is_active
        AND r.archived_at IS NULL
        AND (r.valid_until IS NULL OR r.valid_until >= DATE '2026-12-01'));
