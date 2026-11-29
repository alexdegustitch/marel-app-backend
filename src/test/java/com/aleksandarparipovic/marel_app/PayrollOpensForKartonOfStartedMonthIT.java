package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.employee_record.EmployeeRecord;
import com.aleksandarparipovic.marel_app.employee_record.EmployeeRecordService;
import com.aleksandarparipovic.marel_app.monthly_report.MonthlyReport;
import com.aleksandarparipovic.marel_app.monthly_report.MonthlyReportRepository;
import com.aleksandarparipovic.marel_app.payroll_run.PayrollMonthNotStartedException;
import com.aleksandarparipovic.marel_app.payroll_run.PayrollRunRepository;
import com.aleksandarparipovic.marel_app.payroll_run_item.PayrollRunItem;
import com.aleksandarparipovic.marel_app.payroll_run_item.PayrollRunItemRepository;
import com.aleksandarparipovic.marel_app.payroll_run_item.PayrollRunItemService;
import com.aleksandarparipovic.marel_app.payroll_run_item_category.PayrollRunItemCategoryRepository;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.support.PayrollScenarioFixture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.YearMonth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A karton that appeared on its own — a new hire, a first shift — opens its
 * payroll whenever the month's payroll is running, and says WHY it cannot when
 * nobody has started the month yet.
 *
 * <p>WHY THIS EXISTS. Payroll items were created only by "Kreiraj kartone" for a
 * whole month. A karton created any other way got a monthly report from the
 * recalculation but never a payroll item, so the payroll screen showed only
 * "Nije moguće učitati obračun" — and "Kreiraj kartone" was not even offered,
 * because the month already had kartoni.
 *
 * <p>The rule that stays: adding one person does not start a month nobody has
 * started (see EmployeeKartonOnJoinAndReturnIT).
 */
@Transactional
class PayrollOpensForKartonOfStartedMonthIT extends AbstractIntegrationTest {

    /** Months no other scenario uses, so "not started" is really not started. */
    private static final YearMonth UNSTARTED = YearMonth.of(2033, 3);
    private static final YearMonth RUNNING = YearMonth.of(2033, 5);

    @Autowired private PayrollScenarioFixture fixture;
    @Autowired private EmployeeRecordService employeeRecordService;
    @Autowired private MonthlyReportRepository monthlyReportRepository;
    @Autowired private PayrollRunRepository payrollRunRepository;
    @Autowired private PayrollRunItemRepository payrollRunItemRepository;
    @Autowired private PayrollRunItemCategoryRepository categoryRepository;
    @Autowired private PayrollRunItemService payrollRunItemService;

    @Test
    @DisplayName("a month nobody started refuses with the month, not with 'not found'")
    void unstartedMonthNamesTheMonth() {
        MonthlyReport report = reportOfOwnKarton(UNSTARTED);

        assertThatThrownBy(() -> payrollRunItemService.getDetails(report.getId()))
                .isInstanceOf(PayrollMonthNotStartedException.class)
                .satisfies(ex -> {
                    PayrollMonthNotStartedException e = (PayrollMonthNotStartedException) ex;
                    assertThat(e.getYear()).isEqualTo(2033);
                    assertThat(e.getMonth()).isEqualTo(3);
                });
        // Opening the screen did not start the month on its own.
        assertThat(payrollRunRepository.findFirstByReportYearAndReportMonth(2033, 3)).isEmpty();
    }

    @Test
    @DisplayName("starting the month gives every karton of it a payroll that opens")
    void startingTheMonthOpensThePayroll() {
        MonthlyReport report = reportOfOwnKarton(UNSTARTED);

        payrollRunItemService.startMonthOf(report.getId());

        assertThat(payrollRunRepository.findFirstByReportYearAndReportMonth(2033, 3)).isPresent();
        var detail = payrollRunItemService.getDetails(report.getId());
        assertThat(detail.getSummary().getId()).isNotNull();
        assertThat(detail.getCategories()).isNotEmpty();
    }

    @Test
    @DisplayName("a karton that appeared in a RUNNING month gets its payroll on opening")
    void kartonInRunningMonthJoinsIt() {
        // Somebody started RUNNING: a payroll already exists in it.
        PayrollScenarioFixture.Scenario started = fixture.scenario().period(RUNNING).build();
        long othersCategoriesBefore = categoriesOf(started.item());

        // A second worker's karton appears in that month afterwards, with figures
        // from the recalculation and no payroll item.
        MonthlyReport late = reportOfOwnKarton(RUNNING);
        assertThat(payrollRunItemRepository.findByMonthlyReport_Id(late.getId())).isEmpty();

        var detail = payrollRunItemService.getDetails(late.getId());

        PayrollRunItem joined = payrollRunItemRepository.findByMonthlyReport_Id(late.getId()).orElseThrow();
        assertThat(detail.getSummary().getId()).isEqualTo(joined.getId());
        assertThat(joined.getPayrollRun().getId()).isEqualTo(started.payrollRun().getId());
        // Joining one karton seeds THAT payroll, never the others of the month.
        assertThat(categoriesOf(started.item())).isEqualTo(othersCategoriesBefore);
    }

    private long categoriesOf(PayrollRunItem item) {
        return categoryRepository.findByPayrollRunItem_IdIn(java.util.List.of(item.getId())).size();
    }

    /**
     * A worker of their own (built in a month of no interest to the test), a
     * karton in {@code month} opened the way a first shift opens it, and the
     * monthly report the recalculation would write for it.
     */
    private MonthlyReport reportOfOwnKarton(YearMonth month) {
        PayrollScenarioFixture.Scenario elsewhere = fixture.scenario().period(YearMonth.of(2032, 1)).build();
        EmployeeRecord karton = employeeRecordService
                .getOrCreateMonthlyRecord(elsewhere.employee().getId(), month.atDay(1));
        return monthlyReportRepository.saveAndFlush(MonthlyReport.builder()
                .employeeRecord(karton)
                .startDate(month.atDay(1))
                .endDate(month.atEndOfMonth())
                .totalShiftMinutes(480)
                .totalWorkMinutes(480)
                .monthlyBonusEligibleMinutes(480)
                .totalAbsencePaidMinutes(0)
                .totalAbsenceUnpaidMinutes(0)
                .totalAbsenceMinutes(0)
                .totalSickLeavePaidMinutes(0)
                .totalSickLeaveUnpaidMinutes(0)
                .totalSickLeaveMinutes(0)
                .totalApprovedMinutes(480)
                .totalQuantity(0)
                .totalScrap(0)
                .totalWeightedNormMinutes(new BigDecimal("480.00"))
                .mealAllowanceNum(1)
                .calcVersion(1)
                .version(0)
                .status("OPEN")
                .build());
    }
}
