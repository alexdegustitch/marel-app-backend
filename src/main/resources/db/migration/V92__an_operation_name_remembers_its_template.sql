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
-- BACKFILL (existing operations)
--   For each product operation that has a binding, every template operation
--   of its product's type whose name contains placeholders is compared with
--   the operation's name: the literal text must match exactly, and each
--   placeholder must hold a label the bound value has (or HAD — earlier codes
--   and values are read from audit_logs, so an operation named before a code
--   changed, "Montaža PA …" after PA became "PA a", is still recognised).
--   Only when exactly one template matches:
--     · op_name_template is recorded, and
--     · op_name is rebuilt with the CURRENT labels (PA → "PA a"), unless that
--       name is already taken on the product (then the operation is left as
--       it is, with a NOTICE).
--   Anything else (renamed by hand, not from a template, ambiguous) stays
--   NULL — i.e. behaves exactly as before this migration.
--
-- AUDIT
--   operations is in audit_tables (V1) and has operations_history; the new
--   column and the backfill updates (template and any rebuilt name) are
--   recorded by the existing triggers.
ALTER TABLE operations
    ADD COLUMN op_name_template varchar(255);

ALTER TABLE operations
    ADD CONSTRAINT ck_operations_name_template_needs_product
        CHECK (op_name_template IS NULL OR product_id IS NOT NULL);

COMMENT ON COLUMN operations.op_name_template IS
    'Šablon naziva sa placeholderima ({Atribut}); naziv se iz njega ponovo sastavlja kad se promeni kod/vrednost ili binding. NULL = ručni naziv.';

DO $$
DECLARE
    op         record;
    tpl        record;
    parts      text[];
    phs        text[];
    i          int;
    pattern    text;
    rendered   text;
    ok         boolean;
    opt_id     bigint;
    cur_label  text;
    alts       text;
    norm_name  text;
    found_tpl  text;
    found_name text;
    matches    int;
BEGIN
    FOR op IN
        SELECT o.id, o.op_name, o.product_id, p.product_type_id
          FROM operations o
          JOIN products p ON p.id = o.product_id
         WHERE p.product_type_id IS NOT NULL
           AND EXISTS (SELECT 1 FROM operation_variant_options ovo WHERE ovo.operation_id = o.id)
    LOOP
        found_tpl := NULL;
        found_name := NULL;
        matches := 0;
        norm_name := btrim(regexp_replace(op.op_name, '\s+', ' ', 'g'));

        FOR tpl IN
            SELECT DISTINCT pto.op_name
              FROM product_type_operations pto
             WHERE pto.product_type_id = op.product_type_id
               AND pto.op_name ~ '\{[^{}]+\}'
        LOOP
            parts := regexp_split_to_array(tpl.op_name, '\{[^{}]+\}');
            SELECT array_agg(r.m[1] ORDER BY r.ord) INTO phs
              FROM regexp_matches(tpl.op_name, '\{([^{}]+)\}', 'g') WITH ORDINALITY AS r(m, ord);
            pattern := '';
            rendered := '';
            ok := true;

            FOR i IN 1 .. array_length(parts, 1) LOOP
                pattern := pattern || regexp_replace(
                        regexp_replace(parts[i], '\s+', ' ', 'g'),
                        '([.^$*+?()\[\]{}|\\])', '\\\1', 'g');
                rendered := rendered || parts[i];
                CONTINUE WHEN i > coalesce(array_length(phs, 1), 0);

                SELECT vao.id, COALESCE(NULLIF(btrim(vao.code), ''), vao.value)
                  INTO opt_id, cur_label
                  FROM operation_variant_options ovo
                  JOIN variant_attributes va         ON va.id = ovo.variant_attribute_id
                  JOIN variant_attribute_options vao ON vao.id = ovo.variant_attribute_option_id
                 WHERE ovo.operation_id = op.id
                   AND lower(btrim(va.name)) = lower(btrim(phs[i]));
                IF NOT FOUND THEN
                    ok := false;
                    EXIT;
                END IF;

                -- Every label this value carries or carried: current code/value
                -- and each code/value the audit trail saw it with.
                SELECT string_agg(DISTINCT regexp_replace(btrim(l), '([.^$*+?()\[\]{}|\\])', '\\\1', 'g'), '|')
                  INTO alts
                  FROM (
                        SELECT cur_label AS l
                        UNION SELECT value FROM variant_attribute_options WHERE id = opt_id
                        UNION SELECT CASE jsonb_typeof(a.changes -> f)
                                         WHEN 'string' THEN a.changes ->> f
                                         WHEN 'object' THEN a.changes -> f ->> 'old' END
                                FROM audit_logs a
                                JOIN audit_tables t ON t.id = a.table_id
                                CROSS JOIN unnest(ARRAY['code', 'value']) AS f
                               WHERE t.table_name = 'variant_attribute_options'
                                 AND a.record_id = opt_id
                        UNION SELECT a.changes -> f ->> 'new'
                                FROM audit_logs a
                                JOIN audit_tables t ON t.id = a.table_id
                                CROSS JOIN unnest(ARRAY['code', 'value']) AS f
                               WHERE t.table_name = 'variant_attribute_options'
                                 AND a.record_id = opt_id
                                 AND jsonb_typeof(a.changes -> f) = 'object'
                       ) s
                 WHERE l IS NOT NULL AND btrim(l) <> '';

                pattern := pattern || '(' || alts || ')';
                rendered := rendered || cur_label;
            END LOOP;

            IF ok AND norm_name ~ ('^\s*' || pattern || '\s*$') THEN
                IF found_tpl IS NULL OR found_tpl <> tpl.op_name THEN
                    matches := matches + 1;
                    found_tpl := tpl.op_name;
                    found_name := btrim(regexp_replace(rendered, '\s{2,}', ' ', 'g'));
                END IF;
            END IF;
        END LOOP;

        CONTINUE WHEN matches <> 1;

        IF found_name <> op.op_name AND EXISTS (
                SELECT 1 FROM operations other
                 WHERE other.product_id = op.product_id
                   AND other.id <> op.id
                   AND lower(other.op_name) = lower(found_name)) THEN
            RAISE NOTICE 'V92: operacija % ostaje „%" — naziv „%" već postoji na proizvodu',
                op.id, op.op_name, found_name;
            CONTINUE;
        END IF;

        UPDATE operations
           SET op_name_template = found_tpl,
               op_name = found_name
         WHERE id = op.id;
    END LOOP;
END $$;
