package com.aleksandarparipovic.marel_app.dashboard.board;

import com.aleksandarparipovic.marel_app.app_settings.AppSettingService;
import com.aleksandarparipovic.marel_app.dashboard.board.dto.CatalogHealth;
import com.aleksandarparipovic.marel_app.dashboard.board.dto.CatalogHealth.IncompleteProduct;
import com.aleksandarparipovic.marel_app.dashboard.board.dto.CatalogHealth.UnusedItem;
import com.aleksandarparipovic.marel_app.dashboard.dto.AdminDashboardResponse.Block;
import com.aleksandarparipovic.marel_app.display_name.DisplayNameService;
import com.aleksandarparipovic.marel_app.work_shift.BreakLogWriter;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.function.BiFunction;

/** What the catalogue lacks and what nobody uses. Read live; nothing here changes anything. */
@Repository
@RequiredArgsConstructor
public class CatalogHealthQueryRepository {

    public static final String SETTING_UNUSED_PRODUCT_DAYS = "dashboard_unused_product_days";
    public static final String SETTING_UNUSED_OPERATION_DAYS = "dashboard_unused_operation_days";
    private static final int DEFAULT_UNUSED_PRODUCT_DAYS = 90;
    private static final int DEFAULT_UNUSED_OPERATION_DAYS = 60;

    private static final int ROWS = 50;

    private final NamedParameterJdbcTemplate jdbc;
    private final AppSettingService appSettingService;
    private final DisplayNameService displayNames;

    @Transactional(readOnly = true)
    public CatalogHealth load(LocalDate today) {
        int productDays = days(SETTING_UNUSED_PRODUCT_DAYS, DEFAULT_UNUSED_PRODUCT_DAYS);
        int operationDays = days(SETTING_UNUSED_OPERATION_DAYS, DEFAULT_UNUSED_OPERATION_DAYS);
        return new CatalogHealth(
                incompleteProducts(),
                productDays, unused(UNUSED_PRODUCTS, today, productDays, displayNames::productName),
                operationDays, unused(UNUSED_OPERATIONS, today, operationDays, displayNames::operationName));
    }

    private int days(String key, int fallback) {
        BigDecimal value = appSettingService.getSettingAt(key, OffsetDateTime.now());
        return value == null || value.intValue() <= 0 ? fallback : value.intValue();
    }

    // ── Products with something missing ─────────────────────────────────────

    /**
     * A product's own photograph is what counts: one of its type stands in for it
     * on screen, and is still not a picture of the product. A variant's is.
     */
    private static final String INCOMPLETE = """
            FROM (
                SELECT p.id, p.product_name, p.product_code,
                       p.family_id IS NULL                             AS missing_family,
                       COALESCE(trim(p.catalog_number), '') = ''       AS missing_catalog_number,
                       NOT EXISTS (SELECT 1 FROM images i
                                   LEFT JOIN product_variants pv ON pv.id = i.product_variant_id
                                   WHERE i.product_id = p.id OR pv.product_id = p.id) AS missing_image,
                       COALESCE(o.total, 0) = 0                        AS missing_operations,
                       COALESCE(o.without_norm, 0)                     AS without_norm
                FROM products p
                LEFT JOIN (SELECT product_id, count(*)::int AS total,
                                  count(*) FILTER (WHERE min_norm IS NULL)::int AS without_norm
                           FROM operations
                           WHERE is_active = true AND archived_at IS NULL AND product_id IS NOT NULL
                           GROUP BY product_id) o ON o.product_id = p.id
                WHERE p.is_active = true AND p.archived_at IS NULL AND p.is_virtual = false
            ) x
            WHERE missing_family OR missing_catalog_number OR missing_image OR missing_operations
               OR without_norm > 0
            """;

