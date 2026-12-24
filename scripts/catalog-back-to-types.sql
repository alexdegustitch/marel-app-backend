-- =============================================================================
-- The way back from V114: variant attributes and technical lines return to types
-- =============================================================================
-- WHEN     Only to go back to an application version OLDER than V114.
-- HOW      1. stop the application   2. take a dump
--          3. psql -v ON_ERROR_STOP=1 ... -f scripts/catalog-back-to-types.sql
--          4. start the older application (Flyway ignores the newer V114)
--
-- One transaction: it either ends with every variant and operation meaning
-- exactly what it means now, or changes nothing. No order, karton or payroll
-- row is touched.
--
-- WHAT IT DOES
--   · A product that cannot share a type any more gets one of its own, with its
--     name, code and family: products made after V114, products whose attributes
--     were split off, products moved to another family or given another code. If
--     that code is taken in the family, " #<product id>" is added to the TYPE's
--     code; products.base_code keeps the real one.
--   · Attributes go back to the type of their product.
--   · Technical lines go back into the type's fields where name and unit still
--     match, with everything edited meanwhile; the rest stay the product's own.
--   · The group stays in the database; older versions do not show it.
--
-- Going forward again later needs a NEW migration: V114 will not run twice.
-- =============================================================================
\set ON_ERROR_STOP on
BEGIN;

CREATE TEMP TABLE _means_before ON COMMIT DROP AS
SELECT 'v' AS kind, v.id, (SELECT string_agg(a.name || '=' || o.value || '/' || coalesce(o.code, ''), ';' ORDER BY a.name, o.value)
          FROM product_variant_values pv
          JOIN variant_attributes a ON a.id = pv.variant_attribute_id
          JOIN variant_attribute_options o ON o.id = pv.variant_attribute_option_id
         WHERE pv.product_variant_id = v.id) AS means
FROM product_variants v
UNION ALL
SELECT 'o', op.id, (SELECT string_agg(a.name || '=' || o.value || '/' || coalesce(o.code, ''), ';' ORDER BY a.name, o.value)
          FROM operation_variant_options ovo
          JOIN variant_attributes a ON a.id = ovo.variant_attribute_id
          JOIN variant_attribute_options o ON o.id = ovo.variant_attribute_option_id
         WHERE ovo.operation_id = op.id)
FROM operations op;

ALTER TABLE products DISABLE TRIGGER trg_03_products_updated_at;

-- ── 1. Which products need a type of their own ──────────────────────────────

-- The one product per type whose attributes ARE the type's rows.
CREATE TEMP TABLE _holder ON COMMIT DROP AS
SELECT DISTINCT ON (a.product_type_id) a.product_type_id AS type_id, a.product_id
FROM variant_attributes a
JOIN products p ON p.id = a.product_id AND p.product_type_id = a.product_type_id
GROUP BY a.product_type_id, a.product_id
ORDER BY a.product_type_id, count(*) DESC, a.product_id;

CREATE TEMP TABLE _alone ON COMMIT DROP AS
SELECT product_type_id AS type_id FROM products
WHERE product_type_id IS NOT NULL GROUP BY 1 HAVING count(*) = 1;

CREATE TEMP TABLE _own_type ON COMMIT DROP AS
SELECT p.id AS product_id,
       p.product_type_id IS NOT NULL AND EXISTS (SELECT 1 FROM _alone x WHERE x.type_id = p.product_type_id) AS reuse
FROM products p
LEFT JOIN product_types t ON t.id = p.product_type_id
WHERE (t.id IS NULL AND (p.family_id IS NOT NULL
                         OR EXISTS (SELECT 1 FROM variant_attributes a WHERE a.product_id = p.id)))
   OR (t.id IS NOT NULL AND (t.family_id IS DISTINCT FROM p.family_id
                             OR lower(btrim(t.code)) IS DISTINCT FROM lower(btrim(p.base_code))))
   OR (t.id IS NOT NULL
       AND EXISTS (SELECT 1 FROM variant_attributes a WHERE a.product_id = p.id)
       AND NOT EXISTS (SELECT 1 FROM _holder h WHERE h.type_id = t.id AND h.product_id = p.id)
       AND NOT EXISTS (SELECT 1 FROM _alone x WHERE x.type_id = t.id));

DO $$
DECLARE
    n record;
    home bigint;
    new_code text;
    type_id bigint;
BEGIN
    FOR n IN SELECT o.reuse, p.* FROM _own_type o JOIN products p ON p.id = o.product_id ORDER BY p.id
    LOOP
        home := n.family_id;
        IF home IS NULL THEN
            SELECT id INTO home FROM product_families WHERE lower(name) = 'bez porodice';
            IF home IS NULL THEN
                INSERT INTO product_families (name) VALUES ('Bez porodice') RETURNING id INTO home;
            END IF;
        END IF;
        new_code := coalesce(nullif(btrim(n.base_code), ''), 'P');
        IF n.base_code IS NULL OR EXISTS (SELECT 1 FROM product_types t
                 WHERE t.family_id = home AND lower(t.code) = lower(new_code)
                   AND NOT (n.reuse AND t.id = n.product_type_id)) THEN
            new_code := left(new_code, 38) || ' #' || n.id;
        END IF;
        IF n.reuse THEN
            UPDATE product_types SET family_id = home, code = new_code WHERE id = n.product_type_id;
        ELSE
            INSERT INTO product_types (family_id, code, name, standard, note)
            VALUES (home, new_code, n.product_name, n.standard, n.note)
            RETURNING id INTO type_id;
            UPDATE products SET product_type_id = type_id WHERE id = n.id;
        END IF;
    END LOOP;
END $$;

ALTER TABLE products ENABLE TRIGGER trg_03_products_updated_at;

