-- =============================================================================
-- A condition can wait on a whole group of machines
-- =============================================================================
-- WHAT CHANGES
--   · operation_dependencies.operation_group_id — the trigger may now be a whole
--     group of interchangeable machines instead of one operation. Exactly one of
--     operation_id / operation_group_id is set.
--   · product_type_operation_dependencies.trigger_group_name — the same on the
--     type template, where a group is a NAME and not a row (V90).
--   · product_type_operations loses chk_pto_conditional_excludes_group: since
--     2026-12-10 a group may be conditional as a whole, and the template has to
--     be able to say it.
--
-- WHY (docs/proposals/2026-12-10-grupa-kao-okidac.md, odobrio vlasnik 2026-12-11)
--   · V89 can say "Sečenje samo uz Štancovanje obično" — one machine — and that
--     stays. It could not say "Kontrola samo uz Štancovanje, na bilo kojoj
--     mašini" except by naming every machine, and a machine added to the group
--     later was silently not a trigger.
--   · A condition on the group follows its membership: a new machine counts at
--     once, one that leaves no longer does.
--
-- WHAT THE DATABASE GUARANTEES
--   · trigger group and conditional operation belong to the SAME product;
--   · a group somebody waits on cannot be deleted (FK without CASCADE) — the
--     owner's rule A: the service refuses first, and archiving too, by name;
--   · no duplicate pair. The rest (no chains, not its own group, same values)
--     stays in the service, as in V89.
--
-- MIGRATION IMPACT
--   · No row changes: every existing dependency keeps its operation_id. Both
--     tables are small; the ALTERs take a moment of exclusive lock.
--
-- ROLLBACK (only while no row uses the new columns and no template group is
-- conditional — otherwise delete or rewrite those first)
--   ALTER TABLE operation_dependencies
--       DROP CONSTRAINT chk_od_one_trigger, DROP COLUMN operation_group_id,
--       ALTER COLUMN operation_id SET NOT NULL;
--   ALTER TABLE product_type_operation_dependencies
--       DROP CONSTRAINT chk_ptod_one_trigger, DROP COLUMN trigger_group_name,
--       ALTER COLUMN operation_id SET NOT NULL;
--   ALTER TABLE product_type_operations ADD CONSTRAINT chk_pto_conditional_excludes_group
--       CHECK (NOT (is_conditional AND group_name IS NOT NULL));
-- =============================================================================

ALTER TABLE public.operation_dependencies
    ALTER COLUMN operation_id DROP NOT NULL,
    ADD COLUMN operation_group_id bigint,
    ADD CONSTRAINT chk_od_one_trigger
        CHECK (num_nonnulls(operation_id, operation_group_id) = 1),
    ADD CONSTRAINT fk_od_trigger_group
        FOREIGN KEY (operation_group_id, product_id)
        REFERENCES public.operation_groups (id, product_id);

-- uq_od_pair does not see these rows (its operation_id is NULL). Also the
-- "who waits on this group" index.
CREATE UNIQUE INDEX uq_od_group_pair
    ON public.operation_dependencies (operation_group_id, required_operation_id)
    WHERE operation_group_id IS NOT NULL;

COMMENT ON COLUMN public.operation_dependencies.operation_group_id IS
    'Trigger is the whole group: the conditional operation is needed for pieces that pass through ANY of its current members. NULL = the trigger is the one operation in operation_id.';

ALTER TABLE public.product_type_operation_dependencies
    ALTER COLUMN operation_id DROP NOT NULL,
    ADD COLUMN trigger_group_name varchar(255),
    ADD CONSTRAINT chk_ptod_one_trigger
        CHECK (num_nonnulls(operation_id, trigger_group_name) = 1),
    ADD CONSTRAINT chk_ptod_group_name_not_empty
        CHECK (trigger_group_name IS NULL OR length(btrim(trigger_group_name)) > 0);

CREATE UNIQUE INDEX uq_ptod_group_pair
    ON public.product_type_operation_dependencies (product_type_id, lower(trigger_group_name), required_operation_id)
    WHERE trigger_group_name IS NOT NULL;

COMMENT ON COLUMN public.product_type_operation_dependencies.trigger_group_name IS
    'Trigger is the whole template group of this name (product_type_operations.group_name, case-insensitive). The copy turns it into a condition on the live group. NULL = the trigger is the one template operation in operation_id.';

ALTER TABLE public.product_type_operations
    DROP CONSTRAINT chk_pto_conditional_excludes_group;
