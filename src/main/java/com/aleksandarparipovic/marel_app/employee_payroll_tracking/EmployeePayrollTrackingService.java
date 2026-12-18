package com.aleksandarparipovic.marel_app.employee_payroll_tracking;

import com.aleksandarparipovic.marel_app.auth.CurrentUserService;
import com.aleksandarparipovic.marel_app.employee.Employee;
import com.aleksandarparipovic.marel_app.employee.repository.EmployeeRepository;
import com.aleksandarparipovic.marel_app.monthly_report.MonthlyReport;
import com.aleksandarparipovic.marel_app.monthly_report.MonthlyReportRepository;
import com.aleksandarparipovic.marel_app.payroll_run.PayrollRunInitializationService;
import com.aleksandarparipovic.marel_app.payroll_run_item.PayrollRunItem;
import com.aleksandarparipovic.marel_app.payroll_run_item.PayrollRunItemRepository;
import com.aleksandarparipovic.marel_app.recalc_queue.RecalcQueueService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Whether this system keeps a worker's obračun, and what happens to the months
 * already running when that changes.
 *
 * <p><b>Turned on:</b> the months the person chose get an obračun — created, or
 * the one archived when it was turned off brought back — and are recalculated.
 * A month already handed over then has a draft again, so it is handed over once
 * more after that draft is approved.
 *
 * <p><b>Turned off:</b> the chosen months' obračun is archived, never deleted:
 * hidden from every list and check, kept for the day it is turned on again. One
 * already handed over (SENT) or paid (LOCKED) stays as it is.
 *
 * <p>Only months whose payroll somebody started, where the worker has a live
 * karton, and that are not yet paid, are offered at all.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EmployeePayrollTrackingService {

    static final String RECALC_REASON = "PAYROLL_TRACKING_ON";

    private static final Set<String> ARCHIVABLE = Set.of("DRAFT", "APPROVED");

    private final EmployeeRepository employeeRepository;
    private final MonthlyReportRepository monthlyReportRepository;
    private final PayrollRunItemRepository payrollRunItemRepository;
    private final PayrollRunInitializationService payrollRunInitializationService;
    private final RecalcQueueService recalcQueueService;
    private final CurrentUserService currentUserService;
    private final EntityManager entityManager;

    // ── Reading ──────────────────────────────────────────────────────────────

    /**
     * The months a change to {@code tracked} would touch, newest first.
     *
     * @param tracked the value the person is about to choose
     */
    @Transactional(readOnly = true)
    public TrackingPreview preview(Long employeeId, boolean tracked) {
        Employee employee = require(employeeId);
        List<MonthRow> rows = monthsOf(employeeId);
        List<MonthChoice> months = new ArrayList<>();
        for (MonthRow row : rows) {
            MonthChoice choice = tracked ? choiceForOn(row) : choiceForOff(row);
            if (choice != null) {
                months.add(choice);
            }
        }
        return new TrackingPreview(employee.isPayrollTracked(), tracked, withPreselection(months));
    }

    private MonthChoice choiceForOn(MonthRow row) {
        boolean live = row.itemId() != null && !row.itemArchived();
        if (live) {
            return null;
        }
        String effect = row.itemArchived() ? "RESTORE" : "CREATE";
        return new MonthChoice(row.year(), row.month(), effect, true, false, row.monthSent());
    }

    private MonthChoice choiceForOff(MonthRow row) {
        boolean live = row.itemId() != null && !row.itemArchived();
        if (!live) {
            return null;
        }
        boolean archivable = ARCHIVABLE.contains(row.itemStatus());
        return new MonthChoice(row.year(), row.month(), archivable ? "ARCHIVE" : "STAYS",
                archivable, false, row.monthSent());
    }

    /**
     * The current month is ticked when it is offered; a single selectable month
     * is ticked whichever it is.
     */
    private static List<MonthChoice> withPreselection(List<MonthChoice> months) {
        YearMonth now = YearMonth.now();
        List<MonthChoice> selectable = months.stream().filter(MonthChoice::selectable).toList();
        boolean single = selectable.size() == 1;
        return months.stream()
                .map(m -> m.selectable() && (single || YearMonth.of(m.year(), m.month()).equals(now))
                        ? m.ticked()
                        : m)
                .toList();
    }

    // ── Changing ─────────────────────────────────────────────────────────────

    @Transactional
    public TrackingPreview change(Long employeeId, ChangeRequest request) {
        Employee employee = require(employeeId);
        boolean tracked = request.tracked();
        Set<YearMonth> chosen = request.months() == null ? Set.of()
                : request.months().stream()
                        .map(m -> YearMonth.of(m.year(), m.month()))
                        .collect(Collectors.toCollection(LinkedHashSet::new));

        // Checked against what would have been offered, before anything moves:
        // a month nobody could tick on the screen is refused, not half-done.
        Map<YearMonth, MonthRow> rows = monthsOf(employeeId).stream()
                .collect(Collectors.toMap(r -> YearMonth.of(r.year(), r.month()), Function.identity(), (a, b) -> a));
        for (YearMonth ym : chosen) {
            MonthRow row = rows.get(ym);
            MonthChoice choice = row == null ? null : (tracked ? choiceForOn(row) : choiceForOff(row));
            if (choice == null || !choice.selectable()) {
                throw new IllegalArgumentException("Za " + label(ym) + " to nije moguće"
                        + (tracked ? ": radnik za taj mesec već ima obračun ili mesec nije otvoren."
                                   : ": obračun je već predat ili ne postoji."));
            }
        }

        employee.setPayrollTracked(tracked);
        employeeRepository.saveAndFlush(employee);

        for (YearMonth ym : chosen) {
            MonthRow row = rows.get(ym);
            if (tracked) {
                turnOn(employee, row, ym);
            } else {
                turnOff(row);
            }
        }
        log.info("[PayrollTracking] employee {} → tracked={}, months={}", employeeId, tracked, chosen);
        return preview(employeeId, tracked);
    }

    private void turnOn(Employee employee, MonthRow row, YearMonth ym) {
        if (row.itemArchived()) {
            PayrollRunItem item = payrollRunItemRepository.findById(row.itemId()).orElseThrow();
            item.setArchivedAt(null);
            item.setNeedsRecalculation(true);
            payrollRunItemRepository.save(item);
        } else {
            MonthlyReport report = monthlyReportRepository.findById(row.monthlyReportId()).orElseThrow();
            payrollRunInitializationService.initializePayrollForMonthlyReport(
                    report, currentUserService.getCurrentUserId());
        }
        // As a recalculation: the report is rebuilt, and the obračun re-prices
        // on its next read — which every list does.
        recalcQueueService.enqueueMonthlyJob(employee, ym.getYear(), ym.getMonthValue(), RECALC_REASON);
        payrollRunItemRepository.markNeedsRecalculationByEmployeeAndMonth(
                employee.getId(), ym.getYear(), ym.getMonthValue());
    }

    private void turnOff(MonthRow row) {
        PayrollRunItem item = payrollRunItemRepository.findById(row.itemId()).orElseThrow();
        item.setArchivedAt(OffsetDateTime.now());
        payrollRunItemRepository.save(item);
    }

    // ── The months ───────────────────────────────────────────────────────────

    /**
     * Every started, unpaid month in which this worker has a live karton with a
     * monthly report — with their obračun in it, if any.
     *
     * <p>"Paid" is a month with a LOCKED obračun: locking is month-wide, and a
     * paid month is history no switch reaches.
     */
    @SuppressWarnings("unchecked")
    private List<MonthRow> monthsOf(Long employeeId) {
        List<Object[]> rows = entityManager.createNativeQuery("""
                SELECT pr.report_year,
                       pr.report_month,
                       mr.id,
                       pri.id,
                       pri.status,
                       (pri.archived_at IS NOT NULL),
                       EXISTS (SELECT 1 FROM payroll_run_items s
                               WHERE s.payroll_run_id = pr.id
                                 AND s.archived_at IS NULL
                                 AND s.status = 'SENT')
                FROM employee_records er
                JOIN monthly_reports mr ON mr.employee_record_id = er.id
                JOIN payroll_runs pr
                  ON pr.report_year  = EXTRACT(YEAR  FROM er.start_date)
                 AND pr.report_month = EXTRACT(MONTH FROM er.start_date)
                LEFT JOIN payroll_run_items pri
                  ON pri.payroll_run_id = pr.id
                 AND pri.employee_id = er.employee_id
                WHERE er.employee_id = :employeeId
                  AND er.archived_at IS NULL
                  AND NOT EXISTS (SELECT 1 FROM payroll_run_items l
                                  WHERE l.payroll_run_id = pr.id
                                    AND l.archived_at IS NULL
                                    AND l.status = 'LOCKED')
                ORDER BY pr.report_year DESC, pr.report_month DESC
                """)
                .setParameter("employeeId", employeeId)
                .getResultList();
        return rows.stream().map(r -> new MonthRow(
                ((Number) r[0]).intValue(),
                ((Number) r[1]).intValue(),
                ((Number) r[2]).longValue(),
                r[3] == null ? null : ((Number) r[3]).longValue(),
                (String) r[4],
                Boolean.TRUE.equals(r[5]),
                Boolean.TRUE.equals(r[6])))
                .toList();
    }

    private Employee require(Long employeeId) {
        return employeeRepository.findById(employeeId)
                .orElseThrow(() -> new EntityNotFoundException("Radnik nije pronađen."));
    }

    private static String label(YearMonth ym) {
        return String.format("%02d.%d.", ym.getMonthValue(), ym.getYear());
    }

    private record MonthRow(int year, int month, long monthlyReportId, Long itemId,
                            String itemStatus, boolean itemArchived, boolean monthSent) {
    }

    // ── API shapes ───────────────────────────────────────────────────────────

    /**
     * @param effect      CREATE / RESTORE when turning on; ARCHIVE / STAYS when
     *                    turning off
     * @param selectable  false for STAYS — an obračun already handed over
     * @param preselected ticked when the dialog opens
     * @param monthSent   somebody's obračun of the month is already handed over,
     *                    so a new one there needs handing over afterwards
     */
    public record MonthChoice(int year, int month, String effect, boolean selectable,
                              boolean preselected, boolean monthSent) {
        MonthChoice ticked() {
            return new MonthChoice(year, month, effect, selectable, true, monthSent);
        }
    }

    public record TrackingPreview(boolean currentlyTracked, boolean tracked, List<MonthChoice> months) {
    }

    public record MonthRef(int year, int month) {
    }

    public record ChangeRequest(boolean tracked, List<MonthRef> months) {
    }
}
