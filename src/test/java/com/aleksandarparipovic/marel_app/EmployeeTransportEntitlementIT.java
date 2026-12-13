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

        // The fixed amount ENDED per-arrival on 2026-04-01, so taking it out again
        // leaves neither mode — the list must not promise "automatski" for a
        // worker the payroll pays nothing.
        valueService.removePeriod(id, fixed.getId(), null);
        flush();
        assertThat(employee(id).getTransportAllowanceMode()).isEqualTo("NONE");
        assertThat(employee(id).getTransportAllowanceRsd()).isNull();

        valueService.changeFlag(id, EmployeePayrollValueCodes.TRANSPORT_PER_DAY, true,
                LocalDate.of(2026, 5, 1), null, null);
        flush();
        assertThat(employee(id).getTransportAllowanceMode()).isEqualTo("AUTO");
    }

    // ── one mode at a time ───────────────────────────────────────────────────

    @Test
    @DisplayName("a fixed amount from a date ends per-arrival on the day before")
    void fixedEndsPerArrival() {
        Long id = create("AUTO", null);   // per-arrival from 2026-03-01

        valueService.changeValue(id, EmployeePayrollValueCodes.TRANSPORT_FIXED_MONTHLY,
                new BigDecimal("4000"), LocalDate.of(2026, 6, 1), null, null);
        flush();

        assertThat(valueService.getHistory(id, EmployeePayrollValueCodes.TRANSPORT_PER_DAY))
                .singleElement()
                .satisfies(p -> {
                    assertThat(p.getBooleanValue()).isTrue();
                    assertThat(p.getValidFrom()).isEqualTo(LocalDate.of(2026, 3, 1));
                    // March–May were per arrival and stay that way.
                    assertThat(p.getValidUntil()).isEqualTo(LocalDate.of(2026, 5, 31));
                });
        assertNeverBoth(id);
    }

    @Test
    @DisplayName("per-arrival from a date ends the fixed amount on the day before")
    void perArrivalEndsFixed() {
        Long id = create("FIXED", new BigDecimal("4000"));   // fixed from 2026-03-16

        valueService.changeFlag(id, EmployeePayrollValueCodes.TRANSPORT_PER_DAY, true,
                LocalDate.of(2026, 7, 1), null, null);
        flush();

        assertThat(valueService.getHistory(id, EmployeePayrollValueCodes.TRANSPORT_FIXED_MONTHLY))
                .singleElement()
                .satisfies(p -> assertThat(p.getValidUntil()).isEqualTo(LocalDate.of(2026, 6, 30)));
        assertThat(employee(id).getTransportAllowanceMode()).isEqualTo("AUTO");
        assertNeverBoth(id);
    }

    @Test
    @DisplayName("the other mode starting on the very same date is archived, not left beside it")
    void sameStartIsArchived() {
        Long id = create("AUTO", null);   // per-arrival from 2026-03-01

        valueService.changeValue(id, EmployeePayrollValueCodes.TRANSPORT_FIXED_MONTHLY,
                new BigDecimal("4000"), LocalDate.of(2026, 3, 1), null, null);
        flush();

        assertThat(valueService.getHistory(id, EmployeePayrollValueCodes.TRANSPORT_PER_DAY)
                .stream().filter(p -> p.getArchivedAt() == null)).isEmpty();
        assertNeverBoth(id);
    }

    @Test
    @DisplayName("withdrawing per-arrival (\"Ne\") leaves a fixed amount alone")
    void perArrivalNoDoesNotTouchFixed() {
        Long id = create("FIXED", new BigDecimal("4000"));

        valueService.changeFlag(id, EmployeePayrollValueCodes.TRANSPORT_PER_DAY, false,
                LocalDate.of(2026, 7, 1), null, null);
        flush();

        assertThat(valueService.getHistory(id, EmployeePayrollValueCodes.TRANSPORT_FIXED_MONTHLY))
                .singleElement()
                .satisfies(p -> assertThat(p.getValidUntil()).isNull());
    }

    @Test
    @DisplayName("a bounded period ends the other mode only over its own dates")
    void boundedPeriodKeepsTheTail() {
        Long id = create("AUTO", null);   // per-arrival from 2026-03-01
        // A fixed amount already planned from September…
        valueService.changeValue(id, EmployeePayrollValueCodes.TRANSPORT_FIXED_MONTHLY,
                new BigDecimal("5000"), LocalDate.of(2026, 9, 1), null, null);
        // …and per-arrival granted again from December.
        valueService.changeFlag(id, EmployeePayrollValueCodes.TRANSPORT_PER_DAY, true,
                LocalDate.of(2026, 12, 1), null, null);
        flush();
        // Fixed is now [09-01 .. 11-30]. Backdating a different fixed figure from
        // June is bounded by it, so per-arrival from December must survive.
        valueService.changeValue(id, EmployeePayrollValueCodes.TRANSPORT_FIXED_MONTHLY,
                new BigDecimal("4000"), LocalDate.of(2026, 6, 1), null, null);
        flush();

        assertThat(valueService.trueFlagsOn(java.util.List.of(id), LocalDate.of(2026, 12, 1)))
                .containsKey(id);
        assertThat(valueService.trueFlagsOn(java.util.List.of(id), LocalDate.of(2026, 6, 1)))
                .doesNotContainKey(id);
        assertNeverBoth(id);
    }

    /** No day on which a fixed amount and per-arrival "Da" are both in force. */
    private void assertNeverBoth(Long id) {
        var fixed = valueService.getHistory(id, EmployeePayrollValueCodes.TRANSPORT_FIXED_MONTHLY)
                .stream().filter(p -> p.getArchivedAt() == null).toList();
        var perDay = valueService.getHistory(id, EmployeePayrollValueCodes.TRANSPORT_PER_DAY)
                .stream().filter(p -> p.getArchivedAt() == null
                        && Boolean.TRUE.equals(p.getBooleanValue())).toList();
        for (var f : fixed) {
            for (var d : perDay) {
                boolean overlap = (f.getValidUntil() == null || !f.getValidUntil().isBefore(d.getValidFrom()))
                        && (d.getValidUntil() == null || !d.getValidUntil().isBefore(f.getValidFrom()));
                assertThat(overlap)
                        .as("fixed %s..%s overlaps per-arrival %s..%s",
                                f.getValidFrom(), f.getValidUntil(), d.getValidFrom(), d.getValidUntil())
                        .isFalse();
            }
        }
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
