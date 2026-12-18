package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.employee.Employee;
import com.aleksandarparipovic.marel_app.employee.repository.EmployeeRepository;
import com.aleksandarparipovic.marel_app.employee_payroll_tracking.EmployeePayrollTrackingService;
import com.aleksandarparipovic.marel_app.employee_payroll_tracking.EmployeePayrollTrackingService.ChangeRequest;
import com.aleksandarparipovic.marel_app.employee_payroll_tracking.EmployeePayrollTrackingService.MonthChoice;
import com.aleksandarparipovic.marel_app.employee_payroll_tracking.EmployeePayrollTrackingService.MonthRef;
import com.aleksandarparipovic.marel_app.employee_record.EmployeeRecord;
import com.aleksandarparipovic.marel_app.employee_record.EmployeeRecordService;
import com.aleksandarparipovic.marel_app.monthly_report.MonthlyReport;
import com.aleksandarparipovic.marel_app.monthly_report.MonthlyReportRepository;
import com.aleksandarparipovic.marel_app.payroll_run.PayrollNotTrackedException;
import com.aleksandarparipovic.marel_app.payroll_run.PayrollRunInitializationService;
import com.aleksandarparipovic.marel_app.payroll_run_item.PayrollRunItem;
import com.aleksandarparipovic.marel_app.payroll_run_item.PayrollRunItemRepository;
import com.aleksandarparipovic.marel_app.payroll_run_item.PayrollRunItemService;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.support.PayrollScenarioFixture;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A worker whose obračun this system does not keep: a karton and its figures as
 * usual, no payroll item; turning it on creates and recalculates the chosen
 * months, turning it off archives them, turning it on again brings the same one
 * back.
 */
@Transactional
class WorkerWithoutPayrollIT extends AbstractIntegrationTest {

    /** A month no other scenario uses. */
    private static final YearMonth RUNNING = YearMonth.of(2034, 2);

    @Autowired private PayrollScenarioFixture fixture;
    @Autowired private EmployeeRecordService employeeRecordService;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private MonthlyReportRepository monthlyReportRepository;
    @Autowired private PayrollRunItemRepository payrollRunItemRepository;
    @Autowired private PayrollRunItemService payrollRunItemService;
    @Autowired private PayrollRunInitializationService payrollRunInitializationService;
    @Autowired private EmployeePayrollTrackingService trackingService;
    @Autowired private EntityManager entityManager;

    @Test
    @DisplayName("no obračun is created for a worker whose obračun is not kept, and none is missing")
    void untrackedWorkerGetsNoPayroll() {
        fixture.scenario().period(RUNNING).build();
        Employee worker = workerOfOwn(false);
        MonthlyReport report = reportOfKarton(worker, RUNNING);

        payrollRunInitializationService.initializePayrollForMonthlyReport(report, null);

        assertThat(payrollRunItemRepository.findByMonthlyReport_Id(report.getId())).isEmpty();
        assertThatThrownBy(() -> payrollRunItemService.getDetails(report.getId()))
                .isInstanceOf(PayrollNotTrackedException.class);
        assertThat(payrollRunItemRepository.findByMonthlyReport_Id(report.getId())).isEmpty();
        assertThat(missingIn(RUNNING)).doesNotContain(fullName(worker));
    }

