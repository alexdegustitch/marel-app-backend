-- The activity feed on a user's page ("Aktivnost") reads one person's audit rows
-- newest first, paged by save: WHERE user_id = ? AND change_time < ? ORDER BY
-- change_time DESC, id DESC. The existing idx_audit_logs_user_table_time leads
-- with table_id after user_id and cannot serve that order. Index only; no table
-- changes, no data touched.
CREATE INDEX IF NOT EXISTS idx_audit_logs_user_time
    ON audit_logs (user_id, change_time DESC, id DESC);
