-- =============================================================================
-- A product has template operations
-- =============================================================================
-- WHAT CHANGES
--   · NEW table product_operation_templates: "Montaža {Navrtka} navrtke", defined
--     once per product, with a suggested norm, units, work category and an
--     optional group of interchangeable machines.
--   · NEW table product_operation_template_attributes: which of the product's
--     attributes determine it. No value — that is chosen when an operation is made.
--   · NEW table product_operation_template_dependencies: a conditional template
--     goes only with its trigger, another template or a whole template group.
--   · variant_attributes gets UNIQUE (id, product_id), so that a template can only
--     name an attribute of its own product (the V24/V77 pattern). id is already
--     the primary key, so no existing row can break it.
--
-- WHY
--   The same operation repeats for every combination of values and each one was
--   entered from scratch. A product type used to hold such templates (V37, V90,
--   V91, V100); types are retired (V114), so the template belongs to the product.
--
-- EXISTING DATA
--   No existing row is changed. The three tables start empty; what the retired
--   types held stays where it was. Norms, payroll, orders and analytics read
--   operations and never these tables.
--
-- ROLLBACK
--   DROP TABLE product_operation_template_dependencies,
--              product_operation_template_attributes, product_operation_templates;
--   ALTER TABLE variant_attributes DROP CONSTRAINT uq_variant_attributes_id_product;
--   DELETE FROM audit_tables WHERE table_name LIKE 'product_operation_template%';
--   The previous application version runs with the tables in place.
-- =============================================================================

ALTER TABLE public.variant_attributes
    ADD CONSTRAINT uq_variant_attributes_id_product UNIQUE (id, product_id);

CREATE TABLE public.product_operation_templates (
    id                        bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    product_id                bigint       NOT NULL REFERENCES public.products (id),
    op_name                   varchar(255) NOT NULL,
    description               text,
    default_min_norm          integer,
    default_max_norm          integer,
    default_units_per_product integer,
    work_code_category_id     bigint REFERENCES public.work_code_categories (id) ON DELETE SET NULL,
    norm_required             boolean      NOT NULL DEFAULT true,
    sort_order                integer      NOT NULL DEFAULT 0,
    group_name                varchar(255),
    is_group_default          boolean      NOT NULL DEFAULT false,
    is_conditional            boolean      NOT NULL DEFAULT false,
    is_active                 boolean      NOT NULL DEFAULT true,
    archived_at               timestamptz,
    created_at                timestamptz  NOT NULL DEFAULT now(),
    updated_at                timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT uq_product_operation_templates_id_product UNIQUE (id, product_id),
    CONSTRAINT chk_pot_name_not_empty CHECK (length(btrim(op_name)) > 0),
    CONSTRAINT chk_pot_group_name_not_empty CHECK (group_name IS NULL OR length(btrim(group_name)) > 0),
    CONSTRAINT chk_pot_default_needs_group CHECK (group_name IS NOT NULL OR NOT is_group_default)
);

CREATE UNIQUE INDEX uq_product_operation_templates_name_ci
    ON public.product_operation_templates (product_id, lower(op_name));
CREATE UNIQUE INDEX ux_pot_one_group_default
    ON public.product_operation_templates (product_id, lower(group_name))
    WHERE is_group_default;

COMMENT ON TABLE public.product_operation_templates IS
    'Template operations of one product, e.g. "Montaža {Navrtka} navrtke". An operation made from one is an ordinary, independent row in operations. Norms, payroll, orders and analytics never read this table.';
COMMENT ON COLUMN public.product_operation_templates.op_name IS
    'May carry {Attribute} placeholders, filled with the code (or value) chosen when an operation is made.';
COMMENT ON COLUMN public.product_operation_templates.default_min_norm IS
    'Suggested norm. The real, dated norm is entered on the operation.';
COMMENT ON COLUMN public.product_operation_templates.group_name IS
    'Templates of one product sharing a name are one job on different machines; operations made from them enter one live group of that name.';

