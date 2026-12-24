-- =============================================================================
-- Variant attributes and spec lines belong to the product
-- =============================================================================
-- WHAT CHANGES
--   · variant_attributes gets product_id, its owner from now on. product_type_id
--     becomes optional and only remembers where a row came from.
--   · Every attribute in use moves to the product(s) using it.
--   · The type's technical lines become the product's own lines
--     (product_custom_attributes), filled and empty alike, so the sheet reads
--     the same as before.
--   · A product without a photo gets a link to its type's photo.
--   · NEW table catalog_attribute_map: which row became which, per product.
--   Nothing is deleted. The type tables stay as they were and are no longer
--   written to; dropping them is a separate, later migration.
--
-- WHY
--   The type level is being retired (docs/proposals/2026-12-24-katalog-bez-tipa.md).
--   Variants exist only for certain products, so what a product varies by is a
--   fact about that product.
--
-- WHO GETS THE ATTRIBUTES OF A TYPE
--   · a product whose variants or operations use them: the live attributes of
--     the type as a set, plus any archived one it uses;
--   · the type's only (live) product, used or not.
--   One product KEEPS the existing rows, the others get copies, and their
--   variants, bindings and both signatures are pointed at the copies.
--   Attributes nobody uses in a type of several products stay behind, without
--   an owner: scripts/catalog-types-report.sql lists them.
--
-- SAFETY
--   The last block compares every variant and every operation with a snapshot
--   taken at the start, by the TEXT of its values. Any difference raises, and
--   the whole migration is rolled back with it.
--
-- ROLLBACK
--   The previous application version does NOT run on this data as it is: run
--   scripts/catalog-back-to-types.sql first, with the application stopped.
-- =============================================================================

-- ── 1. What every variant and operation means today ─────────────────────────

CREATE TEMP TABLE _variant_before ON COMMIT DROP AS
SELECT v.id, v.signature,
       (SELECT string_agg(a.name || '=' || o.value || '/' || coalesce(o.code, ''), ';' ORDER BY a.name, o.value)
          FROM product_variant_values pv
          JOIN variant_attributes a ON a.id = pv.variant_attribute_id
          JOIN variant_attribute_options o ON o.id = pv.variant_attribute_option_id
         WHERE pv.product_variant_id = v.id) AS means
FROM product_variants v;

CREATE TEMP TABLE _operation_before ON COMMIT DROP AS
SELECT ovo.operation_id AS id,
       string_agg(a.name || '=' || o.value || '/' || coalesce(o.code, ''), ';' ORDER BY a.name, o.value) AS means
FROM operation_variant_options ovo
JOIN variant_attributes a ON a.id = ovo.variant_attribute_id
JOIN variant_attribute_options o ON o.id = ovo.variant_attribute_option_id
GROUP BY ovo.operation_id;

-- ── 2. Products written without V113's fields since V113 ────────────────────
-- An older application version, or a product created inside a type.

ALTER TABLE products DISABLE TRIGGER trg_03_products_updated_at;

UPDATE products p
SET standard = coalesce(p.standard, nullif(btrim(t.standard), '')),
    note     = coalesce(p.note, nullif(concat_ws(E'\n', nullif(btrim(t.description), ''), nullif(btrim(t.note), '')), ''))
FROM product_types t
WHERE t.id = p.product_type_id
  AND (p.family_id IS NULL
       OR p.created_at > (SELECT max(installed_on) FROM flyway_schema_history WHERE version = '113'));

UPDATE products p
SET family_id = coalesce(p.family_id, t.family_id),
    base_code = coalesce(p.base_code, btrim(t.code))
FROM product_types t
WHERE t.id = p.product_type_id
  AND (p.family_id IS NULL OR p.base_code IS NULL);

ALTER TABLE products ENABLE TRIGGER trg_03_products_updated_at;

-- ── 3. The attribute knows its product ──────────────────────────────────────

