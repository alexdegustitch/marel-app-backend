-- =============================================================================
-- A product stands directly in its family
-- =============================================================================
-- WHAT CHANGES
--   Five new nullable columns on products; nothing existing is altered:
--
--       family_id      the family the product belongs to
--       base_code      the first half of the "Kod" people read ("CESp/CNT")
--       standard       what it is made and tested to
--       note           free text
--       product_group  a free label products can share, for sorting together
--
-- WHY
--   The type level is being retired (docs/proposals/2026-12-24-katalog-bez-tipa.md):
--   in practice a type and its product are the same thing written twice. Until
--   now a product reached its family, and the first half of its code, only
--   THROUGH a type. From here on it carries both itself.
--
--   · base_code is NOT product_code. product_code is the legacy "šifra" the
--     business no longer uses and stays untouched; the code on every screen is
--     the type's code followed by the product's subtype, and keeps reading the
--     same.
--   · product_group left empty means "the product's own name". That is computed
--     where it is shown, never stored, so it follows a rename.
--   · family_id stays nullable: internal products belong to no family, and
--     products already without a type have none to give. The service requires a
--     family for every NEW product that is not internal.
--
-- BACKFILL
--   Everything comes from the product's type. The group takes the type's name
--   only where the type really gathers products (two or more live ones); a type
--   with a single product would only repeat that product's name.
--   updated_at is left alone — nobody edited these products. The audit trigger
--   stays on.
--
-- ROLLBACK
--   The previous application version runs on this schema unchanged. To drop it:
--       ALTER TABLE products DROP COLUMN family_id, DROP COLUMN base_code,
--           DROP COLUMN standard, DROP COLUMN note, DROP COLUMN product_group;
-- =============================================================================

ALTER TABLE products
    ADD COLUMN family_id     bigint,
    ADD COLUMN base_code     varchar(50),
    ADD COLUMN standard      text,
    ADD COLUMN note          text,
    ADD COLUMN product_group varchar(255);

ALTER TABLE products
    ADD CONSTRAINT fk_products_family
        FOREIGN KEY (family_id) REFERENCES product_families (id),
    ADD CONSTRAINT chk_products_base_code_not_blank
        CHECK (base_code IS NULL OR btrim(base_code) <> ''),
    ADD CONSTRAINT chk_products_group_not_blank
        CHECK (product_group IS NULL OR btrim(product_group) <> '');

COMMENT ON COLUMN products.family_id IS
    'The family the product belongs to. NULL for internal products and for old ones nobody has placed yet.';
COMMENT ON COLUMN products.base_code IS
    'First half of the visible "Kod"; subtype is the second. Not product_code (legacy šifra).';
COMMENT ON COLUMN products.product_group IS
    'Free label shared by related products, for sorting only. NULL = the product''s own name, computed where shown.';

ALTER TABLE products DISABLE TRIGGER trg_03_products_updated_at;

UPDATE products p
SET family_id = t.family_id,
    base_code = btrim(t.code),
    standard  = nullif(btrim(t.standard), ''),
    note      = nullif(concat_ws(E'\n', nullif(btrim(t.description), ''), nullif(btrim(t.note), '')), ''),
    product_group = CASE WHEN (SELECT count(*) FROM products s
                               WHERE s.product_type_id = t.id AND s.archived_at IS NULL) >= 2
                         THEN btrim(t.name) END
FROM product_types t
WHERE t.id = p.product_type_id;

ALTER TABLE products ENABLE TRIGGER trg_03_products_updated_at;

CREATE INDEX idx_products_family ON products (family_id) WHERE family_id IS NOT NULL;
CREATE INDEX idx_products_group_ci ON products (lower(product_group)) WHERE product_group IS NOT NULL;
