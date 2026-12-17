package com.aleksandarparipovic.marel_app.dashboard.board;

import com.aleksandarparipovic.marel_app.dashboard.board.dto.ShiftGaps.EarlierGap;
import com.aleksandarparipovic.marel_app.dashboard.board.dto.ShiftGaps.ReviewItem;
import com.aleksandarparipovic.marel_app.dashboard.board.dto.ShiftGaps.ReviewedGap;
import com.aleksandarparipovic.marel_app.dashboard.board.dto.ShiftGaps.Segment;
import com.aleksandarparipovic.marel_app.dashboard.board.dto.ShiftGaps.SegmentKind;
import com.aleksandarparipovic.marel_app.work_shift.BreakLogWriter;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;

/**
 * Where the shifts have holes.
 *
 * <p>The database does the arithmetic: a shift is a range, everything entered on
 * it is a set of ranges, and the holes are the difference. Work that overlaps
 * (two machines at once) therefore counts once, which summing minutes could not
 * say.
 *
 * <p>Time that has not come yet is not a hole: a shift is read only up to now.
 */
@Repository
@RequiredArgsConstructor
public class ShiftGapQueryRepository {

    private final NamedParameterJdbcTemplate jdbc;

    /**
     * The open holes of every shift {@code %s} selects. An absence without hours
     * of its own (older rows) covers its whole shift: it cannot be placed, and a
     * recorded absence must not be reported as time nobody knows about.
     */
    private static final String OPEN_GAPS = """
            WITH shift_span AS (
                SELECT ws.id, ws.employee_id, ws.employee_record_id, ws.shift_id, ws.work_date,
                       ws.start_at, ws.end_at,
                       tstzrange(ws.start_at, LEAST(ws.end_at, now())) AS span
                FROM work_shifts ws
                WHERE ws.is_active = true
                  AND ws.archived_at IS NULL
                  AND ws.start_at < now()
                  AND %s
            ),
            covered AS (
                SELECT c.shift_ref, range_agg(c.r) AS ranges
                FROM (
                    SELECT wl.work_shift_id AS shift_ref, tstzrange(wl.start_at, wl.end_at) AS r
                    FROM work_logs wl
                    JOIN shift_span s ON s.id = wl.work_shift_id
                    WHERE wl.is_active = true
                    UNION ALL
                    SELECT ar.work_shift_id,
                           tstzrange(COALESCE(ar.start_at, s.start_at), COALESCE(ar.end_at, s.end_at))
                    FROM absence_records ar
                    JOIN shift_span s ON s.id = ar.work_shift_id
                    WHERE ar.is_active = true
                    UNION ALL
                    SELECT gr.work_shift_id, tstzrange(gr.start_at, gr.end_at)
                    FROM work_shift_gap_reviews gr
                    JOIN shift_span s ON s.id = gr.work_shift_id
                    WHERE gr.withdrawn_at IS NULL
                ) c
                GROUP BY c.shift_ref
            ),
            gaps AS (
                SELECT s.*, lower(g.r) AS gap_start, upper(g.r) AS gap_end
                FROM shift_span s
                LEFT JOIN covered c ON c.shift_ref = s.id
                CROSS JOIN LATERAL unnest(
                    tstzmultirange(s.span) - COALESCE(c.ranges, '{}'::tstzmultirange)) AS g(r)
                WHERE upper(g.r) - lower(g.r) >= interval '1 minute'
            )
            """;

    private static final String GAP_COLUMNS = """
            SELECT g.id AS work_shift_id, g.employee_id, g.employee_record_id,
                   e.full_name AS employee_name, g.work_date, s.shift_code,
                   g.start_at AS shift_start, g.end_at AS shift_end,
                   g.gap_start, g.gap_end
            FROM gaps g
            JOIN employees e ON e.id = g.employee_id
            LEFT JOIN shifts s ON s.id = g.shift_id
            """;

    public List<EarlierGap> findOpenOn(LocalDate day) {
        return jdbc.query(OPEN_GAPS.formatted("ws.work_date = :day") + GAP_COLUMNS
                        + " ORDER BY g.start_at, e.full_name, g.gap_start",
                new MapSqlParameterSource("day", day), gapMapper());
    }

