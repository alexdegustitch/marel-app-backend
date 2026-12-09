-- =============================================================================
-- An archived group remembers its members
-- =============================================================================
-- WHAT CHANGES
--   · NEW table operation_group_former_members — who was in a group at the
--     moment it was archived, and which one was its default.
--
-- WHY (vlasnik 2026-12-09)
--   · A group with members may now be ARCHIVED: the operations keep living,
--     they simply stop being one job (operations.operation_group_id → NULL).
--     Restoring the group puts them BACK — except an operation that has since
--     joined another live group; that one stays where it is and the restore
--     says so. Without this table the only record of "who was in it" would be
--     the jsonb of operations_history, which is an audit trail, not data.
--   · An operation can be a former member of several archived groups (it
--     left A by archiving, joined B, B was archived too), hence a table and
--     not a column on operations.
--   · Deleting a group needs no memory: its members leave and the row goes;
--     the rows here go with it (ON DELETE CASCADE).
--
-- NO BACKFILL: until now only an EMPTY group could be archived, so no archived
-- group has members to remember. Existing data is not touched.
--
-- ROLLBACK
--   DROP TABLE operation_group_former_members;
--   DELETE FROM audit_tables WHERE table_name = 'operation_group_former_members';
-- =============================================================================

CREATE TABLE operation_group_former_members (
    -- Surrogate key: audit_trigger_fn reads NEW.id.
    id                 bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    operation_group_id bigint      NOT NULL REFERENCES operation_groups (id) ON DELETE CASCADE,
    operation_id       bigint      NOT NULL REFERENCES operations (id) ON DELETE CASCADE,
    was_default        boolean     NOT NULL DEFAULT false,
    archived_at        timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uq_ogfm_group_operation UNIQUE (operation_group_id, operation_id)
);

COMMENT ON TABLE operation_group_former_members IS
    'Members of an ARCHIVED operation group, remembered so that restoring the group can put them back. Rows are written when the group is archived and removed when it is restored or deleted.';
COMMENT ON COLUMN operation_group_former_members.was_default IS
    'This member was the group''s default when it was archived; restore hands the radio back to it when it can.';

-- "Which archived groups remember this operation" — and the cascade from operations.
CREATE INDEX ix_ogfm_operation
    ON operation_group_former_members (operation_id);

-- ── Auditing (V12 pattern, same as operation_groups in V77) ──────────────────

INSERT INTO public.audit_tables (table_name)
SELECT 'operation_group_former_members'
WHERE NOT EXISTS (
    SELECT 1 FROM public.audit_tables a WHERE a.table_name = 'operation_group_former_members'
);

DROP TRIGGER IF EXISTS trg_audit_logs_operation_group_former_members ON public.operation_group_former_members;
CREATE TRIGGER trg_audit_logs_operation_group_former_members
    AFTER INSERT OR DELETE OR UPDATE ON public.operation_group_former_members
    FOR EACH ROW EXECUTE FUNCTION public.audit_trigger_fn();