-- ── 2. Attributes back to the type of their product ─────────────────────────

-- V115: a product's template names the product's attribute. Older versions do not
-- read these rows, and the foreign key would stop the move below.
DO $$ BEGIN
    IF to_regclass('public.product_operation_template_attributes') IS NOT NULL THEN
        DELETE FROM product_operation_template_attributes;
    END IF;
END $$;

-- A template line cannot name an attribute that now belongs to another type.
DELETE FROM product_type_operation_binding_attributes b
USING variant_attributes a, products p
WHERE a.id = b.variant_attribute_id AND p.id = a.product_id
  AND a.product_type_id IS DISTINCT FROM p.product_type_id;

-- Unused rows V114 left on the type give way to the product's live ones.
UPDATE variant_attributes old
SET is_active = false, archived_at = now()
FROM variant_attributes a JOIN products p ON p.id = a.product_id
WHERE old.product_id IS NULL AND old.archived_at IS NULL
  AND old.product_type_id = p.product_type_id
  AND a.archived_at IS NULL AND lower(a.name) = lower(old.name);

UPDATE variant_attributes a
SET product_type_id = p.product_type_id, product_id = NULL
FROM products p WHERE p.id = a.product_id;

CREATE UNIQUE INDEX IF NOT EXISTS uq_variant_attributes_type_name_ci
    ON variant_attributes (product_type_id, lower(name))
    WHERE archived_at IS NULL;

-- ── 3. Technical lines back into the type's fields ──────────────────────────

CREATE TEMP TABLE _line ON COMMIT DROP AS
SELECT c.id AS custom_id, p.id AS product_id, a.id AS attribute_id, c.value
FROM products p
JOIN product_type_attributes a ON a.product_type_id = p.product_type_id AND a.is_active
JOIN product_custom_attributes c ON c.product_id = p.id AND lower(c.name) = lower(btrim(a.name))
WHERE coalesce(btrim(c.unit), '') = coalesce(btrim(a.unit), '')
  AND length(coalesce(c.value, '')) <= 255;

DELETE FROM product_attribute_values v
USING product_type_attributes a, products p
WHERE a.id = v.product_type_attribute_id AND a.is_active
  AND p.id = v.product_id AND a.product_type_id = p.product_type_id
  AND NOT EXISTS (SELECT 1 FROM _line l
                  WHERE l.product_id = v.product_id AND l.attribute_id = v.product_type_attribute_id AND l.value IS NOT NULL);

INSERT INTO product_attribute_values (product_id, product_type_attribute_id, value)
SELECT product_id, attribute_id, value FROM _line WHERE value IS NOT NULL
ON CONFLICT (product_id, product_type_attribute_id) DO UPDATE SET value = EXCLUDED.value
WHERE product_attribute_values.value IS DISTINCT FROM EXCLUDED.value;

DELETE FROM product_custom_attributes c USING _line l WHERE l.custom_id = c.id;

-- ── 4. A live product stands in a live type ─────────────────────────────────

UPDATE product_types t SET is_active = true
WHERE NOT t.is_active AND EXISTS (SELECT 1 FROM products p WHERE p.product_type_id = t.id AND p.archived_at IS NULL);

-- ── 5. The older version's rules, checked before anything is kept ───────────

DO $$
DECLARE
    wrong bigint;
BEGIN
    SELECT count(*) INTO wrong
    FROM _means_before b
    WHERE b.means IS DISTINCT FROM CASE b.kind
        WHEN 'v' THEN (SELECT string_agg(a.name || '=' || o.value || '/' || coalesce(o.code, ''), ';' ORDER BY a.name, o.value)
              FROM product_variant_values pv
              JOIN variant_attributes a ON a.id = pv.variant_attribute_id
              JOIN variant_attribute_options o ON o.id = pv.variant_attribute_option_id
             WHERE pv.product_variant_id = b.id)
        ELSE (SELECT string_agg(a.name || '=' || o.value || '/' || coalesce(o.code, ''), ';' ORDER BY a.name, o.value)
              FROM operation_variant_options ovo
              JOIN variant_attributes a ON a.id = ovo.variant_attribute_id
              JOIN variant_attribute_options o ON o.id = ovo.variant_attribute_option_id
             WHERE ovo.operation_id = b.id) END;
    IF wrong > 0 THEN
        RAISE EXCEPTION 'Povratak na tipove: % varijanti ili operacija ne bi značilo isto', wrong;
    END IF;

    SELECT (SELECT count(*) FROM product_variant_values pv
              JOIN product_variants v ON v.id = pv.product_variant_id
              JOIN products p ON p.id = v.product_id
              JOIN variant_attributes a ON a.id = pv.variant_attribute_id
             WHERE a.product_type_id IS DISTINCT FROM p.product_type_id)
         + (SELECT count(*) FROM operation_variant_options ovo
              JOIN operations op ON op.id = ovo.operation_id
              JOIN products p ON p.id = op.product_id
              JOIN variant_attributes a ON a.id = ovo.variant_attribute_id
             WHERE a.product_type_id IS DISTINCT FROM p.product_type_id)
         + (SELECT count(*) FROM variant_attributes WHERE product_type_id IS NULL)
      INTO wrong;
    IF wrong > 0 THEN
        RAISE EXCEPTION 'Povratak na tipove: % vrednosti ne pripada tipu svog proizvoda', wrong;
    END IF;
END $$;

SELECT (SELECT count(*) FROM _own_type WHERE NOT reuse) AS novih_tipova,
       (SELECT count(*) FROM _own_type WHERE reuse)     AS izmenjenih_tipova,
       (SELECT count(*) FROM _line)                     AS vracenih_tehnickih_podataka;

COMMIT;