ALTER TABLE variant_attributes
    ADD COLUMN product_id bigint REFERENCES products (id) ON DELETE RESTRICT,
    ALTER COLUMN product_type_id DROP NOT NULL,
    ADD CONSTRAINT chk_va_has_owner CHECK (product_id IS NOT NULL OR product_type_id IS NOT NULL);

COMMENT ON COLUMN variant_attributes.product_id IS
    'The product that varies by this attribute. NULL only for rows of a retired type no product was using at V114.';
COMMENT ON COLUMN variant_attributes.product_type_id IS
    'Where the row came from, for the way back to types. Never written by the application.';
COMMENT ON TABLE variant_attributes IS
    'What one product varies by in the WAY it is made ("Šraf", "Navrtka"). Its technical data are product_custom_attributes.';

CREATE TABLE catalog_attribute_map (
    id               bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    product_id       bigint NOT NULL,
    old_attribute_id bigint NOT NULL,
    old_option_id    bigint,
    new_attribute_id bigint NOT NULL,
    new_option_id    bigint
);
COMMENT ON TABLE catalog_attribute_map IS
    'V114: which attribute/value of a type became which one of a product (the same id where the product kept the row). A record of the move, no foreign keys on purpose.';

CREATE TEMP TABLE _use ON COMMIT DROP AS
SELECT DISTINCT v.product_id, pv.variant_attribute_id AS attribute_id, pv.variant_attribute_option_id AS option_id
FROM product_variant_values pv JOIN product_variants v ON v.id = pv.product_variant_id
UNION
SELECT DISTINCT op.product_id, ovo.variant_attribute_id, ovo.variant_attribute_option_id
FROM operation_variant_options ovo JOIN operations op ON op.id = ovo.operation_id;

-- (product, type) pairs that receive attributes; whole = the product stands in that type.
CREATE TEMP TABLE _recipient ON COMMIT DROP AS
SELECT DISTINCT u.product_id, a.product_type_id AS type_id, p.product_type_id IS NOT DISTINCT FROM a.product_type_id AS whole
FROM _use u
JOIN variant_attributes a ON a.id = u.attribute_id
JOIN products p ON p.id = u.product_id
UNION
SELECT p.id, p.product_type_id, true
FROM products p
WHERE p.product_type_id IN (SELECT product_type_id FROM variant_attributes)
  AND ((p.archived_at IS NULL
        AND 1 = (SELECT count(*) FROM products s WHERE s.product_type_id = p.product_type_id AND s.archived_at IS NULL))
       OR 1 = (SELECT count(*) FROM products s WHERE s.product_type_id = p.product_type_id));

CREATE TEMP TABLE _give ON COMMIT DROP AS
SELECT r.product_id, a.id AS attribute_id, r.whole,
       row_number() OVER (PARTITION BY a.id ORDER BY r.whole DESC, r.product_id) = 1 AS keeps
FROM _recipient r
JOIN variant_attributes a ON a.product_type_id = r.type_id
WHERE EXISTS (SELECT 1 FROM _use u WHERE u.product_id = r.product_id AND u.attribute_id = a.id)
   OR (r.whole AND a.archived_at IS NULL)
   -- an archived attribute nobody uses stays with whoever keeps the type's rows
   OR (r.whole AND NOT EXISTS (SELECT 1 FROM _use u WHERE u.attribute_id = a.id)
       AND r.product_id = (SELECT min(f.product_id) FROM _recipient f WHERE f.type_id = r.type_id AND f.whole));

ALTER TABLE variant_attributes DISABLE TRIGGER trg_03_va_updated_at;
UPDATE variant_attributes a SET product_id = g.product_id FROM _give g WHERE g.attribute_id = a.id AND g.keeps;
ALTER TABLE variant_attributes ENABLE TRIGGER trg_03_va_updated_at;

