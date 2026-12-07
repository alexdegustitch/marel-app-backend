-- =============================================================================
-- An operation can be needed only because of another
-- =============================================================================
-- WHAT CHANGES
--   · operations gains is_conditional (boolean, default false).
--   · NEW table operation_dependencies — okidač → uslovna operacija. Its
--     composite FKs land on uq_operations_id_product, which V24 already made.
--
-- WHY (predlog docs/proposals/2026-12-07-uslovne-operacije-zavisnosti.md)
--   · "Sečenje lima" se radi SAMO kad se štancuje na običnoj presi; HICO presa
--     ga ne treba. Obično i HICO su ista V77 grupa (zamenjive mašine), ali
--     izbor člana menja skup ostalih potrebnih operacija — znanje koje do sada
--     nije postojalo ni u jednoj tabeli.
--   · JEDAN koncept, bez EXCLUDES pravila: uslovna operacija ulazi u zahtev
--     naloga i u vreme izrade samo kroz svoje okidače. Neizabran okidač znači
--     zahtev 0 — "HICO isključuje sečenje" ne treba nikome da se kaže.
--   · Zavisnost NIJE redosled: sort_order i dalje kaže KAD (sečenje pre
--     štancovanja), zavisnost kaže DA LI. Strelica potrebe i strelica vremena
--     legitimno gledaju suprotno.
--   · Članovi grupe dele proizvod, binding, units_per_product i sort_order
--     (SPEC odluka 14) — ali se po zavisnostima RAZLIKUJU: to je cela poenta.
--
-- WHAT THE DATABASE GUARANTEES
--   · okidač i uslovna dokazano pripadaju ISTOM proizvodu (kompozitni FK na
--     novi UNIQUE (id, product_id) — V24/V77 obrazac); standalone operacije
--     (V65, product_id NULL) automatski ne mogu ni na jednu stranu;
--   · nema samoreference; nema dupliranog para;
--   · uslovna se ne briše dok je neko okida (FK bez CASCADE na required
--     strani); brisanje okidača nosi svoje redove (CASCADE).
--   Servis drži ostatak: is_conditional ⇔ postoji red koji je zahteva, okidač
--   nije sâm uslovan (bez lanaca), uslovna nije u grupi niti default.
--
-- ROLLBACK
--   DROP TABLE operation_dependencies;
--   ALTER TABLE operations DROP COLUMN is_conditional;
--   DELETE FROM audit_tables WHERE table_name = 'operation_dependencies';
-- =============================================================================

ALTER TABLE operations
    ADD COLUMN is_conditional boolean NOT NULL DEFAULT false;

COMMENT ON COLUMN operations.is_conditional IS
    'Uslovna operacija ulazi u zahtev naloga i u vreme izrade SAMO kroz svoje okidače (operation_dependencies). false = obična operacija, kao sve pre V89.';

CREATE TABLE operation_dependencies (
    id                    bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    operation_id          bigint      NOT NULL,   -- okidač (Štancovanje obično)
    required_operation_id bigint      NOT NULL,   -- uslovna (Sečenje lima)
    product_id            bigint      NOT NULL,
    created_at            timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uq_od_pair UNIQUE (operation_id, required_operation_id),
    CONSTRAINT chk_od_no_self CHECK (operation_id <> required_operation_id),
    CONSTRAINT fk_od_trigger  FOREIGN KEY (operation_id, product_id)
        REFERENCES operations (id, product_id) ON DELETE CASCADE,
    CONSTRAINT fk_od_required FOREIGN KEY (required_operation_id, product_id)
        REFERENCES operations (id, product_id)
);

COMMENT ON TABLE operation_dependencies IS
    'Okidač → uslovna operacija: uslovna postoji samo za komade koji prolaze kroz okidač. Smer POTREBE, ne smer vremena — redosled i dalje nosi operations.sort_order. Više okidača za istu uslovnu = OR (zahtev se sabira).';

-- "Ko me okida" — smer koji čitaju napredak naloga i vreme izrade.
CREATE INDEX ix_od_required
    ON operation_dependencies (required_operation_id, operation_id);

-- ── Auditing (V12 pattern; operations itself has been audited since V12) ─────

INSERT INTO public.audit_tables (table_name)
SELECT 'operation_dependencies'
WHERE NOT EXISTS (
    SELECT 1 FROM public.audit_tables a WHERE a.table_name = 'operation_dependencies'
);

DROP TRIGGER IF EXISTS trg_audit_logs_operation_dependencies ON public.operation_dependencies;
CREATE TRIGGER trg_audit_logs_operation_dependencies
    AFTER INSERT OR DELETE OR UPDATE ON public.operation_dependencies
    FOR EACH ROW EXECUTE FUNCTION public.audit_trigger_fn();
