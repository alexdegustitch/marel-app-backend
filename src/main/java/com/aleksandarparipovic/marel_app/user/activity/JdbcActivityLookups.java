package com.aleksandarparipovic.marel_app.user.activity;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.sql.Date;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * {@link ActivityLookups} over the live tables, remembered for one page.
 *
 * <p>One small query per distinct thing a page names (a page names at most a few
 * dozen), cached, so twenty edits of one order cost one lookup. Created per
 * request, never shared: the cache must not outlive the page it serves.
 *
 * <p>The links are the routes the frontend already reads — {@code src/ui/Router.tsx}
 * and its deep-link helpers ({@code requestHref}, {@code kartonHref},
 * {@code payrollHref}); nothing new is invented here.
 */
final class JdbcActivityLookups implements ActivityLookups {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final DateTimeFormatter DAY_MONTH = DateTimeFormatter.ofPattern("dd.MM.");
    private static final String[] MONTHS = {
            "januar", "februar", "mart", "april", "maj", "jun",
            "jul", "avgust", "septembar", "oktobar", "novembar", "decembar"
    };
    /** Table and column names reach SQL only from {@link ActivityCatalog}; this is a second guard. */
    private static final Pattern IDENTIFIER = Pattern.compile("[a-z_]+");
    private static final String EMPLOYEE_NAME =
            "coalesce(nullif(e.full_name, ''), trim(coalesce(e.first_name, '') || ' ' || coalesce(e.last_name, '')))";

    private final NamedParameterJdbcTemplate jdbc;
    private final Map<String, Optional<Described>> described = new HashMap<>();
    private final Map<String, Optional<Long>> columns = new HashMap<>();
    private final Map<String, Optional<JsonNode>> lastRows = new HashMap<>();
    private static final ObjectMapper JSON = new ObjectMapper();

