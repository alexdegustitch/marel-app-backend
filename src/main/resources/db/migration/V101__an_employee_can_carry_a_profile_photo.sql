-- =============================================================================
-- An employee can carry a profile photo
-- =============================================================================
-- WHAT CHANGES
--   One nullable column on images (employee_id), the one-owner CHECK extended
--   to count it, and the same pair of partial indexes every other owner has.
--   No table rewrite, no backfill — every existing row already satisfies the
--   new CHECK (its four old owner columns still sum to one).
--
-- WHY
--   The owner asked (12.12.2026) for a profile photo on the worker's page.
--   The shared images store (V34/V35/V95) already handles upload, storage,
--   thumbnails and orphan cleanup, so the employee becomes its fifth owner
--   under the same contract: exactly one owner per row. An employee carries
--   ONE photo — attaching another replaces it (ImageService), like a type.
--
--   ON DELETE CASCADE like the other owners. Deleting an employee detaches
--   the photo through ImageService first, so the stored file goes with it;
--   the cascade is a safety net.
--
--   Guarded; replaying is safe.
--
--   · Rollback:
--       DELETE FROM images WHERE employee_id IS NOT NULL;
--       ALTER TABLE images DROP CONSTRAINT chk_images_one_owner;
--       ALTER TABLE images ADD CONSTRAINT chk_images_one_owner CHECK (
--           (product_family_id  IS NOT NULL)::int
--         + (product_type_id    IS NOT NULL)::int
--         + (product_id         IS NOT NULL)::int
--         + (product_variant_id IS NOT NULL)::int = 1);
--       ALTER TABLE images DROP COLUMN employee_id;
-- =============================================================================

ALTER TABLE public.images
    ADD COLUMN IF NOT EXISTS employee_id bigint;

COMMENT ON COLUMN public.images.employee_id IS
    'The employee this profile photo shows (V101) — the fifth owner kind, exclusive with the others. One per employee, enforced by ImageService.';

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'fk_images_employee'
    ) THEN
        ALTER TABLE public.images
            ADD CONSTRAINT fk_images_employee
                FOREIGN KEY (employee_id)
                REFERENCES public.employees (id) ON DELETE CASCADE;
    END IF;
END $$;

-- Exactly one owner — now out of five.
ALTER TABLE public.images DROP CONSTRAINT IF EXISTS chk_images_one_owner;
ALTER TABLE public.images ADD CONSTRAINT chk_images_one_owner CHECK (
    (product_family_id  IS NOT NULL)::int
  + (product_type_id    IS NOT NULL)::int
  + (product_id         IS NOT NULL)::int
  + (product_variant_id IS NOT NULL)::int
  + (employee_id        IS NOT NULL)::int = 1
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_images_primary_employee
    ON public.images (employee_id)
    WHERE is_primary AND employee_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_images_employee
    ON public.images (employee_id, sort_order)
    WHERE employee_id IS NOT NULL;
