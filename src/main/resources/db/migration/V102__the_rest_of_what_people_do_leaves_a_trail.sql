-- =============================================================================
-- V102 — the rest of what people do leaves a trail
--
-- 82 of 129 tables carried trg_audit_logs_*; the newer ones were created
-- without it. This adds the trigger (V12 pattern, as in V97) to the tables
-- that record a person's decision, so the activity feed on the user page has
-- no holes: a note on an order, a changed deadline or quantity, a payroll
-- run's status, a karton, a leave period, a parameter, a calendar day, a
-- manufacturing-time override.
--
-- app_settings was already registered in audit_tables but never triggered,
-- so AppSettingRepository.findInsertAuthors found no author; from now on it does.
--
-- DELIBERATELY LEFT OUT
--   * written by recalculation, not by people (the 20 954-of-33 472 lesson in
--     PayrollRunItemService.markHumanDecision): payroll_run_item_categories,
--     overtime_records, absence_compensations, bonus_min_hours_rules,
--     daily/monthly reports and their queues, work_log_facts
--   * already a history of their own: payroll_run_item_handovers,
--     bonus_min_hours_rule_history, employee_record_updates,
--     employee_payroll_run_item_updates, archive_events
--   * technical: refresh_tokens, user_sessions, outbox_events, notifications,
--     order_reminders (scheduler), email threads, user preferences/views
--   * mailing_list_access: no id column, and audit_trigger_fn reads NEW.id
--
-- No column or table changes; existing rows are untouched. The trail on these
-- tables starts at this migration.
--
-- ROLLBACK
--   DROP TRIGGER IF EXISTS trg_audit_logs_<table> ON public.<table>;  (each)
--   DELETE FROM audit_tables WHERE table_name IN (...)  — except app_settings,
--   which was registered before this migration.
-- =============================================================================

INSERT INTO public.audit_tables (table_name)
SELECT 'order_notes'
WHERE NOT EXISTS (SELECT 1 FROM public.audit_tables a WHERE a.table_name = 'order_notes');

DROP TRIGGER IF EXISTS trg_audit_logs_order_notes ON public.order_notes;
CREATE TRIGGER trg_audit_logs_order_notes
    AFTER INSERT OR DELETE OR UPDATE ON public.order_notes
    FOR EACH ROW EXECUTE FUNCTION public.audit_trigger_fn();

INSERT INTO public.audit_tables (table_name)
SELECT 'production_order_deadlines'
WHERE NOT EXISTS (SELECT 1 FROM public.audit_tables a WHERE a.table_name = 'production_order_deadlines');

DROP TRIGGER IF EXISTS trg_audit_logs_production_order_deadlines ON public.production_order_deadlines;
CREATE TRIGGER trg_audit_logs_production_order_deadlines
    AFTER INSERT OR DELETE OR UPDATE ON public.production_order_deadlines
    FOR EACH ROW EXECUTE FUNCTION public.audit_trigger_fn();

INSERT INTO public.audit_tables (table_name)
SELECT 'production_order_line_item_quantities'
WHERE NOT EXISTS (SELECT 1 FROM public.audit_tables a WHERE a.table_name = 'production_order_line_item_quantities');

DROP TRIGGER IF EXISTS trg_audit_logs_production_order_line_item_quantities ON public.production_order_line_item_quantities;
CREATE TRIGGER trg_audit_logs_production_order_line_item_quantities
    AFTER INSERT OR DELETE OR UPDATE ON public.production_order_line_item_quantities
    FOR EACH ROW EXECUTE FUNCTION public.audit_trigger_fn();

INSERT INTO public.audit_tables (table_name)
SELECT 'production_order_line_item_notes'
WHERE NOT EXISTS (SELECT 1 FROM public.audit_tables a WHERE a.table_name = 'production_order_line_item_notes');

DROP TRIGGER IF EXISTS trg_audit_logs_production_order_line_item_notes ON public.production_order_line_item_notes;
CREATE TRIGGER trg_audit_logs_production_order_line_item_notes
    AFTER INSERT OR DELETE OR UPDATE ON public.production_order_line_item_notes
    FOR EACH ROW EXECUTE FUNCTION public.audit_trigger_fn();

INSERT INTO public.audit_tables (table_name)
SELECT 'sample_order_line_item_quantities'
WHERE NOT EXISTS (SELECT 1 FROM public.audit_tables a WHERE a.table_name = 'sample_order_line_item_quantities');

DROP TRIGGER IF EXISTS trg_audit_logs_sample_order_line_item_quantities ON public.sample_order_line_item_quantities;
CREATE TRIGGER trg_audit_logs_sample_order_line_item_quantities
    AFTER INSERT OR DELETE OR UPDATE ON public.sample_order_line_item_quantities
    FOR EACH ROW EXECUTE FUNCTION public.audit_trigger_fn();

