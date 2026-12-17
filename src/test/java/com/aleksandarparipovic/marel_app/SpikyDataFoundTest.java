package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.assistant.AssistantService;
import com.aleksandarparipovic.marel_app.assistant.dto.EmployeeAnalysisRequest;
import com.aleksandarparipovic.marel_app.employee_record.EmployeeRecordService;
import com.aleksandarparipovic.marel_app.monthly_report.MonthlyReport;
import com.aleksandarparipovic.marel_app.monthly_report.MonthlyReportRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Answers;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/** Spiky must not celebrate a month he found nothing in. */
@ExtendWith(MockitoExtension.class)
class SpikyDataFoundTest {

    private static final EmployeeAnalysisRequest DECEMBER = new EmployeeAnalysisRequest(1L, 12, 2025);

    @Mock
    private EmployeeRecordService employeeRecordService;
    @Mock
    private MonthlyReportRepository monthlyReportRepository;
    @Mock(answer = Answers.RETURNS_DEEP_STUBS)
    private MonthlyReport report;
    @InjectMocks
    private AssistantService service;

    @Test
    @DisplayName("no karton, or a karton without a report: not found")
    void nothingThere() {
        when(employeeRecordService.findRecordIdForEmployeeAndMonth(1L, 2025, 12))
                .thenReturn(Optional.empty(), Optional.of(7L));
        when(monthlyReportRepository.findByEmployeeRecordIdWithEmployeeAndDepartment(7L)).thenReturn(Optional.empty());

        assertThat(service.analyze(DECEMBER).dataFound()).isFalse();
        assertThat(service.analyze(DECEMBER).dataFound()).isFalse();
        assertThat(service.analyzeByRecordId(7L).dataFound()).isFalse();
    }

    @Test
    @DisplayName("a monthly report: found")
    void reportThere() {
        when(report.getEmployeeRecord().getStartDate()).thenReturn(LocalDate.of(2025, 12, 1));
        when(employeeRecordService.findRecordIdForEmployeeAndMonth(1L, 2025, 12)).thenReturn(Optional.of(7L));
        when(monthlyReportRepository.findByEmployeeRecordIdWithEmployeeAndDepartment(7L)).thenReturn(Optional.of(report));

        assertThat(service.analyze(DECEMBER).dataFound()).isTrue();
        assertThat(service.analyzeByRecordId(7L).dataFound()).isTrue();
    }
}
