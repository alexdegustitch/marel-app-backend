-- =============================================================================
-- After how many days without work a product or an operation counts as unused
-- =============================================================================
-- WHAT CHANGES
--   Two app_settings keys, read by the control board's "Ne koristi se" lists and
--   tunable in Parametri. Display thresholds only; nothing is paid, archived or
--   calculated from them.
--
-- EXISTING DATA
--   Nothing altered; two rows inserted if absent.
--
-- ROLLBACK
--   DELETE FROM app_settings WHERE setting_key IN
--     ('dashboard_unused_product_days', 'dashboard_unused_operation_days');
-- =============================================================================

INSERT INTO app_settings (
    setting_key, value_type, setting_value_numeric, unit, display_text, description,
    is_active, affects_payroll, valid_from
)
SELECT v.key, 'number', v.value, 'dana', v.display_text, v.description, true, false, now()
FROM (VALUES
    ('dashboard_unused_product_days', 90::numeric,
     'Kontrolna tabla — proizvod se ne koristi',
     'Posle koliko dana bez rada i bez otvorenog naloga se proizvod prijavljuje kao nekorišćen. Samo prikaz na kontrolnoj tabli — ne utiče na obračun.'),
    ('dashboard_unused_operation_days', 60::numeric,
     'Kontrolna tabla — operacija se ne koristi',
     'Posle koliko dana bez unosa se operacija prijavljuje kao nekorišćena. Samo prikaz na kontrolnoj tabli — ne utiče na obračun.')
) AS v(key, value, display_text, description)
WHERE NOT EXISTS (
    SELECT 1 FROM app_settings s WHERE s.setting_key = v.key
);
