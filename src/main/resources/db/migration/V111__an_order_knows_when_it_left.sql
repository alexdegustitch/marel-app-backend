-- =============================================================================
-- An order knows the day it was delivered
-- =============================================================================
-- WHY
--   The boards read updated_at as "isporučeno", so any later correction of a
--   delivered order moved its delivery to the day of the correction.
--
-- WHAT CHANGES
--   · production_orders.delivered_at — when the order became DELIVERED
--   · sample_orders.closed_at        — when the sample order was closed
--
-- EXISTING DATA
--   Filled from the audit trail, which recorded the change of status with its
--   moment. Where the trail has no such row, updated_at is used — the same value
--   the boards show today. No other column moves: the triggers that stamp
--   updated_at and write the audit trail are off for the fill, so no order looks
--   as if somebody edited it now.
--
-- ROLLBACK
--   ALTER TABLE production_orders DROP COLUMN delivered_at;
--   ALTER TABLE sample_orders DROP COLUMN closed_at;
-- =============================================================================

ALTER TABLE production_orders ADD COLUMN delivered_at timestamptz;
ALTER TABLE sample_orders ADD COLUMN closed_at timestamptz;

ALTER TABLE production_orders DISABLE TRIGGER USER;
ALTER TABLE sample_orders DISABLE TRIGGER USER;

UPDATE production_orders po
SET delivered_at = COALESCE(
        (SELECT max(al.change_time)
         FROM audit_logs al
         JOIN audit_tables t ON t.id = al.table_id
         WHERE t.table_name = 'production_orders'
           AND al.record_id = po.id
           AND al.changes -> 'status' ->> 'new' = 'DELIVERED'),
        po.updated_at, po.created_at)
WHERE po.status = 'DELIVERED';

UPDATE sample_orders so
SET closed_at = COALESCE(
        (SELECT max(al.change_time)
         FROM audit_logs al
         JOIN audit_tables t ON t.id = al.table_id
         WHERE t.table_name = 'sample_orders'
           AND al.record_id = so.id
           AND lower(al.changes -> 'status' ->> 'new') = 'closed'),
        so.updated_at, so.created_at)
WHERE lower(so.status) = 'closed';

ALTER TABLE production_orders ENABLE TRIGGER USER;
ALTER TABLE sample_orders ENABLE TRIGGER USER;