    public List<EarlierGap> findOpenBefore(LocalDate day, int limit) {
        return jdbc.query(OPEN_GAPS.formatted("ws.work_date < :day") + GAP_COLUMNS
                        + " ORDER BY g.work_date DESC, e.full_name, g.gap_start LIMIT :limit",
                new MapSqlParameterSource("day", day).addValue("limit", limit), gapMapper());
    }

    public long countOpenBefore(LocalDate day) {
        Long value = jdbc.queryForObject(
                OPEN_GAPS.formatted("ws.work_date < :day") + " SELECT COUNT(*) FROM gaps",
                new MapSqlParameterSource("day", day), Long.class);
        return value == null ? 0 : value;
    }

    private static org.springframework.jdbc.core.RowMapper<EarlierGap> gapMapper() {
        return (rs, i) -> {
            OffsetDateTime start = rs.getObject("gap_start", OffsetDateTime.class);
            OffsetDateTime end = rs.getObject("gap_end", OffsetDateTime.class);
            long recordId = rs.getLong("employee_record_id");
            boolean noRecord = rs.wasNull();
            return new EarlierGap(
                    rs.getLong("work_shift_id"),
                    rs.getLong("employee_id"),
                    noRecord ? null : recordId,
                    rs.getString("employee_name"),
                    rs.getObject("work_date", LocalDate.class),
                    rs.getString("shift_code"),
                    start, end,
                    (int) java.time.Duration.between(start, end).toMinutes(),
                    start.isEqual(rs.getObject("shift_start", OffsetDateTime.class))
                            && end.isEqual(rs.getObject("shift_end", OffsetDateTime.class)));
        };
    }

    // ── The whole shift around a hole, so it can be drawn ───────────────────

    public record ShiftHead(Long id, Long employeeId, Long employeeRecordId, String employeeName,
                            LocalDate workDate, String shiftCode,
                            OffsetDateTime startAt, OffsetDateTime endAt) {}

    /** The day's shifts that hold a hole now, or held one somebody reviewed. */
    public List<ShiftHead> findShifts(LocalDate day, Collection<Long> withOpenGaps) {
        return jdbc.query("""
                SELECT ws.id, ws.employee_id, ws.employee_record_id, e.full_name,
                       ws.work_date, s.shift_code, ws.start_at, ws.end_at
                FROM work_shifts ws
                JOIN employees e ON e.id = ws.employee_id
                LEFT JOIN shifts s ON s.id = ws.shift_id
                WHERE ws.work_date = :day
                  AND ws.is_active = true
                  AND ws.archived_at IS NULL
                  AND (ws.id IN (:ids)
                       OR EXISTS (SELECT 1 FROM work_shift_gap_reviews gr
                                  WHERE gr.work_shift_id = ws.id AND gr.withdrawn_at IS NULL))
                ORDER BY ws.start_at, e.full_name, ws.id
                """,
                new MapSqlParameterSource("day", day).addValue("ids", orNone(withOpenGaps)),
                (rs, i) -> {
                    long recordId = rs.getLong("employee_record_id");
                    return new ShiftHead(rs.getLong("id"), rs.getLong("employee_id"),
                            recordId == 0 ? null : recordId,
                            rs.getString("full_name"), rs.getObject("work_date", LocalDate.class),
                            rs.getString("shift_code"),
                            rs.getObject("start_at", OffsetDateTime.class),
                            rs.getObject("end_at", OffsetDateTime.class));
                });
    }

    public record ShiftSegment(Long workShiftId, Long operationId, Segment segment) {}

