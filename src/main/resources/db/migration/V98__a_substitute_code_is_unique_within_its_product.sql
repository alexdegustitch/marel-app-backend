-- =============================================================================
-- A substitute's code is unique within its product, not across the system
-- =============================================================================
-- WHAT CHANGES
--   · DROP the global partial unique index uq_product_substitutes_code_ci
--     (one live holder of a code in the whole table).
--   · NEW partial unique index uq_product_substitutes_product_code_ci:
--     one live holder of a code PER PRODUCT, case-insensitively.
--   · The catalogue number is untouched: still unique across the system
--     (uq_product_substitutes_catalog_ci + the cross-table check in services).
--
-- WHY (vlasnik 2026-12-09)
--   · The catalogue number is what identifies a substitute in the whole
--     system; the code only has to tell a product's substitutes apart. Two
--     different products may therefore carry substitutes with the same code,
--     and a substitute may share a code with ANOTHER product. Inside one
--     product the code stays unique — against its other live substitutes
--     (this index) and against the product's own code (services: no index
--     spans the two tables).
--   · Code and catalogue number are now both REQUIRED on a new or edited
--     substitute. That rule lives in the service only — existing rows that
--     carry just one of them stay valid (chk_psub_has_an_identifier keeps
--     requiring at least one) and get the missing field on their next edit.
--
-- NO BACKFILL: relaxing a uniqueness rule cannot be violated by existing data
-- (every row that satisfied the global index satisfies the per-product one).
--
-- ROLLBACK (only while no two live substitutes of different products share a code)
--   DROP INDEX IF EXISTS uq_product_substitutes_product_code_ci;
--   CREATE UNIQUE INDEX uq_product_substitutes_code_ci
--       ON product_substitutes (lower(code))
--       WHERE archived_at IS NULL AND code IS NOT NULL;
-- =============================================================================

DROP INDEX IF EXISTS uq_product_substitutes_code_ci;

CREATE UNIQUE INDEX IF NOT EXISTS uq_product_substitutes_product_code_ci
    ON product_substitutes (product_id, lower(code))
    WHERE archived_at IS NULL AND code IS NOT NULL;

COMMENT ON COLUMN product_substitutes.code IS
    'The substitute''s own code. Unique among the live substitutes of ONE product (uq_product_substitutes_product_code_ci) and different from that product''s own code (services). Other products may use the same code. Required on create/edit since V98 (service rule).';
