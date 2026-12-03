-- =============================================================================
-- A withdrawn shift takes its work logs with it
-- =============================================================================
-- WHAT CHANGES
--   DATA ONLY. No table, column, index or trigger is touched.
--
--   Every LIVE work log (is_active AND archived_at IS NULL) that sits on an
--   ARCHIVED shift is withdrawn, stamped with the shift's own archived_at:
--
--       is_active   := FALSE
--       archived_at := work_shifts.archived_at
--
-- WHY
--   Order progress sums live work_logs and never looks at the shift. Archiving
--   a shift (since aa6026b, 2026-08-10) stamped only work_shifts, so the pieces
--   of a withdrawn shift kept counting toward their order. The application now
--   withdraws the logs together with the shift (WorkShiftService.archive) and
--   brings back exactly those on restore — the ones whose archived_at is at or
--   after the shift's. This migration puts the shifts archived BEFORE that
--   change into the same state, so restoring one of them behaves the same way.
--
-- WHAT IS LEFT ALONE
--   · Logs on a DELIVERED order. A handed-over order's progress must not move
--     after the fact; such a shift could no longer be archived today, and
--     these rows stay exactly as they are.
--   · Logs already withdrawn on their own — their older stamp is kept, so a
--     restore of the shift does not resurrect them.
--
-- IMPACT
--   Order progress of non-delivered orders drops by the pieces recorded on
--   archived shifts (that is the fix). Payroll, daily and monthly reports
--   already excluded archived shifts and do not change. The UPDATE fires the
--   ordinary work_logs triggers (audit trail, updated_at); activity tracking
--   skips it because no app.user_id is set.
-- =============================================================================

UPDATE work_logs wl
SET is_active   = FALSE,
    archived_at = ws.archived_at
FROM work_shifts ws
WHERE wl.work_shift_id = ws.id
  AND ws.archived_at IS NOT NULL
  AND wl.is_active
  AND wl.archived_at IS NULL
  AND NOT EXISTS (
        SELECT 1 FROM production_orders po
        WHERE po.id = wl.production_order_id
          AND po.status = 'DELIVERED');

-- Analytics facts mirror live logs only; drop the ones the UPDATE withdrew.
DELETE FROM work_log_facts f
USING work_logs wl, work_shifts ws
WHERE f.work_log_id = wl.id
  AND ws.id = wl.work_shift_id
  AND ws.archived_at IS NOT NULL
  AND (NOT wl.is_active OR wl.archived_at IS NOT NULL);