    public List<ShiftSegment> findSegments(Collection<Long> shiftIds) {
        return jdbc.query("""
                SELECT wl.work_shift_id, wl.operation_id, o.op_name AS label,
                       CASE WHEN o.product_id IS NULL AND o.op_name = :breakName
                            THEN 'BREAK' ELSE 'WORK' END AS kind,
                       wl.start_at, wl.end_at
                FROM work_logs wl
                JOIN operations o ON o.id = wl.operation_id
                WHERE wl.work_shift_id IN (:ids) AND wl.is_active = true
                UNION ALL
                SELECT ar.work_shift_id, NULL, wcc.category_name, 'ABSENCE',
                       COALESCE(ar.start_at, ws.start_at), COALESCE(ar.end_at, ws.end_at)
                FROM absence_records ar
                JOIN work_shifts ws           ON ws.id = ar.work_shift_id
                JOIN work_code_categories wcc ON wcc.id = ar.work_code_category_id
                WHERE ar.work_shift_id IN (:ids) AND ar.is_active = true
                ORDER BY 1, 5
                """,
                new MapSqlParameterSource("ids", orNone(shiftIds))
                        .addValue("breakName", BreakLogWriter.BREAK_OPERATION_NAME),
                (rs, i) -> {
                    long operationId = rs.getLong("operation_id");
                    return new ShiftSegment(rs.getLong("work_shift_id"),
                            operationId == 0 ? null : operationId,
                            new Segment(SegmentKind.valueOf(rs.getString("kind")), rs.getString("label"),
                                    rs.getObject("start_at", OffsetDateTime.class),
                                    rs.getObject("end_at", OffsetDateTime.class)));
                });
    }

    public record ShiftReview(Long workShiftId, ReviewedGap gap) {}

    public List<ShiftReview> findReviews(Collection<Long> shiftIds) {
        return jdbc.query("""
                SELECT gr.id, gr.work_shift_id, gr.start_at, gr.end_at, gr.reviewed_at, u.full_name
                FROM work_shift_gap_reviews gr
                LEFT JOIN users u ON u.id = gr.reviewed_by
                WHERE gr.work_shift_id IN (:ids) AND gr.withdrawn_at IS NULL
                ORDER BY gr.work_shift_id, gr.start_at
                """,
                new MapSqlParameterSource("ids", orNone(shiftIds)),
                (rs, i) -> new ShiftReview(rs.getLong("work_shift_id"), new ReviewedGap(
                        rs.getLong("id"),
                        rs.getObject("start_at", OffsetDateTime.class),
                        rs.getObject("end_at", OffsetDateTime.class),
                        rs.getString("full_name"),
                        rs.getObject("reviewed_at", OffsetDateTime.class))));
    }

    // ── Reviews ─────────────────────────────────────────────────────────────

    /** Writes one review, or returns null when the stretch is not inside a live shift. */
    public Long insertReview(ReviewItem item, Long userId) {
        List<Long> ids = jdbc.queryForList("""
                INSERT INTO work_shift_gap_reviews (work_shift_id, start_at, end_at, reviewed_by)
                SELECT ws.id, :startAt, :endAt, :userId
                FROM work_shifts ws
                WHERE ws.id = :shiftId
                  AND ws.is_active = true
                  AND ws.archived_at IS NULL
                  AND ws.start_at <= :startAt
                  AND ws.end_at >= :endAt
                RETURNING id
                """,
                new MapSqlParameterSource("shiftId", item.workShiftId())
                        .addValue("startAt", item.startAt(), java.sql.Types.TIMESTAMP_WITH_TIMEZONE)
                        .addValue("endAt", item.endAt(), java.sql.Types.TIMESTAMP_WITH_TIMEZONE)
                        .addValue("userId", userId, java.sql.Types.BIGINT),
                Long.class);
        return ids.isEmpty() ? null : ids.get(0);
    }

    public int withdrawReviews(Collection<Long> reviewIds, Long userId) {
        return jdbc.update("""
                UPDATE work_shift_gap_reviews
                SET withdrawn_at = now(), withdrawn_by = :userId
                WHERE id IN (:ids) AND withdrawn_at IS NULL
                """,
                new MapSqlParameterSource("ids", orNone(reviewIds))
                        .addValue("userId", userId, java.sql.Types.BIGINT));
    }

    /** An empty IN () is a syntax error; no row has the id -1. */
    private static Collection<Long> orNone(Collection<Long> ids) {
        return ids == null || ids.isEmpty() ? List.of(-1L) : ids;
    }
}
