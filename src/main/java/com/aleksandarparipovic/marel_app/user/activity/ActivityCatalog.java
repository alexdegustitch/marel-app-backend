package com.aleksandarparipovic.marel_app.user.activity;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static com.aleksandarparipovic.marel_app.user.activity.ActivityEntity.*;

/**
 * Which audited table means what in the activity feed.
 *
 * <p>Pure data, no database: a table is either a thing in its own right
 * ({@link TableSpec#entity()} set — a production order, a product, a shift) or a
 * PART of one, reached through a foreign key ({@link TableSpec#parents()} — an
 * order's line items, an operation's norm). A part never becomes its own event
 * when its whole is in the same save; on its own it reads as "Izmenjen
 * proizvodni nalog · Stavke: dodato 2".
 *
 * <p>{@code rank} decides which row of a save headlines it: lower wins. Requests
 * outrank orders (answering a request touches the order's data, but the act was
 * answering), and a NEW order outranks everything (see {@link #rankOf}).
 *
 * <p>{@code open} marks tables everyone signed in may see in a colleague's feed —
 * orders and requests. The rest (catalogue, workers, kartoni, payroll, settings)
 * only the Direktor and the Administrator see; the owner's rule of 2026-12-13.
 */
public final class ActivityCatalog {

    /** One step from a part to its whole. {@code viaTable}: the column points into that table, resolve further. */
    public record Parent(String column, ActivityEntity entity, String viaTable) {
        static Parent of(String column, ActivityEntity entity) {
            return new Parent(column, entity, null);
        }

        static Parent via(String column, String viaTable) {
            return new Parent(column, null, viaTable);
        }
    }

    public record TableSpec(
            String table,
            ActivityEntity entity,
            List<Parent> parents,
            int rank,
            String partLabel,
            boolean open
    ) {
        public boolean direct() {
            return entity != null;
        }
    }

    private static final Map<String, TableSpec> SPECS = new HashMap<>();

    private static void direct(String table, ActivityEntity entity, int rank, boolean open) {
        SPECS.put(table, new TableSpec(table, entity, List.of(), rank, null, open));
    }

    private static void part(String table, String partLabel, boolean open, Parent... parents) {
        SPECS.put(table, new TableSpec(table, null, List.of(parents), 50, partLabel, open));
    }

