package com.aleksandarparipovic.marel_app.payroll_run;

import com.aleksandarparipovic.marel_app.monthly_report.MonthlyReport;
import com.aleksandarparipovic.marel_app.payroll_adjustment_category.PayrollAdjustmentCategory;
import com.aleksandarparipovic.marel_app.payroll_adjustment_category.PayrollAdjustmentCategoryRepository;
import com.aleksandarparipovic.marel_app.payroll_run.event.PayrollMonthInitEvent;
import com.aleksandarparipovic.marel_app.payroll_run_item.PayrollRunItem;
import com.aleksandarparipovic.marel_app.work_code.WorkCodeCategory;
import com.aleksandarparipovic.marel_app.work_category_resolution.PayrollSchemeScope;
import com.aleksandarparipovic.marel_app.work_category_resolution.PayrollSchemeScopeService;
import com.aleksandarparipovic.marel_app.work_code.repository.WorkCodeCategoryRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

/**
 * Handles async bulk initialization of all payroll structures for a given month.
 * Triggered after employee records are committed via {@link PayrollMonthInitEvent}.
 *
 * <p>Each phase runs in its own transaction to keep individual steps small and
 * avoid one giant transaction that holds locks for too long.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PayrollRunInitializationService {
    private final PayrollRunRepository payrollRunRepository;
    private final PayrollAdjustmentCategoryRepository payrollAdjustmentCategoryRepository;
    private final WorkCodeCategoryRepository workCodeCategoryRepository;
    private final PayrollRunInitializationTxService txService;
    private final PayrollSchemeScopeService payrollSchemeScopeService;
    private final com.aleksandarparipovic.marel_app.employee_record.repository.EmployeeRecordRepository employeeRecordRepository;

    /**
     * Entry point — called from the event listener after HTTP transaction commits.
     */
    @Async
    public void initializePayrollMonth(PayrollMonthInitEvent event) {
        try {
            initializePayrollMonthNow(event);
        } catch (Exception ex) {
            log.error("[PayrollInit] Failed initialization for {}/{}: {}",
                    event.year(), event.month(), ex.getMessage(), ex);
        }
    }

    /**
     * The same initialization, in the caller's thread, with failures reaching the
     * caller. Used where a person pressed "Pokreni obračun za mesec" and is
     * waiting to open the payroll it creates — a swallowed failure there would
     * look like success followed by the same error as before.
     *
     * <p>Idempotent like the async path: every phase skips what already exists.
     */
    public void initializePayrollMonthNow(PayrollMonthInitEvent event) {
        int year = event.year();
        int month = event.month();
        Long userId = event.initiatedByUserId();
        List<Long> employeeRecordIds = event.employeeRecordIds();

        log.info("[PayrollInit] Starting initialization for {}/{}, {} employee records, userId={}",
                year, month, employeeRecordIds.size(), userId);

        // Phase 1: create monthly reports for each employee record
        txService.createMonthlyReports(employeeRecordIds, year, month);

        // Phase 2: create or get the single payroll run for this month
        PayrollRun payrollRun = getOrCreatePayrollRun(year, month, userId);

        // Phase 3: create payroll run items — re-fetch with employee eagerly loaded
        List<MonthlyReport> monthlyReportsWithEmployee =
                txService.loadMonthlyReportsWithEmployee(employeeRecordIds);
        List<PayrollRunItem> items = onlyItemsOf(
                txService.createPayrollRunItems(payrollRun, monthlyReportsWithEmployee),
                monthlyReportsWithEmployee);

        // Phase 4: create item categories for each active work code category
        // in force during this month — a re-versioned code's superseded
        // rows are history, not the month's categories.
        LocalDate monthStart = YearMonth.of(year, month).atDay(1);
        LocalDate monthEnd = YearMonth.of(year, month).atEndOfMonth();
        List<WorkCodeCategory> activeWorkCategories =
                workCodeCategoryRepository.findByIsActiveTrueAndArchivedAtIsNullOrderByDisplayOrderAscIdAsc()
                        .stream().filter(c -> c.isInForceDuring(monthStart, monthEnd)).toList();
        List<PayrollAdjustmentCategory> allAdjCategoriesForScope =
                payrollAdjustmentCategoryRepository.findByIsActiveTrueAndArchivedAtIsNull();

        // What each employee's compensation scheme allows across this month.
        // Resolved once for the whole run, not per employee.
        Map<Long, PayrollSchemeScope> scopes = payrollSchemeScopeService.scopesFor(
                items.stream().map(i -> i.getEmployee().getId()).toList(),
                YearMonth.of(year, month).atDay(1),
                YearMonth.of(year, month).atEndOfMonth(),
                activeWorkCategories,
                allAdjCategoriesForScope);

        txService.createPayrollRunItemCategories(items, activeWorkCategories, scopes);

        // Phase 5: create adjustments for each active adjustment category.
        // Seeded set only: carrier categories for hand-added lines (CUSTOM)
        // stay out, or every payslip would print an empty "Ručna stavka".
        List<PayrollAdjustmentCategory> activeAdjCategories =
                payrollAdjustmentCategoryRepository.findByIsActiveTrueAndArchivedAtIsNullAndSeedOnInitTrue();
        txService.createPayrollAdjustments(items, activeAdjCategories, scopes, userId);

        txService.populatePreviousMonthData(items);

        log.info("[PayrollInit] Completed initialization for {}/{}: payrollRunId={}, items={}, monthlyReports={}",
                year, month, payrollRun.getId(), items.size(), monthlyReportsWithEmployee.size());
    }

    /**
     * One run per month is a UNIQUE constraint, and two initializations of the
     * same month can now overlap (a new karton's init beside somebody starting
     * the month). The loser's insert fails in its own transaction; reading again
     * in a fresh one finds the winner's run.
     */
    private PayrollRun getOrCreatePayrollRun(int year, int month, Long userId) {
        try {
            return txService.getOrCreatePayrollRun(year, month, userId);
        } catch (org.springframework.dao.DataIntegrityViolationException race) {
            return payrollRunRepository.findFirstByReportYearAndReportMonth(year, month)
                    .orElseThrow(() -> race);
        }
    }

    /**
     * The items of THESE monthly reports, not of the whole run.
     *
     * <p>{@code createPayrollRunItems} answers every item of the month. Seeding
     * categories and adjustments, and copying last month's figures, over all of
     * them would reach into other employees' payrolls — approved, sent or locked
     * ones included — whenever one karton joins a running month.
     */
    private static List<PayrollRunItem> onlyItemsOf(List<PayrollRunItem> items, List<MonthlyReport> reports) {
        java.util.Set<Long> reportIds = reports.stream()
                .map(MonthlyReport::getId)
                .collect(java.util.stream.Collectors.toSet());
        return items.stream()
                .filter(item -> item.getMonthlyReport() != null
                        && reportIds.contains(item.getMonthlyReport().getId()))
                .toList();
    }

    /**
     * "Pokreni obračun za mesec": starts the month's payroll for every karton the
     * month already has — exactly what "Kreiraj kartone" does after creating the
     * missing kartoni, without creating any. That button is offered only on an
     * empty month, so a month whose kartoni appeared on their own (a new hire, a
     * first shift) had no way to start its payroll at all.
     *
     * <p>Synchronous: the person is waiting to open the payroll it creates.
     *
     * @return how many kartoni the month has (each now has its payroll item)
     */
    public int startMonth(int year, int month, Long userId) {
        LocalDate monthStart = YearMonth.of(year, month).atDay(1);
        List<Long> recordIds = employeeRecordRepository.findAllByStartDate(monthStart)
                .stream().map(com.aleksandarparipovic.marel_app.employee_record.EmployeeRecord::getId).toList();
        if (recordIds.isEmpty()) {
            throw new IllegalArgumentException("Mesec " + String.format("%02d", month) + "." + year
                    + ". nema nijedan karton. Kreirajte kartone pa pokrenite obračun.");
        }
        initializePayrollMonthNow(new PayrollMonthInitEvent(year, month, recordIds, userId));
        return recordIds.size();
    }

    /** Whether somebody has started this month's payroll. */
    public boolean isMonthStarted(int year, int month) {
        return payrollRunRepository.findFirstByReportYearAndReportMonth(year, month).isPresent();
    }

    // ─── Single monthly-report initialization ────────────────────────────────

    /**
     * Called after a single {@link MonthlyReport} is created to ensure the matching
     * payroll structures exist. If no PayrollRun exists yet for the period, exits silently.
     */
    public void initializePayrollForMonthlyReport(MonthlyReport mr, Long userId) {
        int year  = mr.getStartDate().getYear();
        int month = mr.getStartDate().getMonthValue();

        PayrollRun payrollRun = payrollRunRepository
                .findFirstByReportYearAndReportMonth(year, month)
                .orElse(null);

        if (payrollRun == null) {
            log.info("[PayrollInit] No PayrollRun found for {}/{} — skipping payroll init for monthlyReport id={}",
                    year, month, mr.getId());
            return;
        }

        List<MonthlyReport> single = List.of(mr);
        List<PayrollRunItem> items = onlyItemsOf(txService.createPayrollRunItems(payrollRun, single), single);

        List<WorkCodeCategory> activeWorkCategories =
                workCodeCategoryRepository.findByIsActiveTrueAndArchivedAtIsNullOrderByDisplayOrderAscIdAsc()
                        .stream().filter(c -> c.isInForceDuring(mr.getStartDate(), mr.getEndDate())).toList();
        // The scope answers "may this employee's payslip carry this line" and must
        // know every category, carriers included; only the seeded set becomes rows.
        List<PayrollAdjustmentCategory> allAdjCategoriesForScope =
                payrollAdjustmentCategoryRepository.findByIsActiveTrueAndArchivedAtIsNull();
        List<PayrollAdjustmentCategory> activeAdjCategories =
                payrollAdjustmentCategoryRepository.findByIsActiveTrueAndArchivedAtIsNullAndSeedOnInitTrue();

        Map<Long, PayrollSchemeScope> scopes = payrollSchemeScopeService.scopesFor(
                items.stream().map(i -> i.getEmployee().getId()).toList(),
                mr.getStartDate(),
                mr.getEndDate(),
                activeWorkCategories,
                allAdjCategoriesForScope);

        txService.createPayrollRunItemCategories(items, activeWorkCategories, scopes);
        txService.createPayrollAdjustments(items, activeAdjCategories, scopes, userId);

        txService.populatePreviousMonthData(items);

        log.info("[PayrollInit] Initialized payroll structures for monthlyReport id={}, payrollRunId={}, items={}",
                mr.getId(), payrollRun.getId(), items.size());
    }
}

