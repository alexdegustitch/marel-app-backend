-- =============================================================================
-- An operation name repeats for another value set
-- =============================================================================
-- WHAT CHANGES
--   · operations gains binding_signature text NOT NULL DEFAULT '' — the ids of
--     the bound attribute values (operation_variant_options), sorted and
--     joined: '6', '5,12'. '' = the operation applies to every variant.
--   · uq_operations_product_op_name_ci (product_id, lower(op_name)) is
--     REPLACED by uq_operations_product_op_name_binding_ci
--     (product_id, lower(op_name), binding_signature).
--
-- WHY
--   A product with variants legitimately needs the same step once per value:
--   "Livenje" for Navrtka Z duga AND "Livenje" for Navrtka Z. The old index
--   forbade the second one by name alone, so the add-operations cart skipped
--   it silently. What is a real duplicate is the same name for the SAME set of
--   values — that stays forbidden.
--
--   The signature is a derived copy of operation_variant_options, kept here
--   only because a unique index can cover the columns of one table. The
--   application writes it wherever the binding is written
--   (OperationService.applyBinding and the copy flow); nothing else writes
--   bindings.
--
-- WHAT STAYS
--   · The index is still FULL (archived rows count), as V80 relies on.
--   · Standalone operations (product_id NULL) keep their own
--     uq_operations_standalone_op_name_ci (V65); they carry no binding.
--   · No name, norm or history changes.
--
-- AUDIT
--   operations is in audit_tables; the backfill UPDATE is recorded by the
--   existing triggers like any other.
ALTER TABLE operations
    ADD COLUMN binding_signature text NOT NULL DEFAULT '';

COMMENT ON COLUMN operations.binding_signature IS
    'Sortirani id-jevi vezanih vrednosti atributa (operation_variant_options), npr. "5,12"; prazno = sve varijante. Izvedena kopija za pravilo jedinstvenosti naziva.';

UPDATE operations o
   SET binding_signature = s.signature
  FROM (SELECT operation_id,
               string_agg(variant_attribute_option_id::text, ',' ORDER BY variant_attribute_option_id) AS signature
          FROM operation_variant_options
         GROUP BY operation_id) s
 WHERE s.operation_id = o.id;

DROP INDEX uq_operations_product_op_name_ci;

CREATE UNIQUE INDEX uq_operations_product_op_name_binding_ci
    ON operations (product_id, lower(op_name), binding_signature);
