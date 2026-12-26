package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.archive_event.ArchiveEntityType;
import com.aleksandarparipovic.marel_app.archive_event.ArchiveEvent;
import com.aleksandarparipovic.marel_app.archive_event.ArchiveEventService;
import com.aleksandarparipovic.marel_app.compensation_scheme.CompensationScheme;
import com.aleksandarparipovic.marel_app.department.Department;
import com.aleksandarparipovic.marel_app.department.DepartmentRepository;
import com.aleksandarparipovic.marel_app.employee.EmployeeBirthdayService;
import com.aleksandarparipovic.marel_app.employee.EmployeeDeactivationScheduler;
import com.aleksandarparipovic.marel_app.employee.EmployeeService;
import com.aleksandarparipovic.marel_app.employee.dto.ArchiveEmployeeRequest;
import com.aleksandarparipovic.marel_app.employee.dto.EmployeeCreateRequest;
import com.aleksandarparipovic.marel_app.employee.dto.EmployeePatchRequest;
import com.aleksandarparipovic.marel_app.employment_period.EmployeeEmploymentPeriodRepository;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.support.PayrollScenarioFixture;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The "bivši radnik" mechanics and the birthday announcement.
 *
 * <p>Three facts this change introduced, each with the bug it closes:
 * <ul>
 *   <li>the 06:30 deactivation writes an ARCHIVE event — before, a worker whose
 *       end date expired showed as archived with no event saying when or why;</li>
 *   <li>a return to work reopens the employment period — before, the cleared
 *       worker kept their {@code ended_on} and the next 06:30 run silently
 *       archived them again;</li>
 *   <li>a scheduled end of employment can be cancelled with an explicit flag,
 *       because in the PATCH a null date means "no change".</li>
 * </ul>
 */
@Transactional
class EmployeeTerminationAndBirthdayIT extends AbstractIntegrationTest {

    private static final AtomicInteger COUNTER = new AtomicInteger();
    private static final ZoneId ZONE = ZoneId.of("Europe/Belgrade");
    private static final LocalDate LONG_AGO = LocalDate.of(2024, 2, 15);

    @Autowired private EmployeeService employeeService;
    @Autowired private EmployeeDeactivationScheduler deactivationScheduler;
    @Autowired private EmployeeBirthdayService birthdayService;
    @Autowired private ArchiveEventService archiveEventService;
    @Autowired private EmployeeEmploymentPeriodRepository periodRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private PayrollScenarioFixture fixture;
    @Autowired private EntityManager entityManager;

    /** Constructed, not injected — this slice raises no web context. The
     * modules are what teach it java.time, which these patches carry. */
    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    // ── prestanak rada ───────────────────────────────────────────────────────

    @Test
    @DisplayName("the 06:30 deactivation leaves an ARCHIVE event naming the end date")
    void schedulerWritesTheDecision() {
        Long id = anEmployee();
        employeeService.patchEmployee(id, patch("{\"employmentEndDate\": \"" + LocalDate.now().minusDays(1) + "\"}"));
        entityManager.flush();
        entityManager.clear();

        deactivationScheduler.deactivateEmployeesWithExpiredEndDate();
        entityManager.flush();

        assertThat(archiveEventService.history(ArchiveEntityType.EMPLOYEE, id))
                .isNotEmpty()
                .first()
                .satisfies(event -> {
                    assertThat(event.getAction()).isEqualTo(ArchiveEvent.Action.ARCHIVE);
                    assertThat(event.getReason()).contains("Prestanak rada").contains("automatski");
                    assertThat(event.getActor()).isNull();
                });
    }

    @Test
    @DisplayName("ending the employment takes only the date; a password an older client sends is ignored")
    void endsWithoutAPassword() throws Exception {
        Long id = anEmployee();
        LocalDate lastDay = LocalDate.now().minusDays(3);

        employeeService.archiveEmployee(id, objectMapper
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false) // as Spring Boot sets it
                .readValue("{\"password\": \"x\", \"employmentEndDate\": \"" + lastDay + "\"}",
                        ArchiveEmployeeRequest.class));
        entityManager.flush();