    static {
        /* Orders — open to everyone. */
        direct("production_orders", PRODUCTION_ORDER, 10, true);
        direct("sample_orders", SAMPLE_ORDER, 10, true);
        part("production_order_line_items", "Stavke", true, Parent.of("production_order_id", PRODUCTION_ORDER));
        part("production_order_deadlines", "Rokovi", true, Parent.of("production_order_id", PRODUCTION_ORDER));
        part("production_order_line_item_quantities", "Količine", true,
                Parent.via("production_order_line_item_id", "production_order_line_items"));
        part("production_order_line_item_notes", "Napomene stavki", true,
                Parent.via("production_order_line_item_id", "production_order_line_items"));
        part("production_order_recipients", "Primaoci", true, Parent.of("production_order_id", PRODUCTION_ORDER));
        part("production_order_mailing_lists", "Mailing liste", true, Parent.of("production_order_id", PRODUCTION_ORDER));
        part("sample_order_line_items", "Stavke", true, Parent.of("sample_order_id", SAMPLE_ORDER));
        part("sample_order_line_item_quantities", "Količine", true,
                Parent.via("sample_order_line_item_id", "sample_order_line_items"));
        part("sample_order_line_item_notes", "Napomene stavki", true,
                Parent.via("sample_order_line_item_id", "sample_order_line_items"));
        part("sample_order_recipients", "Primaoci", true, Parent.of("sample_order_id", SAMPLE_ORDER));
        part("sample_order_mailing_lists", "Mailing liste", true, Parent.of("sample_order_id", SAMPLE_ORDER));
        part("order_notes", "Beleške", true,
                Parent.of("production_order_id", PRODUCTION_ORDER), Parent.of("sample_order_id", SAMPLE_ORDER));

        /* Requests — open to everyone. */
        direct("production_order_scope_requests", SCOPE_REQUEST, 5, true);
        direct("manufacturing_time_requests", TIME_REQUEST, 5, true);
        direct("product_manufacturing_times", MANUFACTURING_TIME, 8, true);
        part("production_order_scope_request_items", "Stavke zahteva", true, Parent.of("request_id", SCOPE_REQUEST));
        part("production_order_scope_request_operations", "Operacije", true,
                Parent.via("request_item_id", "production_order_scope_request_items"));
        part("product_manufacturing_time_operations", "Operacije", true,
                Parent.of("product_manufacturing_time_id", MANUFACTURING_TIME));

        /* Catalogue. */
        direct("products", PRODUCT, 30, false);
        direct("product_types", PRODUCT_TYPE, 32, false);
        direct("product_families", PRODUCT_FAMILY, 34, false);
        direct("operations", OPERATION, 36, false);
        direct("customers", CUSTOMER, 30, false);
        part("product_variants", "Varijante", false, Parent.of("product_id", PRODUCT));
        part("product_substitutes", "Zamenski proizvodi", false, Parent.of("product_id", PRODUCT));
        part("operation_groups", "Grupe operacija", false, Parent.of("product_id", PRODUCT));
        part("product_custom_attributes", "Atributi", false, Parent.of("product_id", PRODUCT));
        part("product_attribute_values", "Atributi", false, Parent.of("product_id", PRODUCT));
        part("operation_dependencies", "Zavisnosti", false, Parent.of("operation_id", OPERATION));
        part("operation_variant_options", "Vrednosti", false, Parent.of("operation_id", OPERATION));
        part("operation_norm_versions", "Norma", false, Parent.of("operation_id", OPERATION));
        part("product_type_operations", "Šablon operacija", false, Parent.of("product_type_id", PRODUCT_TYPE));
        part("product_type_operation_binding_attributes", "Šablon operacija", false,
                Parent.of("product_type_id", PRODUCT_TYPE));
        part("product_type_operation_dependencies", "Šablon operacija", false,
                Parent.of("product_type_id", PRODUCT_TYPE));
        part("product_type_attributes", "Atributi", false, Parent.of("product_type_id", PRODUCT_TYPE));
        part("images", "Slike", false,
                Parent.of("product_id", PRODUCT),
                Parent.of("product_type_id", PRODUCT_TYPE),
                Parent.of("product_family_id", PRODUCT_FAMILY),
                Parent.of("employee_id", EMPLOYEE),
                Parent.via("product_variant_id", "product_variants"));

        /* People and their working days. */
        direct("employees", EMPLOYEE, 30, false);
        direct("employee_records", KARTON, 20, false);
        direct("work_shifts", SHIFT, 22, false);
        direct("employee_leave_periods", LEAVE, 22, false);
        part("employee_payroll_value_history", "Vrednosti za obračun", false, Parent.of("employee_id", EMPLOYEE));
        part("employee_employment_periods", "Periodi zaposlenja", false, Parent.of("employee_id", EMPLOYEE));
        part("employee_work_category_periods", "Kategorija rada", false, Parent.of("employee_id", EMPLOYEE));
        part("employee_compensation_scheme_history", "Tip obračuna", false, Parent.of("employee_id", EMPLOYEE));
        part("employees_bonus_history", "Kategorija bonusa", false, Parent.of("employee_id", EMPLOYEE));
        part("employee_shift_time_periods", "Radno vreme", false, Parent.of("employee_id", EMPLOYEE));
        part("employee_shift_break_periods", "Pauze", false, Parent.of("employee_id", EMPLOYEE));
        part("employee_auto_operations", "Automatske operacije", false, Parent.of("employee_id", EMPLOYEE));
        part("department_head_periods", "Šef odeljenja", false, Parent.of("employee_id", EMPLOYEE));
        part("work_logs", "Radni unosi", false, Parent.of("work_shift_id", SHIFT));
        part("absence_records", "Odsustva", false, Parent.of("work_shift_id", SHIFT));

        /* Payroll. */
        direct("payroll_runs", PAYROLL_RUN, 20, false);
        direct("payroll_run_items", PAYROLL_ITEM, 24, false);
        part("payroll_adjustments", "Stavke obračuna", false, Parent.of("payroll_run_item_id", PAYROLL_ITEM));
        part("payroll_time_adjustments", "Korekcije vremena", false, Parent.of("payroll_run_item_id", PAYROLL_ITEM));

        /* Settings. */
        direct("app_settings", SETTING, 30, false);
        direct("work_calendar_days", CALENDAR_DAY, 30, false);
    }

