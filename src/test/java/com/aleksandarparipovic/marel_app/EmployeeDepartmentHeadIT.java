package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.compensation_scheme.CompensationScheme;
import com.aleksandarparipovic.marel_app.department.Department;
import com.aleksandarparipovic.marel_app.department.DepartmentRepository;
import com.aleksandarparipovic.marel_app.department_head.DepartmentHeadPeriod;
import com.aleksandarparipovic.marel_app.department_head.DepartmentHeadPeriodRepository;
import com.aleksandarparipovic.marel_app.employee.EmployeeService;
import com.aleksandarparipovic.marel_app.employee.dto.EmployeeCreateRequest;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.support.PayrollScenarioFixture;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** A new employee can head all shifts, one, or several: one spell per shift. */
@Transactional
class EmployeeDepartmentHeadIT extends AbstractIntegrationTest {

    private static final AtomicInteger COUNTER = new AtomicInteger();
    private static final LocalDate START = LocalDate.of(2026, 3, 16);

    @Autowired private EmployeeService employeeService;
    @Autowired private DepartmentHeadPeriodRepository headRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private PayrollScenarioFixture fixture;
    @Autowired private EntityManager entityManager;

    @Test
    @DisplayName("several shifts = one spell each, a repeated one counted once")
    void severalShifts() {
        Long first = shift("DH1", "06:00", "14:00");
        Long second = shift("DH2", "14:00", "22:00");

        List<DepartmentHeadPeriod> spells = create(null, List.of(first, second, first));

        assertThat(spells).extracting(p -> p.getShift().getId()).containsExactlyInAnyOrder(first, second);
        assertThat(spells).allSatisfy(p -> {
            assertThat(p.getValidFrom()).isEqualTo(START);
            assertThat(p.getValidTo()).isNull();
        });
    }

    @Test
    @DisplayName("no shift chosen = head across all shifts")
    void noShiftIsAllShifts() {
        assertThat(create(null, List.of())).singleElement()
                .satisfies(p -> assertThat(p.getShift()).isNull());
    }

    @Test
    @DisplayName("a request with the single shiftId still works")
    void singleShiftId() {
        Long first = shift("DH1", "06:00", "14:00");

        assertThat(create(first, null)).singleElement()
                .satisfies(p -> assertThat(p.getShift().getId()).isEqualTo(first));
    }

    private List<DepartmentHeadPeriod> create(Long shiftId, List<Long> shiftIds) {
        Department department = departmentRepository.findAll().stream().findFirst()
                .orElseGet(() -> departmentRepository.saveAndFlush(
                        Department.builder().name("IT-DEPT").active(true).build()));
        CompensationScheme scheme = fixture.ensureScheme("IT_HEAD_BONUS", "Sa bonusom", true, true);

        EmployeeCreateRequest.DepartmentHeadOnCreate head = new EmployeeCreateRequest.DepartmentHeadOnCreate();
        head.setValidFrom(START);
        head.setShiftId(shiftId);
        head.setShiftIds(shiftIds);

        EmployeeCreateRequest request = new EmployeeCreateRequest();
        request.setEmployeeNo("IT-DH-" + COUNTER.incrementAndGet());
        request.setFirstName("Šef");
        request.setLastName("Smene");
        request.setDepartmentId(department.getId());
        request.setCompensationSchemeId(scheme.getId());
        request.setEmploymentStartDate(START);
        request.setTransportAllowanceMode("AUTO");
        request.setDepartmentHead(head);

        Long id = employeeService.createEmployee(request).getEmployeeId();
        entityManager.flush();
        entityManager.clear();
        return headRepository.findForEmployee(id);
    }

    private Long shift(String code, String from, String to) {
        entityManager.createNativeQuery("""
                INSERT INTO shifts (shift_code, name, start_time, end_time, is_active)
                VALUES (:code, :code, CAST(:from AS time), CAST(:to AS time), TRUE)""")
                .setParameter("code", code).setParameter("from", from).setParameter("to", to)
                .executeUpdate();
        return ((Number) entityManager.createNativeQuery("SELECT id FROM shifts WHERE shift_code = :code")
                .setParameter("code", code).getSingleResult()).longValue();
    }
}