CREATE TABLE public.product_operation_template_attributes (
    id                            bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    product_operation_template_id bigint NOT NULL,
    variant_attribute_id          bigint NOT NULL,
    product_id                    bigint NOT NULL,
    CONSTRAINT uq_pota_template_attribute UNIQUE (product_operation_template_id, variant_attribute_id),
    CONSTRAINT fk_pota_template FOREIGN KEY (product_operation_template_id, product_id)
        REFERENCES public.product_operation_templates (id, product_id) ON DELETE CASCADE,
    -- No cascade: a template naming the attribute is a use of it.
    CONSTRAINT fk_pota_attribute FOREIGN KEY (variant_attribute_id, product_id)
        REFERENCES public.variant_attributes (id, product_id)
);
CREATE INDEX ix_pota_attribute ON public.product_operation_template_attributes (variant_attribute_id);

COMMENT ON TABLE public.product_operation_template_attributes IS
    'The attributes that determine a template operation, without values.';

CREATE TABLE public.product_operation_template_dependencies (
    id                    bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    operation_id          bigint,
    trigger_group_name    varchar(255),
    required_operation_id bigint      NOT NULL,
    product_id            bigint      NOT NULL,
    created_at            timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uq_potd_pair UNIQUE (operation_id, required_operation_id),
    CONSTRAINT chk_potd_no_self CHECK (operation_id <> required_operation_id),
    CONSTRAINT chk_potd_one_trigger CHECK (num_nonnulls(operation_id, trigger_group_name) = 1),
    CONSTRAINT chk_potd_group_name_not_empty
        CHECK (trigger_group_name IS NULL OR length(btrim(trigger_group_name)) > 0),
    CONSTRAINT fk_potd_trigger FOREIGN KEY (operation_id, product_id)
        REFERENCES public.product_operation_templates (id, product_id) ON DELETE CASCADE,
    CONSTRAINT fk_potd_required FOREIGN KEY (required_operation_id, product_id)
        REFERENCES public.product_operation_templates (id, product_id)
);
CREATE UNIQUE INDEX uq_potd_group_pair
    ON public.product_operation_template_dependencies (product_id, lower(trigger_group_name), required_operation_id)
    WHERE trigger_group_name IS NOT NULL;
CREATE INDEX ix_potd_required ON public.product_operation_template_dependencies (required_operation_id);

COMMENT ON TABLE public.product_operation_template_dependencies IS
    'required_operation_id is needed only for pieces that go through its trigger: one template (operation_id) or a whole template group (trigger_group_name).';

CREATE TRIGGER trg_01_pot_clear_archive_on_reactivate
    BEFORE UPDATE ON public.product_operation_templates
    FOR EACH ROW EXECUTE FUNCTION public.clear_archived_at_on_reactivate();
CREATE TRIGGER trg_02_pot_archived_at
    BEFORE UPDATE ON public.product_operation_templates
    FOR EACH ROW EXECUTE FUNCTION public.set_archived_at_on_deactivate();
CREATE TRIGGER trg_03_pot_updated_at
    BEFORE UPDATE ON public.product_operation_templates
    FOR EACH ROW EXECUTE FUNCTION public.set_updated_at();

INSERT INTO public.audit_tables (table_name)
SELECT t.name
FROM (VALUES ('product_operation_templates'),
             ('product_operation_template_attributes'),
             ('product_operation_template_dependencies')) AS t(name)
WHERE NOT EXISTS (SELECT 1 FROM public.audit_tables a WHERE a.table_name = t.name);

CREATE TRIGGER trg_audit_logs_product_operation_templates
    AFTER INSERT OR DELETE OR UPDATE ON public.product_operation_templates
    FOR EACH ROW EXECUTE FUNCTION public.audit_trigger_fn();
CREATE TRIGGER trg_audit_logs_product_operation_template_attributes
    AFTER INSERT OR DELETE OR UPDATE ON public.product_operation_template_attributes
    FOR EACH ROW EXECUTE FUNCTION public.audit_trigger_fn();
CREATE TRIGGER trg_audit_logs_product_operation_template_dependencies
    AFTER INSERT OR DELETE OR UPDATE ON public.product_operation_template_dependencies
    FOR EACH ROW EXECUTE FUNCTION public.audit_trigger_fn();
