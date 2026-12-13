package com.aleksandarparipovic.marel_app.user.activity;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;

/**
 * Reads one person's trail out of {@code audit_logs}. Plain JDBC: the feed is a
 * read model over the audit table, not an entity graph.
 *
 * <p>Paged by SAVE, not by row: the first query picks the next {@code limit}
 * distinct {@code change_time}s older than the cursor (served by V103's
 * {@code (user_id, change_time DESC, id DESC)} index), the second fetches every
 * row of exactly those saves. A save is therefore never split across two pages,
 * and the cursor is simply the oldest {@code change_time} shown — for one user
 * that alone is unique per save.
 *
 * <p>Rows with no user ({@code user_id IS NULL} — the system, migrations) never
 * match {@code user_id = :userId}, so they stay out of every person's feed.
 */
@Repository
@RequiredArgsConstructor
public class UserActivityRepository {

    /** The audit's jsonb read as a tree; the column names in it are the database's, so no naming strategy. */
    private static final ObjectMapper JSON = new ObjectMapper();

    private final NamedParameterJdbcTemplate jdbc;

    /**
     * @param onlyTables when non-null, only these tables count (a reader limited
     *                   to orders and requests); otherwise everything but the
     *                   hidden bookkeeping tables
     */
    public List<OffsetDateTime> saveTimes(long userId, OffsetDateTime before, Set<String> onlyTables, int limit) {
        MapSqlParameterSource params = params(userId, before, onlyTables).addValue("limit", limit);
        return jdbc.query("""
                SELECT DISTINCT l.change_time
                FROM audit_logs l
                JOIN audit_tables t ON t.id = l.table_id
                WHERE l.user_id = :userId
                """ + filters(before, onlyTables) + """
                ORDER BY l.change_time DESC
                LIMIT :limit
                """, params, (rs, i) -> rs.getObject(1, OffsetDateTime.class));
    }

    public List<ActivityRow> rowsAt(long userId, List<OffsetDateTime> times, Set<String> onlyTables) {
        if (times.isEmpty()) return List.of();
        MapSqlParameterSource params = params(userId, null, onlyTables).addValue("times", times);
        return jdbc.query("""
                SELECT l.id, l.change_time, t.table_name, a.action_name, l.record_id, l.changes::text AS changes
                FROM audit_logs l
                JOIN audit_tables t ON t.id = l.table_id
                JOIN audit_actions a ON a.id = l.action_id
                WHERE l.user_id = :userId
                  AND l.change_time IN (:times)
                """ + filters(null, onlyTables) + """
                ORDER BY l.change_time DESC, l.id DESC
                """, params, (rs, i) -> new ActivityRow(
                rs.getLong("id"),
                rs.getObject("change_time", OffsetDateTime.class),
                rs.getString("table_name"),
                rs.getString("action_name"),
                (Long) rs.getObject("record_id"),
                parse(rs.getString("changes"))));
    }

    private static MapSqlParameterSource params(long userId, OffsetDateTime before, Set<String> onlyTables) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("userId", userId)
                .addValue("hidden", ActivityCatalog.HIDDEN);
        if (before != null) params.addValue("before", before);
        if (onlyTables != null) params.addValue("onlyTables", onlyTables);
        return params;
    }

    private static String filters(OffsetDateTime before, Set<String> onlyTables) {
        StringBuilder sql = new StringBuilder("  AND t.table_name NOT IN (:hidden)\n");
        if (before != null) sql.append("  AND l.change_time < :before\n");
        if (onlyTables != null) sql.append("  AND t.table_name IN (:onlyTables)\n");
        return sql.toString();
    }

    private JsonNode parse(String json) {
        if (json == null) return null;
        try {
            return JSON.readTree(json);
        } catch (JsonProcessingException e) {
            return null;
        }
    }
}
