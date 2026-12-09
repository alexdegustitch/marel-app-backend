-- =============================================================================
-- An image can belong to a product variant
-- =============================================================================
-- WHAT CHANGES
--   One nullable column on images (product_variant_id), the one-owner CHECK
--   extended to count it, and the same pair of partial indexes every other
--   owner has. No table rewrite, no backfill — every existing row already
--   satisfies the new CHECK (its three old owner columns still sum to one).
--
-- WHY
--   The shared images store (V34) carries one owner per row: a family, a type
--   or a product. The owner asked (08.12.2026) for photos of a CONCRETE
--   variant — the PA press-nut version looks different from the Prohrom one —
--   so the variant becomes the fourth owner, same contract as the others:
--   exactly one owner, at most one primary per owner, ordered by sort_order.
--
--   ON DELETE CASCADE like the other owners: variants are archived rather
--   than deleted today, so the cascade is a safety net, not a code path.
--
--   Guarded; replaying is safe.
--
--   · Rollback:
--       ALTER TABLE images DROP CONSTRAINT chk_images_one_owner;
--       ALTER TABLE images ADD CONSTRAINT chk_images_one_owner CHECK (
--           (product_family_id IS NOT NULL)::int
--         + (product_type_id   IS NOT NULL)::int
--         + (product_id        IS NOT NULL)::int = 1);
--       ALTER TABLE images DROP COLUMN product_variant_id;
-- =============================================================================

ALTER TABLE public.images
    ADD COLUMN IF NOT EXISTS product_variant_id bigint;

COMMENT ON COLUMN public.images.product_variant_id IS
    'The variant this image shows (V95) — the fourth owner kind, exclusive with the other three. Photos of the product as a whole stay on product_id.';

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'fk_images_variant'
    ) THEN
        ALTER TABLE public.images
            ADD CONSTRAINT fk_images_variant
                FOREIGN KEY (product_variant_id)
                REFERENCES public.product_variants (id) ON DELETE CASCADE;
    END IF;
END $$;

-- Exactly one owner — now out of four.
ALTER TABLE public.images DROP CONSTRAINT IF EXISTS chk_images_one_owner;
ALTER TABLE public.images ADD CONSTRAINT chk_images_one_owner CHECK (
    (product_family_id  IS NOT NULL)::int
  + (product_type_id    IS NOT NULL)::int
  + (product_id         IS NOT NULL)::int
  + (product_variant_id IS NOT NULL)::int = 1
);

-- At most one primary image per variant; listing a variant's images in order.
CREATE UNIQUE INDEX IF NOT EXISTS uq_images_primary_variant
    ON public.images (product_variant_id)
    WHERE is_primary AND product_variant_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_images_variant
    ON public.images (product_variant_id, sort_order)
    WHERE product_variant_id IS NOT NULL;
