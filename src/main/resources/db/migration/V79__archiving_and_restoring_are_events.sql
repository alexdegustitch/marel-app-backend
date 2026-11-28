-- =============================================================================
-- Archiving and restoring are events
-- =============================================================================
-- WHAT CHANGES
--   One NEW table, archive_events, and seed rows copied out of the five
--   entity tables' existing archive columns. Nothing existing is touched: no
--   column changes, no constraint lands on data already there.
--
-- WHY
--   Every archivable row remembers only its LAST archiving — archived_at and,
--   where the table has them, archived_by / archived_reason — and a restore
--   wipes even that (the karton restore nulls all three). So "when was this
--   archived, who put it back, and had it been archived before" has no answer
--   anywhere except the generic audit trail, which is a diagnostic log, not
--   something a page can print to a reader.
--
--   This table is that answer: one row per DECISION. Archive writes a row,
--   restore writes a row, and the object's page can show its whole life in
--   and out of the archive. The entity tables keep their columns — "is it
--   archived NOW, and why" stays answerable without a join, exactly as every
--   query already asks it.
--
-- WHAT IT IS NOT
--   · Not the audit trail, and not registered in audit_tables. The audit
--     triggers record ROW changes for diagnosis; this records DECISIONS for
--     reading. Auditing an append-only decision log would log every entry
--     twice and say nothing new.
--   · Not a foreign key per entity. entity_type + entity_id is deliberate: a
--     DELETED operation (allowed when nothing ever used it) may leave its
--     events behind as history of the decision, which a hard FK would forbid.
--
-- SEED
--   Every row currently archived gets its one ARCHIVE event, dated by its own
--   archived_at, so the history of what is ALREADY in the archive does not
--   start empty. Rows archived and restored before today are beyond recovery
--   here — that information was never kept — which is exactly the gap this
--   table closes going forward.
--
-- ROLLBACK
--   DROP TABLE public.archive_events;
-- =============================================================================

CREATE TABLE public.archive_events (
    id            bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    -- 'OPERATION' | 'PRODUCT' | 'EMPLOYEE' | 'CUSTOMER' | 'EMPLOYEE_RECORD';
    -- the service's enum is the authority, the CHECK merely refuses garbage.
    entity_type   varchar(40)  NOT NULL,
    entity_id     bigint       NOT NULL,
    action        varchar(10)  NOT NULL
        CONSTRAINT chk_archive_events_action CHECK (action IN ('ARCHIVE', 'RESTORE')),
    occurred_at   timestamptz  NOT NULL DEFAULT now(),
    -- Nullable: a decision made by a system path with no signed-in actor
    -- (a seed row, a maintenance script) is still a decision that happened.
    actor_user_id bigint REFERENCES public.users (id),
    reason        varchar(500)
);

COMMENT ON TABLE public.archive_events IS
    'One row per archive/restore DECISION on an archivable object. The object''s own archived_at answers "is it archived now"; this answers "what happened to it over time". Append-only; deliberately not in audit_tables.';

-- The one read: an object's history, newest first.
CREATE INDEX ix_archive_events_entity
    ON public.archive_events (entity_type, entity_id, occurred_at DESC);

-- ── Seed: what is in the archive today, as its own first event ──────────────

INSERT INTO public.archive_events (entity_type, entity_id, action, occurred_at, actor_user_id, reason)
SELECT 'OPERATION', o.id, 'ARCHIVE', o.archived_at, o.archived_by,
       -- A cascade archive carries no reason of its own; name the fact rather
       -- than leaving the reader to wonder why the reason is blank.
       COALESCE(o.archived_reason,
                CASE WHEN o.archived_by_product THEN 'Arhivirana uz proizvod' END)
FROM public.operations o
WHERE o.archived_at IS NOT NULL;

INSERT INTO public.archive_events (entity_type, entity_id, action, occurred_at)
SELECT 'PRODUCT', p.id, 'ARCHIVE', p.archived_at
FROM public.products p
WHERE p.archived_at IS NOT NULL;

INSERT INTO public.archive_events (entity_type, entity_id, action, occurred_at)
SELECT 'EMPLOYEE', e.id, 'ARCHIVE', e.archived_at
FROM public.employees e
WHERE e.archived_at IS NOT NULL;

INSERT INTO public.archive_events (entity_type, entity_id, action, occurred_at)
SELECT 'CUSTOMER', c.id, 'ARCHIVE', c.archived_at
FROM public.customers c
WHERE c.archived_at IS NOT NULL;

INSERT INTO public.archive_events (entity_type, entity_id, action, occurred_at, actor_user_id, reason)
SELECT 'EMPLOYEE_RECORD', r.id, 'ARCHIVE', r.archived_at, r.archived_by, r.archive_reason
FROM public.employee_records r
WHERE r.archived_at IS NOT NULL;
