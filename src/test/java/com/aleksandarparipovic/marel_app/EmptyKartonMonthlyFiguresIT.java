package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.employee_record.EmployeeRecord;
import com.aleksandarparipovic.marel_app.employee_record.EmployeeRecordService;
import com.aleksandarparipovic.marel_app.monthly_report.MonthlyReportService;
import com.aleksandarparipovic.marel_app.monthly_report.dto.MonthlyReportByEmployeeRecordResponse;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.support.PayrollScenarioFixture;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A karton nobody has entered a shift into yet HAS its monthly figures — zero
 * of everything.
 *
 * <p>WHY THIS EXISTS. The monthly_reports row is only written once the first
 * recalculation runs, and the figures endpoint used to refuse until then
 * ("MonthlyReport not found", a 400). The karton page showed that refusal as
 * a loading skeleton that never resolved: the board was waiting for figures
 * whose value — zero — was known all along. The screen was the only test.
 *
 * <p>The distinction this pins: a karton that EXISTS but has no report answers
 * zeros with a null id (there is no report to open, so "Obračun" stays
 * disabled); a karton that does not exist is a real 404.
 */
@Transactional
class EmptyKartonMonthlyFiguresIT extends AbstractIntegrationTest {

    @Autowired private MonthlyReportService monthlyReportService;
    @Autowired private EmployeeRecordService employeeRecordService;
    @Autowired private PayrollScenarioFixture fixture;

    @Test
    @DisplayName("a karton with no shifts answers zeros and no report id, not a refusal")
    void emptyKartonAnswersZeros() {
        PayrollScenarioFixture.Scenario scenario = fixture.scenario().build();

        // The NEXT month's karton for the same employee: created fresh here, so
        // no recalculation has ever touched it and no monthly report exists.
        LocalDate nextMonth = YearMonth.from(LocalDate.now()).plusMonths(1).atDay(1);
        EmployeeRecord emptyKarton = employeeRecordService
                .getOrCreateMonthlyRecord(scenario.employee().getId(), nextMonth);

        MonthlyReportByEmployeeRecordResponse figures =
                monthlyReportService.findByEmployeeRecordId(emptyKarton.getId());

        assertThat(figures.getId()).isNull();
        assertThat(figures.getTotalShiftMinutes()).isZero();
        assertThat(figures.getTotalAbsenceMinutes()).isZero();
        assertThat(figures.getTotalSickLeaveMinutes()).isZero();
        assertThat(figures.getTotalWeightedNormMinutes()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(figures.getApprovedPerformanceRate()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(figures.getMealAllowanceNum()).isZero();
    }

    @Test
    @DisplayName("a karton that has a report still answers the report, id included")
    void kartonWithReportAnswersIt() {
        PayrollScenarioFixture.Scenario scenario = fixture.scenario().build();

        MonthlyReportByEmployeeRecordResponse figures =
                monthlyReportService.findByEmployeeRecordId(scenario.employeeRecord().getId());

        assertThat(figures.getId()).isEqualTo(scenario.monthlyReport().getId());
    }

    @Test
    @DisplayName("a karton that does not exist is a 404, not a zeroed answer")
    void missingKartonIsNotFound() {
        assertThatThrownBy(() -> monthlyReportService.findByEmployeeRecordId(999_999_999L))
                .isInstanceOf(EntityNotFoundException.class);
    }
}
