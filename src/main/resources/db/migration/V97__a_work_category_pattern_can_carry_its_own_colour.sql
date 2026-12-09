-- =============================================================================
-- A work-code category's pattern can carry its own colour
-- =============================================================================
-- WHAT CHANGES
--   · work_code_categories.pattern_color (new, nullable): the colour the
--     šahovska / pruge texture is drawn in over the category's bar on the
--     karton timeline — a CSS hex like '#1e293b'. NULL means "not chosen";
--     the client then draws the texture as it always has (a faint dark
--     overlay), so every existing category looks exactly as it does today.
--
-- WHY THIS IS COSMETIC, NOT A VERSIONED VALUE
--   Same reasoning as V52's color/pattern: appearance moves no calculation
--   value, so it is set in place next to name/note, carried onto every new
--   version of the code and shared with its B/„3" bonus pair. Changing it
--   never mints a version.
--
-- WHY NOTHING RECOMPUTES
--   Payroll, norms, the recalc and the reports never read this column. The
--   change is purely additive: existing rows get NULL.
-- =============================================================================

ALTER TABLE work_code_categories
    ADD COLUMN pattern_color VARCHAR(9);
