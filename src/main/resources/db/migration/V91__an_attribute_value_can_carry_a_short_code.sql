-- =============================================================================
-- An attribute value can carry a short code
-- =============================================================================
-- WHAT CHANGES
--   · variant_attribute_options gains one nullable column:
--         code varchar(30)
--
-- WHY
--   Template operation names may contain placeholders ("Montaža {Navrtka}
--   {Šraf} šraf"). When a product copies the template, the chosen attribute
--   VALUE fills the placeholder — but a full value ("PA moment navrtka") is
--   too long for an operation name. The owner writes a short code on the
--   value ("PA") and the copy flow inserts the code; a value without a code
--   falls back to its full text.
--
--   Nothing recorded changes meaning: the code is a display/naming shorthand,
--   never an identifier. Uniqueness is NOT enforced on purpose — two values
--   of different attributes may share a code ("OB"), and even within one
--   attribute the šifarnik may legitimately shorten two long values the same
--   way; the VALUE stays the identity (uq_vao_attr_value_ci, untouched).
--
-- AUDIT
--   variant_attribute_options is already in audit_tables (V76); a new column
--   is picked up by the row-image triggers automatically.
ALTER TABLE variant_attribute_options
    ADD COLUMN code varchar(30);

COMMENT ON COLUMN variant_attribute_options.code IS
    'Kratka oznaka vrednosti za umetanje u nazive operacija iz šablona (npr. PA); NULL = koristi se puna vrednost.';
