package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.compensation_scheme.CompensationScheme;
import com.aleksandarparipovic.marel_app.department.Department;
import com.aleksandarparipovic.marel_app.department.DepartmentRepository;
import com.aleksandarparipovic.marel_app.employee.Employee;
import com.aleksandarparipovic.marel_app.employee.EmployeeService;
import com.aleksandarparipovic.marel_app.employee.dto.EmployeeCreateRequest;
import com.aleksandarparipovic.marel_app.employee.repository.EmployeeRepository;
import com.aleksandarparipovic.marel_app.employee_payroll_value.EmployeePayrollValueCodes;
import com.aleksandarparipovic.marel_app.employee_payroll_value.EmployeePayrollValueHistory;
import com.aleksandarparipovic.marel_app.employee_payroll_value.EmployeePayrollValueService;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.support.PayrollScenarioFixture;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The transport choice on the new-employee form has to land where payroll reads it.
 *
 * <p>Until 2026-12-10 it was written to {@code employees.transport_allowance_*}
 * only. {@code TransportAllowanceCalculator} reads the dated values, so on
 * production not one employee had a transport entitlement and every payslip paid
 * transport 0 — including workers the list showed as "fiksno".
 */
@Transactional
class EmployeeTransportEntitlementIT extends AbstractIntegrationTest {

    private static final AtomicInteger COUNTER = new AtomicInteger();

    @Autowired private EmployeeService employeeService;
    @Autowired private EmployeePayrollValueService valueService;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private PayrollScenarioFixture fixture;
    @Autowired private EntityManager entityManager;

    private static final LocalDate MID_MONTH_START = LocalDate.of(2026, 3, 16);

    @Test
    @DisplayName("AUTO on the form = paid per arrival from the first of the start month")
    void autoBecomesPerArrivalFromTheFirstOfTheMonth() {
        Long id = create("AUTO", null);

        assertThat(valueService.getHistory(id, EmployeePayrollValueCodes.TRANSPORT_PER_DAY))
                .singleElement()
                .satisfies(p -> {
                    assertThat(p.getBooleanValue()).isTrue();
                    // A month is priced on its first day: from the 16th, March's
                    // arrivals would have been paid nothing.
                    assertThat(p.getValidFrom()).isEqualTo(LocalDate.of(2026, 3, 1));
                    assertThat(p.getValidUntil()).isNull();
                });
        assertThat(valueService.getHistory(id, EmployeePayrollValueCodes.TRANSPORT_FIXED_MONTHLY)).isEmpty();
        assertThat(employee(id).getTransportAllowanceMode()).isEqualTo("AUTO");
        assertThat(employee(id).getTransportAllowanceRsd()).isNull();
    }

    @Test
    @DisplayName("a fixed amount of 0 is recorded as 0 — a worker from the town, not a missing value")
    void fixedZeroIsARealAmount() {
        Long id = create("FIXED", BigDecimal.ZERO);

        assertThat(valueService.getHistory(id, EmployeePayrollValueCodes.TRANSPORT_FIXED_MONTHLY))
                .singleElement()
                .satisfies(p -> {
                    assertThat(p.getNumericValue()).isEqualByComparingTo("0");
                    assertThat(p.getValidFrom()).isEqualTo(MID_MONTH_START);
                });
        assertThat(valueService.getHistory(id, EmployeePayrollValueCodes.TRANSPORT_PER_DAY)).isEmpty();
        assertThat(employee(id).getTransportAllowanceMode()).isEqualTo("FIXED");
        assertThat(employee(id).getTransportAllowanceRsd()).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("FIXED without an amount is refused before anything is written")
    void fixedWithoutAmountIsRefused() {
        long before = employeeRepository.count();

        assertThatThrownBy(() -> employeeService.createEmployee(request("FIXED", null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("0 ako se prevoz ne plaća");

        assertThat(employeeRepository.count()).isEqualTo(before);
    }

    @Test
    @DisplayName("the list columns follow the dated value as it is changed on the profile")
    void theColumnsMirrorTheDatedValue() {
        Long id = create("AUTO", null);

        EmployeePayrollValueHistory fixed = valueService.changeValue(
                id, EmployeePayrollValueCodes.TRANSPORT_FIXED_MONTHLY, new BigDecimal("3000"),
                LocalDate.of(2026, 4, 1), null, null);
        flush();
        assertThat(employee(id).getTransportAllowanceMode()).isEqualTo("FIXED");
        assertThat(employee(id).getTransportAllowanceRsd()).isEqualByComparingTo("3000");

        valueService.removePeriod(id, fixed.getId(), null);
        flush();
        assertThat(employee(id).getTransportAllowanceMode()).isEqualTo("AUTO");
        assertThat(employee(id).getTransportAllowanceRsd()).isNull();

        // Per-arrival withdrawn and nothing in its place: the list must not keep
        // promising "automatski" for a worker the payroll pays nothing.
        valueService.changeFlag(id, EmployeePayrollValueCodes.TRANSPORT_PER_DAY, false,
                LocalDate.of(2026, 5, 1), null, null);
        flush();
        assertThat(employee(id).getTransportAllowanceMode()).isEqualTo("NONE");
    }

    // ── helpers ──────────────────────────────────────────────────────────────

    private Long create(String mode, BigDecimal amount) {
        Long id = employeeService.createEmployee(request(mode, amount)).getEmployeeId();
        flush();
        return id;
    }

    private void flush() {
        entityManager.flush();
        entityManager.clear();
    }

    private Employee employee(Long id) {
        return employeeRepository.findById(id).orElseThrow();
    }

    private EmployeeCreateRequest request(String mode, BigDecimal amount) {
        Department department = departmentRepository.findAll().stream().findFirst()
                .orElseGet(() -> departmentRepository.saveAndFlush(
                        Department.builder().name("IT-DEPT").active(true).build()));
        CompensationScheme scheme = fixture.ensureScheme(
                "IT_NO_BONUS", "Bez bonusa", true, false);

        EmployeeCreateRequest request = new EmployeeCreateRequest();
        request.setEmployeeNo("IT-TR-" + COUNTER.incrementAndGet());
        request.setFirstName("Prevoz");
        request.setLastName("Radnik");
        request.setDepartmentId(department.getId());
        request.setCompensationSchemeId(scheme.getId());
        request.setEmploymentStartDate(MID_MONTH_START);
        request.setTransportAllowanceMode(mode);
        request.setTransportAllowanceRsd(amount);
        return request;
    }
}