INSERT INTO catalog_attribute_map (product_id, old_attribute_id, old_option_id, new_attribute_id, new_option_id)
SELECT a.product_id, a.id, NULL, a.id, NULL FROM variant_attributes a WHERE a.product_id IS NOT NULL
UNION ALL
SELECT a.product_id, a.id, o.id, a.id, o.id
FROM variant_attributes a JOIN variant_attribute_options o ON o.variant_attribute_id = a.id
WHERE a.product_id IS NOT NULL;

DO $$
DECLARE
    g record;
    o record;
    copy_id bigint;
    option_copy_id bigint;
BEGIN
    FOR g IN SELECT x.product_id, a.* FROM (SELECT product_id AS recipient, * FROM _give WHERE NOT keeps) x
             JOIN LATERAL (SELECT id, name, is_required, sort_order, is_active, archived_at
                           FROM variant_attributes WHERE id = x.attribute_id) a ON true
             ORDER BY x.recipient, a.id
    LOOP
        INSERT INTO variant_attributes (product_id, name, is_required, sort_order, is_active, archived_at)
        VALUES (g.product_id, g.name, g.is_required, g.sort_order,
                -- Two live attributes of one name on one product cannot be: the
                -- later one (from a type the product has since left) is archived.
                g.is_active AND NOT EXISTS (SELECT 1 FROM variant_attributes s
                    WHERE s.product_id = g.product_id AND s.archived_at IS NULL AND lower(s.name) = lower(g.name)),
                CASE WHEN g.archived_at IS NULL AND EXISTS (SELECT 1 FROM variant_attributes s
                         WHERE s.product_id = g.product_id AND s.archived_at IS NULL AND lower(s.name) = lower(g.name))
                     THEN now() ELSE g.archived_at END)
        RETURNING id INTO copy_id;
        INSERT INTO catalog_attribute_map (product_id, old_attribute_id, new_attribute_id)
        VALUES (g.product_id, g.id, copy_id);

        FOR o IN SELECT * FROM variant_attribute_options v
                 WHERE v.variant_attribute_id = g.id
                   AND (v.archived_at IS NULL
                        OR EXISTS (SELECT 1 FROM _use u WHERE u.product_id = g.product_id AND u.option_id = v.id))
                 ORDER BY v.id
        LOOP
            INSERT INTO variant_attribute_options (variant_attribute_id, value, code, sort_order, is_active, archived_at)
            VALUES (copy_id, o.value, o.code, o.sort_order, o.is_active, o.archived_at)
            RETURNING id INTO option_copy_id;
            INSERT INTO catalog_attribute_map (product_id, old_attribute_id, old_option_id, new_attribute_id, new_option_id)
            VALUES (g.product_id, g.id, o.id, copy_id, option_copy_id);
        END LOOP;
    END LOOP;
END $$;

-- Two KEPT rows can clash too (one of them from a type the product has left).
UPDATE variant_attributes a
SET is_active = false, archived_at = now()
FROM products p
WHERE p.id = a.product_id AND a.archived_at IS NULL
  AND EXISTS (SELECT 1 FROM variant_attributes s
              WHERE s.product_id = a.product_id AND s.id <> a.id AND s.archived_at IS NULL
                AND lower(s.name) = lower(a.name)
                AND (s.product_type_id IS NOT DISTINCT FROM p.product_type_id, -s.id)
                  > (a.product_type_id IS NOT DISTINCT FROM p.product_type_id, -a.id));

-- One name per type is no rule any more: two products may each keep a row of the
-- same old type, and a product may rename its own without meeting a leftover.
DROP INDEX uq_variant_attributes_type_name_ci;
CREATE UNIQUE INDEX uq_variant_attributes_product_name_ci
    ON variant_attributes (product_id, lower(name))
    WHERE archived_at IS NULL AND product_id IS NOT NULL;
CREATE INDEX idx_variant_attributes_product ON variant_attributes (product_id) WHERE product_id IS NOT NULL;

