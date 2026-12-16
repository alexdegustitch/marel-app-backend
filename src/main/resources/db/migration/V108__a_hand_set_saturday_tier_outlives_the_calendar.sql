-- =============================================================================
-- What a person set on a Saturday tier stays when the work calendar changes
-- =============================================================================
-- WHY
--   BonusCalendarSyncService recomputes a month's tiers on every edit to any
--   day in it, and wrote its hours and "counts" straight over whatever a person
--   had set — silently. The monthly threshold already survives that
--   (bonus_min_hours_rules.manual_min_num_hours); the tiers did not.
--
-- WHAT CHANGES
--   · bonus_eligibility_rules.hours_manual  — min_num_hours was set by a person
--   · bonus_eligibility_rules.active_manual — is_active was set by a person
--   The calendar leaves a flagged value alone. "Sati iz kalendara" clears both
--   flags and recomputes. min_num_hours and is_active stay the values in force,
--   so the payroll calculation reads exactly what it read before.
--
-- EXISTING ROWS
--   All start at false: which of them a person had touched was never recorded.
--   No hours, amount or status moves, so no month's payroll moves either.
--
-- ROLLBACK
--   ALTER TABLE bonus_eligibility_rules DROP COLUMN hours_manual, DROP COLUMN active_manual;
-- =============================================================================

ALTER TABLE public.bonus_eligibility_rules
    ADD COLUMN hours_manual  boolean NOT NULL DEFAULT false,
    ADD COLUMN active_manual boolean NOT NULL DEFAULT false;

COMMENT ON COLUMN public.bonus_eligibility_rules.hours_manual IS
    'True when a person set min_num_hours; a work-calendar edit then leaves it alone.';
COMMENT ON COLUMN public.bonus_eligibility_rules.active_manual IS
    'True when a person set is_active; a work-calendar edit then leaves it alone.';