    @Test
    @DisplayName("on → the chosen month gets an obračun; off → archived; on again → the same one back")
    void onOffOnKeepsTheSameObracun() {
        fixture.scenario().period(RUNNING).build();
        Employee worker = workerOfOwn(false);
        MonthlyReport report = reportOfKarton(worker, RUNNING);

        // Turning on offers the running month, to be created.
        List<MonthChoice> offered = trackingService.preview(worker.getId(), true).months();
        assertThat(offered).singleElement().satisfies(m -> {
            assertThat(m.effect()).isEqualTo("CREATE");
            assertThat(m.selectable()).isTrue();
            assertThat(m.preselected()).isTrue();
        });

        trackingService.change(worker.getId(), new ChangeRequest(true, List.of(ref(RUNNING))));
        entityManager.flush();
        entityManager.clear();
        PayrollRunItem created = payrollRunItemRepository.findByMonthlyReport_Id(report.getId()).orElseThrow();
        assertThat(created.getArchivedAt()).isNull();
        assertThat(created.getNeedsRecalculation()).isTrue();
        assertThat(employeeRepository.findById(worker.getId()).orElseThrow().isPayrollTracked()).isTrue();

        // Turning off archives it: out of the karton, out of "missing".
        assertThat(trackingService.preview(worker.getId(), false).months())
                .filteredOn(m -> m.year() == RUNNING.getYear() && m.month() == RUNNING.getMonthValue())
                .singleElement().extracting(MonthChoice::effect).isEqualTo("ARCHIVE");
        trackingService.change(worker.getId(), new ChangeRequest(false, List.of(ref(RUNNING))));
        entityManager.flush();
        entityManager.clear();
        assertThat(payrollRunItemRepository.findById(created.getId()).orElseThrow().getArchivedAt()).isNotNull();
        assertThatThrownBy(() -> payrollRunItemService.getDetails(report.getId()))
                .isInstanceOf(PayrollNotTrackedException.class);
        assertThat(missingIn(RUNNING)).doesNotContain(fullName(worker));

        // On again: the archived one comes back, nothing new is made.
        assertThat(trackingService.preview(worker.getId(), true).months())
                .singleElement().extracting(MonthChoice::effect).isEqualTo("RESTORE");
        trackingService.change(worker.getId(), new ChangeRequest(true, List.of(ref(RUNNING))));
        entityManager.flush();
        entityManager.clear();
        PayrollRunItem back = payrollRunItemRepository.findByMonthlyReport_Id(report.getId()).orElseThrow();
        assertThat(back.getId()).isEqualTo(created.getId());
        assertThat(back.getArchivedAt()).isNull();
    }

    @Test
    @DisplayName("turning on without choosing a month leaves the worker missing from that month")
    void onWithoutMonthsCreatesNothing() {
        fixture.scenario().period(RUNNING).build();
        Employee worker = workerOfOwn(false);
        MonthlyReport report = reportOfKarton(worker, RUNNING);

        trackingService.change(worker.getId(), new ChangeRequest(true, List.of()));

        assertThat(payrollRunItemRepository.findByMonthlyReport_Id(report.getId())).isEmpty();
        assertThat(missingIn(RUNNING)).contains(fullName(worker));
    }

    @Test
    @DisplayName("an obračun already handed over stays when the obračun stops being kept")
    void sentObracunStays() {
        PayrollScenarioFixture.Scenario s = fixture.scenario().period(RUNNING).build();
        s.item().setStatus("SENT");
        payrollRunItemRepository.saveAndFlush(s.item());

        assertThat(trackingService.preview(s.employee().getId(), false).months())
                .singleElement().satisfies(m -> {
                    assertThat(m.effect()).isEqualTo("STAYS");
                    assertThat(m.selectable()).isFalse();
                });
        assertThatThrownBy(() -> trackingService.change(s.employee().getId(),
                new ChangeRequest(false, List.of(ref(RUNNING)))))
                .isInstanceOf(IllegalArgumentException.class);
        // Refused before anything moved.
        entityManager.clear();
        assertThat(employeeRepository.findById(s.employee().getId()).orElseThrow().isPayrollTracked()).isTrue();
        assertThat(payrollRunItemRepository.findById(s.item().getId()).orElseThrow().getArchivedAt()).isNull();
    }

    // ── helpers ──────────────────────────────────────────────────────────────

    private Employee workerOfOwn(boolean tracked) {
        Employee e = fixture.scenario().period(YearMonth.of(2032, 1)).build().employee();
        e.setPayrollTracked(tracked);
        return employeeRepository.saveAndFlush(e);
    }

    private String fullName(Employee e) {
        entityManager.flush();
        return employeeRepository.findById(e.getId()).map(found -> {
            entityManager.refresh(found);
            return found.getFullName();
        }).orElseThrow();
    }

    private List<String> missingIn(YearMonth ym) {
        entityManager.flush();
        return employeeRepository.findEmployedWithoutPayrollForMonth(
                ym.getYear(), ym.getMonthValue(), ym.atDay(1), ym.atEndOfMonth());
    }

    private static MonthRef ref(YearMonth ym) {
        return new MonthRef(ym.getYear(), ym.getMonthValue());
    }

    private MonthlyReport reportOfKarton(Employee worker, YearMonth month) {
        EmployeeRecord karton = employeeRecordService.getOrCreateMonthlyRecord(worker.getId(), month.atDay(1));
        return monthlyReportRepository.findByEmployeeRecord_Id(karton.getId())
                .orElseGet(() -> monthlyReportRepository.saveAndFlush(MonthlyReport.builder()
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
                        .build()));
    }
}