-- ── 4. Variants and operations of the products that got copies ──────────────

UPDATE product_variant_values pv
SET variant_attribute_id = m.new_attribute_id, variant_attribute_option_id = m.new_option_id
FROM product_variants v, catalog_attribute_map m
WHERE v.id = pv.product_variant_id
  AND m.product_id = v.product_id AND m.old_option_id = pv.variant_attribute_option_id
  AND m.new_option_id <> m.old_option_id;

UPDATE operation_variant_options ovo
SET variant_attribute_id = m.new_attribute_id, variant_attribute_option_id = m.new_option_id
FROM operations op, catalog_attribute_map m
WHERE op.id = ovo.operation_id
  AND m.product_id = op.product_id AND m.old_option_id = ovo.variant_attribute_option_id
  AND m.new_option_id <> m.old_option_id;

ALTER TABLE product_variants DISABLE TRIGGER trg_03_pv_updated_at;
UPDATE product_variants v
SET signature = s.signature
FROM (SELECT product_variant_id,
             string_agg(variant_attribute_option_id::text, '|' ORDER BY variant_attribute_option_id) AS signature
      FROM product_variant_values GROUP BY product_variant_id) s
WHERE s.product_variant_id = v.id
  AND v.product_id IN (SELECT product_id FROM _give WHERE NOT keeps)
  AND v.signature <> s.signature;
ALTER TABLE product_variants ENABLE TRIGGER trg_03_pv_updated_at;

ALTER TABLE operations DISABLE TRIGGER trg_04_operations_updated_at;
UPDATE operations op
SET binding_signature = s.signature
FROM (SELECT operation_id,
             string_agg(variant_attribute_option_id::text, ',' ORDER BY variant_attribute_option_id) AS signature
      FROM operation_variant_options GROUP BY operation_id) s
WHERE s.operation_id = op.id
  AND op.product_id IN (SELECT product_id FROM _give WHERE NOT keeps)
  AND op.binding_signature <> s.signature;
ALTER TABLE operations ENABLE TRIGGER trg_04_operations_updated_at;

-- ── 5. The type's technical lines become the product's ──────────────────────
-- They stood above the product's own lines, so those move down behind them.

ALTER TABLE product_custom_attributes DISABLE TRIGGER trg_03_pca_updated_at;
UPDATE product_custom_attributes c
SET sort_order = c.sort_order + s.next_order
FROM products p
JOIN (SELECT product_type_id, max(sort_order) + 1 AS next_order
      FROM product_type_attributes WHERE is_active GROUP BY product_type_id) s ON s.product_type_id = p.product_type_id
WHERE p.id = c.product_id;

-- A line of its own with the same name wins; an empty one takes the value.
UPDATE product_custom_attributes c
SET value = btrim(v.value)
FROM products p
JOIN product_type_attributes a ON a.product_type_id = p.product_type_id AND a.is_active
JOIN product_attribute_values v ON v.product_id = p.id AND v.product_type_attribute_id = a.id AND btrim(v.value) <> ''
WHERE p.id = c.product_id AND lower(c.name) = lower(btrim(a.name)) AND c.value IS NULL;
ALTER TABLE product_custom_attributes ENABLE TRIGGER trg_03_pca_updated_at;

INSERT INTO product_custom_attributes (product_id, name, unit, value, sort_order)
SELECT p.id, btrim(a.name), nullif(btrim(a.unit), ''), nullif(btrim(v.value), ''), a.sort_order
FROM products p
JOIN product_type_attributes a ON a.product_type_id = p.product_type_id AND a.is_active
LEFT JOIN product_attribute_values v ON v.product_id = p.id AND v.product_type_attribute_id = a.id
WHERE NOT EXISTS (SELECT 1 FROM product_custom_attributes c
                  WHERE c.product_id = p.id AND lower(c.name) = lower(btrim(a.name)))
