package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.department.Department;
import com.aleksandarparipovic.marel_app.department.DepartmentRepository;
import com.aleksandarparipovic.marel_app.employee.Employee;
import com.aleksandarparipovic.marel_app.employee.EmployeeService;
import com.aleksandarparipovic.marel_app.employee.dto.EmployeePatchRequest;
import com.aleksandarparipovic.marel_app.employee.repository.EmployeeRepository;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A worker's šifra may be changed (owner, 2026-12-14) — it is not a key, nothing
 * refers to a worker by it — but it stays unique among ALL workers, archived
 * ones included, case ignored, as {@code uq_employees_employee_no_ci} holds.
 */
@Transactional
class EmployeeNumberChangeIT extends AbstractIntegrationTest {

    @Autowired private EmployeeService employeeService;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private DepartmentRepository departmentRepository;
    private final ObjectMapper objectMapper = new ObjectMapper();

    private Employee employee(String employeeNo) {
        long n = System.nanoTime();
        Department department = departmentRepository.findAll().stream().findFirst()
                .orElseGet(() -> departmentRepository.saveAndFlush(Department.builder().name("IT-Sifra-" + n).active(true).build()));
        return employeeRepository.saveAndFlush(Employee.builder()
                .department(department).firstName("Sifra").lastName("Radnik " + n).employeeNo(employeeNo)
                .employmentStartDate(LocalDate.of(2020, 1, 1)).active(true)
                .normGraceDays(30).transportAllowanceMode("AUTO")
                .preferredLocale("sr-Latn").build());
    }

    private EmployeePatchRequest patchNo(String employeeNo) {
        return objectMapper.convertValue(Map.of("employeeNo", employeeNo), EmployeePatchRequest.class);
    }

    private String unique(String prefix) {
        return prefix + System.nanoTime();
    }

    @Test
    @DisplayName("the šifra changes, trimmed")
    void changes() {
        Employee worker = employee(unique("IT-SIF-A-"));
        String next = unique("IT-SIF-NEW-");

        employeeService.patchEmployee(worker.getId(), patchNo("  " + next + "  "));

        assertThat(employeeRepository.findById(worker.getId()).orElseThrow().getEmployeeNo()).isEqualTo(next);
    }

    @Test
    @DisplayName("a šifra held by an archived worker is still taken, case ignored")
    void archivedHolderStillCounts() {
        String taken = unique("IT-SIF-ARH-");
        Employee holder = employee(taken);
        holder.setArchivedAt(OffsetDateTime.now());
        employeeRepository.saveAndFlush(holder);
        Employee worker = employee(unique("IT-SIF-B-"));

        assertThatThrownBy(() -> employeeService.patchEmployee(worker.getId(), patchNo(taken.toLowerCase())))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining(holder.getFullName())
                .hasMessageContaining("arhiviran");
    }

    @Test
    @DisplayName("re-sending one's own šifra is not a conflict; blank is refused")
    void ownAndBlank() {
        String own = unique("IT-SIF-C-");
        Employee worker = employee(own);

        employeeService.patchEmployee(worker.getId(), patchNo(own));

        assertThatThrownBy(() -> employeeService.patchEmployee(worker.getId(), patchNo("   ")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("obavezna");
    }

    @Test
    @DisplayName("a blank contact or note is cleared; one left out stays")
    void blankClears() {
        Employee worker = employee(unique("IT-SIF-D-"));
        worker.setEmail("radnik@marel.rs");
        worker.setMobilePhone("+381641234567");
        worker.setNotes("Napomena");
        employeeRepository.saveAndFlush(worker);

        employeeService.patchEmployee(worker.getId(), objectMapper.convertValue(
                Map.of("email", "", "notes", ""), EmployeePatchRequest.class));
        employeeRepository.flush();

        Employee saved = employeeRepository.findById(worker.getId()).orElseThrow();
        assertThat(saved.getEmail()).isNull();
        assertThat(saved.getNotes()).isNull();
        assertThat(saved.getMobilePhone()).isEqualTo("+381641234567");
    }
}
