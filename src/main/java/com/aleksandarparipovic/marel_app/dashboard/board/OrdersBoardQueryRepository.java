package com.aleksandarparipovic.marel_app.dashboard.board;

import com.aleksandarparipovic.marel_app.dashboard.board.dto.OrdersBoard.AnswerRow;
import com.aleksandarparipovic.marel_app.dashboard.board.dto.OrdersBoard.DeliveredRow;
import com.aleksandarparipovic.marel_app.dashboard.board.dto.OrdersBoard.SampleRow;
import com.aleksandarparipovic.marel_app.dashboard.board.dto.OrdersBoard.ScopeState;
import com.aleksandarparipovic.marel_app.display_name.DisplayNameService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What the orders board adds to the order itself: who owns it, what was made on
 * it lately, and where its requests stand. Deadline and progress are NOT here;
 * they have one reading each, in the order and progress services.
 */
@Repository
@RequiredArgsConstructor
public class OrdersBoardQueryRepository {

    private final NamedParameterJdbcTemplate jdbc;
    private final DisplayNameService displayNames;

    public record Owner(Long userId, String fullName) {}

    public Map<Long, Owner> findOwners(Collection<Long> orderIds) {
        return map(orderIds, """
                SELECT po.id AS order_id, u.id AS user_id, u.full_name
                FROM production_orders po
                JOIN users u ON u.id = po.user_id
                WHERE po.id IN (:ids)
                """, rs -> new Owner(rs.getLong("user_id"), rs.getString("full_name")));
    }

    /** What was recorded before today, from which day on, and so far today. */
    public record RecentWork(long piecesBeforeToday, LocalDate firstDay, long piecesToday) {}

    public Map<Long, RecentWork> findRecentWork(Collection<Long> orderIds, LocalDate from, LocalDate today) {
        Map<Long, RecentWork> result = new HashMap<>();
        if (orderIds.isEmpty()) {
            return result;
        }
        jdbc.query("""
                SELECT f.production_order_id, min(f.work_date) AS first_day,
                       COALESCE(sum(f.quantity) FILTER (WHERE f.work_date < :today), 0)::bigint AS before_today,
                       COALESCE(sum(f.quantity) FILTER (WHERE f.work_date = :today), 0)::bigint AS today_pieces
                FROM work_log_facts f
                WHERE f.production_order_id IN (:ids)
                  AND f.work_date BETWEEN :from AND :today
                  AND f.quantity > 0
                GROUP BY f.production_order_id
                """,
                new MapSqlParameterSource("ids", orderIds).addValue("from", from).addValue("today", today),
                rs -> {
                    result.put(rs.getLong("production_order_id"),
                            new RecentWork(rs.getLong("before_today"), rs.getObject("first_day", LocalDate.class),
                                    rs.getLong("today_pieces")));
                });
        return result;
    }

    /** The last day anybody worked on the order, and what that day looked like. */
    public record LastDay(LocalDate day, long pieces, int workers, int operations) {}

    public Map<Long, LastDay> findLastDays(Collection<Long> orderIds) {
        return map(orderIds, """
                SELECT f.production_order_id AS order_id, f.work_date,
                       sum(f.quantity)::bigint            AS pieces,
                       count(DISTINCT f.employee_id)::int AS workers,
                       count(DISTINCT f.operation_id)::int AS operations
                FROM work_log_facts f
                JOIN (SELECT production_order_id, max(work_date) AS last_day
                      FROM work_log_facts
                      WHERE production_order_id IN (:ids)
                      GROUP BY production_order_id) l
                  ON l.production_order_id = f.production_order_id AND l.last_day = f.work_date
                GROUP BY f.production_order_id, f.work_date
                """, rs -> new LastDay(rs.getObject("work_date", LocalDate.class), rs.getLong("pieces"),
                rs.getInt("workers"), rs.getInt("operations")));
    }

    public record Scope(ScopeState state, OffsetDateTime at) {}