ORDER BY p.id, a.sort_order, a.name;

COMMENT ON TABLE product_custom_attributes IS
    'The product''s technical data, one line each ("Presek: 95 mm²"). NOT variant attributes: operations bind to those. Free text, optional unit and value; a wrong row is deleted outright and the audit log keeps the history.';

-- ── 6. Photos ───────────────────────────────────────────────────────────────

INSERT INTO images (product_id, file_id, alt_text, is_primary, sort_order)
SELECT DISTINCT ON (p.id) p.id, i.file_id, i.alt_text, true, 0
FROM products p
JOIN images i ON i.product_type_id = p.product_type_id
WHERE NOT EXISTS (SELECT 1 FROM images own WHERE own.product_id = p.id)
ORDER BY p.id, i.is_primary DESC, i.sort_order, i.id;

-- ── 7. Nothing may mean anything else than before ───────────────────────────

DO $$
DECLARE
    wrong bigint;
BEGIN
    SELECT count(*) INTO wrong
    FROM _variant_before b
    LEFT JOIN product_variants v ON v.id = b.id
    WHERE v.id IS NULL
       OR b.means IS DISTINCT FROM (
            SELECT string_agg(a.name || '=' || o.value || '/' || coalesce(o.code, ''), ';' ORDER BY a.name, o.value)
              FROM product_variant_values pv
              JOIN variant_attributes a ON a.id = pv.variant_attribute_id
              JOIN variant_attribute_options o ON o.id = pv.variant_attribute_option_id
             WHERE pv.product_variant_id = b.id);
    IF wrong > 0 THEN
        RAISE EXCEPTION 'V114: % varijanti više ne znači isto', wrong;
    END IF;

    SELECT count(*) INTO wrong
    FROM _operation_before b
    FULL JOIN (SELECT ovo.operation_id AS id,
                      string_agg(a.name || '=' || o.value || '/' || coalesce(o.code, ''), ';' ORDER BY a.name, o.value) AS means
                 FROM operation_variant_options ovo
                 JOIN variant_attributes a ON a.id = ovo.variant_attribute_id
                 JOIN variant_attribute_options o ON o.id = ovo.variant_attribute_option_id
                GROUP BY ovo.operation_id) n ON n.id = b.id
    WHERE b.means IS DISTINCT FROM n.means;
    IF wrong > 0 THEN
        RAISE EXCEPTION 'V114: % operacija više nije vezano za iste vrednosti', wrong;
    END IF;

    SELECT (SELECT count(*) FROM product_variant_values pv
              JOIN product_variants v ON v.id = pv.product_variant_id
              JOIN variant_attributes a ON a.id = pv.variant_attribute_id
             WHERE a.product_id IS DISTINCT FROM v.product_id)
         + (SELECT count(*) FROM operation_variant_options ovo
              JOIN operations op ON op.id = ovo.operation_id
              JOIN variant_attributes a ON a.id = ovo.variant_attribute_id
             WHERE a.product_id IS DISTINCT FROM op.product_id)
      INTO wrong;
    IF wrong > 0 THEN
        RAISE EXCEPTION 'V114: % vrednosti pripada drugom proizvodu', wrong;
    END IF;

    SELECT count(*) INTO wrong
    FROM products p
    JOIN product_attribute_values v ON v.product_id = p.id AND btrim(v.value) <> ''
    JOIN product_type_attributes a ON a.id = v.product_type_attribute_id AND a.is_active
                                  AND a.product_type_id = p.product_type_id
    WHERE NOT EXISTS (SELECT 1 FROM product_custom_attributes c
                      WHERE c.product_id = p.id AND lower(c.name) = lower(btrim(a.name)) AND c.value IS NOT NULL);
    IF wrong > 0 THEN
        RAISE EXCEPTION 'V114: % tehničkih podataka nije preneto', wrong;
    END IF;
END $$;
