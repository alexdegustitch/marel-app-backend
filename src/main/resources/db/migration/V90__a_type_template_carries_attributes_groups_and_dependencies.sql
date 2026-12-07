-- =============================================================================
-- A type's template carries attributes, groups and dependencies
-- =============================================================================
-- WHAT CHANGES
--   · product_type_operations gains three columns:
--         group_name       varchar  (template group of interchangeable machines)
--         is_group_default boolean  NOT NULL DEFAULT false
--         is_conditional   boolean  NOT NULL DEFAULT false
--     plus UNIQUE (id, product_type_id) — the composite-FK target (V24 pattern).
--   · variant_attributes gains UNIQUE (id, product_type_id) — same reason.
--   · NEW table product_type_operation_binding_attributes — the template's
--     binding WITHOUT values: "this operation is determined by attribute X".
--     The concrete VALUE (the option) does not exist at type level on purpose —
--     it is chosen when the template is copied onto a concrete product, where
--     it lands as an ordinary operation_variant_options row.
--   · NEW table product_type_operation_dependencies — okidač → uslovna, the
--     V89 relation between TEMPLATE operations of one type.
--
-- WHY
--   The template (V37) could until now say only WHAT operations a type's
--   products usually need. The owner wants it to also say what the product
--   level already knows how to carry:
--     · which ATTRIBUTES determine an operation (binding) — but with no values,
--       since a type has no variants; the values are filled in per product;
--     · which template operations are one job on interchangeable MACHINES
--       (a group) — materialized as a real operation_groups row at copy time;
--     · which template operation goes ONLY WITH another (V89 dependency) —
--       materialized as operation_dependencies rows at copy time.
--
-- WHY group IS A NAME, NOT A TABLE
--   At product level a group is a row (operation_groups) because live
--   invariants hang off it: membership, the default radio, progress unions.
--   The template only needs to SAY which operations belong together; the copy
--   flow already creates one live group per NAME and adds members to it. A
--   group_name column keeps the blueprint lean (no membership endpoints, no
--   second lifecycle) and is audited for free — product_type_operations has
--   been in audit_tables since V37. Uniqueness of the default within a group
--   is still the database's job (partial unique below).
--
-- INVARIANTS (V37's three commitments stay untouched)
--   1. RUNTIME READS PRODUCT TABLES ONLY — nothing here is read by norms,
--      payroll, orders or progress. Only the template admin screen and the
--      copy picker see these tables.
--   2. INHERITANCE IS OPTIONAL — nothing is pulled automatically.
--   3. THE COPY IS A SNAPSHOT — no back-reference is added anywhere; editing
--      the template never reaches a product already created from it.
--   New, mirroring the product level (V77/V89):
--   · a binding attribute provably belongs to the SAME TYPE (composite FK);
--   · at most one default per (type, group) — partial unique index;
--   · a conditional template operation cannot be in a group (CHECK — the
--     product level enforces this in the service; the blueprint can afford
--     the stronger guarantee because nothing existing writes these columns);
--   · both ends of a dependency are template operations of the SAME TYPE
--     (composite FKs); no self-reference; no duplicate pair.
--
-- DELETING A VARIANT ATTRIBUTE
--   variant_attributes rows may be DELETED while nothing uses them (the
--   VariantAttributeService guard counts uses). A template binding is a use:
--   the FK below carries NO cascade, so the database refuses the delete even
--   if the guard were skipped — the service learns to count this table too.
--
-- MIGRATION IMPACT
--   · Additive only: three nullable/defaulted columns, two unique constraints
--     on existing tables (both provably satisfiable — (id, X) pairs are unique
--     because id alone is), two new empty tables. No data moves, no backfill,
--     nothing existing is read differently.
--   · The new tables are registered for auditing (V12 pattern).
--   · Rollback:
--       DROP TABLE product_type_operation_dependencies;
--       DROP TABLE product_type_operation_binding_attributes;
--       ALTER TABLE product_type_operations
--           DROP CONSTRAINT uq_product_type_operations_id_type,
--           DROP COLUMN is_conditional, DROP COLUMN is_group_default,
--           DROP COLUMN group_name;
--       ALTER TABLE variant_attributes
--           DROP CONSTRAINT uq_variant_attributes_id_type;
--       DELETE FROM audit_tables WHERE table_name IN
--           ('product_type_operation_binding_attributes',
--            'product_type_operation_dependencies');
-- =============================================================================


-- ── Template groups and conditionality, on the template row itself ───────────

ALTER TABLE public.product_type_operations
    ADD COLUMN group_name       varchar(255),
    ADD COLUMN is_group_default boolean NOT NULL DEFAULT false,
    ADD COLUMN is_conditional   boolean NOT NULL DEFAULT false,
    ADD CONSTRAINT uq_product_type_operations_id_type UNIQUE (id, product_type_id),
    ADD CONSTRAINT chk_pto_group_name_not_empty
        CHECK (group_name IS NULL OR length(btrim(group_name)) > 0),
    ADD CONSTRAINT chk_pto_default_needs_group
        CHECK (group_name IS NOT NULL OR is_group_default = false),
    ADD CONSTRAINT chk_pto_conditional_excludes_group
        CHECK (NOT (is_conditional AND group_name IS NOT NULL));

COMMENT ON COLUMN public.product_type_operations.group_name IS
    'Template group of interchangeable machines: operations of one type sharing a name here are one job on different machines. At copy time the pulled members materialize as ONE live operation_groups row per name on the product. NULL = ordinary single operation.';
COMMENT ON COLUMN public.product_type_operations.is_group_default IS
    'The member a copy makes the live group''s default — when it is pulled; otherwise the first pulled member takes it. At most one per (type, group), like ux_operations_one_group_default.';
COMMENT ON COLUMN public.product_type_operations.is_conditional IS
    'Mirror of operations.is_conditional (V89) at template level: true ⇔ rows in product_type_operation_dependencies name this operation as required. The copy materializes the dependency; the flag itself is never copied as data.';

-- At most one default per group of one type. "lower" matches the group-name
-- matching the copy flow does (one live group per case-insensitive name).
CREATE UNIQUE INDEX ux_pto_one_group_default
    ON public.product_type_operations (product_type_id, lower(group_name))
    WHERE is_group_default;


-- ── Composite-FK target on variant_attributes (V24 pattern) ──────────────────

ALTER TABLE public.variant_attributes
    ADD CONSTRAINT uq_variant_attributes_id_type UNIQUE (id, product_type_id);


-- ── The binding without values ────────────────────────────────────────────────

CREATE TABLE public.product_type_operation_binding_attributes (
    id                        bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    product_type_operation_id bigint NOT NULL,
    variant_attribute_id      bigint NOT NULL,
    -- Denormalized for the composite FKs (V24/V77 pattern): the attribute
    -- provably belongs to the template operation's own type.
    product_type_id           bigint NOT NULL,

    CONSTRAINT uq_ptoba_operation_attr
        UNIQUE (product_type_operation_id, variant_attribute_id),
    CONSTRAINT fk_ptoba_operation
        FOREIGN KEY (product_type_operation_id, product_type_id)
        REFERENCES public.product_type_operations (id, product_type_id)
        ON DELETE CASCADE,
    -- NO cascade: a template binding is a USE of the attribute, and a used
    -- attribute cannot be deleted (VariantAttributeService counts this too).
    CONSTRAINT fk_ptoba_attribute
        FOREIGN KEY (variant_attribute_id, product_type_id)
        REFERENCES public.variant_attributes (id, product_type_id)
);

COMMENT ON TABLE public.product_type_operation_binding_attributes IS
    'The template''s binding WITHOUT values: the template operation is determined by these attributes ("Štancovanje zavisi od Boje"), one row per attribute, AND across rows — but no option is named, because a type has no variants. The concrete value is chosen when the template is copied onto a product, where it lands as operation_variant_options. Runtime never reads this.';

-- "Which template operations name this attribute" — the delete-preview's direction.
CREATE INDEX ix_ptoba_attribute
    ON public.product_type_operation_binding_attributes (variant_attribute_id);


-- ── Dependencies between template operations (V89 mirror) ────────────────────

CREATE TABLE public.product_type_operation_dependencies (
    id                    bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    operation_id          bigint      NOT NULL,   -- okidač (template)
    required_operation_id bigint      NOT NULL,   -- uslovna (template)
    product_type_id       bigint      NOT NULL,
    created_at            timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uq_ptod_pair UNIQUE (operation_id, required_operation_id),
    CONSTRAINT chk_ptod_no_self CHECK (operation_id <> required_operation_id),
    CONSTRAINT fk_ptod_trigger  FOREIGN KEY (operation_id, product_type_id)
        REFERENCES public.product_type_operations (id, product_type_id) ON DELETE CASCADE,
    CONSTRAINT fk_ptod_required FOREIGN KEY (required_operation_id, product_type_id)
        REFERENCES public.product_type_operations (id, product_type_id)
);

COMMENT ON TABLE public.product_type_operation_dependencies IS
    'Okidač → uslovna between TEMPLATE operations of one type (V89 mirror). At copy time, when both ends are pulled (or the trigger already lives on the product under the same name), the pair materializes as operation_dependencies; a missing trigger drops the pair with a warning. Runtime never reads this.';

-- "Who triggers me" — the copy picker's direction.
CREATE INDEX ix_ptod_required
    ON public.product_type_operation_dependencies (required_operation_id, operation_id);


-- ── Auditing (V12 pattern; product_type_operations audited since V37) ────────

INSERT INTO public.audit_tables (table_name)
SELECT t.name
FROM (VALUES ('product_type_operation_binding_attributes'),
             ('product_type_operation_dependencies')) AS t(name)
WHERE NOT EXISTS (
    SELECT 1 FROM public.audit_tables a WHERE a.table_name = t.name
);

DROP TRIGGER IF EXISTS trg_audit_logs_product_type_operation_binding_attributes
    ON public.product_type_operation_binding_attributes;
CREATE TRIGGER trg_audit_logs_product_type_operation_binding_attributes
    AFTER INSERT OR DELETE OR UPDATE ON public.product_type_operation_binding_attributes
    FOR EACH ROW EXECUTE FUNCTION public.audit_trigger_fn();

DROP TRIGGER IF EXISTS trg_audit_logs_product_type_operation_dependencies
    ON public.product_type_operation_dependencies;
CREATE TRIGGER trg_audit_logs_product_type_operation_dependencies
    AFTER INSERT OR DELETE OR UPDATE ON public.product_type_operation_dependencies
    FOR EACH ROW EXECUTE FUNCTION public.audit_trigger_fn();
