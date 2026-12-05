-- =============================================================================
-- A department can have several heads at once
-- =============================================================================
-- WHAT CHANGES
--   ex_dhp_no_overlap (V1 baseline, 2026-09-19-02) refused two overlapping
--   head spells per (department, shift-or-department-wide). The owner says
--   that rule is wrong: a department MAY have several heads over the same
--   period — e.g. two people jointly running Montaža. 2026-12-05.
--
--   The constraint is replaced, not merely dropped: the SAME employee still
--   cannot hold two overlapping spells over the same department and the same
--   shift slot. That is not a business rule but a data-entry guard — such a
--   pair of rows says nothing a single row does not, and would double the
--   person in every "who headed X in March" answer.
--
-- WHAT READS IT
--   DepartmentHeadPeriodRepository.findHeadsOn already returns a LIST and
--   every caller copes with several rows, so no Java changes ride along.
-- =============================================================================

ALTER TABLE department_head_periods
    DROP CONSTRAINT ex_dhp_no_overlap;

ALTER TABLE department_head_periods
    ADD CONSTRAINT ex_dhp_no_self_overlap EXCLUDE USING gist (
        employee_id WITH =,
        department_id WITH =,
        COALESCE(shift_id, -1::bigint) WITH =,
        daterange(valid_from,
                  CASE WHEN valid_to IS NULL THEN NULL::date
                       ELSE valid_to + 1 END) WITH &&
    ) WHERE (archived_at IS NULL);