        assertThat(periodRepository.findLatestOne(id))
                .hasValueSatisfying(period -> assertThat(period.getEndedOn()).isEqualTo(lastDay));
        assertThat(archiveEventService.history(ArchiveEntityType.EMPLOYEE, id)).first()
                .satisfies(event -> assertThat(event.getAction()).isEqualTo(ArchiveEvent.Action.ARCHIVE));
    }

    @Test
    @DisplayName("a return to work clears ended_on, so the next morning does not undo it")
    void returningReopensThePeriod() {
        Long id = anEmployee();
        employeeService.patchEmployee(id, patch("{\"employmentEndDate\": \"" + LocalDate.now().minusDays(1) + "\"}"));
        entityManager.flush();
        entityManager.clear();
        deactivationScheduler.deactivateEmployeesWithExpiredEndDate();
        entityManager.flush();
        entityManager.clear();

        employeeService.patchEmployee(id, patch("{\"active\": true}"));
        entityManager.flush();

        assertThat(periodRepository.findLatestOne(id))
                .hasValueSatisfying(period -> assertThat(period.getEndedOn()).isNull());
        // And tomorrow's run finds nothing to take back.
        entityManager.clear();
        deactivationScheduler.deactivateEmployeesWithExpiredEndDate();
        entityManager.flush();
        assertThat(periodRepository.findLatestOne(id))
                .hasValueSatisfying(period -> assertThat(period.getEndedOn()).isNull());
    }

    @Test
    @DisplayName("the employees mirror keeps the end date the period was given")
    void theMirrorIsNotOverwrittenByTheEmployeeSave() {
        // The bug this pins: the trigger refreshed employees.employment_end_date
        // from the period, and the Employee saved right after in the same PATCH
        // wrote its stale null straight back over it. The period said one thing,
        // the employee row another, and the 06:30 job reads the employee row.
        Long id = anEmployee();
        LocalDate plannedEnd = LocalDate.now().plusDays(10);

        employeeService.patchEmployee(id, patch(
                "{\"employmentEndDate\": \"" + plannedEnd + "\", \"notes\": \"dirty\"}"));
        entityManager.flush();
        entityManager.clear();

        Object mirror = entityManager.createNativeQuery(
                        "SELECT employment_end_date FROM employees WHERE id = :id")
                .setParameter("id", id).getSingleResult();
        assertThat(mirror).isNotNull();
        assertThat(mirror.toString()).isEqualTo(plannedEnd.toString());
    }

    @Test
    @DisplayName("a scheduled end of employment is cancelled with the explicit flag")
    void aScheduledEndCanBeCancelled() {
        Long id = anEmployee();
        LocalDate plannedEnd = LocalDate.now().plusMonths(2);
        employeeService.patchEmployee(id, patch("{\"employmentEndDate\": \"" + plannedEnd + "\"}"));
        entityManager.flush();

        assertThat(periodRepository.findLatestOne(id))
                .hasValueSatisfying(period -> assertThat(period.getEndedOn()).isEqualTo(plannedEnd));

        employeeService.patchEmployee(id, patch("{\"clearEmploymentEndDate\": true}"));
        entityManager.flush();

        assertThat(periodRepository.findLatestOne(id))
                .hasValueSatisfying(period -> assertThat(period.getEndedOn()).isNull());
    }

    // ── rođendan ─────────────────────────────────────────────────────────────

    @Test
    @DisplayName("a live worker with today's birthday is found; an archived one is not")
    void onlyLiveWorkersCelebrate() {
        LocalDate today = LocalDate.now(ZONE);
        Long celebrant = anEmployeeBornOn(today.minusYears(30));
        Long former = anEmployeeBornOn(today.minusYears(40));
        employeeService.patchEmployee(former, patch("{\"active\": false}"));
        entityManager.flush();

        var found = birthdayService.withBirthdayOn(today);

        assertThat(found).extracting("id").contains(celebrant).doesNotContain(former);
    }

    @Test
    @DisplayName("the announcement is published once per worker per day")
    void theAnnouncementIsSentOnce() {
        LocalDate today = LocalDate.now(ZONE);
        Long id = anEmployeeBornOn(today.minusYears(25));

        assertThat(birthdayService.announce(id, "Proba Probić", ZONE)).isTrue();
        entityManager.flush();
        assertThat(birthdayService.announce(id, "Proba Probić", ZONE)).isFalse();
    }

    // ── fixtures ─────────────────────────────────────────────────────────────

    private Long anEmployee() {
        return anEmployeeBornOn(null);
    }

    private Long anEmployeeBornOn(LocalDate birthDate) {
        Department department = departmentRepository.findAll().stream().findFirst()
                .orElseGet(() -> departmentRepository.saveAndFlush(
                        Department.builder().name("TBIT-DEPT").active(true).build()));
        CompensationScheme scheme = fixture.ensureScheme(
                "TBIT_NO_BONUS", "Bez bonusa (tbit)", true, false);

        EmployeeCreateRequest request = new EmployeeCreateRequest();
        request.setEmployeeNo("TBIT-" + COUNTER.incrementAndGet());
        request.setFirstName("Proba");
        request.setLastName("Probić");
        request.setDepartmentId(department.getId());
        request.setCompensationSchemeId(scheme.getId());
        request.setEmploymentStartDate(LONG_AGO);
        request.setBirthDate(birthDate);

        var created = employeeService.createEmployee(request);
        entityManager.flush();
        return created.getEmployeeId();
    }

    private EmployeePatchRequest patch(String json) {
        try {
            return objectMapper.readValue(json, EmployeePatchRequest.class);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
