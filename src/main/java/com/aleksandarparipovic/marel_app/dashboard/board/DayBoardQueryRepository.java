package com.aleksandarparipovic.marel_app.dashboard.board;

import com.aleksandarparipovic.marel_app.dashboard.board.dto.DayAgenda.AbsenceKind;
import com.aleksandarparipovic.marel_app.dashboard.board.dto.DayAgenda.ProbationEnd;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The plain reads behind the board's calendar strip and the month's payroll bar. */
@Repository
@RequiredArgsConstructor
public class DayBoardQueryRepository {

    private final NamedParameterJdbcTemplate jdbc;

    /** One person away on one day. */
    public record AbsentDay(Long employeeId, String employeeName, AbsenceKind kind,
                            String categoryName, LocalDate day) {}

    /**
     * Every day in the window somebody is on leave: the planned periods, and the
     * single days entered straight on a shift, as one set of days.
     */
    public List<AbsentDay> findAbsentDays(LocalDate from, LocalDate to) {
        return jdbc.query("""
                WITH away AS (
                    SELECT lp.employee_id, lp.work_code_category_id, d::date AS day
                    FROM employee_leave_periods lp
                    CROSS JOIN LATERAL generate_series(
                        GREATEST(lp.date_from, CAST(:from AS date)),
                        LEAST(lp.date_to, CAST(:to AS date)), interval '1 day') d
                    WHERE lp.archived_at IS NULL
                      AND lp.date_from <= :to AND lp.date_to >= :from
                    UNION
                    SELECT ar.employee_id, ar.work_code_category_id, ws.work_date
                    FROM absence_records ar
                    JOIN work_shifts ws           ON ws.id = ar.work_shift_id
                    JOIN work_code_categories wcc ON wcc.id = ar.work_code_category_id
                    WHERE ar.is_active = true
                      AND ws.work_date BETWEEN :from AND :to
                      AND (upper(wcc.type) = 'SICK_LEAVE' OR wcc.category_no = 'GO')
                )
                SELECT a.employee_id, e.full_name, a.day, wcc.category_name,
                       CASE WHEN wcc.category_no = 'GO' THEN 'VACATION'
                            WHEN upper(wcc.type) = 'SICK_LEAVE' THEN 'SICK'
                            ELSE 'OTHER' END AS kind
                FROM away a
                JOIN employees e              ON e.id = a.employee_id
                JOIN work_code_categories wcc ON wcc.id = a.work_code_category_id
                WHERE e.archived_at IS NULL
                ORDER BY e.full_name, e.id, a.day
                """,
                window(from, to),
                (rs, i) -> new AbsentDay(
                        rs.getLong("employee_id"),
                        rs.getString("full_name"),
                        AbsenceKind.valueOf(rs.getString("kind")),
                        rs.getString("category_name"),
                        rs.getObject("day", LocalDate.class)));
    }

    public List<ProbationEnd> findProbationEnds(LocalDate from, LocalDate to) {
        return jdbc.query("""
                SELECT id, full_name, probation_end_date
                FROM employees
                WHERE is_active = true
                  AND archived_at IS NULL
                  AND probation_end_date BETWEEN :from AND :to
                  AND (employment_end_date IS NULL OR employment_end_date >= probation_end_date)
                ORDER BY probation_end_date, full_name
                """,
                window(from, to),
                (rs, i) -> new ProbationEnd(rs.getLong("id"), rs.getString("full_name"),
                        rs.getObject("probation_end_date", LocalDate.class)));
    }

    /** The status of each worker's payroll for the month; a worker without one is absent. */
    public Map<Long, String> findPayrollStatuses(LocalDate monthStart, LocalDate monthEnd) {
        Map<Long, String> statuses = new HashMap<>();
        jdbc.query("""
                SELECT DISTINCT ON (employee_id) employee_id, status
                FROM payroll_run_items
                WHERE archived_at IS NULL
                  AND period BETWEEN :from AND :to
                ORDER BY employee_id, id DESC
                """,
                window(monthStart, monthEnd),
                rs -> {
                    statuses.put(rs.getLong("employee_id"), rs.getString("status"));
                });
        return statuses;
    }

    /**
     * The working days of the window, by the same reading the rest of the board
     * uses: an explicit override wins, then the calendar's type, then Mon–Fri.
     */
    public Set<LocalDate> findWorkingDays(LocalDate from, LocalDate to) {
        return Set.copyOf(jdbc.query("""
                SELECT d::date AS day
                FROM generate_series(CAST(:from AS date), CAST(:to AS date), interval '1 day') d
                LEFT JOIN work_calendar_days wcd ON wcd.calendar_date = d::date
                WHERE COALESCE(wcd.working_override,
                               CASE WHEN wcd.day_type IS NOT NULL
                                    THEN wcd.day_type = 'WORKDAY'
                                    ELSE extract(isodow FROM d) NOT IN (6, 7) END)
                """,
                window(from, to),
                (rs, i) -> rs.getObject("day", LocalDate.class)));
    }

    private static MapSqlParameterSource window(LocalDate from, LocalDate to) {
        return new MapSqlParameterSource("from", from).addValue("to", to);
    }
}