INSERT INTO public.audit_tables (table_name)
SELECT 'sample_order_line_item_notes'
WHERE NOT EXISTS (SELECT 1 FROM public.audit_tables a WHERE a.table_name = 'sample_order_line_item_notes');

DROP TRIGGER IF EXISTS trg_audit_logs_sample_order_line_item_notes ON public.sample_order_line_item_notes;
CREATE TRIGGER trg_audit_logs_sample_order_line_item_notes
    AFTER INSERT OR DELETE OR UPDATE ON public.sample_order_line_item_notes
    FOR EACH ROW EXECUTE FUNCTION public.audit_trigger_fn();

INSERT INTO public.audit_tables (table_name)
SELECT 'payroll_runs'
WHERE NOT EXISTS (SELECT 1 FROM public.audit_tables a WHERE a.table_name = 'payroll_runs');

DROP TRIGGER IF EXISTS trg_audit_logs_payroll_runs ON public.payroll_runs;
CREATE TRIGGER trg_audit_logs_payroll_runs
    AFTER INSERT OR DELETE OR UPDATE ON public.payroll_runs
    FOR EACH ROW EXECUTE FUNCTION public.audit_trigger_fn();

INSERT INTO public.audit_tables (table_name)
SELECT 'payroll_field_access'
WHERE NOT EXISTS (SELECT 1 FROM public.audit_tables a WHERE a.table_name = 'payroll_field_access');

DROP TRIGGER IF EXISTS trg_audit_logs_payroll_field_access ON public.payroll_field_access;
CREATE TRIGGER trg_audit_logs_payroll_field_access
    AFTER INSERT OR DELETE OR UPDATE ON public.payroll_field_access
    FOR EACH ROW EXECUTE FUNCTION public.audit_trigger_fn();

INSERT INTO public.audit_tables (table_name)
SELECT 'employee_records'
WHERE NOT EXISTS (SELECT 1 FROM public.audit_tables a WHERE a.table_name = 'employee_records');

DROP TRIGGER IF EXISTS trg_audit_logs_employee_records ON public.employee_records;
CREATE TRIGGER trg_audit_logs_employee_records
    AFTER INSERT OR DELETE OR UPDATE ON public.employee_records
    FOR EACH ROW EXECUTE FUNCTION public.audit_trigger_fn();

INSERT INTO public.audit_tables (table_name)
SELECT 'employee_leave_periods'
WHERE NOT EXISTS (SELECT 1 FROM public.audit_tables a WHERE a.table_name = 'employee_leave_periods');

DROP TRIGGER IF EXISTS trg_audit_logs_employee_leave_periods ON public.employee_leave_periods;
CREATE TRIGGER trg_audit_logs_employee_leave_periods
    AFTER INSERT OR DELETE OR UPDATE ON public.employee_leave_periods
    FOR EACH ROW EXECUTE FUNCTION public.audit_trigger_fn();

INSERT INTO public.audit_tables (table_name)
SELECT 'app_settings'
WHERE NOT EXISTS (SELECT 1 FROM public.audit_tables a WHERE a.table_name = 'app_settings');

DROP TRIGGER IF EXISTS trg_audit_logs_app_settings ON public.app_settings;
CREATE TRIGGER trg_audit_logs_app_settings
    AFTER INSERT OR DELETE OR UPDATE ON public.app_settings
    FOR EACH ROW EXECUTE FUNCTION public.audit_trigger_fn();

INSERT INTO public.audit_tables (table_name)
SELECT 'work_calendar_days'
WHERE NOT EXISTS (SELECT 1 FROM public.audit_tables a WHERE a.table_name = 'work_calendar_days');

DROP TRIGGER IF EXISTS trg_audit_logs_work_calendar_days ON public.work_calendar_days;
CREATE TRIGGER trg_audit_logs_work_calendar_days
    AFTER INSERT OR DELETE OR UPDATE ON public.work_calendar_days
    FOR EACH ROW EXECUTE FUNCTION public.audit_trigger_fn();

INSERT INTO public.audit_tables (table_name)
SELECT 'product_manufacturing_time_operations'
WHERE NOT EXISTS (SELECT 1 FROM public.audit_tables a WHERE a.table_name = 'product_manufacturing_time_operations');

DROP TRIGGER IF EXISTS trg_audit_logs_product_manufacturing_time_operations ON public.product_manufacturing_time_operations;
CREATE TRIGGER trg_audit_logs_product_manufacturing_time_operations
    AFTER INSERT OR DELETE OR UPDATE ON public.product_manufacturing_time_operations
    FOR EACH ROW EXECUTE FUNCTION public.audit_trigger_fn();
