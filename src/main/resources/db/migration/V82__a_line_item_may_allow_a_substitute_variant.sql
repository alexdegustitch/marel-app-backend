-- =============================================================================
-- A line item may allow a substitute variant
-- =============================================================================
-- WHAT CHANGES
--   Five columns on production_order_line_items, no table rewrite, no backfill:
--
--       substitution_allowed            boolean NOT NULL DEFAULT false
--       substituted_from_line_item_id   bigint  (self-FK)
--       substituted_at                  timestamptz
--       substituted_by                  bigint  (FK users)
--       substitution_note               text
--
-- WHY
--   Some customers accept ANY other variant of the ordered product when the
--   requested one cannot be finished in time. That is a property of the LINE
--   (substitution_allowed — the form sets it per stavka, no customer default).
--   The substitution itself is the existing rule "a different variant is a
--   different line" (SPEC odluka 10) made auditable: the original line's
--   quantity is reduced IN PLACE (so its id — and with it the submitted
--   razrada — survives), and a NEW line carries the remainder in the chosen
--   substitute variant, pointing back at the line it replaces, with who, when
--   and why. The original is never deleted: the customer's original request
--   stays readable on the order.
--
-- ROLLBACK
--   ALTER TABLE production_order_line_items
--       DROP COLUMN substitution_note,
--       DROP COLUMN substituted_by,
--       DROP COLUMN substituted_at,
--       DROP COLUMN substituted_from_line_item_id,
--       DROP COLUMN substitution_allowed;
-- =============================================================================

ALTER TABLE production_order_line_items
    ADD COLUMN substitution_allowed boolean NOT NULL DEFAULT false,
    ADD COLUMN substituted_from_line_item_id bigint,
    ADD COLUMN substituted_at timestamptz,
    ADD COLUMN substituted_by bigint,
    ADD CONSTRAINT fk_poli_substituted_from
        FOREIGN KEY (substituted_from_line_item_id)
        REFERENCES production_order_line_items (id),
    ADD CONSTRAINT fk_poli_substituted_by
        FOREIGN KEY (substituted_by)
        REFERENCES users (id),
    ADD COLUMN substitution_note text;

COMMENT ON COLUMN production_order_line_items.substitution_allowed IS
    'The customer accepts any other variant of this product on this line when the ordered one cannot be finished in time. Set per line by the order form; no customer-level default.';
COMMENT ON COLUMN production_order_line_items.substituted_from_line_item_id IS
    'Set on a line CREATED BY a substitution: the line whose remainder this line carries in another variant. The original line stays active with its quantity reduced in place, so its id (and the razrada submitted against it) survives.';
COMMENT ON COLUMN production_order_line_items.substituted_at IS
    'When the substitution that created this line happened.';
COMMENT ON COLUMN production_order_line_items.substituted_by IS
    'Who performed the substitution that created this line.';
COMMENT ON COLUMN production_order_line_items.substitution_note IS
    'Why the substitution happened, in the performer''s words. Optional.';

-- Postgres does not index FK columns by itself; the "which line replaced me"
-- lookup and the users FK check on delete do.
CREATE INDEX ix_poli_substituted_from ON production_order_line_items (substituted_from_line_item_id)
    WHERE substituted_from_line_item_id IS NOT NULL;
