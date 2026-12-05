package com.aleksandarparipovic.marel_app.work_shift.repository;

import com.aleksandarparipovic.marel_app.work_shift.WorkShift;
import com.aleksandarparipovic.marel_app.work_shift.dto.WorkShiftActivityDto;
import com.aleksandarparipovic.marel_app.work_shift.dto.WorkShiftDetailInfo;
import com.aleksandarparipovic.marel_app.work_shift.dto.WorkShiftDto;
import com.aleksandarparipovic.marel_app.work_shift.dto.WorkShiftInfo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface WorkShiftRepository extends JpaRepository<WorkShift, Long>, JpaSpecificationExecutor<WorkShift> {


/*
    @Query(value = """
        SELECT
            t.id AS id,
            e.full_name AS employeeName,
            e.id AS employeeId,
            EXTRACT(MONTH FROM t.start_at)::int AS month,
            :year AS year
        FROM (
            SELECT ws.*,
                   ROW_NUMBER() OVER (
                       PARTITION BY date_trunc('month', ws.start_at)
                       ORDER BY ws.start_at DESC
                   ) AS rn
            FROM work_shifts ws
            WHERE ws.supervisor_id = :supervisorId
              AND EXTRACT(YEAR FROM ws.start_at) = :year
        ) t
        JOIN employees e
            ON t.employee_id = e.id
        WHERE rn <= 3
        ORDER BY t.start_at DESC
        """, nativeQuery = true)
    List<WorkShiftDto> findLastThreePerMonthForSupervisor(Long supervisorId, int year);*/

    /**
     * Years that actually hold kartoni, newest first.
     *
     * <p>The Kartoni year view offered a fixed list starting at 2020, so years
     * without a single shift were still shown as empty sections. Archived
     * shifts do not count as a reason to keep a year on the page.
     *
     * <p>Written as a recursive "loose index scan" rather than {@code SELECT
     * DISTINCT EXTRACT(YEAR ...)}: DISTINCT over an expression reads every shift
     * ever written to name six years, and this table is the largest in the
     * database. Each step here asks only for the newest shift older than the
     * year just found — one backward probe of the {@code start_at} index — so
     * the cost is a handful of probes however many shifts there are. Postgres
     * forbids an aggregate in the recursive term, which is why each step is an
     * {@code ORDER BY ... LIMIT 1} subquery rather than {@code MAX}.
     */
    @Query(value = """
        WITH RECURSIVE years AS (
            SELECT (SELECT EXTRACT(YEAR FROM ws.start_at)::int
                    FROM work_shifts ws
                    WHERE ws.archived_at IS NULL
                    ORDER BY ws.start_at DESC
                    LIMIT 1) AS year
            UNION ALL
            SELECT (SELECT EXTRACT(YEAR FROM ws.start_at)::int
                    FROM work_shifts ws
                    WHERE ws.archived_at IS NULL
                      AND ws.start_at < make_timestamptz(y.year, 1, 1, 0, 0, 0)
                    ORDER BY ws.start_at DESC
                    LIMIT 1)
            FROM years y
            WHERE y.year IS NOT NULL
        )
        SELECT y.year
        FROM years y
        WHERE y.year IS NOT NULL
        ORDER BY y.year DESC
        """, nativeQuery = true)
    List<Integer> findYearsWithShifts();

    @Query(value = """
        WITH employee_activity AS (
            SELECT
                ws.employee_id,
                date_trunc('month', ws.start_at) AS month,
                MAX(ws.last_activity_at)          AS last_activity
            FROM work_shifts ws
            WHERE ws.supervisor_id = :userId
              AND ws.archived_at IS NULL
              AND ws.start_at >= make_date(CAST(:year AS int), 1, 1)
              AND ws.start_at <  make_date(CAST(:year AS int) + 1, 1, 1)
            GROUP BY ws.employee_id, date_trunc('month', ws.start_at)
        ),
        ranked AS (
            SELECT
                employee_id,
                month,
                last_activity,
                ROW_NUMBER() OVER (
                    PARTITION BY month
                    ORDER BY last_activity DESC
                ) AS rn
            FROM employee_activity
        )
        SELECT
            er.id                                   AS employeeRecordId,
            e.full_name                             AS employeeName,
            r.employee_id                           AS employeeId,
            EXTRACT(MONTH FROM r.month)::int        AS month,
            CAST(:year AS int)                      AS year,
            r.last_activity                         AS updateTime
        FROM ranked r
        JOIN employees e ON e.id = r.employee_id
        LEFT JOIN employee_records er
            ON er.employee_id = r.employee_id
           AND date_trunc('month', er.start_date) = r.month
        WHERE r.rn <= 3
        ORDER BY r.month DESC, r.last_activity DESC, e.full_name ASC
        """, nativeQuery = true)
    List<WorkShiftActivityDto> findLastThreePerMonthForSupervisor(@Param("userId") Long userId,
                                                                  @Param("year") int year);

    @Query(
            value = """
        SELECT t.employeeId,
               t.employeeNo,
               t.employeeName,
               t.employeeForeigner,
               t.updateTime,
               d.name as employeeDepartment,
               bc.category_no as employeeBonus
        FROM (
            SELECT e.id AS employeeId,
                   e.full_name AS employeeName,
                   e.employee_no as employeeNo,
                   (SELECT cs.code FROM employee_compensation_scheme_history h
                     JOIN compensation_schemes cs ON cs.id = h.compensation_scheme_id
                    WHERE h.employee_id = e.id AND h.valid_until IS NULL AND h.archived_at IS NULL
                    LIMIT 1) AS employeeSchemeCode,
                   e.department_id,
                   eb.bonus_category_id,
                   MAX(ws.last_activity_at) AS updateTime
            FROM employees e
            JOIN work_shifts ws ON ws.employee_id = e.id AND ws.archived_at IS NULL
            JOIN employees_bonus_history eb ON eb.employee_id = e.id
            WHERE ws.start_at >= :monthStart
              AND ws.start_at < :monthEnd
              AND eb.end_date IS NULL
              AND (
                    :search IS NULL
                    OR e.full_name ILIKE '%' || :search || '%'
                    OR e.employee_no ILIKE '%' || :search || '%'
                  )
            GROUP BY e.id, e.full_name, e.employee_no, e.department_id, eb.bonus_category_id
        ) t
        JOIN departments d ON d.id = t.department_id
        JOIN bonus_categories bc ON bc.id = t.bonus_category_id
    """,
            countQuery = """
        SELECT COUNT(DISTINCT e.id)
        FROM employees e
        JOIN work_shifts ws ON ws.employee_id = e.id AND ws.archived_at IS NULL
        JOIN employees_bonus_history eb ON eb.employee_id = e.id
        WHERE ws.start_at >= :monthStart
          AND ws.start_at < :monthEnd
          AND eb.end_date IS NULL
          AND (
                :search IS NULL
                OR e.full_name ILIKE '%' || :search || '%'
                OR e.employee_no ILIKE '%' || :search || '%'
              )
    """,
            nativeQuery = true
    )
    Page<WorkShiftInfo> findMonthlyShifts(
            @Param("monthStart") OffsetDateTime monthStart,
            @Param("monthEnd") OffsetDateTime monthEnd,
            @Param("search") String search,
            Pageable pageable
    );

    @Query(value = """
    SELECT
        ws.id AS id,
        ws.work_date as workDate,
        u.id as supervisorId,
        u.full_name as supervisorFullName,
        ws.start_at AS startAt,
        ws.end_at AS endAt,
        ws.total_minutes as totalMinutes,
        ws.note as note,
        e.id as employeeId,
        e.full_name AS employeeName
    FROM work_shifts ws
    JOIN employees e ON ws.employee_id = e.id
    JOIN users u ON ws.supervisor_id = u.id
    WHERE ws.employee_id = :employeeId
    AND ws.start_at >= :monthStart
    AND ws.start_at < :monthEnd
    AND ws.is_active = true
    AND ws.archived_at IS NULL
    ORDER BY ws.start_at DESC
    """, nativeQuery = true)
    List<WorkShiftDetailInfo> getShiftsForMonth(
            @Param("employeeId") Long employeeId,
            @Param("monthStart") OffsetDateTime monthStart,
            @Param("monthEnd") OffsetDateTime monthEnd);

    @Query(value = """
    SELECT ws.id
    FROM work_shifts ws
    WHERE ws.employee_record_id = :employeeRecordId
      AND ws.is_active = true
      AND ws.archived_at IS NULL
    ORDER BY ws.start_at DESC
    """, nativeQuery = true)
    List<Long> getShiftsForEmployeeRecord(@Param("employeeRecordId") Long employeeRecordId);

    /**
     * The shifts that went down WITH a karton — archived at or after the moment
     * the karton itself was.
     *
     * <p>How a karton's restore knows what to bring back without a join table:
     * EmployeeRecordArchiveService stamps the karton first and cascades after,
     * so anything withdrawn before that instant was a separate decision about
     * that one shift and stays withdrawn.
     */
    @Query(value = """
    SELECT ws.id
    FROM work_shifts ws
    WHERE ws.employee_record_id = :employeeRecordId
      AND ws.archived_at IS NOT NULL
      AND ws.archived_at >= :since
    ORDER BY ws.work_date, ws.id
    """, nativeQuery = true)
    List<Long> findShiftsArchivedWithRecord(@Param("employeeRecordId") Long employeeRecordId,
                                            @Param("since") OffsetDateTime since);

    @Query(value = """
    SELECT ws.id
    FROM work_shifts ws
    WHERE ws.employee_record_id = :employeeRecordId
      AND ws.is_active = true
      AND ws.archived_at IS NULL
      AND ws.work_date BETWEEN :fromDate AND :toDate
    ORDER BY ws.start_at DESC
    """, nativeQuery = true)
    List<Long> getShiftsForEmployeeRecordInDateRange(
            @Param("employeeRecordId") Long employeeRecordId,
            @Param("fromDate") LocalDate fromDate,
            @Param("toDate") LocalDate toDate
    );

    @Query(value = """
    SELECT ws.id
    FROM work_shifts ws
    WHERE ws.employee_record_id = :employeeRecordId
      AND ws.is_active = true
      AND ws.archived_at IS NULL
      AND ws.work_date = :workDate
    ORDER BY ws.start_at DESC
    """, nativeQuery = true)
    List<Long> getShiftsForEmployeeRecordOnDate(
            @Param("employeeRecordId") Long employeeRecordId,
            @Param("workDate") LocalDate workDate
    );

    /**
     * The karton's server-side search: shift ids whose ACTIVE work logs name
     * something matching the pattern — the operation, its product (name,
     * display name or catalog number) or the production order (code or name).
     *
     * <p>The product hangs off the operation, not the log — a log names an
     * operation and every operation belongs to exactly one product.
     *
     * <p>Dates are optional here (CAST keeps the null typed for Postgres), so
     * one query serves "search the month" and "search the picked period" alike.
     * The viewer's role may call a product or operation by its own name, and the
     * karton prints that name — so it must match here too (:viewerRole).
     */
    @Query(value = """
    SELECT ws.id
    FROM work_shifts ws
    WHERE ws.employee_record_id = :employeeRecordId
      AND ws.is_active = true
      AND ws.archived_at IS NULL
      AND (CAST(:fromDate AS date) IS NULL OR ws.work_date >= :fromDate)
      AND (CAST(:toDate AS date) IS NULL OR ws.work_date <= :toDate)
      AND EXISTS (
          SELECT 1
          FROM work_logs wl
          JOIN operations o ON o.id = wl.operation_id
          LEFT JOIN products p ON p.id = o.product_id
          LEFT JOIN production_orders po ON po.id = wl.production_order_id
          WHERE wl.work_shift_id = ws.id
            AND wl.is_active = true
            AND (o.op_name ILIKE :pattern
              OR p.product_name ILIKE :pattern
              OR p.catalog_number ILIKE :pattern
              OR po.code ILIKE :pattern
              OR po.name ILIKE :pattern
              OR EXISTS (SELECT 1 FROM display_name_overrides dno
                         WHERE dno.entity_type = 'PRODUCT' AND dno.entity_id = p.id
                           AND dno.role_name = :viewerRole AND dno.display_name ILIKE :pattern)
              OR EXISTS (SELECT 1 FROM display_name_overrides dno
                         WHERE dno.entity_type = 'OPERATION' AND dno.entity_id = o.id
                           AND dno.role_name = :viewerRole AND dno.display_name ILIKE :pattern))
      )
    ORDER BY ws.start_at DESC
    """, nativeQuery = true)
    List<Long> searchShiftsForEmployeeRecord(
            @Param("employeeRecordId") Long employeeRecordId,
            @Param("fromDate") LocalDate fromDate,
            @Param("toDate") LocalDate toDate,
            @Param("pattern") String pattern,
            @Param("viewerRole") String viewerRole
    );

    /**
     * Shifts on given dates — WITHDRAWN ONES EXCLUDED.
     *
     * <p>This feeds the weekend-bonus recheck. A shift taken back is not work
     * somebody did, so counting it would keep paying a bonus for a day that no
     * longer exists.
     */
    List<WorkShift> findByEmployee_IdAndWorkDateInAndArchivedAtIsNull(Long employeeId,
                                                                     List<LocalDate> workDates);

    /**
     * One employee's active shifts on or after a date.
     *
     * <p>Used when a compensation-scheme change invalidates work from its
     * effective date onward: only that employee, and only from that date, so the
     * invalidation never touches unrelated employees or earlier periods whose
     * calculation did not change.
     */
    @Query("""
            SELECT ws FROM WorkShift ws
            WHERE ws.employee.id = :employeeId
              AND ws.isActive = true
              AND ws.workDate >= :fromDate
            ORDER BY ws.workDate ASC
            """)
    List<WorkShift> findActiveByEmployeeFromDate(@Param("employeeId") Long employeeId,
                                                 @Param("fromDate") LocalDate fromDate);

    /**
     * One employee's live shifts in a date range, with the category and the
     * shift template already fetched.
     *
     * <p>Feeds the leave-period planner and the worker's calendar, both of which
     * read every shift's category (is it sick leave, which kind) — fetched here
     * so a month of shifts is one query rather than one per row.
     */
    @Query("""
        SELECT ws FROM WorkShift ws
        JOIN FETCH ws.shift
        LEFT JOIN FETCH ws.workCodeCategory
        WHERE ws.employee.id = :employeeId
          AND ws.archivedAt IS NULL
          AND ws.workDate >= :from
          AND ws.workDate <= :to
        ORDER BY ws.workDate, ws.startAt
        """)
    List<WorkShift> findActiveWithCategoryInRange(@Param("employeeId") Long employeeId,
                                                  @Param("from") LocalDate from,
                                                  @Param("to") LocalDate to);

    /**
     * Every active shift of this employee whose time overlaps [start, end).
     *
     * <p>Asked BEFORE the insert so the user gets a question instead of
     * {@code ex_work_shifts_no_overlap} arriving as a raw SQL error. The
     * constraint stays the guarantee — this is only what lets the application
     * explain the collision and offer a way out.
     *
     * <p>Half-open on purpose, matching the tstzrange the constraint builds:
     * a shift that ends exactly when another begins does not overlap it.
     */
    @Query("""
        SELECT ws FROM WorkShift ws
        JOIN FETCH ws.shift
        WHERE ws.employee.id = :employeeId
          AND ws.isActive = true
          AND ws.startAt < :end
          AND ws.endAt   > :start
        ORDER BY ws.startAt
        """)
    List<WorkShift> findOverlapping(@Param("employeeId") Long employeeId,
                                    @Param("start") OffsetDateTime start,
                                    @Param("end") OffsetDateTime end);

    /**
     * How many shifts of each shift TYPE this employee worked in one month —
     * counted from the live shifts (active, not withdrawn) joined to the shift
     * definition for its display name. Half-open on {@code work_date}: the first
     * of the month up to, but not including, the first of the next. Feeds Spiky's
     * structured report; read-only.
     */
    @Query(value = """
        SELECT COALESCE(s.name, s.shift_code) AS name,
               COUNT(*) AS shift_count
        FROM work_shifts ws
        JOIN shifts s ON s.id = ws.shift_id
        WHERE ws.employee_id = :employeeId
          AND ws.work_date >= :monthStart
          AND ws.work_date <  :monthEnd
          AND ws.is_active = true
          AND ws.archived_at IS NULL
        GROUP BY COALESCE(s.name, s.shift_code)
        ORDER BY shift_count DESC, name
        """, nativeQuery = true)
    List<ShiftTypeCountProjection> findShiftTypeCountsForEmployeeMonth(
            @Param("employeeId") Long employeeId,
            @Param("monthStart") LocalDate monthStart,
            @Param("monthEnd") LocalDate monthEnd);

    interface ShiftTypeCountProjection {
        String getName();
        int getShiftCount();
    }
}