    JdbcActivityLookups(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Described describe(ActivityEntity entity, long id) {
        return described.computeIfAbsent(entity + "#" + id, k -> Optional.ofNullable(load(entity, id))).orElse(null);
    }

    @Override
    public Long column(String table, long id, String column) {
        if (!IDENTIFIER.matcher(table).matches() || !IDENTIFIER.matcher(column).matches()) return null;
        return columns.computeIfAbsent(table + "#" + id + "#" + column, k -> {
            List<Long> found = jdbc.query("SELECT " + column + " FROM " + table + " WHERE id = :id",
                    new MapSqlParameterSource("id", id), (rs, i) -> (Long) rs.getObject(1, Long.class));
            return found.isEmpty() ? Optional.empty() : Optional.ofNullable(found.get(0));
        }).orElse(null);
    }

    /** Served by idx_audit_logs_record_latest (table_id, record_id, change_time DESC). */
    @Override
    public JsonNode lastKnownRow(String table, long id) {
        return lastRows.computeIfAbsent(table + "#" + id, k -> {
            List<String> found = jdbc.query("""
                    SELECT l.changes::text
                    FROM audit_logs l
                    JOIN audit_tables t ON t.id = l.table_id
                    JOIN audit_actions a ON a.id = l.action_id
                    WHERE t.table_name = :table AND l.record_id = :id AND a.action_name IN ('insert', 'delete')
                    ORDER BY l.change_time DESC, l.id DESC
                    LIMIT 1""", new MapSqlParameterSource("table", table).addValue("id", id),
                    (rs, i) -> rs.getString(1));
            if (found.isEmpty() || found.get(0) == null) return Optional.empty();
            try {
                return Optional.of(JSON.readTree(found.get(0)));
            } catch (Exception e) {
                return Optional.empty();
            }
        }).orElse(null);
    }

    private Described load(ActivityEntity entity, long id) {
        return switch (entity) {
            case PRODUCTION_ORDER -> one("SELECT code, name FROM production_orders WHERE id = :id", id,
                    r -> new Described(join(r.get("code"), r.get("name")), "/app/production-orders/" + id));
            case SAMPLE_ORDER -> one("SELECT code, name FROM sample_orders WHERE id = :id", id,
                    r -> new Described(join(r.get("code"), r.get("name")), "/app/sample-orders/" + id));
            case SCOPE_REQUEST -> one("""
                    SELECT po.code, po.name FROM production_order_scope_requests r
                    LEFT JOIN production_orders po ON po.id = r.production_order_id
                    WHERE r.id = :id""", id,
                    r -> new Described(orElse(join(r.get("code"), r.get("name")), "Zahtev #" + id),
                            "/app/requests?scopeRequestId=" + id));
            case TIME_REQUEST -> one("""
                    SELECT p.product_name FROM manufacturing_time_requests r
                    LEFT JOIN products p ON p.id = r.product_id
                    WHERE r.id = :id""", id,
                    r -> new Described(orElse(text(r.get("product_name")), "Zahtev #" + id),
                            "/app/requests?requestId=" + id));
            case MANUFACTURING_TIME -> one("""
                    SELECT coalesce(m.product_name, p.product_name) AS name, m.product_id
                    FROM product_manufacturing_times m LEFT JOIN products p ON p.id = m.product_id
                    WHERE m.id = :id""", id,
                    r -> new Described(orElse(text(r.get("name")), "Vreme izrade #" + id),
                            r.get("product_id") == null ? null : "/app/products/" + r.get("product_id")));
            case PRODUCT -> one("SELECT product_name FROM products WHERE id = :id", id,
                    r -> new Described(orElse(text(r.get("product_name")), "#" + id), "/app/products/" + id));
            case PRODUCT_TYPE -> one("SELECT name FROM product_types WHERE id = :id", id,
                    r -> new Described(orElse(text(r.get("name")), "#" + id), "/app/product-types/" + id));
            case PRODUCT_FAMILY -> one("SELECT name FROM product_families WHERE id = :id", id,
                    r -> new Described(orElse(text(r.get("name")), "#" + id), "/app/product-families/" + id));
            case OPERATION -> one("SELECT op_name FROM operations WHERE id = :id", id,
                    r -> new Described(orElse(text(r.get("op_name")), "#" + id), "/app/operations/" + id));
            case CUSTOMER -> one("SELECT name FROM customers WHERE id = :id", id,
                    r -> new Described(orElse(text(r.get("name")), "#" + id), "/app/customers/" + id));
            case EMPLOYEE -> one("SELECT " + EMPLOYEE_NAME + " AS name FROM employees e WHERE e.id = :id", id,
                    r -> new Described(orElse(text(r.get("name")), "#" + id), "/app/employees/" + id));
            case KARTON -> one("SELECT " + EMPLOYEE_NAME + " AS name, k.start_date FROM employee_records k "
                            + "JOIN employees e ON e.id = k.employee_id WHERE k.id = :id", id,
                    r -> new Described(join(text(r.get("name")), month(date(r.get("start_date")))),
                            "/app/employee-records?employeeRecordId=" + id));
            case SHIFT -> one("SELECT " + EMPLOYEE_NAME + " AS name, s.work_date, s.employee_record_id "
                            + "FROM work_shifts s JOIN employees e ON e.id = s.employee_id WHERE s.id = :id", id,
                    r -> {
                        LocalDate day = date(r.get("work_date"));
                        Object record = r.get("employee_record_id");
                        String path = record == null ? null
                                : "/app/employee-records?employeeRecordId=" + record
                                + (day == null ? "" : "&date=" + day) + "&shift=" + id;
                        return new Described(join(text(r.get("name")), day == null ? null : day.format(DATE)), path);
                    });
            case LEAVE -> one("SELECT " + EMPLOYEE_NAME + " AS name, l.date_from, l.date_to, l.employee_id "
                            + "FROM employee_leave_periods l JOIN employees e ON e.id = l.employee_id WHERE l.id = :id", id,
                    r -> {
                        LocalDate from = date(r.get("date_from"));
                        LocalDate to = date(r.get("date_to"));
                        String span = from == null ? null
                                : to == null || to.equals(from) ? from.format(DATE)
                                : from.format(DAY_MONTH) + " – " + to.format(DATE);
                        return new Described(join(text(r.get("name")), span),
                                "/app/employees-calendars/" + r.get("employee_id"));
                    });
            case PAYROLL_RUN -> one("SELECT report_month, report_year FROM payroll_runs WHERE id = :id", id,
                    r -> {
                        Integer m = number(r.get("report_month"));
                        Integer y = number(r.get("report_year"));
                        String label = m == null || y == null ? "Obračun #" + id : "Obračun · " + MONTHS[m - 1] + " " + y;
                        String path = m == null || y == null ? null
                                : "/app/monthly-payroll-records?month=" + m + "&year=" + y;
                        return new Described(label, path);
                    });
            case PAYROLL_ITEM -> one("SELECT " + EMPLOYEE_NAME + " AS name, i.period, i.monthly_report_id, i.employee_id "
                            + "FROM payroll_run_items i JOIN employees e ON e.id = i.employee_id WHERE i.id = :id", id,
                    r -> {
                        Object report = r.get("monthly_report_id");
                        String path = report == null ? null
                                : "/app/employee-payroll?monthlyReportId=" + report + "&employeeId=" + r.get("employee_id");
                        return new Described(join(text(r.get("name")), month(date(r.get("period")))), path);
                    });
            case SETTING -> one("SELECT coalesce(nullif(description, ''), setting_key) AS name FROM app_settings WHERE id = :id",
                    id, r -> new Described(orElse(text(r.get("name")), "#" + id), "/app/settings/parameters"));
            case CALENDAR_DAY -> one("SELECT calendar_date, label FROM work_calendar_days WHERE id = :id", id,
                    r -> {
                        LocalDate day = date(r.get("calendar_date"));
                        return new Described(orElse(join(day == null ? null : day.format(DATE), text(r.get("label"))), "#" + id),
                                "/app/settings/work-calendar");
                    });
            case DEPARTMENT -> named("SELECT name FROM departments WHERE id = :id", id, SIFARNICI);
            case SHIFT_TYPE -> one("SELECT name, shift_code FROM shifts WHERE id = :id", id,
                    r -> new Described(orElse(join(r.get("shift_code"), r.get("name")), "#" + id), SIFARNICI));
            case WORK_CATEGORY -> one("SELECT category_no, category_name FROM work_code_categories WHERE id = :id", id,
                    r -> new Described(orElse(join(r.get("category_no"), r.get("category_name")), "#" + id), SIFARNICI));
            case WORK_CATEGORY_MAPPING_TYPE ->
                    named("SELECT name FROM work_code_category_mapping_types WHERE id = :id", id, SIFARNICI);
            case BONUS_CATEGORY -> named("SELECT category_name AS name FROM bonus_categories WHERE id = :id", id, SIFARNICI);
            case MONTHLY_BONUS_RULE -> one("SELECT period FROM bonus_eligibility_rules WHERE id = :id", id,
                    r -> new Described(orElse(month(date(r.get("period"))), "#" + id), "/app/settings/monthly-bonuses"));
            case COMPENSATION_SCHEME -> named("SELECT name FROM compensation_schemes WHERE id = :id", id, SIFARNICI);
            case PAYROLL_CATEGORY -> named("SELECT name FROM payroll_adjustment_categories WHERE id = :id", id, SIFARNICI);
            case PAYROLL_SECTION -> named("SELECT name FROM payroll_adjustment_sections WHERE id = :id", id, null);
            case TIME_ADJUSTMENT_CATEGORY ->
                    named("SELECT name FROM payroll_time_adjustment_categories WHERE id = :id", id, null);
            case PAYROLL_VALUE_DEFINITION ->
                    named("SELECT name FROM employee_payroll_value_definitions WHERE id = :id", id, null);
            case PAYROLL_CHANGE_REQUEST -> one("SELECT " + EMPLOYEE_NAME + " AS name, i.period "
                            + "FROM payroll_change_requests q JOIN payroll_run_items i ON i.id = q.payroll_run_item_id "
                            + "JOIN employees e ON e.id = i.employee_id WHERE q.id = :id", id,
                    r -> new Described(orElse(join(text(r.get("name")), month(date(r.get("period")))), "Zahtev #" + id),
                            "/app/requests?payrollChangeRequestId=" + id));
            case PAYROLL_ACCESS -> one("SELECT a.field_code, coalesce(r.display_name, a.role_name) AS role "
                            + "FROM payroll_field_access a LEFT JOIN roles r ON r.role_name = a.role_name WHERE a.id = :id", id,
                    r -> new Described(orElse(join(r.get("field_code"), r.get("role")), "#" + id),
                            "/app/settings/payroll-access"));
            case PERFORMANCE_MARK -> named("SELECT mark AS name FROM performance_marks WHERE id = :id", id, SIFARNICI);
            case ROLE -> named("SELECT coalesce(display_name, role_name) AS name FROM roles WHERE id = :id", id, SIFARNICI);
            case USER_ACCOUNT -> named("SELECT coalesce(nullif(display_name, ''), nullif(full_name, ''), username) AS name "
                    + "FROM users WHERE id = :id", id, "/app/users/" + id);
            case REGISTRATION -> one("SELECT coalesce(nullif(u.full_name, ''), u.username) AS name "
                            + "FROM user_registration_requests q LEFT JOIN users u ON u.id = q.user_id WHERE q.id = :id", id,
                    r -> new Described(orElse(text(r.get("name")), "Zahtev #" + id),
                            "/app/requests?registrationRequestId=" + id));
            /* Mailing lists are personal (the owner's screen is their profile); no page to open someone else's. */
            case MAILING_LIST -> named("SELECT name FROM mailing_lists WHERE id = :id", id, null);
            case ADMIN_SCHEDULE -> one("SELECT coalesce(nullif(u.full_name, ''), u.username) AS name, a.work_date "
                            + "FROM admin_schedule_entries a LEFT JOIN users u ON u.id = a.user_id WHERE a.id = :id", id,
                    r -> {
                        LocalDate day = date(r.get("work_date"));
                        return new Described(orElse(join(text(r.get("name")), day == null ? null : day.format(DATE)), "#" + id),
                                "/app/settings/admin-schedule");
                    });
            case MONTHLY_SCRAP -> one("SELECT o.op_name, s.period FROM monthly_scraps s "
                            + "LEFT JOIN operations o ON o.id = s.operation_id WHERE s.id = :id", id,
                    r -> {
                        LocalDate period = date(r.get("period"));
                        String path = period == null ? null
                                : "/app/monthly-records?month=" + period.getMonthValue() + "&year=" + period.getYear() + "&scrap=1";
                        return new Described(orElse(join(text(r.get("op_name")), month(period)), "#" + id), path);
                    });
            case DISPLAY_NAME -> one("SELECT display_name, role_name, entity_type, entity_id FROM display_name_overrides "
                            + "WHERE id = :id", id,
                    r -> {
                        String type = text(r.get("entity_type"));
                        Object target = r.get("entity_id");
                        String path = target == null ? null
                                : "PRODUCT".equals(type) ? "/app/products/" + target
                                : "OPERATION".equals(type) ? "/app/operations/" + target
                                : null;
                        return new Described(orElse(text(r.get("display_name")), "#" + id), path);
                    });
            case VARIANT_ATTRIBUTE -> one("SELECT name, product_type_id FROM variant_attributes WHERE id = :id", id,
                    r -> new Described(orElse(text(r.get("name")), "#" + id),
                            r.get("product_type_id") == null ? SIFARNICI : "/app/product-types/" + r.get("product_type_id")));
            case RECORD -> null;
        };
    }

    private static final String SIFARNICI = "/app/settings/sifarnici";

    /** A thing whose name is one column and whose page is fixed. */
    private Described named(String sql, long id, String path) {
        return one(sql, id, r -> new Described(orElse(text(r.get("name")), "#" + id), path));
    }

    private interface RowMapper {
        Described map(Map<String, Object> row);
    }

    private Described one(String sql, long id, RowMapper mapper) {
        List<Map<String, Object>> rows = jdbc.queryForList(sql, new MapSqlParameterSource("id", id));
        return rows.isEmpty() ? null : mapper.map(rows.get(0));
    }

    private static String text(Object value) {
        if (value == null) return null;
        String s = value.toString().trim();
        return s.isEmpty() ? null : s;
    }

    private static String join(Object a, Object b) {
        String x = text(a);
        String y = text(b);
        if (x == null) return y;
        if (y == null) return x;
        return x + " · " + y;
    }

    private static String orElse(String value, String fallback) {
        return value != null ? value : fallback;
    }

    private static LocalDate date(Object value) {
        if (value instanceof Date d) return d.toLocalDate();
        if (value instanceof LocalDate d) return d;
        return null;
    }

    private static Integer number(Object value) {
        return value instanceof Number n ? n.intValue() : null;
    }

    private static String month(LocalDate day) {
        return day == null ? null : MONTHS[day.getMonthValue() - 1] + " " + day.getYear();
    }
}
