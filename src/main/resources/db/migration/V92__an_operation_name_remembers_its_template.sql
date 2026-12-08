-- =============================================================================
-- An operation name remembers its template
-- =============================================================================
-- WHAT CHANGES
--   · operations gains one nullable column:
--         op_name_template varchar(255)
--     holding the type template's name with its placeholders, e.g.
--     "Montaža {Navrtka} {Šraf} šraf". NULL = the name is plain text, typed
--     or edited by hand, and nothing ever rewrites it.
--   · CHECK: only a product operation can carry a template (a standalone
--     operation has no binding, so nothing could fill a placeholder).
--   · One-time backfill of existing operations (see below).
--
-- WHY
--   V91 lets the copy flow fill placeholders with the CODE of the chosen
--   attribute value ("PA"). Until now the operation kept only the filled text,
--   so changing the code (PA → PAC) left every name saying PA. With the
--   template kept, the application rebuilds the name from the template and the
--   operation's binding whenever the code, the value, or the binding changes.
--   A manual rename clears the template, so a hand-written name is never
--   overwritten.
--
-- BACKFILL (exact matches only)
--   For each product operation that has a binding, every template operation
--   of its product's type whose name contains placeholders is filled with the
--   operation's bound values (code, or the full value when there is no code),
--   the same way the add-operations drawer fills it. The template is recorded
--   ONLY when the filled text equals the operation's current name exactly and
--   exactly one distinct template does so. Anything else (renamed by hand, not
--   from a template, ambiguous) stays NULL — i.e. behaves exactly as today.
--   No op_name is changed by this migration.
--
-- AUDIT
--   operations is in audit_tables (V1) and has operations_history; the new
--   column and the backfill updates are recorded by the existing triggers.
ALTER TABLE operations
    ADD COLUMN op_name_template varchar(255);

ALTER TABLE operations
    ADD CONSTRAINT ck_operations_name_template_needs_product
        CHECK (op_name_template IS NULL OR product_id IS NOT NULL);

COMMENT ON COLUMN operations.op_name_template IS
    'Šablon naziva sa placeholderima ({Atribut}); naziv se iz njega ponovo sastavlja kad se promeni kod/vrednost ili binding. NULL = ručni naziv.';

DO $$
DECLARE
    op        record;
    tpl       record;
    b         record;
    rendered  text;
    found_tpl text;
    matches   int;
BEGIN
    FOR op IN
        SELECT o.id, o.op_name, p.product_type_id
          FROM operations o
          JOIN products p ON p.id = o.product_id
         WHERE p.product_type_id IS NOT NULL
           AND EXISTS (SELECT 1 FROM operation_variant_options ovo WHERE ovo.operation_id = o.id)
    LOOP
        found_tpl := NULL;
        matches := 0;
        FOR tpl IN
            SELECT DISTINCT pto.op_name
              FROM product_type_operations pto
             WHERE pto.product_type_id = op.product_type_id
               AND pto.op_name ~ '\{[^{}]+\}'
        LOOP
            rendered := tpl.op_name;
            FOR b IN
                SELECT va.name,
                       COALESCE(NULLIF(btrim(vao.code), ''), vao.value) AS label
                  FROM operation_variant_options ovo
                  JOIN variant_attributes va         ON va.id = ovo.variant_attribute_id
                  JOIN variant_attribute_options vao ON vao.id = ovo.variant_attribute_option_id
                 WHERE ovo.operation_id = op.id
            LOOP
                rendered := regexp_replace(
                        rendered,
                        '\{\s*' || regexp_replace(b.name, '([.^$*+?()\[\]{}|\\])', '\\\1', 'g') || '\s*\}',
                        replace(b.label, '\', '\\'),
                        'gi');
            END LOOP;
            IF rendered !~ '\{[^{}]+\}'
               AND btrim(regexp_replace(rendered, '\s{2,}', ' ', 'g')) = op.op_name THEN
                IF found_tpl IS NULL OR found_tpl <> tpl.op_name THEN
                    matches := matches + 1;
                    found_tpl := tpl.op_name;
                END IF;
            END IF;
        END LOOP;

        IF matches = 1 THEN
            UPDATE operations SET op_name_template = found_tpl WHERE id = op.id;
        END IF;
    END LOOP;
END $$;
