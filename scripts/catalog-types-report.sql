-- What the move from types to products (V114) leaves behind. Read only.
--     psql ... -f scripts/catalog-types-report.sql
-- Run BEFORE V114 to see it coming, or after to list it.

\echo '== Atributi varijanti koje ne koristi nijedan proizvod (tip ima vise proizvoda) =='
SELECT f.name AS porodica, t.name AS tip, a.name AS atribut,
       (SELECT string_agg(o.value, ', ' ORDER BY o.sort_order, o.value)
          FROM variant_attribute_options o WHERE o.variant_attribute_id = a.id AND o.archived_at IS NULL) AS vrednosti
FROM variant_attributes a
JOIN product_types t ON t.id = a.product_type_id
JOIN product_families f ON f.id = t.family_id
WHERE a.archived_at IS NULL
  AND 1 <> (SELECT count(*) FROM products p WHERE p.product_type_id = t.id AND p.archived_at IS NULL)
  AND NOT EXISTS (SELECT 1 FROM variant_attributes s WHERE s.product_type_id = t.id
                    AND (EXISTS (SELECT 1 FROM product_variant_values v WHERE v.variant_attribute_id = s.id)
                      OR EXISTS (SELECT 1 FROM operation_variant_options v WHERE v.variant_attribute_id = s.id)))
ORDER BY 1, 2, 3;

\echo '== Sabloni ciji nijedan proizvod nema operacije (sablon nema odakle da se kopira) =='
SELECT f.name AS porodica, t.name AS tip, count(*) AS operacija_u_sablonu
FROM product_type_operations pto
JOIN product_types t ON t.id = pto.product_type_id
JOIN product_families f ON f.id = t.family_id
WHERE pto.is_active
  AND NOT EXISTS (SELECT 1 FROM operations o JOIN products p ON p.id = o.product_id
                  WHERE p.product_type_id = t.id AND o.archived_at IS NULL)
GROUP BY 1, 2 ORDER BY 1, 2;