    /**
     * Where the razrada stands. A submitted one outranks a newer open request:
     * the order HAS a razrada, whatever else is being asked about it.
     */
    public Map<Long, Scope> findScopes(Collection<Long> orderIds) {
        return map(orderIds, """
                SELECT DISTINCT ON (r.production_order_id)
                       r.production_order_id AS order_id,
                       CASE WHEN r.status = 'COMPLETED' AND r.result_state = 'SUBMITTED' THEN 'SUBMITTED'
                            WHEN r.status = 'DECLINED' THEN 'DECLINED'
                            WHEN r.status = 'PENDING'  THEN 'PENDING'
                            ELSE 'IN_REVIEW' END AS state,
                       COALESCE(r.processed_at, r.created_at) AS at
                FROM production_order_scope_requests r
                WHERE r.production_order_id IN (:ids)
                  AND r.status <> 'CANCELLED'
                ORDER BY r.production_order_id,
                         (r.status = 'COMPLETED' AND r.result_state = 'SUBMITTED') DESC,
                         r.created_at DESC, r.id DESC
                """, rs -> new Scope(ScopeState.valueOf(rs.getString("state")),
                rs.getObject("at", OffsetDateTime.class)));
    }

    public Map<Long, Integer> countOpenTimeRequests(Collection<Long> orderIds) {
        return map(orderIds, """
                SELECT li.production_order_id AS order_id, count(*)::int AS n
                FROM manufacturing_time_requests r
                JOIN production_order_line_items li ON li.id = r.production_order_line_item_id
                WHERE li.production_order_id IN (:ids)
                  AND r.status IN ('PENDING', 'IN_REVIEW')
                GROUP BY li.production_order_id
                """, rs -> rs.getInt("n"));
    }

    public Map<Long, Integer> countNotes(Collection<Long> orderIds) {
        return map(orderIds, """
                SELECT production_order_id AS order_id, count(*)::int AS n
                FROM order_notes
                WHERE production_order_id IN (:ids) AND is_active = true AND archived_at IS NULL
                GROUP BY production_order_id
                """, rs -> rs.getInt("n"));
    }

    public List<SampleRow> findOpenSamples(LocalDate today, Long userId, int limit) {
        return jdbc.query("""
                SELECT so.id, so.code, so.name, c.name AS customer_name, so.deadline_date,
                       so.user_id, u.full_name
                FROM sample_orders so
                LEFT JOIN customers c ON c.id = so.customer_id
                LEFT JOIN users u     ON u.id = so.user_id
                WHERE lower(so.status) NOT IN ('closed', 'cancelled')
                  AND so.is_active = true AND so.archived_at IS NULL
                ORDER BY so.deadline_date, so.id
                LIMIT :limit
                """,
                new MapSqlParameterSource("limit", limit),
                (rs, i) -> {
                    LocalDate deadline = rs.getObject("deadline_date", LocalDate.class);
                    Long owner = nullableLong(rs, "user_id");
                    return new SampleRow(rs.getLong("id"), rs.getString("code"), rs.getString("name"),
                            rs.getString("customer_name"), deadline,
                            deadline == null ? null : ChronoUnit.DAYS.between(today, deadline),
                            owner != null && owner.equals(userId),
                            rs.getString("full_name"));
                });
    }

    private static final String DELIVERED = """
            SELECT 'PRODUCTION' AS kind, po.id, po.code, po.name, c.name AS customer_name,
                   po.delivered_at,
                   (SELECT max(d.deadline_date_to) FROM production_order_deadlines d
                    WHERE d.production_order_id = po.id AND d.is_active = true) AS deadline
            FROM production_orders po
            LEFT JOIN customers c ON c.id = po.customer_id
            WHERE po.status = 'DELIVERED' AND po.is_active = true AND po.archived_at IS NULL
              AND po.delivered_at >= :since
            UNION ALL
            SELECT 'SAMPLE', so.id, so.code, so.name, c.name, so.closed_at, so.deadline_date
            FROM sample_orders so
            LEFT JOIN customers c ON c.id = so.customer_id
            WHERE lower(so.status) = 'closed' AND so.is_active = true AND so.archived_at IS NULL
              AND so.closed_at >= :since
            """;

