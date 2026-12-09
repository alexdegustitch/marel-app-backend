-- =============================================================================
-- A manufacturing-time request names the variant it asks about
-- =============================================================================
-- WHAT CHANGES
--   One nullable column on manufacturing_time_requests (product_variant_id),
--   the same composite FK the order lines and the times carry (V78) — it
--   proves the variant belongs to the request's product — and a partial
--   index. Existing requests raised on an order line copy that line's variant;
--   every other request stays NULL (= the product as a whole). Nothing is
--   deleted or rewritten beyond that one column.
--
-- WHY
--   The owner asked (09.12.2026) that a request for a product with variants
--   remembers WHICH variant — the chosen attribute values — so the processor
--   opening it on "Vreme izrade" lands on the right operations without asking.
--   A variant IS its set of values (signature), so the variant id is exactly
--   "the values"; the service makes one by find-or-create when a standalone
--   request picks a combination nobody ordered yet.
--
--   Not updatable in the entity, like the product and the occasion: what was
--   asked about is a fact of the request.
--
--   Guarded; replaying is safe.
--
--   · Rollback:
--       ALTER TABLE manufacturing_time_requests DROP COLUMN product_variant_id;
-- =============================================================================

ALTER TABLE public.manufacturing_time_requests
    ADD COLUMN IF NOT EXISTS product_variant_id bigint;

COMMENT ON COLUMN public.manufacturing_time_requests.product_variant_id IS
    'The variant the request asks about (V96). NULL = the product as a whole, or a product without variants. Raised on an order line: that line''s variant. The composite FK proves the variant belongs to the request''s product.';

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'fk_mtr_variant_of_product'
    ) THEN
        ALTER TABLE public.manufacturing_time_requests
            ADD CONSTRAINT fk_mtr_variant_of_product
                FOREIGN KEY (product_variant_id, product_id)
                REFERENCES public.product_variants (id, product_id);
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS ix_mtr_variant
    ON public.manufacturing_time_requests (product_variant_id)
    WHERE product_variant_id IS NOT NULL;

-- Requests raised on an order line already know their variant: the line's.
UPDATE public.manufacturing_time_requests r
   SET product_variant_id = li.product_variant_id
  FROM public.production_order_line_items li
 WHERE r.production_order_line_item_id = li.id
   AND r.product_variant_id IS NULL
   AND li.product_variant_id IS NOT NULL
   AND li.product_id = r.product_id;

UPDATE public.manufacturing_time_requests r
   SET product_variant_id = li.product_variant_id
  FROM public.sample_order_line_items li
 WHERE r.sample_order_line_item_id = li.id
   AND r.product_variant_id IS NULL
   AND li.product_variant_id IS NOT NULL
   AND li.product_id = r.product_id;
