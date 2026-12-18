package com.aleksandarparipovic.marel_app.payroll_run_item;

import com.aleksandarparipovic.marel_app.payroll_run.dto.PayrollMonthAggregate;
import com.aleksandarparipovic.marel_app.payroll_run.dto.PayrollRecentDto;
import com.aleksandarparipovic.marel_app.payroll_run.dto.PayrollRunInfoDto;
import com.aleksandarparipovic.marel_app.payroll_run.dto.PayrollRunSearchRow;
import com.aleksandarparipovic.marel_app.payroll_run.dto.PayrollRunSummaryDto;
import com.aleksandarparipovic.marel_app.payroll_run_item.dto.PayrollRunItemActivityDto;
import com.aleksandarparipovic.marel_app.payroll_run_item.dto.SentPayrollRow;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface PayrollRunItemRepository extends JpaRepository<PayrollRunItem, Long>, JpaSpecificationExecutor<PayrollRunItem> {

    /** Fetches the item with its linked MonthlyReport in a single query — needed for version comparison. */
    @Query("SELECT pri FROM PayrollRunItem pri LEFT JOIN FETCH pri.monthlyReport WHERE pri.id = :id")
    Optional<PayrollRunItem> findByIdWithMonthlyReport(@Param("id") Long id);

    List<PayrollRunItem> findByPayrollRun_IdAndEmployee_Id(Long payrollRunId, Long employeeId);

    List<PayrollRunItem> findByPayrollRun_Id(Long payrollRunId);

    Optional<PayrollRunItem> findByMonthlyReport_Id(Long monthlyReportId);

    /** Used to fetch previous month's netPayableAmount for the same employee. */
    @Query("SELECT pri FROM PayrollRunItem pri WHERE pri.employee.id = :employeeId AND pri.period = :period AND pri.archivedAt IS NULL ORDER BY pri.id DESC")
    List<PayrollRunItem> findByEmployee_IdAndPeriod(@Param("employeeId") Long employeeId, @Param("period") LocalDate period);

    /** Used to propagate changes to the next month's item. */
    @Query("SELECT pri FROM PayrollRunItem pri WHERE pri.employee.id = :employeeId AND pri.period = :period AND pri.status != 'LOCKED' AND pri.archivedAt IS NULL ORDER BY pri.id DESC")
    List<PayrollRunItem> findUnlockedByEmployee_IdAndPeriod(@Param("employeeId") Long employeeId, @Param("period") LocalDate period);

    @Query("SELECT pri FROM PayrollRunItem pri LEFT JOIN FETCH pri.monthlyReport WHERE pri.employee.id = :employeeId AND pri.archivedAt IS NULL ORDER BY pri.period DESC")
    List<PayrollRunItem> findRecentByEmployeeId(@Param("employeeId") Long employeeId, Pageable pageable);

    /**
     * One worker's FINISHED payroll months, newest first — what that worker is
     * offered on their own profile.
     *
     * <p>LOCKED and nothing else. A DRAFT is still being prepared and an APPROVED
     * one is waiting for payroll's last word; handing either to the person being
     * paid would publish a figure that can still move, and they would have a
     * document that disagrees with the one they are paid from.
     */
    @Query("""
            SELECT pri FROM PayrollRunItem pri
            LEFT JOIN FETCH pri.monthlyReport
            WHERE pri.employee.id = :employeeId
              AND pri.status = 'LOCKED'
            ORDER BY pri.period DESC
            """)
    List<PayrollRunItem> findLockedByEmployeeId(@Param("employeeId") Long employeeId);

    /**
     * One employee's FINISHED payroll months in {@code [from, period)}, with the
     * ocena each of them applied — what the payslip's mini chart plots beside the
     * current month's own mark.
     *
     * <p>LOCKED only: a month still being prepared is not a finished obračun, and
     * its mark could yet change under the chart. A LOCKED month whose mark was
     * never applied is still RETURNED, with {@code mark} null — the chart draws it
     * as an empty column, which is a different statement from the month not
     * existing at all. {@code COALESCE} reads the šifarnik version's mark and
     * falls back to the legacy typed 0–2 multiplier (V58's CHECK guarantees at
     * most one of the two); {@code DISTINCT ON} takes the latest item where a
     * month somehow holds more than one, same as
     * {@link #findByEmployee_IdAndPeriod} taking the highest id.
     */
    @Query(value = """
        SELECT DISTINCT ON (pri.period)
               pri.period AS period,
               CASE WHEN pri.performance_mark_applied
                    THEN COALESCE(pm.mark, pri.performance_mark)
               END        AS mark
        FROM payroll_run_items pri
        LEFT JOIN performance_marks pm ON pm.id = pri.performance_mark_id
        WHERE pri.employee_id = :employeeId
          AND pri.period >= :from
          AND pri.period < :period
          AND pri.archived_at IS NULL
          AND pri.status = 'LOCKED'
        ORDER BY pri.period DESC, pri.id DESC
        """, nativeQuery = true)
    List<AppliedMarkHistoryRow> findLockedMarkHistoryBetween(@Param("employeeId") Long employeeId,
                                                             @Param("from") LocalDate from,
                                                             @Param("period") LocalDate period);

    /** Projection for {@link #findLockedMarkHistoryBetween}. {@code getMark()} is null for a month without an applied ocena. */
    interface AppliedMarkHistoryRow {
        LocalDate getPeriod();
        java.math.BigDecimal getMark();
    }

    /** Returns summary (id, employeeId, employeeName, month, year) for all items in a given year. */
    @Query(value = """
        SELECT
            pri.id            AS id,
            e.id              AS employeeId,
            e.full_name       AS employeeName,
            pr.report_month   AS month,
            pr.report_year    AS year
        FROM payroll_run_items pri
        JOIN employees e  ON e.id  = pri.employee_id
        JOIN payroll_runs pr ON pr.id = pri.payroll_run_id
        WHERE pr.report_year = :year
          AND pri.archived_at IS NULL
        ORDER BY pr.report_month DESC, e.full_name ASC
        """, nativeQuery = true)
    List<PayrollRunSummaryDto> findSummariesByYear(@Param("year") int year);

    /** Returns last-activity summaries for the current user from employee_payroll_run_item_updates. */
    @Query(value = """
        SELECT
            pri.id            AS id,
            e.id              AS employeeId,
            e.full_name       AS employeeName,
            pr.report_month   AS month,
            pr.report_year    AS year
        FROM employee_payroll_run_item_updates epriu
        JOIN payroll_run_items pri ON pri.id = epriu.payroll_run_item_id
        JOIN employees e           ON e.id   = pri.employee_id
        JOIN payroll_runs pr       ON pr.id  = pri.payroll_run_id
        WHERE epriu.user_id = :userId
          AND pr.report_year  = :year
          AND pr.report_month = :month
          AND pri.archived_at IS NULL
        ORDER BY epriu.last_activity_at DESC
        LIMIT 3
        """, nativeQuery = true)
    List<PayrollRunSummaryDto> findLastActivityByUserAndMonth(@Param("userId") Long userId,
                                                              @Param("year") int year,
                                                              @Param("month") int month);

    /** Paged query for payroll run items by year + month with optional global search and status filter. */
    @Query(value = """
        SELECT
            pri.id              AS id,
            e.id                AS employeeId,
            e.full_name         AS employeeName,
            e.employee_no       AS employeeNo,
            d.name              AS employeeDepartment,
            pri.status          AS status,
            pri.total_net_earnings  AS totalNetEarnings,
            pri.net_payable_amount  AS netPayableAmount,
            pri.monthly_report_id   AS monthlyReportId,
            MAX(epriu.last_activity_at) AS updatedAt,
            (SELECT i.file_id
               FROM images i
              WHERE i.employee_id = e.id
              ORDER BY i.is_primary DESC, i.sort_order ASC, i.id ASC
              LIMIT 1)          AS photoFileId
        FROM payroll_run_items pri
        JOIN employees e    ON e.id  = pri.employee_id
        JOIN departments d  ON d.id  = e.department_id
        JOIN payroll_runs pr ON pr.id = pri.payroll_run_id
        LEFT JOIN employee_payroll_run_item_updates epriu ON epriu.payroll_run_item_id = pri.id
        WHERE pr.report_year  = :year
          AND pr.report_month = :month
          AND pri.archived_at IS NULL
          AND (:search IS NULL OR e.full_name ILIKE '%' || :search || '%' OR e.employee_no ILIKE '%' || :search || '%')
          AND (:status IS NULL OR pri.status = :status)
          AND (:onlySent = FALSE OR pri.status IN ('SENT', 'LOCKED'))
        GROUP BY pri.id, e.id, e.full_name, e.employee_no, d.name,
                 pri.status, pri.total_net_earnings, pri.net_payable_amount, pri.monthly_report_id
        """,
        countQuery = """
        SELECT COUNT(pri.id)
        FROM payroll_run_items pri
        JOIN employees e    ON e.id  = pri.employee_id
        JOIN payroll_runs pr ON pr.id = pri.payroll_run_id
        WHERE pr.report_year  = :year
          AND pr.report_month = :month
          AND pri.archived_at IS NULL
          AND (:search IS NULL OR e.full_name ILIKE '%' || :search || '%' OR e.employee_no ILIKE '%' || :search || '%')
          AND (:status IS NULL OR pri.status = :status)
          AND (:onlySent = FALSE OR pri.status IN ('SENT', 'LOCKED'))
        """,
        nativeQuery = true)
    Page<PayrollRunInfoDto> findPagedByYearAndMonth(@Param("year") int year,
                                                    @Param("month") int month,
                                                    @Param("search") String search,
                                                    @Param("status") String status,
                                                    @Param("onlySent") boolean onlySent,
                                                    Pageable pageable);

    /**
     * The handed-over payrolls of one period — the director's working list.
     *
     * <p>One row per SENT obračun, with the worker's name whole and split, the
     * day they started, when the obračun was last approved, when and by whom it
     * was sent, and — when it travelled alone — the reason it did. The reason
     * lives on the SENT handover row, not on the item, so the latest one is
     * joined in here.
     *
     * <p>{@code month} is {@code 0} for a WHOLE YEAR: the reader asked for the
     * year rather than one of its months. A real month (1–12) narrows it as
     * before. The sentinel keeps the parameter a plain {@code int}, which a
     * native query handles without a cast.
     *
     * <p>Sorting comes from the Pageable over the SELECT aliases; the service
     * whitelists which ones, so nothing user-typed reaches the ORDER BY.
     */
    @Query(value = """
        SELECT
            pri.id                  AS id,
            e.id                    AS employeeId,
            e.full_name             AS employeeName,
            e.first_name            AS firstName,
            e.last_name             AS lastName,
            e.employee_no           AS employeeNo,
            e.employment_start_date AS employmentStartDate,
            pr.report_year          AS reportYear,
            pr.report_month         AS reportMonth,
            pri.monthly_report_id   AS monthlyReportId,
            pri.approved_at         AS approvedAt,
            pri.sent_at             AS sentAt,
            sender.full_name        AS sentByName,
            hs.note                 AS sentNote,
            pri.net_payable_amount  AS netPayableAmount,
            pri.total_net_earnings  AS totalNetEarnings
        FROM payroll_run_items pri
        JOIN employees e     ON e.id  = pri.employee_id
        JOIN payroll_runs pr ON pr.id = pri.payroll_run_id
        LEFT JOIN users sender ON sender.id = pri.sent_by
        LEFT JOIN LATERAL (
            SELECT h.note
            FROM payroll_run_item_handovers h
            WHERE h.payroll_run_item_id = pri.id AND h.event = 'SENT'
            ORDER BY h.occurred_at DESC
            LIMIT 1
        ) hs ON TRUE
        WHERE pr.report_year  = :year
          AND (:month = 0 OR pr.report_month = :month)
          AND pri.archived_at IS NULL
          AND pri.status = 'SENT'
        """,
        countQuery = """
        SELECT COUNT(pri.id)
        FROM payroll_run_items pri
        JOIN payroll_runs pr ON pr.id = pri.payroll_run_id
        WHERE pr.report_year  = :year
          AND (:month = 0 OR pr.report_month = :month)
          AND pri.archived_at IS NULL
          AND pri.status = 'SENT'
        """,
        nativeQuery = true)
    Page<SentPayrollRow> findSentByYearAndMonth(@Param("year") int year,
                                                @Param("month") int month,
                                                Pageable pageable);

    /** Years that hold at least one SENT obračun, newest first — for the year picker. */
    @Query(value = """
        SELECT DISTINCT pr.report_year
        FROM payroll_run_items pri
        JOIN payroll_runs pr ON pr.id = pri.payroll_run_id
        WHERE pri.archived_at IS NULL
          AND pri.status = 'SENT'
        ORDER BY 1 DESC
        """, nativeQuery = true)
    List<Integer> findYearsWithSent();

    /** Months of one year that hold at least one SENT obračun, with how many. */
    @Query(value = """
        SELECT pr.report_month AS month, COUNT(*) AS sentCount
        FROM payroll_run_items pri
        JOIN payroll_runs pr ON pr.id = pri.payroll_run_id
        WHERE pr.report_year = :year
          AND pri.archived_at IS NULL
          AND pri.status = 'SENT'
        GROUP BY pr.report_month
        ORDER BY pr.report_month
        """, nativeQuery = true)
    List<MonthSentCount> findMonthsWithSent(@Param("year") int year);

    interface MonthSentCount {
        Integer getMonth();
        Long getSentCount();
    }

    /** Returns last 3 payroll run items touched by the current user in the given month. */
    @Query(value = """
        SELECT
            pri.monthly_report_id   AS monthlyReportId,
            e.id                    AS employeeId,
            e.full_name             AS employeeName,
            pr.report_month         AS month,
            pr.report_year          AS year,
            epriu.last_activity_at  AS updateTime
        FROM employee_payroll_run_item_updates epriu
        JOIN payroll_run_items pri ON pri.id  = epriu.payroll_run_item_id
        JOIN employees e           ON e.id    = pri.employee_id
        JOIN payroll_runs pr       ON pr.id   = pri.payroll_run_id
        WHERE epriu.user_id    = :userId
          AND pr.report_year   = :year
          AND pr.report_month  = :month
          AND pri.archived_at IS NULL
        ORDER BY epriu.last_activity_at DESC
        LIMIT 3
        """, nativeQuery = true)
    List<PayrollRunItemActivityDto> findItemLastActivityByUserAndMonth(@Param("userId") Long userId,
                                                                       @Param("year") int year,
                                                                       @Param("month") int month);

    /**
     * Flags a whole month for recalculation — what a change to the month's rules asks for.
     *
     * <p>LOCKED items are excluded, as they are in the per-employee variant: a locked figure
     * is one somebody signed off, and marking it stale would either quietly rewrite an
     * approved number or leave a flag nothing will ever clear.
     */
    @Modifying
    @Query("""
        UPDATE PayrollRunItem pri
        SET pri.needsRecalculation = true
        WHERE pri.payrollRun.id IN (
            SELECT pr.id FROM PayrollRun pr
            WHERE pr.reportYear = :year AND pr.reportMonth = :month
        )
        AND pri.archivedAt IS NULL
        AND pri.status <> 'LOCKED'
        """)
    int markNeedsRecalculationByYearAndMonth(@Param("year") int year, @Param("month") int month);

    /**
     * Whether a month is closed — any locked item in it.
     *
     * <p>Asked before anything rewrites what that month is calculated FROM. A locked item is a
     * figure somebody signed off; changing the rule under it would leave the signature
     * attached to arithmetic nobody approved.
     */
    @Query("""
        SELECT count(pri) FROM PayrollRunItem pri
        WHERE pri.payrollRun.id IN (
            SELECT pr.id FROM PayrollRun pr
            WHERE pr.reportYear = :year AND pr.reportMonth = :month
        )
        AND pri.archivedAt IS NULL
        AND pri.status = 'LOCKED'
        """)
    long countLockedForMonth(@Param("year") int year, @Param("month") int month);

    @Modifying
    @Query("""
        UPDATE PayrollRunItem pri
        SET pri.needsRecalculation = true
        WHERE pri.employee.id = :employeeId
          AND pri.status != 'LOCKED'
          AND pri.archivedAt IS NULL
        """)
    int markNeedsRecalculationByEmployeeId(@Param("employeeId") Long employeeId);

    /**
     * One employee, one month.
     *
     * <p>The precise version of the two above, for a dated change that names the
     * months it touched. Marking every month of an employee would reprice ones
     * the change could not have reached.
     */
    @Modifying
    @Query("""
        UPDATE PayrollRunItem pri
        SET pri.needsRecalculation = true
        WHERE pri.employee.id = :employeeId
          AND YEAR(pri.period) = :year
          AND MONTH(pri.period) = :month
          AND pri.status != 'LOCKED'
          AND pri.archivedAt IS NULL
        """)
    int markNeedsRecalculationByEmployeeAndMonth(@Param("employeeId") Long employeeId,
                                                @Param("year") int year,
                                                @Param("month") int month);

    /**
     * Whether this employee's month has been handed on.
     *
     * <p>Asked before anything that would change what the month is built from.
     *
     * <p><b>Both states, not only LOCKED.</b> A locked payroll is a record of
     * what was paid and is never recalculated — an obvious refusal. An APPROVED
     * one is subtler and was the real gap: the shop floor has handed the month
     * over and payroll is working from it, so removing a shift underneath them
     * changes their figures silently, with nothing on screen to say why. Whoever
     * needs the change asks for the month back first, which is what the payroll
     * change request exists for.
     */
    @Query("""
        SELECT count(pri) FROM PayrollRunItem pri
        WHERE pri.employee.id = :employeeId
          AND YEAR(pri.period) = :year
          AND MONTH(pri.period) = :month
          AND pri.status IN ('LOCKED', 'SENT', 'APPROVED')
          AND pri.archivedAt IS NULL
        """)
    long countClosedForEmployeeAndMonth(@Param("employeeId") Long employeeId,
                                        @Param("year") int year,
                                        @Param("month") int month);

    /**
     * @deprecated Retroactive repricing — do not use. Writing a rate onto items
     * this way overwrites months the rate was never in force for, which is the
     * defect employee_payroll_value_history exists to close. Record the rate with
     * {@code EmployeePayrollValueService.setValue} and call
     * {@link #markNeedsRecalculationByEmployeeId} instead: each item then
     * re-resolves the rate for ITS OWN month. Kept only so an existing caller
     * outside this repository is not silently removed.
     */
    @Deprecated
    @Modifying
    @Query("""
        UPDATE PayrollRunItem pri
        SET pri.hourlyRate = :newRate,
            pri.hourlyRateSystem = :newRate,
            pri.needsRecalculation = true
        WHERE pri.employee.id = :employeeId
          AND pri.status != 'LOCKED'
          AND pri.archivedAt IS NULL
          AND (pri.hourlyRateOverridden IS NULL OR pri.hourlyRateOverridden = false)
        """)
    int updateHourlyRateByEmployeeId(@Param("employeeId") Long employeeId,
                                     @Param("newRate") java.math.BigDecimal newRate);

    /**
     * Flag every item a maintenance sweep may recalculate.
     *
     * <p>LOCKED items are excluded, not skipped later: a locked item is an
     * immutable snapshot and getForPayrollAccess refuses to recompute it anyway.
     * Flagging one would leave needs_recalculation set forever on a row nothing
     * will ever clear.
     */
    @Modifying
    @Query("""
        UPDATE PayrollRunItem pri
        SET pri.needsRecalculation = true
        WHERE pri.archivedAt IS NULL
          AND pri.status <> 'LOCKED'
        """)
    int flagAllForRecalculation();

    @Query("""
        SELECT pri.id FROM PayrollRunItem pri
        WHERE pri.archivedAt IS NULL
          AND pri.status <> 'LOCKED'
        ORDER BY pri.id
        """)
    List<Long> findAllRecalculableIds();


    /**
     * Twelve months of obračuni summed up, one row per month that holds any.
     *
     * <p>Counts by status, the two sums the payroll list shows per row, and when
     * anybody last touched an item of the month. Archived items are left out,
     * exactly as the paged list leaves them out, so the two agree. Nothing here
     * is masked: the SERVICE decides what the caller may see.
     */
    @Query(value = """
        WITH items AS (
            SELECT pri.id,
                   pri.status,
                   pri.net_payable_amount,
                   pri.total_net_earnings,
                   pr.report_month AS month
            FROM payroll_run_items pri
            JOIN payroll_runs pr ON pr.id = pri.payroll_run_id
            WHERE pr.report_year = :year
              AND pri.archived_at IS NULL
        ),
        totals AS (
            SELECT i.month,
                   COUNT(*)                                      AS item_count,
                   COUNT(*) FILTER (WHERE i.status = 'DRAFT')    AS draft_count,
                   COUNT(*) FILTER (WHERE i.status = 'APPROVED') AS approved_count,
                   COUNT(*) FILTER (WHERE i.status = 'SENT')     AS sent_count,
                   COUNT(*) FILTER (WHERE i.status = 'LOCKED')   AS locked_count,
                   SUM(i.net_payable_amount)                     AS total_net_payable,
                   SUM(i.total_net_earnings)                     AS total_net_earnings
            FROM items i
            GROUP BY i.month
        ),
        activity AS (
            SELECT i.month, MAX(u.last_activity_at) AS last_activity_at
            FROM items i
            JOIN employee_payroll_run_item_updates u ON u.payroll_run_item_id = i.id
            GROUP BY i.month
        )
        SELECT t.month              AS month,
               t.item_count         AS itemCount,
               t.draft_count        AS draftCount,
               t.approved_count     AS approvedCount,
               t.sent_count         AS sentCount,
               t.locked_count       AS lockedCount,
               t.total_net_payable  AS totalNetPayable,
               t.total_net_earnings AS totalNetEarnings,
               a.last_activity_at   AS lastActivityAt
        FROM totals t
        LEFT JOIN activity a ON a.month = t.month
        ORDER BY t.month
        """, nativeQuery = true)
    List<PayrollMonthAggregate> aggregateMonthsOfYear(@Param("year") int year);

    /**
     * The obračuni one user last had open, at most {@code perMonth} per month of
     * the year — {@link #findItemLastActivityByUserAndMonth} for the whole year
     * in one pass.
     */
    @Query(value = """
        WITH mine AS (
            SELECT pri.monthly_report_id,
                   pri.employee_id,
                   pr.report_month AS month,
                   u.last_activity_at,
                   ROW_NUMBER() OVER (
                       PARTITION BY pr.report_month
                       ORDER BY u.last_activity_at DESC, pri.id DESC
                   ) AS rn
            FROM employee_payroll_run_item_updates u
            JOIN payroll_run_items pri ON pri.id = u.payroll_run_item_id
            JOIN payroll_runs pr       ON pr.id  = pri.payroll_run_id
            WHERE u.user_id = :userId
              AND pr.report_year = :year
              AND pri.archived_at IS NULL
        )
        SELECT m.month             AS month,
               m.monthly_report_id AS monthlyReportId,
               e.id                AS employeeId,
               e.full_name         AS employeeName,
               m.last_activity_at  AS updateTime
        FROM mine m
        JOIN employees e ON e.id = m.employee_id
        WHERE m.rn <= :perMonth
        ORDER BY m.month, m.last_activity_at DESC
        """, nativeQuery = true)
    List<PayrollRecentDto> findRecentPerMonthForUser(@Param("userId") Long userId,
                                                     @Param("year") int year,
                                                     @Param("perMonth") int perMonth);

    /**
     * The obračuni of one year whose worker's name or number contains a fragment.
     * Same {@code lower(column) LIKE} spelling as the karton search, for the same
     * trigram indexes. The status is raw here; the service masks it.
     */
    @Query(value = """
        SELECT pri.monthly_report_id AS monthlyReportId,
               e.id                  AS employeeId,
               e.full_name           AS employeeName,
               e.employee_no         AS employeeNo,
               pr.report_month       AS month,
               pr.report_year        AS year,
               pri.status            AS status
        FROM payroll_run_items pri
        JOIN payroll_runs pr ON pr.id = pri.payroll_run_id
        JOIN employees e     ON e.id  = pri.employee_id
        WHERE pr.report_year = :year
          AND pri.archived_at IS NULL
          AND (lower(e.full_name)   LIKE :pattern
            OR lower(e.employee_no) LIKE :pattern)
        ORDER BY pr.report_month DESC, e.full_name ASC, pri.id ASC
        LIMIT :limit
        """, nativeQuery = true)
    List<PayrollRunSearchRow> searchInYear(@Param("year") int year,
                                           @Param("pattern") String pattern,
                                           @Param("limit") int limit);
}