    public List<DeliveredRow> findDelivered(OffsetDateTime since, int limit) {
        return jdbc.query("SELECT * FROM (" + DELIVERED + ") d ORDER BY delivered_at DESC, id DESC LIMIT :limit",
                new MapSqlParameterSource("since", since).addValue("limit", limit),
                (rs, i) -> {
                    OffsetDateTime at = rs.getObject("delivered_at", OffsetDateTime.class);
                    LocalDate deadline = rs.getObject("deadline", LocalDate.class);
                    LocalDate day = at.atZoneSameInstant(java.time.ZoneId.systemDefault()).toLocalDate();
                    return new DeliveredRow(rs.getString("kind"), rs.getLong("id"), rs.getString("code"),
                            rs.getString("name"), rs.getString("customer_name"), at, deadline,
                            deadline == null ? null : ChronoUnit.DAYS.between(deadline, day));
                });
    }

    public long countDelivered(OffsetDateTime since) {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM (" + DELIVERED + ") d",
                new MapSqlParameterSource("since", since), Long.class);
        return n == null ? 0 : n;
    }

    /** The caller's own requests somebody answered, done or declined, newest answer first. */
    public List<AnswerRow> findAnswers(Long userId, OffsetDateTime since, int limit) {
        return jdbc.query("""
                SELECT * FROM (
                    SELECT 'MANUFACTURING_TIME' AS kind, r.id, r.status, p.id AS product_id,
                           p.product_name AS title,
                           po.id AS production_order_id, po.code AS production_order_code,
                           so.id AS sample_order_id, so.code AS sample_order_code,
                           u.full_name AS answered_by, r.processed_at, r.decision_note,
                           r.result_manufacturing_time_id
                    FROM manufacturing_time_requests r
                    JOIN products p ON p.id = r.product_id
                    LEFT JOIN users u ON u.id = r.processed_by
                    LEFT JOIN production_order_line_items poli ON poli.id = r.production_order_line_item_id
                    LEFT JOIN production_orders po ON po.id = poli.production_order_id
                    LEFT JOIN sample_order_line_items soli ON soli.id = r.sample_order_line_item_id
                    LEFT JOIN sample_orders so ON so.id = soli.sample_order_id
                    WHERE r.created_by = :userId AND r.internal = false
                      AND r.status IN ('COMPLETED', 'DECLINED') AND r.processed_at >= :since
                    UNION ALL
                    SELECT 'RAZRADA', r.id, r.status, NULL, po.name,
                           po.id, po.code, NULL, NULL,
                           u.full_name, r.processed_at, r.decision_note, NULL
                    FROM production_order_scope_requests r
                    JOIN production_orders po ON po.id = r.production_order_id
                    LEFT JOIN users u ON u.id = r.processed_by
                    WHERE r.created_by = :userId AND r.internal = false
                      AND (r.status = 'DECLINED' OR (r.status = 'COMPLETED' AND r.result_state = 'SUBMITTED'))
                      AND r.processed_at >= :since
                ) a
                ORDER BY processed_at DESC, id DESC
                LIMIT :limit
                """,
                new MapSqlParameterSource().addValue("userId", userId, java.sql.Types.BIGINT)
                        .addValue("since", since).addValue("limit", limit),
                (rs, i) -> {
                    Long productId = nullableLong(rs, "product_id");
                    String title = rs.getString("title");
                    return new AnswerRow(rs.getString("kind"), rs.getLong("id"),
                            "DECLINED".equals(rs.getString("status")),
                            productId == null ? title : displayNames.productName(productId, title),
                            nullableLong(rs, "production_order_id"), rs.getString("production_order_code"),
                            nullableLong(rs, "sample_order_id"), rs.getString("sample_order_code"),
                            rs.getString("answered_by"),
                            rs.getObject("processed_at", OffsetDateTime.class),
                            rs.getString("decision_note"),
                            nullableLong(rs, "result_manufacturing_time_id"));
                });
    }

    // ── helpers ─────────────────────────────────────────────────────────────

    @FunctionalInterface
    private interface RowReader<T> {
        T read(ResultSet rs) throws SQLException;
    }

    private <T> Map<Long, T> map(Collection<Long> orderIds, String sql, RowReader<T> reader) {
        Map<Long, T> result = new HashMap<>();
        if (!orderIds.isEmpty()) {
            jdbc.query(sql, new MapSqlParameterSource("ids", orderIds),
                    rs -> {
                        result.put(rs.getLong("order_id"), reader.read(rs));
                    });
        }
        return result;
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }
}