    /**
     * Rows that never make an event of their own: bookkeeping that always rides
     * along with something that does (an operation's history row, a file behind
     * an image, the activation of a norm version), or legacy tables.
     */
    public static final Set<String> HIDDEN = Set.of(
            "files",
            "operations_history",
            "operation_norm_activations",
            "product_variant_values",
            "operation_group_former_members",
            "notification_events",
            "notifications_legacy",
            "requests_legacy",
            "manufacturing_time_requests_legacy"
    );

    /** Words for tables the first round shows only as "Izmenjen zapis · …". */
    private static final Map<String, String> RECORD_NAMES = Map.ofEntries(
            Map.entry("departments", "Sektori"),
            Map.entry("shifts", "Smene"),
            Map.entry("work_code_categories", "Kategorije rada"),
            Map.entry("work_code_category_mappings", "Pravila kategorija rada"),
            Map.entry("bonus_categories", "Kategorije bonusa"),
            Map.entry("bonus_category_amount_periods", "Iznosi bonusa"),
            Map.entry("bonus_eligibility_rules", "Pravila bonusa"),
            Map.entry("compensation_schemes", "Tipovi obračuna"),
            Map.entry("mailing_lists", "Mailing liste"),
            Map.entry("mailing_list_members", "Članovi mailing liste"),
            Map.entry("users", "Korisnici"),
            Map.entry("roles", "Uloge"),
            Map.entry("user_registration_requests", "Zahtevi za registraciju"),
            Map.entry("performance_marks", "Ocene"),
            Map.entry("display_name_overrides", "Nazivi po ulozi"),
            Map.entry("variant_attributes", "Atributi varijanti"),
            Map.entry("variant_attribute_options", "Vrednosti atributa"),
            Map.entry("admin_schedule_entries", "Raspored administracije"),
            Map.entry("payroll_adjustment_categories", "Kategorije dodataka"),
            Map.entry("payroll_change_requests", "Zahtevi za izmenu obračuna"),
            Map.entry("payroll_field_access", "Pristup obračunu"),
            Map.entry("monthly_scraps", "Mesečni škart"),
            Map.entry("employee_payroll_value_definitions", "Vrednosti za obračun")
    );

    private ActivityCatalog() {
    }

    public static TableSpec spec(String table) {
        return SPECS.get(table);
    }

    public static boolean hidden(String table) {
        return HIDDEN.contains(table);
    }

    /** Tables a reader who is neither Direktor nor Administrator may see in a colleague's feed. */
    public static Set<String> openTables() {
        return SPECS.values().stream().filter(TableSpec::open).map(TableSpec::table).collect(Collectors.toSet());
    }

    /** A new order headlines its save; otherwise the table's own rank. Unknown tables come last. */
    public static int rankOf(String table, String action) {
        TableSpec spec = SPECS.get(table);
        if (spec == null) return 90;
        if (spec.direct() && "insert".equals(action)
                && (spec.entity() == PRODUCTION_ORDER || spec.entity() == SAMPLE_ORDER)) {
            return 1;
        }
        return spec.rank();
    }

    /** "departments" → "Sektori"; an unnamed table → its name, spaced. */
    public static String recordName(String table) {
        String name = RECORD_NAMES.get(table);
        if (name != null) return name;
        String spaced = table.replace('_', ' ');
        return Character.toUpperCase(spaced.charAt(0)) + spaced.substring(1);
    }
}