    private Block<IncompleteProduct> incompleteProducts() {
        List<IncompleteProduct> rows = jdbc.query("SELECT * " + INCOMPLETE + """
                ORDER BY missing_family::int + missing_catalog_number::int + missing_image::int
                         + missing_operations::int + (without_norm > 0)::int DESC,
                         lower(product_name), id
                LIMIT :limit
                """,
                new MapSqlParameterSource("limit", ROWS),
                (rs, i) -> new IncompleteProduct(
                        rs.getLong("id"),
                        displayNames.productName(rs.getLong("id"), rs.getString("product_name")),
                        rs.getString("product_code"),
                        rs.getBoolean("missing_family"),
                        rs.getBoolean("missing_catalog_number"),
                        rs.getBoolean("missing_image"),
                        rs.getBoolean("missing_operations"),
                        rs.getInt("without_norm")));
        return Block.of(count("SELECT COUNT(*) " + INCOMPLETE, new MapSqlParameterSource()), rows);
    }

    // ── Products and operations nobody uses ─────────────────────────────────

    /** Younger than the threshold is new, not unused; on an open order is about to be used. */
    private static final String UNUSED_PRODUCTS = """
            FROM (
                SELECT p.id, p.product_name AS name, pf.name AS context,
                       (SELECT max(f.work_date) FROM work_log_facts f WHERE f.product_id = p.id) AS last_day
                FROM products p
                LEFT JOIN product_families pf ON pf.id = p.family_id
                WHERE p.is_active = true AND p.archived_at IS NULL AND p.is_virtual = false
                  AND (p.created_at IS NULL OR p.created_at < :since)
                  AND NOT EXISTS (
                        SELECT 1 FROM production_order_line_items li
                        JOIN production_orders po ON po.id = li.production_order_id
                        WHERE li.product_id = p.id AND li.is_active = true
                          AND po.status = 'CREATED' AND po.is_active = true AND po.archived_at IS NULL)
            ) x
            WHERE last_day IS NULL OR last_day < :since
            """;

    private static final String UNUSED_OPERATIONS = """
            FROM (
                SELECT o.id, o.op_name AS name, p.product_name AS context,
                       (SELECT max(f.work_date) FROM work_log_facts f WHERE f.operation_id = o.id) AS last_day
                FROM operations o
                LEFT JOIN products p ON p.id = o.product_id
                WHERE o.is_active = true AND o.archived_at IS NULL
                  AND NOT (o.product_id IS NULL AND o.op_name = :breakName)
                  AND (o.created_at IS NULL OR o.created_at < :since)
                  AND NOT EXISTS (
                        SELECT 1 FROM production_order_scope_request_operations sop
                        JOIN production_order_scope_request_items i ON i.id = sop.request_item_id
                        JOIN production_order_line_items li ON li.id = i.production_order_line_item_id
                        JOIN production_orders po ON po.id = li.production_order_id
                        WHERE sop.operation_id = o.id AND sop.needed = true
                          AND po.status = 'CREATED' AND po.is_active = true AND po.archived_at IS NULL)
            ) x
            WHERE last_day IS NULL OR last_day < :since
            """;

    private Block<UnusedItem> unused(String from, LocalDate today, int days,
                                     BiFunction<Long, String, String> viewerName) {
        var params = new MapSqlParameterSource("since", today.minusDays(days))
                .addValue("breakName", BreakLogWriter.BREAK_OPERATION_NAME)
                .addValue("limit", ROWS);
        RowMapper<UnusedItem> mapper = (rs, i) -> {
            LocalDate last = rs.getObject("last_day", LocalDate.class);
            return new UnusedItem(rs.getLong("id"),
                    viewerName.apply(rs.getLong("id"), rs.getString("name")),
                    rs.getString("context"), last,
                    last == null ? null : ChronoUnit.DAYS.between(last, today));
        };
        return Block.of(
                count("SELECT COUNT(*) " + from, params),
                jdbc.query("SELECT * " + from
                        + " ORDER BY last_day ASC NULLS FIRST, lower(name), id LIMIT :limit", params, mapper));
    }

    private long count(String sql, MapSqlParameterSource params) {
        Long value = jdbc.queryForObject(sql, params, Long.class);
        return value == null ? 0 : value;
    }
}
