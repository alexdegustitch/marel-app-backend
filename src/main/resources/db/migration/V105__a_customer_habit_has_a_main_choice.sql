-- =============================================================================
-- A customer's habit has a main choice, and may be only a note
-- =============================================================================
-- WHAT CHANGES (customer_frequent_variants, V104)
--   · product_variant_id becomes OPTIONAL. A row without a variant is "for this
--     customer, this product's line usually carries this note" — for products
--     whose type has no variant attributes, or when the note does not depend
--     on the variant. Such a row must carry a note (it would say nothing
--     otherwise), and there is at most one per customer and product.
--   · NEW is_primary: of a customer's rows for one product, the one the order
--     form FILLS IN BY ITSELF the moment that product is picked (variant and
--     note). The others stay one click away. At most one per customer and
--     product — a partial unique index, so two screens racing cannot both win.
--
-- BACKFILL
--   For every (customer, product) the oldest row becomes primary, so a product
--   that already had habits fills in from day one. V104 is not on production;
--   on the dev database this touches the handful of probe rows.
--
-- Nothing else reads this table: orders, payroll and norms are untouched. The
-- composite FK (product_variant_id, product_id) stays as it is — with a NULL
-- variant it is simply not checked (MATCH SIMPLE), which is what we want.
--
-- ROLLBACK
--   DELETE FROM customer_frequent_variants WHERE product_variant_id IS NULL;
--   DROP INDEX uq_cfv_one_note_row_per_product;
--   DROP INDEX uq_cfv_one_primary_per_product;
--   ALTER TABLE customer_frequent_variants
--       DROP CONSTRAINT chk_cfv_variant_or_note,
--       DROP COLUMN is_primary,
--       ALTER COLUMN product_variant_id SET NOT NULL;
-- =============================================================================

ALTER TABLE public.customer_frequent_variants
    ALTER COLUMN product_variant_id DROP NOT NULL,
    ADD COLUMN is_primary boolean NOT NULL DEFAULT false,
    ADD CONSTRAINT chk_cfv_variant_or_note
        CHECK (product_variant_id IS NOT NULL OR note IS NOT NULL);

COMMENT ON COLUMN public.customer_frequent_variants.product_variant_id IS
    'The variant the customer usually orders; NULL = a note-only habit for the product (at most one per customer and product).';
COMMENT ON COLUMN public.customer_frequent_variants.is_primary IS
    'The row the order form fills in by itself when this product is picked for this customer. At most one per customer and product.';

-- One note-only row per customer and product (uq_cfv_customer_variant cannot
-- see NULLs).
CREATE UNIQUE INDEX uq_cfv_one_note_row_per_product
    ON public.customer_frequent_variants (customer_id, product_id)
    WHERE product_variant_id IS NULL;

UPDATE public.customer_frequent_variants c
   SET is_primary = true
 WHERE c.id = (
        SELECT min(o.id)
          FROM public.customer_frequent_variants o
         WHERE o.customer_id = c.customer_id
           AND o.product_id = c.product_id
       );

CREATE UNIQUE INDEX uq_cfv_one_primary_per_product
    ON public.customer_frequent_variants (customer_id, product_id)
    WHERE is_primary;
